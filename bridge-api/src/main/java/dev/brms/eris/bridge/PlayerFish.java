// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A step of a real player's fishing, fired on the main thread before the game acts on it (ADR-043;
 * Bukkit {@code PlayerFishEvent}). What a cancel does depends on {@link #state()}.
 *
 * <p>Not {@link Vetoable}: a catch a mod stopped fires nothing. Main-thread confined: a handler
 * must not retain the instance.
 */
public final class PlayerFish {

    /** The step, mirroring {@code PlayerFishEvent.State}, with the effect of a cancel. */
    public enum State {
        /** The line is cast; the bobber is not in the world yet. A cancel casts nothing. */
        FISHING,
        /** A catch is reeled in. A cancel gives nothing and leaves the bobber where it is. */
        CAUGHT_FISH,
        /** A hooked entity is reeled in. A cancel leaves entity and bobber where they are. */
        CAUGHT_ENTITY,
        /** The bobber is reeled in from the ground. A cancel leaves it there. */
        IN_GROUND,
        /** A bite was missed. A cancel does nothing. */
        FAILED_ATTEMPT,
        /** The bobber is reeled in with nothing. A cancel leaves it where it is. */
        REEL_IN,
        /** A fish bites. A cancel sends it away. */
        BITE,
        /** A fish approaches. A cancel sends it away. */
        LURED
    }

    private final PlayerBridge player;
    private final State state;
    private final FishingHookBridge hook;
    private final Optional<EntityBridge> caught;
    private final Optional<EquipmentSlotKind> hand;
    private int experience;
    private boolean cancelled;

    /**
     * @param caught the hooked entity, or the item entity of a catch, which is not in the world yet
     * @param hand the hand that holds the rod, empty for the steps the player does not cause
     * @param experience the experience of a catch, zero for every other step
     */
    public PlayerFish(
            PlayerBridge player,
            State state,
            FishingHookBridge hook,
            Optional<EntityBridge> caught,
            Optional<EquipmentSlotKind> hand,
            int experience) {
        this.player = Objects.requireNonNull(player, "player");
        this.state = Objects.requireNonNull(state, "state");
        this.hook = Objects.requireNonNull(hook, "hook");
        this.caught = Objects.requireNonNull(caught, "caught");
        this.hand = Objects.requireNonNull(hand, "hand");
        this.experience = experience;
    }

    public PlayerBridge player() {
        return player;
    }

    public State state() {
        return state;
    }

    public FishingHookBridge hook() {
        return hook;
    }

    /**
     * The hooked entity or the caught item. A handler changes the catch by writing the stack of the
     * item entity ({@link ItemBridge#setEntityItem}); that very entity then joins the world.
     */
    public Optional<EntityBridge> caught() {
        return caught;
    }

    public Optional<EquipmentSlotKind> hand() {
        return hand;
    }

    /** The experience a catch gives; used for {@link State#CAUGHT_FISH} only. */
    public int experience() {
        return experience;
    }

    /** Changes the experience of a catch; zero or less gives none. */
    public void experience(int experience) {
        this.experience = experience;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
