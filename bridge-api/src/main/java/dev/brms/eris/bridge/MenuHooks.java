// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of workstation menus (ADR-070), reached through {@link InventoryHooks#menus()}. All
 * fire on the main thread, for real players, after every mod had its say. Each is subscribed only
 * while a plugin listens to a matching Bukkit event.
 */
public interface MenuHooks {

    /** A station computed its result. */
    @AnyThread
    default HookPoint<MenuResult> prepare() {
        return HookPoint.none();
    }

    /** The enchanting table is about to show its offers. */
    @AnyThread
    default HookPoint<EnchantOffers> enchantOffers() {
        return HookPoint.none();
    }

    /** A player is about to enchant an item. */
    @AnyThread
    default HookPoint<Enchanting> enchant() {
        return HookPoint.none();
    }

    /** A player is about to select a trade. */
    @AnyThread
    default HookPoint<TradeSelect> tradeSelect() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static MenuHooks none() {
        return new MenuHooks() {};
    }
}
