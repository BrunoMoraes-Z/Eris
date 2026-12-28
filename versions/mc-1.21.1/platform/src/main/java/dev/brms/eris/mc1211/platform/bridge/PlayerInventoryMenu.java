// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;

/**
 * The menu of another player's inventory that a plugin opens ({@code
 * HumanEntity#openInventory(PlayerInventory)}, ADR-020): four rows over the first 36 slots, as
 * {@code CraftContainer} does for a {@code PlayerInventory}. The class itself marks which player's
 * inventory is on top, since the slots of both halves are player inventories.
 *
 * <p>Paper does not check reach for a plugin's open ({@code checkReachable = false}), so neither
 * does this menu. It does close once the owner dies or is gone (quit): the old inventory has
 * dropped or will be discarded, so writes into it would be lost.
 */
final class PlayerInventoryMenu extends ChestMenu {

    private static final int ROWS = 4;

    private final Inventory target;

    PlayerInventoryMenu(int id, Inventory viewer, Inventory target) {
        super(MenuType.GENERIC_9x4, id, viewer, target, ROWS);
        this.target = target;
    }

    Inventory target() {
        return target;
    }

    @Override
    public boolean stillValid(Player player) {
        return target.player.isAlive();
    }
}
