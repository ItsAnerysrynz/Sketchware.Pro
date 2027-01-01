package dev.aldi.sayuti.editor.manage;

import static dev.aldi.sayuti.editor.manage.LocalLibrariesUtil.createLibraryMap;
import static dev.aldi.sayuti.editor.manage.LocalLibrariesUtil.getLocalLibraries;
import static dev.aldi.sayuti.editor.manage.LocalLibrariesUtil.rewriteLocalLibFile;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.besome.sketch.lib.base.BaseAppCompatActivity;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import mod.hey.studios.build.BuildSettings;
import mod.hey.studios.project.ProjectSettings;
import mod.pranav.dependency.resolver.DependencyResolver;
import pro.sketchware.databinding.ActivityJetpackComposeManagerBinding;

public class JetpackComposeManagerActivity extends BaseAppCompatActivity {
    private ActivityJetpackComposeManagerBinding binding;
    private String scId;
    private boolean systemLibraryManager;
    private boolean updating;
    private final ExecutorService installExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private static final String[] DEPENDENCIES = {
            "androidx.compose.runtime:runtime:1.8.3",
            "androidx.compose.ui:ui:1.8.3",
            "androidx.compose.foundation:foundation:1.8.3",
            "androidx.compose.material:material:1.8.3"
    };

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

        MaterialSwitch[] switches = {
                binding.composeRuntime, binding.composeUi,
                binding.composeFoundation, binding.composeMaterial
        };
        for (int i = 0; i < switches.length; i++) {
            switches[i].setEnabled(!systemLibraryManager);
            switches[i].setOnCheckedChangeListener((button, checked) -> {
                if (updating) return;
                syncEnabledLibraries();
            });
        }
        refreshSwitches();
    }

    @Override
    protected void onDestroy() {
        installExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (binding != null && scId != null) refreshSwitches();
    }

    private void refreshSwitches() {
        ArrayList<HashMap<String, Object>> libraries = getLocalLibraries(scId);
        boolean[] enabled = new boolean[DEPENDENCIES.length];
        for (Map<String, Object> library : libraries) {
            Object dependency = library.get("dependency");
            Object roots = library.get("composeRoots");
            for (int i = 0; i < DEPENDENCIES.length; i++) {
                if (dependency != null && DEPENDENCIES[i].equals(dependency.toString())) enabled[i] = true;
                if (roots instanceof java.util.List && ((java.util.List<?>) roots).contains(DEPENDENCIES[i])) enabled[i] = true;
            }
        }
        updating = true;
        binding.composeRuntime.setChecked(enabled[0]);
        binding.composeUi.setChecked(enabled[1]);
        binding.composeFoundation.setChecked(enabled[2]);
        binding.composeMaterial.setChecked(enabled[3]);
        updating = false;
    }

    private void syncEnabledLibraries() {
        if (systemLibraryManager) return;

        String[] enabledDependencies = new String[DEPENDENCIES.length];
        boolean[] enabled = {
                binding.composeRuntime.isChecked(), binding.composeUi.isChecked(),
                binding.composeFoundation.isChecked(), binding.composeMaterial.isChecked()
        };
        int count = 0;
        for (int i = 0; i < DEPENDENCIES.length; i++) {
            if (enabled[i]) enabledDependencies[count++] = DEPENDENCIES[i];
        }
        String[] requested = java.util.Arrays.copyOf(enabledDependencies, count);
        setSwitchesEnabled(false);

        installExecutor.execute(() -> {
            try {
                ArrayList<HashMap<String, Object>> libraries = getLocalLibraries(scId);
                libraries.removeIf(library -> {
                    Object dependency = library.get("dependency");
                    Object roots = library.get("composeRoots");
                    return (dependency != null && java.util.Arrays.asList(DEPENDENCIES).contains(dependency.toString()))
                            || roots instanceof java.util.List;
                });

                Map<String, HashMap<String, Object>> installedLibraries = new java.util.LinkedHashMap<>();
                for (String dependency : requested) {
                    String[] coordinate = dependency.split(":");
                    DependencyResolver resolver = new DependencyResolver(
                            coordinate[0], coordinate[1], coordinate[2], false,
                            new BuildSettings(scId), new ProjectSettings(scId).getMinSdkVersion()
                    );
                    for (String name : resolver.installBundledDependency(dependency)) {
                        HashMap<String, Object> library = installedLibraries.get(name);
                        if (library == null) {
                            library = createLibraryMap(name, dependency);
                            library.put("composeRoots", new ArrayList<String>());
                            installedLibraries.put(name, library);
                        }
                        @SuppressWarnings("unchecked")
                        ArrayList<String> roots = (ArrayList<String>) library.get("composeRoots");
                        if (!roots.contains(dependency)) roots.add(dependency);
                    }
                }
                libraries.addAll(installedLibraries.values());
                rewriteLocalLibFile(scId, new Gson().toJson(libraries));
                mainHandler.post(() -> {
                    setSwitchesEnabled(true);
                    refreshSwitches();
                    Toast.makeText(this, "Jetpack Compose libraries updated", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception error) {
                mainHandler.post(() -> {
                    setSwitchesEnabled(true);
                    refreshSwitches();
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                            .setTitle("Jetpack Compose")
                            .setMessage(error.getMessage() == null ? error.toString() : error.getMessage())
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                });
            }
        });
    }

    private void setSwitchesEnabled(boolean enabled) {
        binding.composeRuntime.setEnabled(enabled && !systemLibraryManager);
        binding.composeUi.setEnabled(enabled && !systemLibraryManager);
        binding.composeFoundation.setEnabled(enabled && !systemLibraryManager);
        binding.composeMaterial.setEnabled(enabled && !systemLibraryManager);
    }

}
