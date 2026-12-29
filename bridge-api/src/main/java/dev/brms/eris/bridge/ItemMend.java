// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** An orb is about to repair an item. Main thread; a handler must not retain the instance. */
public final class ItemMend {

    private final PlayerBridge player;
    private final EntityBridge orb;
    private final LiveStack item;
    private final EquipmentSlotKind slot;
    private int repair;
    private final int consumedExperience;
    private boolean cancelled;

    public ItemMend(
            PlayerBridge player,
            EntityBridge orb,
            LiveStack item,
            EquipmentSlotKind slot,
            int repair,
            int consumedExperience) {
        this.player = Objects.requireNonNull(player, "player");
        this.orb = Objects.requireNonNull(orb, "orb");
        this.item = Objects.requireNonNull(item, "item");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.repair = repair;
        this.consumedExperience = consumedExperience;
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge orb() {
        return orb;
    }

    public LiveStack item() {
        return item;
    }

    public EquipmentSlotKind slot() {
        return slot;
    }

    /** The durability restored. */
    public int repair() {
        return repair;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void repair(int repair) {
        if (repair != this.repair) {
            this.repair = Math.max(0, repair);
        }
    }

    /** The experience the orb pays for the repair the game computed. */
    public int consumedExperience() {
        return consumedExperience;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
