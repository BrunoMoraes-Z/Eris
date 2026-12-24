// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.DeathDrops;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;
import org.bukkit.inventory.ItemStack;

/**
 * {@code EntityDeathEvent#getDrops} (ADR-044): a mutable list whose stacks are built the first time
 * a plugin reads or edits it, so a listener that ignores the drops copies nothing. {@link
 * #writeBack} then compares by identity what the plugins left with what they were given.
 *
 * <p>The bridge payload is valid only during the dispatch: a list that was never used by then reads
 * as empty afterwards. For a player each listed stack is a view of the stack object in the
 * inventory, the same one the inventory views hold ({@link DeathStacks}).
 */
final class DeathDropList extends AbstractList<ItemStack> implements RandomAccess {

    private final ErisServer server;
    private final DeathDrops drops;
    private final DeathStacks held;
    private final Runnable unreadable;
    private List<ItemStack> stacks;
    private ItemStack[] listed;
    private boolean closed;

    /**
     * @param held the stacks of the dying player's inventory, or null for an entity that is no real
     *     player
     * @param unreadable told about a stack that cannot be read
     */
    DeathDropList(ErisServer server, DeathDrops drops, DeathStacks held, Runnable unreadable) {
        this.server = server;
        this.drops = drops;
        this.held = held;
        this.unreadable = unreadable;
    }

    private List<ItemStack> stacks() {
        if (stacks == null) {
            listed = new ItemStack[closed ? 0 : drops.size()];
            for (int i = 0; i < listed.length; i++) {
                LiveStack live = drops.live(i);
                listed[i] =
                        live == null
                                ? server.items().stack(drops.original(i))
                                : server.objects().mirror(live);
            }
            stacks = new ArrayList<>(List.of(listed));
        }
        return stacks;
    }

    @Override
    public int size() {
        return stacks == null && !closed ? drops.size() : stacks().size();
    }

    @Override
    public ItemStack get(int index) {
        return stacks().get(index);
    }

    @Override
    public ItemStack set(int index, ItemStack stack) {
        return stacks().set(index, stack);
    }

    @Override
    public void add(int index, ItemStack stack) {
        stacks().add(index, stack);
        modCount++;
    }

    @Override
    public ItemStack remove(int index) {
        ItemStack removed = stacks().remove(index);
        modCount++;
        return removed;
    }

    /** Ends the dispatch: the payload must not be read any more. */
    void close() {
        closed = true;
    }

    /**
     * Records the edits in the payload. A listed stack that is missing, or now empty, is a removal;
     * one whose data changed is a replacement; any other stack, and a listed one that is there a
     * second time, is an addition. Null and empty entries are skipped, as on Paper.
     *
     * <p>Every stack is read before the first edit is recorded. A stack that cannot be read is left
     * out alone (a listed one falls as the game has it): everything else still applies, because
     * giving up on all of it loses the items a plugin took out of the inventory and left listed.
     */
    void writeBack() {
        // A stack of the inventory may have been changed although the list was never read.
        if (stacks == null && (held == null || !held.givenOut())) {
            return;
        }
        stacks();
        Map<ItemStack, Integer> index = new IdentityHashMap<>(listed.length);
        for (int i = 0; i < listed.length; i++) {
            index.put(listed[i], i);
        }
        ItemSnapshot[] kept = new ItemSnapshot[listed.length];
        List<ItemSnapshot> added = new ArrayList<>();
        for (ItemStack stack : stacks) {
            if (stack == null) {
                continue;
            }
            Integer at = index.get(stack);
            boolean own = at != null && kept[at] == null;
            ItemSnapshot now;
            try {
                now = server.items().snapshotOf(stack);
            } catch (RuntimeException | LinkageError broken) {
                unreadable.run();
                if (own) {
                    kept[at] = drops.original(at);
                }
                continue;
            }
            if (now.isEmpty()) {
                continue;
            }
            if (own) {
                kept[at] = now;
            } else {
                added.add(now);
            }
        }
        for (int i = 0; i < listed.length; i++) {
            if (kept[i] == null) {
                drops.remove(i);
            } else if (!kept[i].equals(drops.original(i))) {
                drops.replace(i, kept[i]);
            }
        }
        added.forEach(drops::add);
    }
}
