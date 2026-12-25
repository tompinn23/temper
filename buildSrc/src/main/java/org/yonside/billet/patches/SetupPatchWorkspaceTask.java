package org.yonside.billet.patches;

import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.yonside.bellows.decompile.ForkedDecompiler;
import org.yonside.bellows.processing.Stages;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

@UntrackedTask(because = "The workspace holds the user's edits, which Gradle must neither track nor clean")
public abstract class SetupPatchWorkspaceTask extends MinecraftCacheTask {
    static final String BASELINE = "baseline";

    /** Where the patches are read from. */
    @Internal
    public abstract DirectoryProperty getPatchesDir();

    /** A git repository of the sources with the patches applied on top of its baseline commit. */
    @Internal
    public abstract DirectoryProperty getWorkspaceDir();

    @TaskAction
    public void setup() throws IOException {
        Path workspace = getWorkspaceDir().get().getAsFile().toPath();
        if (Workspace.exists(workspace)) {
            throw new GradleException("The patch workspace " + workspace + " already exists and may hold edits that"
                    + " aren't in the patches yet. Run genPatches to keep them, or delete the directory, then run"
                    + " this again.");
        }

        String version = getMinecraftVersion().get();
        Path sources = provider().withPipeline(version, "Decompiling Minecraft " + version,
                ForkedDecompiler.INSTANCE,
                pipeline -> pipeline.resolve(Stages.sources(AuthoringBase.of(version))).jar());

        Path src = Workspace.sources(workspace);
        Files.createDirectories(src);
        extractJava(sources, src);
        // The repository is the source root, so that patch paths are package paths.
        Git.run(src, "init", "--quiet");
        Git.run(src, "add", "--all");
        Git.run(src, "commit", "--quiet", "--message", "Minecraft " + version);
        Git.run(src, "tag", BASELINE);
        getLogger().lifecycle("Workspace {} is at the baseline for Minecraft {}", workspace, version);

        for (Path patch : patches()) {
            try {
                Git.run(src, "apply", "--whitespace=nowarn", patch.toAbsolutePath().toString());
            } catch (IOException e) {
                throw new IOException("Patch " + patch + " doesn't apply to Minecraft " + version
                        + "; the workspace is left as far as it got", e);
            }
        }
        getLogger().lifecycle("Applied {} patches", patches().size());
    }

    private List<Path> patches() throws IOException {
        Path dir = getPatchesDir().get().getAsFile().toPath();
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(file -> file.toString().endsWith(".patch")).sorted().toList();
        }
    }

    private static void extractJava(Path sourcesJar, Path target) throws IOException {
        try (FileSystem zip = FileSystems.newFileSystem(sourcesJar); Stream<Path> files = Files.walk(zip.getPath("/"))) {
            for (Path file : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                Path destination = target.resolve(file.toString().substring(1));
                Files.createDirectories(destination.getParent());
                Files.copy(file, destination);
            }
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }
}
