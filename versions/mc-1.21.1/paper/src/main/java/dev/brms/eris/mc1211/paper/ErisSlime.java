// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedSlime;

/**
 * A slime (ADR-071 W2). The bridge does not carry its size, so the reads throw; the writes are
 * ignored with one warning, because plugins set them on a mob they just spawned (EssentialsX's mob
 * data).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisSlime extends UnsupportedSlime {

    private final ErisServer server;

    public ErisSlime(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    @Override
    public void setSize(int value) {
        server.objects().ignoreWrite("Slime#setSize");
    }

    @Override
    public void setWander(boolean value) {
        server.objects().ignoreWrite("Slime#setWander");
    }
}
