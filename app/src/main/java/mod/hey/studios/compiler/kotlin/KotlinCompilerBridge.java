package mod.hey.studios.compiler.kotlin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import com.android.tools.r8.CompilationMode;
import com.android.tools.r8.D8;
import com.android.tools.r8.D8Command;
import com.android.tools.r8.OutputMode;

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
        if (hasDexPayload(plugin)) {
            return;
        }

        File parent = plugin.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Failed to create Kotlin compiler plugin directory: " + parent);
        }

        File source = new File(parent, "compose-compiler-plugin-source.jar");
        File dexDirectory = new File(parent, "compose-compiler-plugin-dex");
        File output = new File(parent, "compose-compiler-plugin.tmp.jar");
        try {
            try (InputStream input = SketchApplication.getContext().getAssets()
                    .open("kotlin/compose-compiler-plugin.jar");
                 OutputStream stream = Files.newOutputStream(source.toPath())) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    stream.write(buffer, 0, read);
                }
            }

            deleteRecursively(dexDirectory);
            if (!dexDirectory.mkdirs() && !dexDirectory.isDirectory()) {
                throw new IOException("Failed to create Compose compiler DEX directory");
            }

            D8Command.Builder dexBuilder = D8Command.builder()
                    .setMode(CompilationMode.RELEASE)
                    .setMinApiLevel(26)
                    .addProgramFiles(source.toPath());
            File androidJar = new File(BuiltInLibraries.EXTRACTED_COMPILE_ASSETS_PATH, "android.jar");
            File coreLambdaStubs = new File(BuiltInLibraries.EXTRACTED_COMPILE_ASSETS_PATH, "core-lambda-stubs.jar");
            if (androidJar.isFile()) dexBuilder.addLibraryFiles(androidJar.toPath());
            if (coreLambdaStubs.isFile()) dexBuilder.addLibraryFiles(coreLambdaStubs.toPath());
            dexBuilder.setOutput(dexDirectory.toPath(), OutputMode.DexIndexed);
            D8.run(dexBuilder.build());

            File dexFile = new File(dexDirectory, "classes.dex");
            if (!dexFile.isFile() || dexFile.length() == 0) {
                throw new IOException("D8 did not produce classes.dex for the Compose compiler plugin");
            }

            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(output.toPath()));
                 ZipFile original = new ZipFile(source)) {
                zip.putNextEntry(new ZipEntry("classes.dex"));
                Files.copy(dexFile.toPath(), zip);
                zip.closeEntry();

                Enumeration<? extends ZipEntry> entries = original.entries();
                byte[] buffer = new byte[8192];
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (entry.isDirectory() || name.endsWith(".class") || name.equalsIgnoreCase("META-INF/MANIFEST.MF")) {
                        continue;
                    }
                    zip.putNextEntry(new ZipEntry(name));
                    try (InputStream input = original.getInputStream(entry)) {
                        int read;
                        while ((read = input.read(buffer)) != -1) {
                            zip.write(buffer, 0, read);
                        }
                    }
                    zip.closeEntry();
                }
            }

            if (!hasDexPayload(output)) {
                throw new IOException("Generated Compose compiler plugin archive is invalid");
            }
            Files.move(output.toPath(), plugin.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            source.delete();
        } catch (Exception e) {
            source.delete();
            output.delete();
            plugin.delete();
            throw new IOException("Failed to prepare the Jetpack Compose compiler plugin for Android class loading", e);
        } finally {
            deleteRecursively(dexDirectory);
        }
    }

    private static boolean hasDexPayload(File archive) {
        if (!archive.isFile() || archive.length() == 0) return false;
        try (ZipFile zip = new ZipFile(archive)) {
            ZipEntry dex = zip.getEntry("classes.dex");
            return dex != null && dex.getSize() > 0;
        } catch (IOException ignored) {
            return false;
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }

    public static String getKotlinHome(yq workspace) {
        return workspace.binDirectoryPath + File.separator + "kotlin_home";
    }
}
