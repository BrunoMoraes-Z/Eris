// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ChargedProjectiles;

/**
 * Gives back the ammunition of a shot whose projectile a plugin refused. The game takes the
 * ammunition before it adds the projectile, so a refusal would otherwise lose it. This covers the
 * weapons that shoot through {@code ProjectileWeaponItem#shoot}, a mod's subclass included; a bow
 * that overrides {@code shoot} gets no refund. Server thread only.
 *
 * <p>What is given back is what was taken, never the drawn stack: a mod may draw a copy of a whole
 * stack it keeps elsewhere (the Supplementaries quiver) and take one from it.
 */
public final class AmmoRefund {

    /** A drawn stack and how many items were taken for it. */
    private record Taken(ItemStack drawn, int count) {}

    // More than any one shot draws; keeps a mod that draws without shooting from piling up.
    private static final int REMEMBERED = 64;

    // The stack the last draw of a player took ammunition from, and the slot it was in.
    private static ItemStack source;
    private static Player drawer;
    private static int slot = -1;
    private static final List<Taken> TAKEN = new ArrayList<>();

    private AmmoRefund() {}

    /** Forgets the last draw. */
    public static void forget() {
        source = null;
        drawer = null;
        TAKEN.clear();
    }

    /** A real or fake player is about to draw from {@code stack}. */
    public static void drawn(ItemStack stack, LivingEntity shooter) {
        if (!(shooter instanceof Player player) || player.level().isClientSide()) {
            return;
        }
        forget();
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

    /** The draw answered {@code drawn} and took {@code count} items for it. */
    public static void took(ItemStack drawn, int count, LivingEntity shooter) {
        if (!(shooter instanceof Player player)
                || player.level().isClientSide()
                || drawn.isEmpty()
                || count <= 0) {
            return;
        }
        if (TAKEN.size() >= REMEMBERED) {
            TAKEN.remove(0);
        }
        TAKEN.add(new Taken(drawn, count));
    }

    /**
     * The projectile of {@code ammo}, entry {@code index} of {@code shot}, did not join the world,
     * and the shot ends there. A crossbow of which nothing flew yet ({@code launched} false) stays
     * charged. Otherwise what was really taken for this entry and for those after it comes back; an
     * intangible copy (creative, Infinity, the extra arrows of Multishot) never cost anything.
     *
     * @param free whether {@code ammo} was intangible before its projectile was made
     */
    public static void refused(
            LivingEntity shooter,
            ItemStack weapon,
            List<ItemStack> shot,
            int index,
            ItemStack ammo,
            boolean launched,
            boolean free) {
        if (weapon.getItem() instanceof CrossbowItem
                && !launched
                && weapon.getOrDefault(
                                DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY)
                        .isEmpty()) {
            weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(shot));
        } else if (shooter instanceof Player player) {
            if (!free) {
                giveBack(player, ammo);
            }
            // Never fired either; a mod's Multishot may have paid for each of them.
            for (int i = index + 1; i < shot.size(); i++) {
                ItemStack later = shot.get(i);
                if (!later.isEmpty() && !later.has(DataComponents.INTANGIBLE_PROJECTILE)) {
                    giveBack(player, later);
                }
            }
        }
        forget();
        if (shooter instanceof Player player) {
            PluginSpawnRefusal.resync(player);
        }
    }

    /** A stack that was not drawn here (a charged crossbow) cost one item. */
    private static int takenFor(ItemStack ammo) {
        for (Taken taken : TAKEN) {
            if (taken.drawn() == ammo) {
                return taken.count();
            }
        }
        return 1;
    }

    private static void giveBack(Player player, ItemStack ammo) {
        int count = takenFor(ammo);
        ItemStack from = drawer == player ? source : null;
        // Only a stack of the inventory: the one still in its slot, or the one the shot emptied. A
        // detached copy, as a quiver hands out, would swallow what it is given.
        if (from != null && slot >= 0) {
            boolean emptied = from.isEmpty();
            if (emptied || player.getInventory().getItem(slot) == from) {
                from.grow(count);
                if (ItemStack.isSameItemSameComponents(from, ammo)) {
                    // The game removes a stack it emptied from the inventory.
                    if (emptied && player.getInventory().getItem(slot) != from) {
                        if (player.getInventory().getItem(slot).isEmpty()) {
                            player.getInventory().setItem(slot, from);
                        } else {
                            keep(player, from);
                        }
                    }
                    return;
                }
                from.shrink(count);
            }
        }
        keep(player, ammo.copyWithCount(count));
    }

    private static void keep(Player player, ItemStack stack) {
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }
}
