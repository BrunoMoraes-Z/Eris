// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A beacon is about to give a player an effect. Main thread; a handler must not retain the
 * instance.
 */
public final class BeaconEffect {

    private final BlockRef block;
    private final PlayerBridge player;
    private EffectInfo effect;
    private final boolean primary;
    private boolean cancelled;

    public BeaconEffect(BlockRef block, PlayerBridge player, EffectInfo effect, boolean primary) {
        this.block = Objects.requireNonNull(block, "block");
        this.player = Objects.requireNonNull(player, "player");
        this.effect = Objects.requireNonNull(effect, "effect");
        this.primary = primary;
    }

    public BlockRef block() {
        return block;
    }

    public PlayerBridge player() {
        return player;
    }

    public EffectInfo effect() {
        return effect;
    }

    public void effect(EffectInfo effect) {
        this.effect = Objects.requireNonNull(effect, "effect");
    }

    public boolean primary() {
        return primary;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
