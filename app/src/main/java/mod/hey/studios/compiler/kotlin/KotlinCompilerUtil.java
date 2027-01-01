package mod.hey.studios.compiler.kotlin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import a.a.a.ProjectBuilder;
import a.a.a.yq;
import pro.sketchware.utility.FilePathUtil;

public class KotlinCompilerUtil {
    private static final Pattern KOTLIN_PACKAGE = Pattern.compile(
            "(?m)^\\s*package\\s+([A-Za-z_][A-Za-z0-9_.]*)"
    );
    private static final Pattern KOTLIN_TYPE = Pattern.compile(
            "(?m)^(?:(?:public|private|protected|internal|open|abstract|final|data|sealed|enum|annotation|value|expect|actual|external|inner)\\s+)*(?:class|interface|object)\\s+([A-Za-z_][A-Za-z0-9_]*)"
    );
    private static final Pattern JAVA_PACKAGE = Pattern.compile(
            "(?m)^\\s*package\\s+([A-Za-z_][A-Za-z0-9_.]*)\\s*;"
    );
    private static final Pattern JAVA_TYPE = Pattern.compile(
            "(?m)^(?:public\\s+)?(?:(?:abstract|final|sealed|non-sealed|static)\\s+)*(?:@interface|class|interface|enum|record)\\s+([A-Za-z_][A-Za-z0-9_]*)"
    );

    public static boolean areAnyKtFilesPresent(ProjectBuilder builder) {
        return areAnyKtFilesPresent(builder.yq);
    }

    public static boolean areAnyKtFilesPresent(yq workspace) {
        return getKotlinFiles(workspace).size() > 0;
    }

    static List<File> getFilesToCompile(yq workspace) {
        List<File> kotlinFiles = getKotlinFiles(workspace);
        List<File> javaFiles = getJavaFiles(workspace);
        Set<String> kotlinTypes = getDeclaredTypes(kotlinFiles, true);
        javaFiles.removeIf(file -> hasTypeCollision(file, kotlinTypes));

        List<File> files = new ArrayList<>(javaFiles.size() + kotlinFiles.size());
        files.addAll(javaFiles);
        files.addAll(kotlinFiles);
        return files;
    }

    public static List<File> getJavaFilesToCompile(yq workspace) {
        List<File> javaFiles = getJavaFiles(workspace);
        Set<String> kotlinTypes = getDeclaredTypes(getKotlinFiles(workspace), true);
        javaFiles.removeIf(file -> hasTypeCollision(file, kotlinTypes));
        return javaFiles;
    }

    static List<File> getCompilerPlugins(yq workspace) {
        String scId = workspace.sc_id;
        File pluginDir = new File(new FilePathUtil().getPathKotlinCompilerPlugins(scId));
        File[] children = pluginDir.listFiles(c -> c.getName().endsWith(".jar"));
        List<File> plugins = children == null
                ? new ArrayList<>()
                : new ArrayList<>(Arrays.asList(children));
        File composeCompilerPlugin = new File(workspace.binDirectoryPath, "compose-compiler-plugin.jar");
        if (composeCompilerPlugin.isFile()) {
            plugins.add(composeCompilerPlugin);
        }
        return plugins;
    }

    private static List<File> getKotlinFiles(yq workspace) {
        List<File> files = new ArrayList<>();
        for (File root : getSourceRoots(workspace)) {
            collectSourceFiles(root, files, ".kt");
        }
        return files;
    }

    private static List<File> getJavaFiles(yq workspace) {
        List<File> files = new ArrayList<>();
        for (File root : getSourceRoots(workspace)) {
            collectSourceFiles(root, files, ".java");
        }
        return files;
    }

    private static List<File> getSourceRoots(yq workspace) {
        String scId = workspace.sc_id;
        FilePathUtil pathUtil = new FilePathUtil();
        return Arrays.asList(
                new File(workspace.javaFilesPath),
                new File(workspace.rJavaDirectoryPath),
                new File(pathUtil.getPathJava(scId)),
                new File(pathUtil.getPathBroadcast(scId)),
                new File(pathUtil.getPathService(scId))
        );
    }

    private static void collectSourceFiles(File directory, List<File> files, String extension) {
        File[] children = directory.listFiles();
        if (children == null) return;

        for (File child : children) {
            if (child.isDirectory()) {
                collectSourceFiles(child, files, extension);
            } else if (child.isFile() && child.getName().endsWith(extension)) {
                files.add(child);
            }
        }
    }

    private static Set<String> getDeclaredTypes(List<File> files, boolean kotlin) {
        Set<String> types = new LinkedHashSet<>();
        Pattern packagePattern = kotlin ? KOTLIN_PACKAGE : JAVA_PACKAGE;
        Pattern typePattern = kotlin ? KOTLIN_TYPE : JAVA_TYPE;

        for (File file : files) {
            String source;
            try {
                source = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            } catch (IOException ignored) {
                continue;
            }

            Matcher packageMatcher = packagePattern.matcher(source);
            String packageName = packageMatcher.find() ? packageMatcher.group(1) : "";
            Matcher typeMatcher = typePattern.matcher(source);
            while (typeMatcher.find()) {
                String typeName = typeMatcher.group(1);
                types.add(packageName.isEmpty() ? typeName : packageName + "." + typeName);
            }
        }
        return types;
    }

    private static boolean hasTypeCollision(File javaFile, Set<String> kotlinTypes) {
        if (kotlinTypes.isEmpty()) return false;

        String source;
        try {
            source = new String(Files.readAllBytes(javaFile.toPath()), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            return false;
        }

        Matcher packageMatcher = JAVA_PACKAGE.matcher(source);
        String packageName = packageMatcher.find() ? packageMatcher.group(1) : "";
        Matcher typeMatcher = JAVA_TYPE.matcher(source);
        while (typeMatcher.find()) {
            String typeName = typeMatcher.group(1);
            String qualifiedName = packageName.isEmpty() ? typeName : packageName + "." + typeName;
            if (kotlinTypes.contains(qualifiedName)) return true;
        }
        return false;
    }
}
