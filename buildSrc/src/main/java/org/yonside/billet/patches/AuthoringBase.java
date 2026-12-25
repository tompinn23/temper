package org.yonside.billet.patches;

import org.yonside.bellows.processing.Mappings;
import org.yonside.bellows.processing.SideMarker;
import org.yonside.bellows.processing.Stage;
import org.yonside.bellows.processing.Stages;
import org.yonside.bellows.processing.stages.binpatch.ProductionBase;

import java.util.List;

/**
 * The jar the patches are written against: both sides merged, in readable names, which are Parchment's over Mojang's
 * where there are any. The names join to the same intermediary as {@link ProductionBase}.
 */
public final class AuthoringBase {
    private AuthoringBase() {
    }

    // The merge needs a side marker; Fabric's is the one whose annotations Bellows can stub.
    static final SideMarker MARKER = SideMarker.ENVIRONMENT;

    private static Mappings.Fabric mappings(String minecraft) {
        Mappings named = Mappings.Parchment.latest(minecraft).map(Mappings.class::cast).orElse(Mappings.MOJMAP);
        return new Mappings.Fabric(named, minecraft, false);
    }

    public static Stage of(String minecraft) {
        return Stages.remapped(MARKER, mappings(minecraft), List.of());
    }

    /** Official, intermediary and the readable names, in a {@code mappings.tiny}. */
    public static Stage mapping(String minecraft) {
        return Stages.mapping(mappings(minecraft), Stages.merged(MARKER));
    }
}
