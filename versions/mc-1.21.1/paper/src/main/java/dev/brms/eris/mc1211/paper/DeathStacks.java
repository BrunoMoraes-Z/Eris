// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.LiveStack;
import java.util.ArrayList;
import java.util.List;

/**
 * The live stacks of the dying player's inventory while {@code PlayerDeathEvent} runs (ADR-049
 * section 5): the listed drops and every stack a plugin reads from that inventory. An object has
 * one {@link LiveStack} for the whole event, so a type change through one view is seen by the
 * listed drop. At the end of the event all of them are detached, before the platform writes the
 * slots: on Eris the slot's own object falls, and a pickup or a merge must not change what a plugin
 * stored.
 *
 * <p>Main thread only. Views taken before the event are not covered.
 */
final class DeathStacks {

    private final InventoryBridge inventory;
    // Searched with equals: LiveStack is no hash key.
    private final List<LiveStack> stacks = new ArrayList<>();
    private boolean givenOut;

    DeathStacks(InventoryBridge inventory) {
        this.inventory = inventory;
    }

    boolean covers(InventoryBridge other) {
        return inventory.equals(other);
    }

    /** A stack of the drop list, which no plugin has seen yet. */
    void listed(LiveStack stack) {
        stacks.add(stack);
    }

    /** The one instance that stands for the object of {@code stack}, read from the inventory. */
    LiveStack give(LiveStack stack) {
        givenOut = true;
        for (LiveStack known : stacks) {
            if (known.equals(stack)) {
                return known;
            }
        }
        stacks.add(stack);
        return stack;
    }

    /** Whether a plugin got a stack of the inventory, so the drops must be compared. */
    boolean givenOut() {
        return givenOut;
    }

    /** Ends the event: every stack keeps what it holds now, whatever happens to the object. */
    void detachAll() {
        stacks.forEach(LiveStack::detach);
    }
}
