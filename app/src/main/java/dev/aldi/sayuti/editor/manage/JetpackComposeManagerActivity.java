package dev.aldi.sayuti.editor.manage;

import static dev.aldi.sayuti.editor.manage.LocalLibrariesUtil.createLibraryMap;
import static dev.aldi.sayuti.editor.manage.LocalLibrariesUtil.getLocalLibraries;
import static dev.aldi.sayuti.editor.manage.LocalLibrariesUtil.rewriteLocalLibFile;

import android.app.ProgressDialog;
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
import java.util.concurrent.atomic.AtomicReference;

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

    private static final String[] COMPOSE_ARTIFACT_IDS = {
            "runtime", "runtime-saveable", "ui", "ui-graphics", "ui-unit", "ui-text",
            "ui-util", "ui-geometry", "ui-tooling", "ui-tooling-preview", "ui-test",
            "foundation", "foundation-layout", "foundation-android", "material",
            "material-ripple", "material3", "material-icons-core", "material-icons-extended",
            "material-icons-extended-android", "runtime-annotation-jvm",
            "animation", "animation-core", "animation-graphics", "activity-compose"
    };

    private static final String[] DEPENDENCIES = {
            "androidx.compose.runtime:runtime:1.8.3",
            "androidx.compose.ui:ui:1.8.3",
            "androidx.compose.foundation:foundation:1.8.3",
            "androidx.compose.material:material:1.8.3",
            "androidx.compose.material3:material3:1.3.2",
            "androidx.compose.material:material-icons-core:1.7.8",
            "androidx.compose.material:material-icons-extended-android:1.7.8",
            "androidx.activity:activity-compose:1.10.1",
            "androidx.compose.animation:animation:1.8.3",
            "androidx.compose.runtime:runtime-saveable:1.8.3",
            "androidx.compose.ui:ui-tooling-preview:1.8.3",
            "androidx.compose.material:material-ripple:1.8.3"
    };

    private ActivityJetpackComposeManagerBinding binding;
    private String scId;
    private boolean systemLibraryManager;
    private boolean updating;
    private volatile boolean destroyed;
    private final ExecutorService installExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ProgressDialog progressDialog;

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
        if (progressDialog != null && progressDialog.isShowing()) progressDialog.dismiss();
        progressDialog = null;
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
                binding.composeMaterialIconsExtended,
                binding.composeActivity,
                binding.composeAnimation,
                binding.composeRuntimeSaveable,
                binding.composeUiToolingPreview,
                binding.composeMaterialRipple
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
        showProgress("Preparing Jetpack Compose libraries...");

        try {
            installExecutor.execute(() -> updateLibraries(requested));
        } catch (RejectedExecutionException ignored) {
            setSwitchesEnabled(true);
        }
    }

    private void updateLibraries(List<String> requested) {
        try {
            postProgress("Preparing compiler assets...");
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
                postProgress("Installing " + dependency.substring(dependency.indexOf(':') + 1, dependency.lastIndexOf(':')) + "...");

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

                List<String> installedNames;
                if (dependency.equals("androidx.compose.material:material-icons-extended-android:1.7.8")) {
                    installedNames = installOnlineDependency(resolver);
                } else {
                    installedNames = resolver.installBundledDependency(dependency);
                }

                removeOutdatedComposeArtifacts(libraries, librariesByName, installedNames);

                for (String name : installedNames) {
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
                if (!(name instanceof String)) return false;
                String libraryName = ((String) name).toLowerCase();
                boolean staleStub = libraryName.endsWith("-jvmstubs");
                return staleStub || staleComposeLibraries.contains(name)
                        && getManagedRoots(library).isEmpty();
            });
            removeOlderComposeArtifactVersions(libraries);
            rewriteLocalLibFile(scId, new Gson().toJson(libraries));
            postUpdate(null);
        } catch (Exception error) {
            postUpdate(error);
        }
    }


    private List<String> installOnlineDependency(DependencyResolver resolver) throws Exception {
        AtomicReference<List<String>> installed = new AtomicReference<>();
        AtomicReference<Exception> failure = new AtomicReference<>();
        resolver.resolveDependency(new DependencyResolver.DependencyResolverCallback() {
            @Override
            public void onTaskCompleted(List<String> artifacts) {
                installed.set(artifacts);
            }

            @Override
            public void onArtifactNotFound(org.cosmic.ide.dependency.resolver.api.Artifact artifact) {
                failure.compareAndSet(null, new Exception(
                        "Artifact not found: " + artifact.getArtifactId()));
            }

            @Override
            public void onResolutionError(Exception error) {
                failure.compareAndSet(null, error);
            }

            @Override
            public void onDownloadError(org.cosmic.ide.dependency.resolver.api.Artifact artifact,
                                        Throwable error) {
                failure.compareAndSet(null, new Exception(
                        "Failed to download " + artifact.getArtifactId(), error));
            }

            @Override
            public void dexingFailed(org.cosmic.ide.dependency.resolver.api.Artifact artifact,
                                     Exception error) {
                failure.compareAndSet(null, new Exception(
                        "Failed to process " + artifact.getArtifactId(), error));
            }

            @Override
            public void invalidPackaging(org.cosmic.ide.dependency.resolver.api.Artifact artifact) {
                failure.compareAndSet(null, new Exception(
                        "Unsupported packaging for " + artifact.getArtifactId()));
            }

            @Override
            public void onVersionNotFound(org.cosmic.ide.dependency.resolver.api.Artifact artifact) {
                failure.compareAndSet(null, new Exception(
                        "Version not found for " + artifact.getArtifactId()));
            }

            @Override
            public void onDependenciesNotFound(org.cosmic.ide.dependency.resolver.api.Artifact artifact) {
                failure.compareAndSet(null, new Exception(
                        "Dependencies not found for " + artifact.getArtifactId()));
            }
        });

        if (failure.get() != null) throw failure.get();
        if (installed.get() == null || installed.get().isEmpty()) {
            throw new Exception("Material Icons Extended installation did not complete");
        }
        return installed.get();
    }

    private void removeOutdatedComposeArtifacts(
            List<HashMap<String, Object>> libraries,
            Map<String, HashMap<String, Object>> librariesByName,
            List<String> installedNames) {
        Set<String> installed = new HashSet<>(installedNames);
        Set<String> artifactPrefixes = new HashSet<>();

        for (String installedName : installedNames) {
            for (String artifactId : COMPOSE_ARTIFACT_IDS) {
                if (installedName.startsWith(artifactId + "-")) {
                    artifactPrefixes.add(artifactId + "-");
                }
            }
        }

        if (artifactPrefixes.isEmpty()) return;

        Set<String> outdatedNames = new HashSet<>();
        for (HashMap<String, Object> library : libraries) {
            Object value = library.get("name");
            if (!(value instanceof String)) continue;
            String name = (String) value;
            if (installed.contains(name)) continue;

            for (String prefix : artifactPrefixes) {
                if (name.startsWith(prefix)) {
                    outdatedNames.add(name);
                    break;
                }
            }
        }

        if (!outdatedNames.isEmpty()) {
            libraries.removeIf(library -> outdatedNames.contains(library.get("name")));
            for (String name : outdatedNames) librariesByName.remove(name);
        }
    }


    private void removeOlderComposeArtifactVersions(List<HashMap<String, Object>> libraries) {
        Map<String, String> latestVersions = new HashMap<>();
        for (HashMap<String, Object> library : libraries) {
            Object value = library.get("name");
            if (!(value instanceof String)) continue;
            String name = (String) value;
            for (String artifactId : COMPOSE_ARTIFACT_IDS) {
                String prefix = artifactId + "-v";
                if (!name.startsWith(prefix)) continue;
                int versionEnd = name.indexOf("-api", prefix.length());
                if (versionEnd < 0) continue;
                String version = name.substring(prefix.length(), versionEnd);
                String current = latestVersions.get(artifactId);
                if (current == null || compareVersions(version, current) > 0) {
                    latestVersions.put(artifactId, version);
                }
                break;
            }
        }

        libraries.removeIf(library -> {
            Object value = library.get("name");
            if (!(value instanceof String)) return false;
            String name = (String) value;
            if (name.startsWith("runtime-annotation-jvm-v")) return true;

            for (String artifactId : COMPOSE_ARTIFACT_IDS) {
                String prefix = artifactId + "-v";
                if (!name.startsWith(prefix)) continue;
                int versionEnd = name.indexOf("-api", prefix.length());
                if (versionEnd < 0) return false;
                String version = name.substring(prefix.length(), versionEnd);
                String latest = latestVersions.get(artifactId);
                return latest != null && compareVersions(version, latest) < 0;
            }
            return false;
        });
    }

    private int compareVersions(String first, String second) {
        String[] firstParts = first.split("[.-]");
        String[] secondParts = second.split("[.-]");
        int count = Math.max(firstParts.length, secondParts.length);
        for (int i = 0; i < count; i++) {
            int firstValue = i < firstParts.length ? leadingVersionNumber(firstParts[i]) : 0;
            int secondValue = i < secondParts.length ? leadingVersionNumber(secondParts[i]) : 0;
            if (firstValue != secondValue) return Integer.compare(firstValue, secondValue);
        }
        return 0;
    }

    private int leadingVersionNumber(String value) {
        int end = 0;
        while (end < value.length() && Character.isDigit(value.charAt(end))) end++;
        if (end == 0) return 0;
        try {
            return Integer.parseInt(value.substring(0, end));
        } catch (NumberFormatException ignored) {
            return 0;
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

    private void showProgress(String message) {
        if (!canUpdateUi()) return;
        progressDialog = new ProgressDialog(this);
        progressDialog.setTitle("Jetpack Compose");
        progressDialog.setMessage(message);
        progressDialog.setIndeterminate(true);
        progressDialog.setCancelable(false);
        progressDialog.show();
    }

    private void postProgress(String message) {
        mainHandler.post(() -> {
            if (canUpdateUi() && progressDialog != null) progressDialog.setMessage(message);
        });
    }

    private void postUpdate(Exception error) {
        mainHandler.post(() -> {
            if (!canUpdateUi()) return;
            if (progressDialog != null && progressDialog.isShowing()) progressDialog.dismiss();
            progressDialog = null;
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
