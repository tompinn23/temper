package org.yonside.billet.patches;

import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;
import org.yonside.bellows.processing.Distribution;
import org.yonside.bellows.processing.Pipeline;
import org.yonside.bellows.processing.Stage;
import org.yonside.bellows.processing.Stages;
import org.yonside.bellows.util.Utils;

import java.io.IOException;
import java.nio.file.Path;

/** Mojang's own jar for one side, in official names, for running a loader that does its own remapping. */
@DisableCachingByDefault(because = "Works on the bellows cache, which Gradle doesn't track")
public abstract class VanillaJarTask extends MinecraftCacheTask {
    @Input
    public abstract Property<Distribution> getDistribution();

    @OutputFile
    public abstract RegularFileProperty getOutputJar();

    @TaskAction
    public void resolve() throws IOException {
        String version = getMinecraftVersion().get();
        Stage stage = switch (getDistribution().get()) {
            case CLIENT -> Stages.CLIENT;
            case SERVER -> Stages.SERVER;
            case MERGED -> throw new IllegalArgumentException("The vanilla jar is per side; use CLIENT or SERVER");
        };
        Path output = getOutputJar().get().getAsFile().toPath();
        provider().withPipeline(version, "Resolving the vanilla jar for Minecraft " + version, pipeline -> {
            Pipeline.Result result = pipeline.resolve(stage);
            Utils.copyAtomically(result.jar(), output);
            return result.key();
        });
    }
}
