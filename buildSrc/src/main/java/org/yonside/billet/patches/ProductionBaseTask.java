package org.yonside.billet.patches;

import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;
import org.yonside.bellows.processing.Distribution;
import org.yonside.bellows.processing.Pipeline;
import org.yonside.bellows.processing.stages.binpatch.ProductionBase;
import org.yonside.bellows.util.Utils;

import java.io.IOException;
import java.nio.file.Path;

@DisableCachingByDefault(because = "Works on the bellows cache, which Gradle doesn't track")
public abstract class ProductionBaseTask extends MinecraftCacheTask {
    @Input
    public abstract Property<Distribution> getDistribution();

    @OutputFile
    public abstract RegularFileProperty getOutputJar();

    @TaskAction
    public void resolve() throws IOException {
        String version = getMinecraftVersion().get();
        Path output = getOutputJar().get().getAsFile().toPath();
        provider().withPipeline(version, "Resolving production base for Minecraft " + version, pipeline -> {
            Pipeline.Result result = pipeline.resolve(ProductionBase.of(getDistribution().get(), version));
            Utils.copyAtomically(result.jar(), output);
            return result.key();
        });
    }
}
