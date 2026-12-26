// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An egg thrown by a real player hit something (ADR-062). Bukkit: {@code PlayerEggThrowEvent},
 * which is not cancellable: a handler that wants no chicken switches {@link #hatching()} off. Fired
 * for every such egg, also when nothing would hatch, before anything spawns. The egg breaks in any
 * case; {@link ItemBridge#thrownItem} still answers for it during the event.
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class EggThrow {

    private final PlayerBridge player;
    private final EntityBridge egg;
    private boolean hatching;
    private int hatches;
    private String hatchingType;
    private boolean edited;

    /**
     * @param hatches how many hatch by the game's roll, 0 when {@code hatching} is false
     * @param hatchingType the key of what hatches, {@code minecraft:chicken} in the game
     */
    public EggThrow(
            PlayerBridge player,
            EntityBridge egg,
            boolean hatching,
            int hatches,
            String hatchingType) {
        this.player = Objects.requireNonNull(player, "player");
        this.egg = Objects.requireNonNull(egg, "egg");
        this.hatching = hatching;
        this.hatches = hatches;
        this.hatchingType = Objects.requireNonNull(hatchingType, "hatchingType");
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge egg() {
        return egg;
    }

    public boolean hatching() {
        return hatching;
    }

    /** How many hatch; used only while {@link #hatching()}. */
    public int hatches() {
        return hatches;
    }

    /** The entity type key of what hatches. */
    public String hatchingType() {
        return hatchingType;
    }

    /** Sets the outcome; zero or fewer hatches give none. A value equal to the old is no edit. */
    public void outcome(boolean hatching, int hatches, String hatchingType) {
        Objects.requireNonNull(hatchingType, "hatchingType");
        if (hatching != this.hatching
                || hatches != this.hatches
                || !hatchingType.equals(this.hatchingType)) {
            this.hatching = hatching;
            this.hatches = hatches;
            this.hatchingType = hatchingType;
            this.edited = true;
        }
    }

    /** Whether a handler changed the outcome; if not, the game's own code hatches the egg. */
    public boolean edited() {
        return edited;
    }
}
