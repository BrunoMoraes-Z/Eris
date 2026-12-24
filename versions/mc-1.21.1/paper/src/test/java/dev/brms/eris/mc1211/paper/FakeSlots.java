// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import java.util.Arrays;

/** The slots of a fake container, holding {@link FakeStack} objects; empty slots hold none. */
final class FakeSlots {

    private final FakeBridge game;
    private final FakeStack[] stacks;

    FakeSlots(FakeBridge game, int size) {
        this.game = game;
        this.stacks = new FakeStack[size];
    }

    int size() {
        return stacks.length;
    }

    ItemSnapshot get(int slot) {
        FakeStack stack = stacks[slot];
        return stack == null ? FakeStack.empty() : stack.snapshot();
    }

    /** As the game's {@code setItem} with a new stack: the replaced object is not touched. */
    void set(int slot, ItemSnapshot stack) {
        stacks[slot] = stack == null || stack.isEmpty() ? null : new FakeStack(stack);
    }

    void clear() {
        Arrays.fill(stacks, null);
    }

    LiveStack live(int slot) {
        FakeStack stack = stacks[slot];
        return stack == null || stack.isEmpty() ? null : new FakeLiveStack(game, this, slot, stack);
    }

    /** The object in the slot, or {@code null}: what the game or a mod would hold. */
    FakeStack object(int slot) {
        return stacks[slot];
    }

    /** Puts this very object into the slot, as the game does when it moves a stack. */
    void put(int slot, FakeStack stack) {
        stacks[slot] = stack;
    }
}
