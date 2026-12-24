// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The slots of a fake container, holding {@link FakeStack} objects; empty slots hold none. {@link
 * #setItem} and {@link #setChanged} stand for the game's: they record what the container was told,
 * and {@code setItem} lowers a count above the container's maximum on the object itself.
 */
final class FakeSlots {

    private final FakeBridge game;
    private final FakeStack[] stacks;
    // Null until a test asks for a record, so the budget test does not measure one.
    private List<String> calls;
    private volatile int maximum = Integer.MAX_VALUE;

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
        setItem(slot, stack == null || stack.isEmpty() ? null : new FakeStack(stack));
    }

    /**
     * The container is told of a stack, {@code null} for the empty one. The record also says how
     * many the slot held at the time of the call.
     */
    void setItem(int slot, FakeStack stack) {
        if (calls != null) {
            calls.add(
                    "setItem "
                            + slot
                            + " "
                            + (stack == null ? "empty" : stack.snapshot().count())
                            + " held "
                            + get(slot).count());
        }
        if (stack != null && stack.snapshot().count() > maximum) {
            stack.count(maximum);
        }
        stacks[slot] = stack;
    }

    void setChanged() {
        if (calls != null) {
            calls.add("setChanged");
        }
    }

    /** The largest count the container keeps; none by default, as a player's inventory. */
    void maximum(int count) {
        maximum = count;
    }

    /** Starts a new record of what the container is told. */
    void record() {
        calls = new ArrayList<>();
    }

    /** What the container was told since {@link #record} or the last call, in order. */
    List<String> calls() {
        List<String> told = List.copyOf(calls);
        calls.clear();
        return told;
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
