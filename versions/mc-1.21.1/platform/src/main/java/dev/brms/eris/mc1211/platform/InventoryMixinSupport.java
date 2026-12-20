// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;

/**
 * Entry of the inventory Mixins into the bridge (ADR-020). The field is null while no bridge is
 * open, so a server without plugins pays one volatile read per click or hotbar change; with a
 * bridge the handler asks its own hook point first and returns {@code false} at once when no plugin
 * listens.
 */
public final class InventoryMixinSupport {

    /** What the Mixins call; implemented by the bridge's inventory hooks. */
    public interface Handler {
        /** Returns true when a plugin cancelled the click. */
        boolean click(
                ServerPlayer player,
                AbstractContainerMenu menu,
                int slot,
                int button,
                ClickType type);

        /** Returns true when a plugin cancelled the hotbar selection. */
        boolean held(ServerPlayer player, int next);
    }

    private static volatile Handler handler;

    private InventoryMixinSupport() {}

    /** The current handler, or null when plugins are not running. */
    public static Handler handler() {
        return handler;
    }

    /** Installs or clears the handler. */
    public static void handler(Handler value) {
        handler = value;
    }
}
