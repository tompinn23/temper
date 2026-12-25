package org.yonside.billet.patches;

import org.gradle.StartParameter;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.file.RegularFile;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.tasks.TaskProvider;
import org.yonside.bellows.gradle.BellowsPlugin;
import org.yonside.bellows.piston.Meta;
import org.yonside.bellows.processing.Distribution;

/**
 * Tasks for editing Minecraft's sources and turning the edits into the binpatch packs Billet applies at launch, on
 * Bellows' stage graph and caches. Doesn't add Minecraft as a dependency; that is the Bellows plugin's job.
 */
public class PatchesPlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        PatchesExtension extension = project.getExtensions().create("minecraftPatches", PatchesExtension.class);
        extension.getPatches().convention(project.getLayout().getProjectDirectory().dir("src/patches"));
        extension.getWorkspace().convention(project.getLayout().getProjectDirectory().dir("src/main/java"));
        // What the patched sources call. Made here rather than in the build script, so that the script gets accessors for
        // its configurations, such as apiCompileOnly.
        project.getPlugins().withType(JavaPlugin.class, java ->
                project.getExtensions().getByType(JavaPluginExtension.class).getSourceSets().create("api"));
        StartParameter start = project.getGradle().getStartParameter();

        project.getTasks().withType(MinecraftCacheTask.class).configureEach(task -> {
            task.setGroup("minecraft patches");
            task.getMinecraftVersion().set(extension.getMinecraft());
            task.getManifestUrl().set(Meta.DEFAULT_MANIFEST_URL);
            task.getOffline().set(start.isOffline());
            task.getRefresh().set(start.isRefreshDependencies());
            task.getGlobalCacheDir().set(BellowsPlugin.globalCacheDir(project));
            task.getProjectCacheDir().set(BellowsPlugin.projectCacheDir(project));
        });
        Configuration patchClasspath = project.getConfigurations().create("patchClasspath", c -> {
            c.setCanBeConsumed(false);
            c.setDescription("What the patched sources compile against besides Minecraft and its libraries.");
            // Mojang compiles against these annotations but ships no jar of them.
            c.getDependencies().add(project.getDependencies().create("com.google.code.findbugs:jsr305:3.0.2"));
        });
        RegularFile patchedNamed = project.getLayout().getBuildDirectory().file("minecraft-patches/patched-named.jar").get();

        project.getTasks().register("setupPatchWorkspace", SetupPatchWorkspaceTask.class, task -> {
            task.setDescription("Decompiles Minecraft into a git workspace and applies the patches to it.");
            task.getPatchesDir().set(extension.getPatches());
            task.getWorkspaceDir().set(extension.getWorkspace());
        });
        project.getTasks().register("compilePatched", CompilePatchedTask.class, task -> {
            task.setDescription("Compiles the workspace's edited files, in the readable names.");
            task.getWorkspaceDir().set(extension.getWorkspace());
            task.getNamedJar().set(patchedNamed);
            task.getExtraClasspath().from(patchClasspath);
        });
        project.getTasks().register("remapPatched", RemapToIntermediaryTask.class, task -> {
            task.setDescription("Remaps the compiled edits to intermediary, like the production base.");
            task.dependsOn("compilePatched");
            task.getNamedJar().set(patchedNamed);
            task.getIntermediaryJar().set(project.getLayout().getBuildDirectory().file("minecraft-patches/patched-intermediary.jar"));
        });
        TaskProvider<RemapToIntermediaryTask> remapPatched = project.getTasks().named("remapPatched", RemapToIntermediaryTask.class);
        project.getTasks().register("genPatches", GenPatchesTask.class, task -> {
            task.setGroup("minecraft patches");
            task.setDescription("Writes the workspace's edits to the patches directory.");
            task.getPatchesDir().set(extension.getPatches());
            task.getWorkspaceDir().set(extension.getWorkspace());
        });

        for (Distribution distribution : new Distribution[]{Distribution.CLIENT, Distribution.SERVER}) {
            project.getTasks().register("productionBase" + capitalize(distribution.id()), ProductionBaseTask.class, task -> {
                task.setDescription("Builds the " + distribution.id() + " jar the binpatches are made against.");
                task.getDistribution().set(distribution);
                task.getOutputJar().set(project.getLayout().getBuildDirectory()
                        .file("minecraft-patches/production-" + distribution.id() + ".jar"));
            });
            project.getTasks().register("vanilla" + capitalize(distribution.id()), VanillaJarTask.class, task -> {
                task.setDescription("Copies Mojang's " + distribution.id() + " jar, in official names.");
                task.getDistribution().set(distribution);
                task.getOutputJar().set(project.getLayout().getBuildDirectory()
                        .file("minecraft-patches/vanilla-" + distribution.id() + ".jar"));
            });
            project.getTasks().register("genBinpatches" + capitalize(distribution.id()), GenBinpatchesTask.class, task -> {
                task.setGroup("minecraft patches");
                task.setDescription("Writes the " + distribution.id() + " binpatch pack from the edited classes.");
                task.getMinecraftVersion().set(extension.getMinecraft());
                task.getBaseJar().set(project.getTasks().named("productionBase" + capitalize(distribution.id()),
                        ProductionBaseTask.class).flatMap(ProductionBaseTask::getOutputJar));
                task.getPatchedJar().set(remapPatched.flatMap(RemapToIntermediaryTask::getIntermediaryJar));
                task.getPack().set(project.getLayout().getBuildDirectory()
                        .file("minecraft-patches/binpatches-" + distribution.id() + ".bin"));
            });
        }
    }

    private static String capitalize(String word) {
        return Character.toUpperCase(word.charAt(0)) + word.substring(1);
    }
}
