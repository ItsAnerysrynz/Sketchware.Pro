package mod.hey.studios.compiler.kotlin;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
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
        File marker = new File(workspace.binDirectoryPath, "compose-compiler-plugin.version");
        final String pluginVersion = "2.3.21-intellij-psi-1";
        if (hasDexPayload(plugin) && hasRequiredPsiClass(plugin)
                && marker.isFile() && pluginVersion.equals(readText(marker))) {
            return;
        }

        File parent = plugin.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Failed to create Kotlin compiler plugin directory: " + parent);
        }

        File source = new File(parent, "compose-compiler-plugin-source.jar");
        File intellijSource = new File(parent, "compose-compiler-intellij-source.jar");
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
            try (InputStream input = SketchApplication.getContext().getAssets()
                    .open("kotlin/compose-compiler-intellij.jar");
                 OutputStream stream = Files.newOutputStream(intellijSource.toPath())) {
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
                    .addProgramFiles(source.toPath(), intellijSource.toPath());
            File androidJar = new File(BuiltInLibraries.EXTRACTED_COMPILE_ASSETS_PATH, "android.jar");
            File coreLambdaStubs = new File(BuiltInLibraries.EXTRACTED_COMPILE_ASSETS_PATH, "core-lambda-stubs.jar");
            if (androidJar.isFile()) dexBuilder.addLibraryFiles(androidJar.toPath());
            if (coreLambdaStubs.isFile()) dexBuilder.addLibraryFiles(coreLambdaStubs.toPath());
            dexBuilder.setOutput(dexDirectory.toPath(), OutputMode.DexIndexed);
            D8.run(dexBuilder.build());

            File[] dexFiles = dexDirectory.listFiles(file -> file.isFile()
                    && file.getName().matches("classes[0-9]*\\.dex"));
            if (dexFiles == null || dexFiles.length == 0) {
                throw new IOException("D8 did not produce DEX files for the Compose compiler plugin");
            }

            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(output.toPath()));
                 ZipFile original = new ZipFile(source)) {
                for (File dexFile : dexFiles) {
                    zip.putNextEntry(new ZipEntry(dexFile.getName()));
                    Files.copy(dexFile.toPath(), zip);
                    zip.closeEntry();
                }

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

            if (!hasDexPayload(output) || !hasRequiredPsiClass(output)) {
                throw new IOException("Generated Compose compiler plugin archive is missing relocated IntelliJ PSI classes");
            }
            Files.move(output.toPath(), plugin.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            try (OutputStream markerOutput = Files.newOutputStream(marker.toPath())) {
                markerOutput.write(pluginVersion.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            source.delete();
            intellijSource.delete();
        } catch (Exception e) {
            source.delete();
            intellijSource.delete();
            output.delete();
            plugin.delete();
            marker.delete();
            throw new IOException("Failed to prepare the Jetpack Compose compiler plugin for Android class loading", e);
        } finally {
            deleteRecursively(dexDirectory);
        }
    }

    private static String readText(File file) {
        try (InputStream input = Files.newInputStream(file.toPath())) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[256];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            return output.toString(java.nio.charset.StandardCharsets.UTF_8.name()).trim();
        } catch (IOException ignored) {
            return "";
        }
    }

    private static boolean hasRequiredPsiClass(File archive) {
        final String descriptor = "Lorg/jetbrains/kotlin/com/intellij/psi/PsiElement;";
        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (!entry.getName().matches("classes[0-9]*\\.dex")) continue;
                try (InputStream input = zip.getInputStream(entry)) {
                    ByteArrayOutputStream output = new ByteArrayOutputStream();
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
                    if (dexDefinesClass(output.toByteArray(), descriptor)) return true;
                }
            }
        } catch (IOException ignored) {
        }
        return false;
    }

    private static boolean dexDefinesClass(byte[] dex, String descriptor) {
        if (dex.length < 112 || dex[0] != 'd' || dex[1] != 'e' || dex[2] != 'x') return false;
        ByteBuffer data = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN);
        int stringIdsSize = data.getInt(56);
        int stringIdsOffset = data.getInt(60);
        int typeIdsSize = data.getInt(64);
        int typeIdsOffset = data.getInt(68);
        int classDefsSize = data.getInt(96);
        int classDefsOffset = data.getInt(100);
        if (!isValidTable(dex, stringIdsOffset, stringIdsSize, 4)
                || !isValidTable(dex, typeIdsOffset, typeIdsSize, 4)
                || !isValidTable(dex, classDefsOffset, classDefsSize, 32)) return false;

        int targetTypeIndex = -1;
        for (int typeIndex = 0; typeIndex < typeIdsSize; typeIndex++) {
            int descriptorIndex = data.getInt(typeIdsOffset + typeIndex * 4);
            if (descriptorIndex < 0 || descriptorIndex >= stringIdsSize) continue;
            int stringOffset = data.getInt(stringIdsOffset + descriptorIndex * 4);
            if (readDexString(dex, stringOffset).equals(descriptor)) {
                targetTypeIndex = typeIndex;
                break;
            }
        }
        if (targetTypeIndex < 0) return false;
        for (int i = 0; i < classDefsSize; i++) {
            if (data.getInt(classDefsOffset + i * 32) == targetTypeIndex) return true;
        }
        return false;
    }

    private static boolean isValidTable(byte[] data, int offset, int count, int itemSize) {
        return offset >= 0 && count >= 0 && (long) offset + (long) count * itemSize <= data.length;
    }

    private static String readDexString(byte[] dex, int offset) {
        if (offset < 0 || offset >= dex.length) return "";
        int position = offset;
        while (position < dex.length && (dex[position++] & 0x80) != 0) {
        }
        int start = position;
        while (position < dex.length && dex[position] != 0) position++;
        if (position >= dex.length) return "";
        return new String(dex, start, position - start, java.nio.charset.StandardCharsets.UTF_8);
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
