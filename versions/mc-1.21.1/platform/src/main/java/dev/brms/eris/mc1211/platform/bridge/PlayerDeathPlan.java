// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.world.item.ItemStack;

/**
 * What the answer of the plugins to a player's death does to the inventory (the table of ADR-044
 * section 4a): which slot is written with what, and which stacks fall on top of what the game
 * drops. It reads stacks and writes nothing, so it can be checked without a world.
 *
 * @param writes for each slot the stack to put there, or null to leave the slot alone
 * @param falls stacks to drop at once, beside the inventory; each is a stack of its own
 * @param unsupported whether the plugins asked for something that is not supported (the WARN)
 */
record PlayerDeathPlan(ItemStack[] writes, List<ItemStack> falls, boolean unsupported) {

    /**
     * The answer of the plugins, with every stack already built.
     *
     * @param slots the slot of each listed entry
     * @param wants what each entry is to drop: the game's own stack object when it was not
     *     replaced, the replacement, or null when it was removed
     */
    record Answer(
            int[] slots,
            ItemStack[] wants,
            List<ItemStack> added,
            List<ItemStack> itemsToKeep,
            boolean cancelled,
            boolean keepInventory) {}

    /**
     * @param current the inventory as the plugins left it
     * @param gameKeeps the {@code keepInventory} rule, or a spectator
     * @param ruleOn the {@code keepInventory} rule alone
     * @param vanishes whether a stack disappears when its owner dies
     */
    static PlayerDeathPlan of(
            ItemStack[] current,
            Answer answer,
            boolean gameKeeps,
            boolean ruleOn,
            Predicate<ItemStack> vanishes) {
        ItemStack[] writes = new ItemStack[current.length];
        List<ItemStack> falls = new ArrayList<>();
        // Reviving is not supported: the game goes on with the inventory as it is.
        if (answer.cancelled()) {
            return new PlayerDeathPlan(writes, falls, true);
        }
        boolean unsupported = false;
        if (!answer.keepInventory()) {
            decide(current, answer, ruleOn, vanishes, writes, falls);
            unsupported = !gameKeeps && !answer.itemsToKeep().isEmpty();
        } else if (!gameKeeps) {
            missing(current, answer, ruleOn, vanishes, falls);
            for (ItemStack stack : current) {
                unsupported |= !stack.isEmpty();
            }
        }
        for (ItemStack stack : answer.added()) {
            if (!stack.isEmpty()) {
                falls.add(stack);
            }
        }
        return new PlayerDeathPlan(writes, falls, unsupported);
    }

    /** The inventory is not kept: the list says what is in it. */
    private static void decide(
            ItemStack[] current,
            Answer answer,
            boolean ruleOn,
            Predicate<ItemStack> vanishes,
            ItemStack[] writes,
            List<ItemStack> falls) {
        ItemStack[] listed = new ItemStack[current.length];
        for (int i = 0; i < answer.slots().length; i++) {
            ItemStack want = answer.wants()[i];
            if (want == null || want.isEmpty()) {
                continue;
            }
            // The game would destroy it in the slot, and the plugins' list says it falls.
            if (!ruleOn && vanishes.test(want)) {
                falls.add(want.copy());
            } else {
                listed[answer.slots()[i]] = want;
            }
        }
        boolean[] kept = new boolean[current.length];
        for (ItemStack keep : answer.itemsToKeep()) {
            if (keep.isEmpty()) {
                continue;
            }
            // Paper keeps one equal stack and drops all that is listed. So the kept one is a slot
            // that does not itself stand for an equal listed stack, and only without such a slot
            // the listed one, which then exists once where Paper would keep and drop it.
            int slot = find(current, kept, keep, listed);
            if (slot < 0) {
                slot = find(current, kept, keep, null);
            }
            if (slot < 0) {
                falls.add(keep.copy());
            } else {
                kept[slot] = true;
            }
        }
        for (int slot = 0; slot < current.length; slot++) {
            ItemStack now = current[slot];
            ItemStack want = listed[slot];
            if (kept[slot]) {
                if (want != null && !ItemStack.matches(now, want)) {
                    falls.add(want.copy());
                }
            } else if (want != null) {
                if (now != want) {
                    // Never one stack object in two slots: the game would drop it twice.
                    writes[slot] = heldByKept(current, kept, want) ? want.copy() : want;
                }
            } else if (!now.isEmpty() && (ruleOn || !vanishes.test(now))) {
                writes[slot] = ItemStack.EMPTY;
            }
        }
    }

    /** The inventory is kept against the rule, so it falls: what the list has on top of it. */
    private static void missing(
            ItemStack[] current,
            Answer answer,
            boolean ruleOn,
            Predicate<ItemStack> vanishes,
            List<ItemStack> falls) {
        boolean[] used = new boolean[current.length];
        // A stack the game destroys on death stands for nothing that falls.
        for (int slot = 0; slot < current.length; slot++) {
            used[slot] = !ruleOn && vanishes.test(current[slot]);
        }
        boolean[] found = new boolean[answer.slots().length];
        for (int i = 0; i < found.length; i++) {
            ItemStack want = answer.wants()[i];
            int slot = answer.slots()[i];
            if (want == null || want.isEmpty()) {
                found[i] = true;
            } else if (!used[slot] && ItemStack.matches(current[slot], want)) {
                used[slot] = true;
                found[i] = true;
            }
        }
        for (int i = 0; i < found.length; i++) {
            if (found[i]) {
                continue;
            }
            ItemStack want = answer.wants()[i];
            int slot = find(current, used, want, null);
            if (slot < 0) {
                falls.add(want.copy());
            } else {
                used[slot] = true;
            }
        }
    }

    /**
     * The first free slot equal to {@code stack} (item, components, count), or -1. With {@code
     * listed}, only a slot whose listed stack is not equal to it.
     */
    private static int find(
            ItemStack[] current, boolean[] taken, ItemStack stack, ItemStack[] listed) {
        for (int slot = 0; slot < current.length; slot++) {
            if (!taken[slot]
                    && ItemStack.matches(current[slot], stack)
                    && (listed == null
                            || listed[slot] == null
                            || !ItemStack.matches(listed[slot], stack))) {
                return slot;
            }
        }
        return -1;
    }

    private static boolean heldByKept(ItemStack[] current, boolean[] kept, ItemStack stack) {
        for (int slot = 0; slot < current.length; slot++) {
            if (kept[slot] && current[slot] == stack) {
                return true;
            }
        }
        return false;
    }
}
