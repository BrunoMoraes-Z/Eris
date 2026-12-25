// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A bolt is about to charge a creeper (ADR-050). Bukkit: {@code CreeperPowerEvent} with cause
 * {@code LIGHTNING}. A cancel leaves it uncharged; the strike still hurts and ignites it.
 */
public final class CreeperPower {

    private final EntityBridge creeper;
    private final EntityBridge bolt;
    private boolean cancelled;

    public CreeperPower(EntityBridge creeper, EntityBridge bolt) {
        this.creeper = Objects.requireNonNull(creeper, "creeper");
        this.bolt = Objects.requireNonNull(bolt, "bolt");
    }

    public EntityBridge creeper() {
        return creeper;
    }

    public EntityBridge bolt() {
        return bolt;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
