// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The stack of an item entity as a pickup event shows it (ADR-067), with the rules of Paper's mirror
 * of a game stack: at count 0 it reads as empty and keeps its item, so a count brings it back, and
 * {@code setType(AIR)} only lets go of it (the {@link LiveStack} contract).
 */
final class ShownStack implements LiveStack {

    private AtomicReference<ItemSnapshot> value;

    /** Every view made over the same {@code value} sees the others' edits. */
    ShownStack(AtomicReference<ItemSnapshot> value) {
        this.value = value;
    }

    @Override
    public String typeKey() {
        return get().typeKey();
    }

    @Override
    public int count() {
        return get().count();
    }

    @Override
    public ItemSnapshot get() {
        ItemSnapshot now = value.get();
        return now.isEmpty() ? ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0) : now;
    }

    @Override
    public void setCount(int count) {
        value.set(value.get().withCount(Math.max(0, count)));
    }

    @Override
    public void set(ItemSnapshot stack) {
        if (stack.isEmpty()) {
            setCount(0);
        } else {
            value.set(stack);
        }
    }

    @Override
    public void detach() {
        value = new AtomicReference<>(value.get());
    }
}
