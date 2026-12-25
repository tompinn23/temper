package org.yonside.billet.patches;

import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Property;

public abstract class PatchesExtension {
    /** The Minecraft version the patches are made against. */
    public abstract Property<String> getMinecraft();

    /** The committed patches, one per changed Minecraft source file. */
    public abstract DirectoryProperty getPatches();

    /** The editable sources, which are the root of their git repository. Outside build/, so that clean can't take edits that aren't in the patches yet. */
    public abstract DirectoryProperty getWorkspace();
}
