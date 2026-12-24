// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;

/**
 * {@link LiveStack} over a {@link FakeStack} taken from a slot of {@link FakeSlots}. A new instance
 * for each read, so code that compares instances instead of calling {@code equals} fails.
 */
final class FakeLiveStack implements LiveStack {

    /** The game's {@code Item.ABSOLUTE_MAX_STACK_SIZE}: more cannot be saved. */
    private static final int ABSOLUTE_MAX = 99;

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
        if (detached) {
            stack.count(count);
            return;
        }
        int limited = Math.min(count, ABSOLUTE_MAX);
        if (home.object(slot) != stack) {
            stack.count(limited);
            return;
        }
        if (limited > 0) {
            stack.count(limited);
        } else {
            home.setItem(slot, null); // while the object still has its count
            stack.count(0);
        }
        home.setItem(slot, stack);
        home.setChanged();
    }

    @Override
    public void set(ItemSnapshot value) {
        requireWritable();
        if (value.isEmpty()) {
            setCount(0);
            return;
        }
        if (!detached && value.count() > ABSOLUTE_MAX) {
            value = value.withCount(ABSOLUTE_MAX);
        }
        boolean inHome = !detached && home.object(slot) == stack;
        if (value.typeKey().equals(stack.itemKey)) {
            stack.data(value);
        } else {
            stack = new FakeStack(value);
        }
        if (inHome) {
            home.setItem(slot, stack);
            home.setChanged();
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
