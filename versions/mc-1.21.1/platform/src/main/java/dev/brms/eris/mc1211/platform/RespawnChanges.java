// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * What plugins do to a player's inventory while the player respawns. Paper keeps the player object,
 * so it stays; the game builds a new one, and after a death does not copy the inventory. The
 * handlers see the old player. What they changed is taken out of it again before the new player is
 * built, so that {@code restoreFrom} and the mods find it as without plugins, and is made on the
 * new player after the mods restored theirs. Only changes move: what the death dropped stays
 * dropped. Server thread only; both maps are empty unless a plugin handles a respawn.
 */
public final class RespawnChanges {

    private record Snapshot(List<ItemStack> items, int selected) {}

    private record Change(int slot, ItemStack before, ItemStack after) {}

    /**
     * {@code selected} is the held slot after the handlers; {@code chosen} says a handler moved it
     * or changed what it holds.
     */
    private record Pending(List<Change> changes, int selected, boolean chosen) {}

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
        WATCHED.put(old, new Snapshot(items, inventory.selected));
    }

    /** After the handlers, before the new player is built: notes the changes and undoes them. */
    public static void settle(ServerPlayer old) {
        Snapshot before = WATCHED.isEmpty() ? null : WATCHED.remove(old);
        if (before == null) {
            return;
        }
        Inventory inventory = old.getInventory();
        List<Change> changes = new ArrayList<>();
        int selected = inventory.selected;
        boolean chosen = selected != before.selected();
        for (int slot = 0; slot < before.items().size(); slot++) {
            ItemStack was = before.items().get(slot);
            ItemStack is = inventory.getItem(slot);
            if (!ItemStack.matches(was, is)) {
                changes.add(new Change(slot, was.copy(), is.copy()));
                inventory.setItem(slot, was);
                chosen |= slot == before.selected();
            }
        }
        inventory.selected = before.selected();
        PENDING.put(old.getUUID(), new Pending(changes, selected, chosen));
    }

    /** Makes the noted changes on the new player. */
    public static void apply(ServerPlayer fresh) {
        Pending pending = PENDING.isEmpty() ? null : PENDING.remove(fresh.getUUID());
        if (pending == null) {
            return;
        }
        Inventory inventory = fresh.getInventory();
        List<ItemStack> homeless = new ArrayList<>();
        for (Change change : pending.changes()) {
            ItemStack found = inventory.getItem(change.slot());
            if (ItemStack.matches(found, change.before())) {
                inventory.setItem(change.slot(), change.after());
            } else if (!ItemStack.isSameItemSameComponents(change.before(), change.after())) {
                // A mod put its own there: nothing of a mod's is overwritten or lost.
                homeless.add(change.after());
            } else if (change.after().getCount() > change.before().getCount()) {
                homeless.add(
                        change.after()
                                .copyWithCount(
                                        change.after().getCount() - change.before().getCount()));
            }
        }
        for (ItemStack stack : homeless) {
            if (!stack.isEmpty() && (!inventory.add(stack) || !stack.isEmpty())) {
                fresh.drop(stack, false);
            }
        }
        // Paper keeps the held slot through a death. A slot a mod chose meanwhile is left.
        if (pending.chosen() || (inventory.selected == 0 && pending.selected() != 0)) {
            inventory.selected = pending.selected();
            fresh.connection.send(new ClientboundSetCarriedItemPacket(pending.selected()));
        }
    }
}
