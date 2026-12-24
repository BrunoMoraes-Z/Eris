// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;

/**
 * {@link LiveStack} over a {@link FakeStack} taken from a slot of {@link FakeSlots}. A new instance
 * for each read, so code that compares instances instead of calling {@code equals} fails.
 */
final class FakeLiveStack implements LiveStack {

    private final FakeBridge game;
    private final FakeSlots home;
    private final int slot;
    private volatile FakeStack stack;
    private volatile boolean detached;

    FakeLiveStack(FakeBridge game, FakeSlots home, int slot, FakeStack stack) {
        this.game = game;
        this.home = home;
        this.slot = slot;
        this.stack = stack;
    }

    /** The object this stands for. */
    FakeStack object() {
        return stack;
    }

    @Override
    public String typeKey() {
        return stack.snapshot().typeKey();
    }

    @Override
    public int count() {
        return stack.snapshot().count();
    }

    @Override
    public ItemSnapshot get() {
        return stack.snapshot();
    }

    @Override
    public void setCount(int count) {
        requireWritable();
        stack.count(count);
    }

    @Override
    public void set(ItemSnapshot value) {
        requireWritable();
        if (value.isEmpty()) {
            stack.count(0);
        } else if (value.typeKey().equals(stack.itemKey)) {
            stack.data(value);
        } else {
            FakeStack next = new FakeStack(value);
            if (!detached && home.object(slot) == stack) {
                home.put(slot, next);
            }
            stack = next;
        }
    }

    @Override
    public void detach() {
        if (!detached) {
            game.requireMain("item write");
            stack = stack.copy();
            detached = true;
        }
    }

    private void requireWritable() {
        if (!detached) {
            game.requireMain("item write");
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof FakeLiveStack other && stack == other.stack;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(stack);
    }
}
