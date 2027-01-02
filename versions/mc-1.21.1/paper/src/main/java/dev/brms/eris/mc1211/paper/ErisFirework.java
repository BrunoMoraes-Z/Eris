// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedFirework;

/**
 * A {@code Firework}, so that the {@code instanceof} checks of plugins hold on the projectile
 * events. Its reads answer, neutrally where the bridge carries nothing; writes without a contract
 * are not implemented.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public final class ErisFirework extends UnsupportedFirework {

    private final EntityBridge bridge;

    public ErisFirework(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.bridge = bridge;
    }

    /**
     * Who set it off. Paper keeps it beside the owner and gives both the same player or mob, and
     * neither to a dispenser's rocket, so the owner answers it. WorldGuard asks this of every
     * rocket that hits something.
     */
    @Override
    public java.util.UUID getSpawningEntity() {
        return bridge.shooterUuid().orElse(null);
    }
}
