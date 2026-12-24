// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A real player tries to sleep in a bed, fired on the main thread after the game and every mod
 * judged the attempt and before the player lies down (ADR-043; Bukkit {@code PlayerBedEnterEvent}).
 * It fires for attempts the game refuses too, except {@code OTHER_PROBLEM}, as on Paper.
 *
 * <p>There is no plain cancel: {@link #use()} has three values. {@code FALSE} refuses without a
 * message. {@code TRUE} lets the player sleep although the <em>game</em> refused; the platform
 * ignores it when a <em>mod</em> refused. {@code UNDEFINED} keeps {@link #result()}. Beds in a
 * world where they explode do not come through here. Main-thread confined: a handler must not
 * retain the instance.
 */
public final class BedEnter {

    /** What the game and the mods decided, mirroring {@code PlayerBedEnterEvent.BedEnterResult}. */
    public enum Result {
        OK,
        NOT_POSSIBLE_HERE,
        NOT_POSSIBLE_NOW,
        TOO_FAR_AWAY,
        OBSTRUCTED,
        NOT_SAFE,
        OTHER_PROBLEM
    }

    private final PlayerBridge player;
    private final BlockRef bed;
    private final Result result;
    private Tri use = Tri.UNDEFINED;

    public BedEnter(PlayerBridge player, BlockRef bed, Result result) {
        this.player = Objects.requireNonNull(player, "player");
        this.bed = Objects.requireNonNull(bed, "bed");
        this.result = Objects.requireNonNull(result, "result");
    }

    public PlayerBridge player() {
        return player;
    }

    /** The head of the bed, or the block a mod's bed or sleeping bag passed to the game. */
    public BlockRef bed() {
        return bed;
    }

    public Result result() {
        return result;
    }

    /** The plugins' answer; starts {@link Tri#UNDEFINED}. */
    public Tri use() {
        return use;
    }

    public void use(Tri use) {
        this.use = Objects.requireNonNull(use, "use");
    }
}
