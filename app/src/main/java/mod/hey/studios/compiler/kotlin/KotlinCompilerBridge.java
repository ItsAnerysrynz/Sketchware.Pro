package mod.hey.studios.compiler.kotlin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;

import a.a.a.ProjectBuilder;
import a.a.a.yq;
import mod.jbk.build.BuildProgressReceiver;
import mod.jbk.build.BuiltInLibraries;
import pro.sketchware.SketchApplication;
import pro.sketchware.util.library.BuiltInLibraryManager;
import pro.sketchware.utility.FileUtil;

public class KotlinCompilerBridge {
    public static void compileKotlinCodeIfPossible(BuildProgressReceiver receiver, ProjectBuilder builder) throws Throwable {
        if (KotlinCompilerUtil.areAnyKtFilesPresent(builder)) {
            receiver.onProgress("Kotlin is compiling...", 12);
            new KotlinCompiler(builder).compile();
        }
    }

    public static void maybeAddKotlinBuiltInLibraryDependenciesIfPossible(ProjectBuilder builder, BuiltInLibraryManager builtInLibraryManager) {
        if (KotlinCompilerUtil.areAnyKtFilesPresent(builder)) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.JETBRAINS_KOTLIN_STDLIB);
        }
    }

    public static void maybeAddKotlinFilesToClasspath(StringBuilder classpath, yq workspace) {
        if (FileUtil.isExistFile(workspace.compiledClassesPath)) {
            classpath.append(workspace.compiledClassesPath);
            classpath.append(":");
        }
    }

    public static void prepareComposeCompilerPlugin(yq workspace) throws IOException {
        File plugin = new File(workspace.binDirectoryPath, "compose-compiler-plugin.jar");
        if (plugin.isFile() && plugin.length() > 0) {
            return;
        }

        File parent = plugin.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Failed to create Kotlin compiler plugin directory: " + parent);
        }

        try (InputStream input = SketchApplication.getContext().getAssets()
                .open("kotlin/compose-compiler-plugin.jar");
             OutputStream output = Files.newOutputStream(plugin.toPath())) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
        } catch (IOException e) {
            plugin.delete();
            throw new IOException("Failed to prepare the Jetpack Compose compiler plugin", e);
        }
    }

    public static String getKotlinHome(yq workspace) {
        return workspace.binDirectoryPath + File.separator + "kotlin_home";
    }
}
