package org.yonside.billet.patches;

import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.yonside.bellows.gradle.BellowsPlugin;
import org.yonside.bellows.processing.Stages;
import org.yonside.bellows.util.Utils;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@UntrackedTask(because = "Reads the workspace, which Gradle doesn't track")
public abstract class CompilePatchedTask extends MinecraftCacheTask {
    private static final int SHOWN_ERRORS = 20;

    @Internal
    public abstract DirectoryProperty getWorkspaceDir();

    /** What the sources use that Minecraft's own libraries don't ship, such as the annotations it compiles with. */
    @Classpath
    public abstract ConfigurableFileCollection getExtraClasspath();

    /** The edited classes, still in the readable names. */
    @OutputFile
    public abstract RegularFileProperty getNamedJar();

    @TaskAction
    public void compile() throws IOException {
        Path workspace = getWorkspaceDir().get().getAsFile().toPath();
        Path src = Workspace.sources(workspace);
        List<String> modified = Workspace.modifiedFiles(workspace);

        String version = getMinecraftVersion().get();
        JavaLanguageVersion release = BellowsPlugin.javaVersion(version);
        if (release == null) throw new GradleException("Don't know which Java Minecraft " + version + " is written for");
        Path namedJar = getNamedJar().get().getAsFile().toPath();
        Path classes = namedJar.resolveSibling("patched-named-classes");
        if (modified.isEmpty()) {
            // Billet with no patches is a state of its own: an empty jar gives an empty pack.
            Utils.deleteRecursively(classes);
            Files.createDirectories(classes);
            Jars.zip(classes, namedJar);
            getLogger().lifecycle("The workspace has no edits; the patched jar is empty");
            return;
        }

        provider().withPipeline(version, "Compiling patches for Minecraft " + version, pipeline -> {
            Path named = pipeline.resolve(AuthoringBase.of(version)).jar();
            List<String> libraries = Files.readAllLines(pipeline.resolve(Stages.LIBRARIES).dir().resolve("classpath.txt"))
                    .stream().filter(line -> !line.isBlank()).toList();
            List<String> classpath = new ArrayList<>(List.of(named.toString()));
            classpath.addAll(libraries);
            getExtraClasspath().forEach(file -> classpath.add(file.getPath()));
            Utils.deleteRecursively(classes);
            Files.createDirectories(classes);
            javac(modified.stream().map(src::resolve).toList(), classpath, release.asInt(), classes);
            return null;
        });
        Jars.zip(classes, namedJar);
        getLogger().lifecycle("Compiled {} edited files into {}", modified.size(), namedJar);
    }

    /** Compiles only {@code sources}: everything else they use is read from the classpath's class files. */
    private static void javac(List<Path> sources, List<String> classpath, int release, Path output) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new GradleException("Gradle is running on a JRE, which has no Java compiler");
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager files = compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            List<String> options = List.of("-d", output.toString(), "-classpath", String.join(File.pathSeparator, classpath),
                    "--release", Integer.toString(release), "-proc:none", "-nowarn");
            boolean ok = compiler.getTask(null, files, diagnostics, options, null,
                    files.getJavaFileObjectsFromPaths(sources)).call();
            if (!ok) {
                List<Diagnostic<? extends JavaFileObject>> errors = diagnostics.getDiagnostics().stream()
                        .filter(d -> d.getKind() == Diagnostic.Kind.ERROR).toList();
                throw new GradleException("The edited sources don't compile (" + errors.size() + " errors):\n"
                        + errors.stream().limit(SHOWN_ERRORS).map(d -> d.getSource().getName() + ":" + d.getLineNumber()
                        + ": " + d.getMessage(null)).collect(Collectors.joining("\n")));
            }
        }
    }
}
