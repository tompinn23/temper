package org.yonside.billet.patches;

import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import org.yonside.bellows.processing.Stages;
import org.yonside.bellows.processing.stages.mapping.FabricMapping;
import org.yonside.bellows.processing.stages.mapping.MojangMapping;
import org.yonside.bellows.processing.stages.remap.ExactRemap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;

@UntrackedTask(because = "Works on the bellows cache, which Gradle doesn't track")
/** Remaps a jar of our own classes, which use Minecraft in the readable names, to intermediary. */
public abstract class RemapToIntermediaryTask extends MinecraftCacheTask {
    @InputFile
    public abstract RegularFileProperty getNamedJar();

    /** The same classes in intermediary names, as the production base has them. */
    @OutputFile
    public abstract RegularFileProperty getIntermediaryJar();

    @TaskAction
    public void remap() throws IOException {
        String version = getMinecraftVersion().get();
        Path input = getNamedJar().get().getAsFile().toPath();
        Path output = getIntermediaryJar().get().getAsFile().toPath();
        Files.createDirectories(output.getParent());
        // The remapper writes nothing for an empty jar, and an old result must not stand in for it.
        Files.deleteIfExists(output);
        if (isEmpty(input)) {
            Path empty = Files.createDirectories(beside(output, "-empty"));
            Jars.zip(empty, output);
            getLogger().lifecycle("There are no classes to remap in {}", input);
            return;
        }
        provider().withPipeline(version, "Remapping " + input.getFileName() + " for Minecraft " + version, pipeline -> {
            Path named = pipeline.resolve(AuthoringBase.of(version)).jar();
            Path mappings = pipeline.resolve(AuthoringBase.mapping(version)).dir().resolve("mappings.tiny");
            // The classes use the rest of Minecraft, which only the readable jar has, whole.
            Path classpathFile = beside(output, "-classpath.txt");
            Files.write(classpathFile, Files.readAllLines(pipeline.resolve(Stages.LIBRARIES).dir().resolve("classpath.txt")));
            ExactRemap.runPartial(input, mappings, named, classpathFile, MojangMapping.NAMED,
                    FabricMapping.INTERMEDIARY, output, beside(output, "-remap.log"));
            return null;
        });
        if (!Files.isRegularFile(output)) throw new IOException("The remapper produced no " + output);
        getLogger().lifecycle("Remapped {} to {}", input.getFileName(), output);
    }

    /** A path next to the output and named after it, as several of these tasks write to one directory. */
    private static Path beside(Path output, String suffix) {
        return output.resolveSibling(output.getFileName().toString().replaceFirst("\\.jar$", "") + suffix);
    }

    private static boolean isEmpty(Path jar) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            return zip.size() == 0;
        }
    }
}
