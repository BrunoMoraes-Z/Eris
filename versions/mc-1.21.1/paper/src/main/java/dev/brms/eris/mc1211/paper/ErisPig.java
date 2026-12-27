// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPig;

/**
 * A pig, which {@code PigZapEvent} demands by type (ADR-050), with its saddle. Steering boosts are
 * not implemented.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisPig extends UnsupportedPig {

    private final ErisServer server;
    private final LivingEntityBridge bridge;

    public ErisPig(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    /** As {@code CraftPig}. */
    @Override
    public boolean hasSaddle() {
        return bridge.isSaddled();
    }

    @Override
    public void setSaddle(boolean saddled) {
        AsyncGuard.run(server, "Pig#setSaddle", () -> bridge.setSaddled(saddled));
    }
}
