// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;

/**
 * A fake game stack object (ADR-049): mutable, with identity, and with an item that never changes,
 * as {@code ItemStack} of the game. A test that keeps a reference plays the game or a mod: it can
 * change the object in place or move it to another slot. A count of 0 keeps the content.
 */
final class FakeStack {

    final String itemKey;
    private volatile ItemSnapshot content;

    FakeStack(ItemSnapshot content) {
        this.itemKey = content.typeKey();
        this.content = content;
    }

    FakeStack copy() {
        return new FakeStack(content);
    }

    boolean isEmpty() {
        return content.isEmpty();
    }

    /** A copy of the stack as the game reads it. */
    ItemSnapshot snapshot() {
        ItemSnapshot now = content;
        return now.isEmpty() ? empty() : now;
    }

    void count(int count) {
        content = content.withCount(Math.max(0, count));
    }

    /** Changes the object in place; the item type must be the same. */
    void data(ItemSnapshot value) {
        if (!value.typeKey().equals(itemKey)) {
            throw new IllegalArgumentException(
                    "A stack of " + itemKey + " cannot become " + value.typeKey());
        }
        content = value;
    }

    static ItemSnapshot empty() {
        return ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);
    }
}
