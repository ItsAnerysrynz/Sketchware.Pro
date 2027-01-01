package dev.aldi.sayuti.editor.manage;

import static dev.aldi.sayuti.editor.manage.LocalLibrariesUtil.createLibraryMap;
import static dev.aldi.sayuti.editor.manage.LocalLibrariesUtil.getLocalLibraries;
import static dev.aldi.sayuti.editor.manage.LocalLibrariesUtil.rewriteLocalLibFile;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import a.a.a.ProjectBuilder;
import a.a.a.yq;

import com.besome.sketch.lib.base.BaseAppCompatActivity;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import mod.hey.studios.build.BuildSettings;
import mod.jbk.build.BuiltInLibraries;
import mod.hey.studios.project.ProjectSettings;
import mod.pranav.dependency.resolver.DependencyResolver;
import pro.sketchware.databinding.ActivityJetpackComposeManagerBinding;

public class JetpackComposeManagerActivity extends BaseAppCompatActivity {
    private static final String[] LEGACY_DEPENDENCIES = {
            "androidx.compose.runtime:runtime:1.8.3",
            "androidx.compose.ui:ui:1.8.3",
            "androidx.compose.foundation:foundation:1.8.3",
            "androidx.compose.material:material:1.8.3"
    };

    private static final String[] DEPENDENCIES = {
            "androidx.compose.runtime:runtime:1.8.3",
            "androidx.compose.ui:ui:1.8.3",
            "androidx.compose.foundation:foundation:1.8.3",
            "androidx.compose.material:material:1.8.3",
            "androidx.compose.material3:material3:1.4.0",
            "androidx.compose.material:material-icons-core:1.7.8",
            "androidx.activity:activity-compose:1.10.1"
    };

    private ActivityJetpackComposeManagerBinding binding;
    private String scId;
    private boolean systemLibraryManager;
    private boolean updating;
    private volatile boolean destroyed;
    private final ExecutorService installExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate(Bundle savedInstanceState) {
        enableEdgeToEdgeNoContrast();
        super.onCreate(savedInstanceState);
        binding = ActivityJetpackComposeManagerBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        scId = getIntent().getStringExtra("sc_id");
        if (scId == null) {
            finish();
            return;
        }

        systemLibraryManager = "system".equals(scId);
        binding.toolbar.setNavigationOnClickListener(v -> finish());

        for (MaterialSwitch materialSwitch : getSwitches()) {
            materialSwitch.setEnabled(!systemLibraryManager);
            materialSwitch.setOnCheckedChangeListener((button, checked) -> {
                if (!updating) syncEnabledLibraries();
            });
        }
        refreshSwitches();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (binding != null && scId != null && !destroyed) refreshSwitches();
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        mainHandler.removeCallbacksAndMessages(null);
        installExecutor.shutdownNow();
        binding = null;
        super.onDestroy();
    }

    private MaterialSwitch[] getSwitches() {
        return new MaterialSwitch[]{
                binding.composeRuntime,
                binding.composeUi,
                binding.composeFoundation,
                binding.composeMaterial,
                binding.composeMaterial3,
                binding.composeMaterialIcons,
                binding.composeActivity
        };
    }

    private void refreshSwitches() {
        if (!canUpdateUi()) return;

        ArrayList<HashMap<String, Object>> libraries = getLocalLibraries(scId);
        boolean[] enabled = new boolean[DEPENDENCIES.length];

        for (Map<String, Object> library : libraries) {
            Object dependency = library.get("dependency");
            Object roots = library.get("composeRoots");
            for (int i = 0; i < DEPENDENCIES.length; i++) {
                if (DEPENDENCIES[i].equals(dependency)) enabled[i] = true;
                if (roots instanceof List && ((List<?>) roots).contains(DEPENDENCIES[i])) {
                    enabled[i] = true;
                }
            }
        }

        updating = true;
        MaterialSwitch[] switches = getSwitches();
        for (int i = 0; i < switches.length; i++) {
            switches[i].setChecked(enabled[i]);
        }
        updating = false;
    }

    private void syncEnabledLibraries() {
        if (systemLibraryManager || !canUpdateUi()) return;

        MaterialSwitch[] switches = getSwitches();
        List<String> requested = new ArrayList<>();
        for (int i = 0; i < DEPENDENCIES.length; i++) {
            if (switches[i].isChecked()) requested.add(DEPENDENCIES[i]);
        }
        setSwitchesEnabled(false);

        try {
            installExecutor.execute(() -> updateLibraries(requested));
        } catch (RejectedExecutionException ignored) {
            setSwitchesEnabled(true);
        }
    }

    private void updateLibraries(List<String> requested) {
        try {
            BuiltInLibraries.extractCompileAssets();
            yq workspace = new yq(getApplicationContext(), scId);
            ProjectBuilder projectBuilder = new ProjectBuilder(getApplicationContext(), workspace);
            projectBuilder.buildBuiltInLibraryInformation();
            String projectClasspath = projectBuilder.getClasspath();

            ArrayList<HashMap<String, Object>> libraries = getLocalLibraries(scId);
            Map<String, HashMap<String, Object>> librariesByName = new LinkedHashMap<>();
            Map<String, Boolean> installedRoots = new LinkedHashMap<>();
            Set<String> staleComposeLibraries = new HashSet<>();

            for (HashMap<String, Object> library : libraries) {
                Object name = library.get("name");
                if (name instanceof String) librariesByName.put((String) name, library);

                List<String> roots = getManagedRoots(library);
                roots.removeIf(root -> !requested.contains(root));
                if (!roots.isEmpty()) {
                    library.put("composeRoots", roots);
                    Object dependency = library.get("dependency");
                    if (!(dependency instanceof String) || !roots.contains(dependency)) {
                        library.put("dependency", roots.get(0));
                    }
                    for (String root : roots) installedRoots.put(root, true);
                } else {
                    library.remove("composeRoots");
                    Object dependency = library.get("dependency");
                    if (dependency instanceof String && isManagedDependency((String) dependency)) {
                        library.remove("dependency");
                        if (name instanceof String) staleComposeLibraries.add((String) name);
                    }
                }
            }

            for (String dependency : requested) {
                if (Boolean.TRUE.equals(installedRoots.get(dependency))) continue;

                String[] coordinate = dependency.split(":");
                DependencyResolver resolver = new DependencyResolver(
                        coordinate[0],
                        coordinate[1],
                        coordinate[2],
                        false,
                        new BuildSettings(scId),
                        new ProjectSettings(scId).getMinSdkVersion(),
                        projectClasspath
                );

                for (String name : resolver.installBundledDependency(dependency)) {
                    HashMap<String, Object> library = librariesByName.get(name);
                    if (library == null) {
                        library = createLibraryMap(name, dependency);
                        librariesByName.put(name, library);
                        libraries.add(library);
                    } else if (!library.containsKey("dependency")) {
                        library.put("dependency", dependency);
                    }

                    List<String> roots = getManagedRoots(library);
                    if (!roots.contains(dependency)) roots.add(dependency);
                    library.put("composeRoots", roots);
                }
            }

            libraries.removeIf(library -> {
                Object name = library.get("name");
                return name instanceof String && staleComposeLibraries.contains(name)
                        && getManagedRoots(library).isEmpty();
            });
            rewriteLocalLibFile(scId, new Gson().toJson(libraries));
            postUpdate(null);
        } catch (Exception error) {
            postUpdate(error);
        }
    }

    private List<String> getManagedRoots(Map<String, Object> library) {
        List<String> result = new ArrayList<>();
        Object roots = library.get("composeRoots");
        if (roots instanceof List) {
            for (Object root : (List<?>) roots) {
                if (root instanceof String && isManagedDependency((String) root)) {
                    result.add((String) root);
                }
            }
        }

        Object dependency = library.get("dependency");
        if (result.isEmpty() && dependency instanceof String
                && isManagedDependency((String) dependency)) {
            result.add((String) dependency);
        }
        return result;
    }

    private boolean isManagedDependency(String dependency) {
        return Arrays.asList(DEPENDENCIES).contains(dependency)
                || Arrays.asList(LEGACY_DEPENDENCIES).contains(dependency);
    }

    private void postUpdate(Exception error) {
        mainHandler.post(() -> {
            if (!canUpdateUi()) return;

            setSwitchesEnabled(true);
            refreshSwitches();
            if (error == null) {
                Toast.makeText(this, "Jetpack Compose libraries updated", Toast.LENGTH_SHORT).show();
            } else {
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle("Jetpack Compose")
                        .setMessage(error.getMessage() == null ? error.toString() : error.getMessage())
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            }
        });
    }

    private boolean canUpdateUi() {
        return !destroyed && binding != null && !isFinishing() && !isDestroyed();
    }

    private void setSwitchesEnabled(boolean enabled) {
        if (!canUpdateUi()) return;
        for (MaterialSwitch materialSwitch : getSwitches()) {
            materialSwitch.setEnabled(enabled && !systemLibraryManager);
        }
    }
}
