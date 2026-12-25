package org.yonside.billet.patches;

import org.gradle.api.GradleException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The git repository of Minecraft's sources that the patches are made from. */
final class Workspace {
    private Workspace() {
    }

    /** The repository itself, which is the source root. */
    static Path sources(Path workspace) {
        return workspace;
    }

    static boolean exists(Path workspace) {
        return Files.isDirectory(sources(workspace).resolve(".git"));
    }

    /**
     * The files edited since the baseline, relative to the source root. Anything but an edit is an error: patches
     * only change Minecraft's own sources.
     */
    static List<String> modifiedFiles(Path workspace) throws IOException {
        Path src = sources(workspace);
        if (!exists(workspace)) {
            throw new GradleException("There is no patch workspace at " + workspace + "; run setupPatchWorkspace");
        }
        // Staging makes new and deleted files show up in the diff; the index is the workspace's own.
        Git.run(src, "add", "--all");
        String output = Git.run(src, "diff", "--cached", "--name-status", "-z", SetupPatchWorkspaceTask.BASELINE);
        String[] changes = output.isEmpty() ? new String[0] : output.split("\0");
        List<String> modified = new ArrayList<>();
        for (int i = 0; i + 1 < changes.length; i += 2) {
            String status = changes[i];
            String file = changes[i + 1];
            if (!status.equals("M")) {
                throw new GradleException("Only edits to Minecraft's own sources can be patched, but " + file
                        + " is " + (status.equals("A") ? "new" : "changed as '" + status + "'")
                        + ". New classes belong in Billet's own sources.");
            }
            modified.add(file);
        }
        return modified;
    }
}
