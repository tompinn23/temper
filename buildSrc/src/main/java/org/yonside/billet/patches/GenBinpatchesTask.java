package org.yonside.billet.patches;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;
import org.yonside.bellows.binpatch.BinPatchPack;
import org.yonside.bellows.processing.stages.remap.ExactRemap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Turns the edited classes into one side's binpatch pack. A class belongs to a side when its top-level class is in
 * that side's production base: the merged sources have both sides' classes, but a side must only patch its own.
 */
@DisableCachingByDefault(because = "Cheap, and its inputs are rebuilt by tasks Gradle doesn't track")
public abstract class GenBinpatchesTask extends DefaultTask {
    private static final String CLASS_SUFFIX = ".class";

    @Input
    public abstract Property<String> getMinecraftVersion();

    @InputFile
    public abstract RegularFileProperty getBaseJar();

    @InputFile
    public abstract RegularFileProperty getPatchedJar();

    @OutputFile
    public abstract RegularFileProperty getPack();

    @TaskAction
    public void generate() throws IOException {
        List<BinPatchPack.Entry> entries = new ArrayList<>();
        int unchanged = 0;
        int otherSide = 0;
        try (ZipFile base = new ZipFile(getBaseJar().get().getAsFile());
             ZipFile patched = new ZipFile(getPatchedJar().get().getAsFile())) {
            Set<String> baseClasses = classNames(base);
            for (String name : sorted(classNames(patched))) {
                if (!baseClasses.contains(topLevel(name))) {
                    otherSide++;
                    continue;
                }
                byte[] target = EnvironmentStripper.strip(read(patched, name));
                String internalName = name.substring(0, name.length() - CLASS_SUFFIX.length());
                if (!baseClasses.contains(name)) {
                    entries.add(BinPatchPack.add(internalName, target));
                    continue;
                }
                byte[] original = read(base, name);
                if (Arrays.equals(original, target)) unchanged++;
                else entries.add(BinPatchPack.patch(internalName, original, target));
            }
        }

        byte[] pack = BinPatchPack.write(getMinecraftVersion().get(), ExactRemap.DESCRIPTION, entries);
        Path output = getPack().get().getAsFile().toPath();
        Files.createDirectories(output.getParent());
        Files.write(output, pack);
        long added = entries.stream().filter(e -> e.kind() == BinPatchPack.Kind.ADD).count();
        getLogger().lifecycle("{}: {} patched and {} added classes ({} bytes); {} unchanged, {} for the other side",
                output.getFileName(), entries.size() - added, added, pack.length, unchanged, otherSide);
    }

    /** {@code net/minecraft/class_310$class_5859$1.class} belongs with {@code net/minecraft/class_310.class}. */
    private static String topLevel(String classFile) {
        int inner = classFile.indexOf('$');
        return inner < 0 ? classFile : classFile.substring(0, inner) + CLASS_SUFFIX;
    }

    private static Set<String> classNames(ZipFile zip) {
        Set<String> names = new HashSet<>();
        for (ZipEntry entry : Collections.list(zip.entries())) {
            if (entry.getName().endsWith(CLASS_SUFFIX)) names.add(entry.getName());
        }
        return names;
    }

    private static List<String> sorted(Set<String> names) {
        return names.stream().sorted().toList();
    }

    private static byte[] read(ZipFile zip, String name) throws IOException {
        try (var in = zip.getInputStream(zip.getEntry(name))) {
            return in.readAllBytes();
        }
    }
}
