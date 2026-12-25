package org.yonside.billet.patches;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.internal.logging.progress.ProgressLoggerFactory;
import org.yonside.bellows.gradle.GradleProgress;
import org.yonside.bellows.minecraft.MinecraftProvider;

import javax.inject.Inject;

/** A task that works on Bellows' Minecraft caches. */
public abstract class MinecraftCacheTask extends DefaultTask {
    @Input
    public abstract Property<String> getMinecraftVersion();

    @Input
    public abstract Property<String> getManifestUrl();

    @Input
    public abstract Property<Boolean> getOffline();

    @Input
    public abstract Property<Boolean> getRefresh();

    @Internal
    public abstract DirectoryProperty getGlobalCacheDir();

    @Internal
    public abstract DirectoryProperty getProjectCacheDir();

    @Inject
    protected abstract ProgressLoggerFactory getProgressLoggerFactory();

    protected MinecraftProvider provider() {
        return new MinecraftProvider(getGlobalCacheDir().get().getAsFile().toPath(),
                getProjectCacheDir().get().getAsFile().toPath(), getManifestUrl().get(), getOffline().get(),
                getRefresh().get(), GradleProgress.reporter(getProgressLoggerFactory()));
    }
}
