package org.yonside.billet.patches;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

@UntrackedTask(because = "Reads the workspace, which Gradle doesn't track")
public abstract class GenPatchesTask extends DefaultTask {
    /** Where one {@code .patch} per changed source file is written, mirroring the source tree. */
    @Internal
    public abstract DirectoryProperty getPatchesDir();

    @Internal
    public abstract DirectoryProperty getWorkspaceDir();

    @TaskAction
    public void generate() throws IOException {
        Path workspace = getWorkspaceDir().get().getAsFile().toPath();
        Path src = Workspace.sources(workspace);
        Path patches = getPatchesDir().get().getAsFile().toPath();
        List<String> modified = Workspace.modifiedFiles(workspace);

        deletePatches(patches);
        for (String file : modified) {
            String diff = Git.run(src, "diff", "--cached", "--no-color", "--no-ext-diff",
                    SetupPatchWorkspaceTask.BASELINE, "--", file);
            Path patch = patches.resolve(file + ".patch");
            Files.createDirectories(patch.getParent());
            Files.writeString(patch, diff, StandardCharsets.UTF_8);
        }
        getLogger().lifecycle("Wrote {} patches to {}", modified.size(), patches);
    }

    /** Only the patches go, so a file someone put beside them is left alone. */
    private static void deletePatches(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return;
        List<Path> old;
        try (Stream<Path> files = Files.walk(dir)) {
            old = files.filter(file -> file.toString().endsWith(".patch")).toList();
        }
        for (Path file : old) Files.delete(file);
    }
}
