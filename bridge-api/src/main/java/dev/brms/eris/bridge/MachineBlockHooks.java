// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of blocks that work on items (ADR-071), reached through {@link
 * BlockHooks#machines()}. All fire on the server thread. Each is subscribed only while a plugin
 * listens to a matching Bukkit event.
 */
public interface MachineBlockHooks {

    /** An item is about to be chosen. */
    @AnyThread
    default HookPoint<PreDispense> preDispense() {
        return HookPoint.none();
    }

    /** Nothing can be dispensed. */
    @AnyThread
    default HookPoint<FailedDispense> failedDispense() {
        return HookPoint.none();
    }

    /** A dispenser dresses an entity. */
    @AnyThread
    default HookPoint<DispenseArmor> dispenseArmor() {
        return HookPoint.none();
    }

    /** Loot is about to be handed out. */
    @AnyThread
    default HookPoint<DispenseLoot> dispenseLoot() {
        return HookPoint.none();
    }

    /** A vault is about to show an item. */
    @AnyThread
    default HookPoint<VaultDisplay> vaultDisplay() {
        return HookPoint.none();
    }

    /** An item is about to be composted. */
    @AnyThread
    default HookPoint<Compost> compost() {
        return HookPoint.none();
    }

    /** Brewing or campfire cooking starts. */
    @AnyThread
    default HookPoint<CookStart> cookStart() {
        return HookPoint.none();
    }

    /** A campfire finishes an item. */
    @AnyThread
    default HookPoint<CampfireCook> campfireCook() {
        return HookPoint.none();
    }

    /** A crafter crafts. */
    @AnyThread
    default HookPoint<CrafterCraft> crafter() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static MachineBlockHooks none() {
        return new MachineBlockHooks() {};
    }
}
