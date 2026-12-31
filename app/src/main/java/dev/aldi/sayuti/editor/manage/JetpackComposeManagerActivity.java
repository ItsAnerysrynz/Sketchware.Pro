package dev.aldi.sayuti.editor.manage;

import static dev.aldi.sayuti.editor.manage.LocalLibrariesUtil.getLocalLibFile;
import static dev.aldi.sayuti.editor.manage.LocalLibrariesUtil.getLocalLibraries;
import static dev.aldi.sayuti.editor.manage.LocalLibrariesUtil.rewriteLocalLibFile;

import android.os.Bundle;
import android.widget.CompoundButton;

import com.besome.sketch.lib.base.BaseAppCompatActivity;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import mod.hey.studios.build.BuildSettings;
import mod.hey.studios.project.ProjectSettings;
import pro.sketchware.R;
import pro.sketchware.databinding.ActivityJetpackComposeManagerBinding;

public class JetpackComposeManagerActivity extends BaseAppCompatActivity {
    private ActivityJetpackComposeManagerBinding binding;
    private String scId;
    private boolean systemLibraryManager;
    private boolean updating;

    private static final String[] DEPENDENCIES = {
            "androidx.compose.runtime:runtime:1.8.3",
            "androidx.compose.ui:ui:1.8.3",
            "androidx.compose.foundation:foundation:1.8.3",
            "androidx.compose.material:material:1.8.3"
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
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
            final int index = i;
            switches[i].setEnabled(!systemLibraryManager);
            switches[i].setOnCheckedChangeListener((button, checked) -> {
                if (updating) return;
                if (checked) {
                    downloadDependency(DEPENDENCIES[index]);
                } else {
                    removeDependency(DEPENDENCIES[index]);
                }
            });
        }
        refreshSwitches();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (binding != null && scId != null) refreshSwitches();
    }

    private void refreshSwitches() {
        ArrayList<HashMap<String, Object>> libraries = getLocalLibraries(scId);
        boolean[] enabled = new boolean[DEPENDENCIES.length];
        for (Map<String, Object> library : libraries) {
            Object dependency = library.get("dependency");
            if (dependency == null) continue;
            for (int i = 0; i < DEPENDENCIES.length; i++) {
                if (DEPENDENCIES[i].equals(dependency.toString())) enabled[i] = true;
            }
        }
        updating = true;
        binding.composeRuntime.setChecked(enabled[0]);
        binding.composeUi.setChecked(enabled[1]);
        binding.composeFoundation.setChecked(enabled[2]);
        binding.composeMaterial.setChecked(enabled[3]);
        updating = false;
    }

    private void downloadDependency(String dependency) {
        LibraryDownloaderDialogFragment fragment = new LibraryDownloaderDialogFragment();
        Bundle args = new Bundle();
        args.putBoolean("notAssociatedWithProject", systemLibraryManager);
        args.putSerializable("buildSettings", new BuildSettings(scId));
        args.putString("localLibFile", getLocalLibFile(scId).getAbsolutePath());
        args.putInt("minSdk", new ProjectSettings(scId).getMinSdkVersion());
        args.putString("dependency", dependency);
        fragment.setArguments(args);
        fragment.setOnLibraryDownloadedTask(this::refreshSwitches);
        fragment.show(getSupportFragmentManager(), "library_downloader_dialog");
    }

    private void removeDependency(String dependency) {
        ArrayList<HashMap<String, Object>> libraries = getLocalLibraries(scId);
        libraries.removeIf(library -> dependency.equals(String.valueOf(library.get("dependency"))));
        rewriteLocalLibFile(scId, new Gson().toJson(libraries));
        refreshSwitches();
    }
}
