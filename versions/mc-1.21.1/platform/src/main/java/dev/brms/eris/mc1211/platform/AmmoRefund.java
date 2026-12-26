// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ChargedProjectiles;

/**
 * Gives back the ammunition of a bow or crossbow shot whose projectile a plugin refused. The game
 * takes the ammunition before it adds the projectile, so a refusal would otherwise lose it. Server
 * thread only.
 */
public final class AmmoRefund {

    // The stack the last draw of a player took ammunition from, and the slot it was in.
    private static ItemStack source;
    private static Player drawer;
    private static int slot = -1;

    private AmmoRefund() {}

    /** Forgets the last draw: no plugin can refuse a shot any more. */
    static void forget() {
        source = null;
        drawer = null;
    }

    /** A real or fake player is about to draw from {@code stack}. */
    public static void drawn(ItemStack stack, LivingEntity shooter) {
        if (!(shooter instanceof Player player) || player.level().isClientSide()) {
            return;
        }
        source = stack;
        drawer = player;
        slot = -1;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (player.getInventory().getItem(i) == stack) {
                slot = i;
                break;
            }
        }
    }

    /**
     * The projectile made of {@code ammo}, one of {@code shot}, did not join the world. A crossbow
     * of which nothing flew yet ({@code launched} false) stays charged. Otherwise ammunition that
     * was really taken goes back where it came from; an intangible copy (creative, Infinity, the
     * extra arrows of Multishot) never cost anything.
     */
    public static void refused(
            LivingEntity shooter,
            ItemStack weapon,
            List<ItemStack> shot,
            ItemStack ammo,
            boolean launched) {
        ItemStack from = source;
        Player by = drawer;
        int at = slot;
        source = null;
        drawer = null;
        if (weapon.getItem() instanceof CrossbowItem
                && !launched
                && weapon.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY)
                        .isEmpty()) {
            weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(shot));
        } else if (!ammo.has(DataComponents.INTANGIBLE_PROJECTILE)
                && shooter instanceof Player player) {
            giveBack(player, ammo, by == player ? from : null, at);
        }
        if (shooter instanceof Player player) {
            PluginSpawnRefusal.resync(player);
        }
    }

    private static void giveBack(Player player, ItemStack ammo, ItemStack from, int at) {
        int count = ammo.getCount();
        // Only the stack still in its slot, or the one the shot emptied: never a stale one.
        if (from != null
                && (from.isEmpty() || at < 0 || player.getInventory().getItem(at) == from)) {
            boolean emptied = from.isEmpty();
            from.grow(count);
            if (ItemStack.isSameItemSameComponents(from, ammo)) {
                // The game removes a stack it emptied from the inventory.
                if (emptied && (at < 0 || player.getInventory().getItem(at) != from)) {
                    if (at >= 0 && player.getInventory().getItem(at).isEmpty()) {
                        player.getInventory().setItem(at, from);
                    } else {
                        keep(player, from);
                    }
                }
                return;
            }
            from.shrink(count);
        }
        keep(player, ammo.copy());
    }

    private static void keep(Player player, ItemStack stack) {
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }
}
