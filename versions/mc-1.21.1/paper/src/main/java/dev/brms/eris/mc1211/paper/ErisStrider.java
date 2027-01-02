// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedStrider;

/**
 * A strider (ADR-071 W2), with its saddle, which protection plugins read to tell whether it can be
 * ridden. Its boost and shivering members are not implemented.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisStrider extends UnsupportedStrider {

    private final ErisServer server;
    private final LivingEntityBridge bridge;

    public ErisStrider(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    /** As {@code CraftStrider}. */
    @Override
    public boolean hasSaddle() {
        return bridge.isSaddled();
    }

    @Override
    public void setSaddle(boolean saddled) {
        AsyncGuard.run(server, "Strider#setSaddle", () -> bridge.setSaddled(saddled));
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public int getBoostTicks() {
        return 0;
    }

    @Override
    public int getCurrentBoostTicks() {
        return 0;
    }

    @Override
    public boolean isShivering() {
        return false;
    }

    @Override
    public org.bukkit.Material getSteerMaterial() {
        return org.bukkit.Material.WARPED_FUNGUS_ON_A_STICK;
    }
}
