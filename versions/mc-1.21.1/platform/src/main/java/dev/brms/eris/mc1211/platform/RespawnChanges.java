// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;

/**
 * What plugins give a player while the player respawns after a death that does not carry the
 * inventory over. Paper keeps the player object, so it stays; the game builds a new one and leaves
 * the inventory behind. The handlers see the old player.
 *
 * <p>Where the game copies the inventory (the End return, {@code keepInventory}, a spectator) the
 * handlers' edits stay in the old inventory and are copied with it: nothing is done here, so a mod
 * that moves or changes a stack afterwards sees one inventory.
 *
 * <p>Otherwise what the handlers changed is taken out of the old inventory before the new player is
 * built, so that {@code restoreFrom} and the mods find it as without plugins, and only what they
 * gained is given to the new player after the mods restored theirs. What they took or moved of what
 * the death left there (kept by a mod, which carries it over by itself) is not repeated: a gain is
 * never replayed without its loss. Server thread only; both maps are empty unless a plugin handles
 * a respawn.
 */
public final class RespawnChanges {

    private record Snapshot(List<ItemStack> items, ItemStack cursor, int selected) {}

    private record Gain(int slot, ItemStack stack) {}

    /**
     * {@code selected} is -1 when the game copies it; {@code chosen} says a handler moved it or
     * changed what it holds.
     */
    private record Pending(List<Gain> gains, int selected, boolean chosen) {}

    private static final Map<ServerPlayer, Snapshot> WATCHED = new IdentityHashMap<>();
    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    private RespawnChanges() {}

    /** Before a plugin's handlers see {@code old}; the first call of a respawn counts. */
    public static void watch(ServerPlayer old) {
        if (WATCHED.containsKey(old)) {
            return;
        }
        // Left over from a respawn that failed half way.
        PENDING.remove(old.getUUID());
        WATCHED.keySet().removeIf(other -> other.getUUID().equals(old.getUUID()));
        Inventory inventory = old.getInventory();
        List<ItemStack> items = new ArrayList<>(inventory.getContainerSize());
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            items.add(inventory.getItem(slot).copy());
        }
        WATCHED.put(
                old,
                new Snapshot(items, old.containerMenu.getCarried().copy(), inventory.selected));
    }

    /**
     * After the handlers, before the new player is built in {@code destination}: notes what is to
     * be given and, when the inventory is left behind, undoes the edits in it.
     */
    public static void settle(ServerPlayer old, ServerLevel destination, boolean keepEverything) {
        Snapshot before = WATCHED.isEmpty() ? null : WATCHED.remove(old);
        if (before == null) {
            return;
        }
        // As ServerPlayer#restoreFrom decides.
        boolean copied =
                keepEverything
                        || destination.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)
                        || old.isSpectator();
        List<Gain> gains = new ArrayList<>();
        int selected = -1;
        boolean chosen = false;
        if (!copied) {
            Inventory inventory = old.getInventory();
            selected = inventory.selected;
            chosen =
                    selected != before.selected()
                            || !ItemStack.matches(
                                    before.items().get(before.selected()),
                                    inventory.getItem(before.selected()));
            takeGains(before.items(), inventory, gains);
            inventory.selected = before.selected();
        }
        // The cursor is not carried to a new player by any path.
        ItemStack cursor = old.containerMenu.getCarried();
        if (before.cursor().isEmpty() && !cursor.isEmpty()) {
            gains.add(new Gain(-1, cursor));
            old.containerMenu.setCarried(ItemStack.EMPTY);
        }
        if (!gains.isEmpty() || selected >= 0) {
            PENDING.put(old.getUUID(), new Pending(gains, selected, chosen));
        }
    }

    /**
     * Puts the old inventory back as it was and adds to {@code gains} what the handlers left there
     * beyond that, counted by item: a moved stack is no gain.
     */
    private static void takeGains(List<ItemStack> before, Inventory inventory, List<Gain> gains) {
        Map<Item, Integer> budget = new HashMap<>();
        List<Gain> changed = new ArrayList<>();
        for (int slot = 0; slot < before.size(); slot++) {
            ItemStack was = before.get(slot);
            ItemStack is = inventory.getItem(slot);
            if (ItemStack.matches(was, is)) {
                continue;
            }
            if (!was.isEmpty()) {
                budget.merge(was.getItem(), -was.getCount(), Integer::sum);
            }
            if (!is.isEmpty()) {
                budget.merge(is.getItem(), is.getCount(), Integer::sum);
                changed.add(new Gain(slot, is));
            }
            inventory.setItem(slot, was.copy());
        }
        // Slots that held nothing of the item first: theirs are the gains.
        changed.sort(
                java.util.Comparator.comparing(
                        gain -> before.get(gain.slot()).is(gain.stack().getItem())));
        for (Gain gain : changed) {
            ItemStack stack = gain.stack();
            int count = Math.min(stack.getCount(), budget.getOrDefault(stack.getItem(), 0));
            if (count <= 0) {
                continue;
            }
            budget.merge(stack.getItem(), -count, Integer::sum);
            // The handler's own object where all of it moves over: a plugin may still hold it.
            gains.add(
                    new Gain(
                            gain.slot(),
                            count == stack.getCount() ? stack : stack.copyWithCount(count)));
        }
    }

    /** Gives the gains to the new player. */
    public static void apply(ServerPlayer fresh) {
        Pending pending = PENDING.isEmpty() ? null : PENDING.remove(fresh.getUUID());
        if (pending == null) {
            return;
        }
        // Killed by a mod before this: its inventory is discarded at the next respawn.
        boolean gone = fresh.isDeadOrDying() || fresh.isRemoved();
        Inventory inventory = fresh.getInventory();
        for (Gain gain : pending.gains()) {
            ItemStack stack = gain.stack();
            if (gone || !place(inventory, gain.slot(), stack)) {
                // Not Player#drop: its ItemTossEvent may be cancelled, and the gift would vanish.
                fresh.spawnAtLocation(stack);
            }
        }
        // Paper keeps the held slot through a death. A slot a mod chose meanwhile is left.
        if (pending.selected() >= 0
                && (pending.chosen() || (inventory.selected == 0 && pending.selected() != 0))) {
            inventory.selected = pending.selected();
            fresh.connection.send(new ClientboundSetCarriedItemPacket(pending.selected()));
        }
    }

    /**
     * Into the slot it was in, onto its like or into a free one. False when no room was left for
     * what {@code stack} still holds. Not {@code Inventory#add}, which destroys the rest of a
     * creative player's.
     */
    private static boolean place(Inventory inventory, int slot, ItemStack stack) {
        int free = slot >= 0 && inventory.getItem(slot).isEmpty() ? slot : -1;
        for (int like = inventory.getSlotWithRemainingSpace(stack);
                free < 0 && like >= 0 && !stack.isEmpty();
                like = inventory.getSlotWithRemainingSpace(stack)) {
            ItemStack held = inventory.getItem(like);
            int moved =
                    Math.min(stack.getCount(), inventory.getMaxStackSize(held) - held.getCount());
            if (moved <= 0) {
                break;
            }
            held.grow(moved);
            stack.shrink(moved);
        }
        if (stack.isEmpty()) {
            return true;
        }
        if (free < 0) {
            free = inventory.getFreeSlot();
        }
        if (free >= 0) {
            inventory.setItem(free, stack);
        }
        return free >= 0;
    }
}
