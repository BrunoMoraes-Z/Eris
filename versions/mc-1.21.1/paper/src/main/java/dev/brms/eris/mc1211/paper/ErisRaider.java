// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedRaider;

/**
 * A {@code Raider} (a pillager, a ravager, a mod's subclass of the game's raider). The raid events
 * hand these out (ADR-070 track R). It is a monster in every other way; what {@code Raider} adds
 * has no bridge yet and throws a clear {@link UnsupportedOperationException}.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisRaider extends UnsupportedRaider {

    public ErisRaider(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }
}
