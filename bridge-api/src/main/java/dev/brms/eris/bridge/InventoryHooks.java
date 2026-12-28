// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Item and inventory hook points (M3). All fire on the main thread. Each is subscribed only while a
 * plugin listens to the matching Bukkit event, so a server without such plugins pays one volatile
 * read per hook and the platform's event or Mixin entry exits early (ADR-020).
 */
public interface InventoryHooks {

    @AnyThread
    HookPoint<InventoryOpen> open();

    @AnyThread
    HookPoint<InventoryClose> close();

    /**
     * Clicks in an open container. The platform entry is a Mixin (no NeoForge event exists) and
     * returns before building the payload when this hook has no subscriber.
     */
    @AnyThread
    HookPoint<InventoryClick> click();

    @AnyThread
    HookPoint<ItemDrop> drop();

    @AnyThread
    HookPoint<ItemPickup> pickup();

    /** A real player is about to pick up an arrow or a trident (ADR-067). */
    @AnyThread
    default HookPoint<ArrowPickup> arrowPickup() {
        return HookPoint.none();
    }

    /** Hotbar selection changes; the platform entry is a Mixin. */
    @AnyThread
    HookPoint<HeldSlotChange> heldChange();

    /**
     * A drag across several slots, fired when it ends. A drag over one slot is a plain click and
     * arrives through {@link #click()}. The platform entry is the same Mixin as the click.
     */
    @AnyThread
    HookPoint<InventoryDrag> drag();

    /** Creative-mode slot writes; the platform entry is a Mixin. */
    @AnyThread
    HookPoint<InventoryCreative> creative();

    /** A hopper, dropper or crafter is about to move an item (ADR-039); hot path. */
    @AnyThread
    default HookPoint<InventoryMove> moveItem() {
        return HookPoint.none();
    }

    /** A hopper is about to take an item entity (ADR-039). */
    @AnyThread
    default HookPoint<InventoryPickup> pickupItem() {
        return HookPoint.none();
    }

    /** Workstation menus (ADR-070). Default: hooks that never fire. */
    @AnyThread
    default MenuHooks menus() {
        return MenuHooks.none();
    }

    /** Furnaces and brewing stands (ADR-070). Default: hooks that never fire. */
    @AnyThread
    default FurnaceHooks furnaces() {
        return FurnaceHooks.none();
    }
}
