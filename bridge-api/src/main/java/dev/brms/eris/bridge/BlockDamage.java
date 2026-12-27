// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A real player starts to mine a block (ADR-067; Bukkit {@code BlockDamageEvent}), after the block
 * reacted to the hit and before the game decides whether it breaks at once. It does not fire in
 * creative mode, for a block the player may not mine, or for a click a mod or a plugin refused.
 *
 * <p>A cancel ends this start only, without a block update to the client, as on Paper. It is no
 * protection: a client that goes on may still finish the block, and {@link BlockBreak} asks then.
 *
 * <p>Not {@link Vetoable}: a click a mod refused fires nothing. Main-thread confined: a handler
 * must not retain the instance.
 */
public final class BlockDamage {

    private final PlayerBridge player;
    private final BlockRef block;
    private final String state;
    private final BlockSide face;
    private final LiveStack item;
    private boolean instaBreak;
    private boolean cancelled;

    /**
     * @param state the block's state, in the string form of {@link BlockTypeInfo}; may be air, when
     *     the block went away during the click
     * @param item the main hand's own stack: Bukkit hands out a mirror
     * @param instaBreak whether the game would break the block at once
     */
    public BlockDamage(
            PlayerBridge player,
            BlockRef block,
            String state,
            BlockSide face,
            LiveStack item,
            boolean instaBreak) {
        this.player = Objects.requireNonNull(player, "player");
        this.block = Objects.requireNonNull(block, "block");
        this.state = Objects.requireNonNull(state, "state");
        this.face = Objects.requireNonNull(face, "face");
        this.item = Objects.requireNonNull(item, "item");
        this.instaBreak = instaBreak;
    }

    public PlayerBridge player() {
        return player;
    }

    public BlockRef block() {
        return block;
    }

    public String state() {
        return state;
    }

    public BlockSide face() {
        return face;
    }

    public LiveStack item() {
        return item;
    }

    public boolean instaBreak() {
        return instaBreak;
    }

    /**
     * True makes the block break now. False has no effect on a block the game would break at once,
     * as on Paper.
     */
    public void instaBreak(boolean instaBreak) {
        this.instaBreak = instaBreak;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
