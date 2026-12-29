// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to exchange an item with an armour stand. Main thread; a handler must not
 * retain the instance.
 */
public final class ArmorStandManipulate {

    private final PlayerBridge player;
    private final EntityBridge stand;
    private final ItemSnapshot playerItem;
    private final ItemSnapshot standItem;
    private final EquipmentSlotKind slot;
    private final boolean offHand;
    private boolean cancelled;

    public ArmorStandManipulate(
            PlayerBridge player,
            EntityBridge stand,
            ItemSnapshot playerItem,
            ItemSnapshot standItem,
            EquipmentSlotKind slot,
            boolean offHand) {
        this.player = Objects.requireNonNull(player, "player");
        this.stand = Objects.requireNonNull(stand, "stand");
        this.playerItem = Objects.requireNonNull(playerItem, "playerItem");
        this.standItem = Objects.requireNonNull(standItem, "standItem");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.offHand = offHand;
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge stand() {
        return stand;
    }

    public ItemSnapshot playerItem() {
        return playerItem;
    }

    public ItemSnapshot standItem() {
        return standItem;
    }

    public EquipmentSlotKind slot() {
        return slot;
    }

    public boolean offHand() {
        return offHand;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
