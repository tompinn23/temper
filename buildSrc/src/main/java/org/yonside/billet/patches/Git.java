package org.yonside.billet.patches;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Runs the git on the PATH in a repository. */
final class Git {
    private Git() {
    }

    /** Returns what git printed to stdout; any failure carries the command, its exit code and stderr. */
    static String run(Path repository, String... args) throws IOException {
        List<String> command = new ArrayList<>(List.of("git", "-c", "core.autocrlf=false", "-c", "core.safecrlf=false",
                "-c", "user.name=billet", "-c", "user.email=billet@localhost"));
        command.addAll(List.of(args));
        Path errors = Files.createTempFile("billet-git", ".err");
        try {
            Process process = new ProcessBuilder(command)
                    .directory(repository.toFile())
                    .redirectError(errors.toFile())
                    .start();
            byte[] output = process.getInputStream().readAllBytes();
            int exit = process.waitFor();
            if (exit != 0) {
                throw new IOException("`" + String.join(" ", command) + "` in " + repository + " exited with " + exit
                        + ":\n" + Files.readString(errors, StandardCharsets.UTF_8));
            }
            return new String(output, StandardCharsets.UTF_8);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while running git in " + repository);
        } finally {
            Files.deleteIfExists(errors);
        }
    }
}
