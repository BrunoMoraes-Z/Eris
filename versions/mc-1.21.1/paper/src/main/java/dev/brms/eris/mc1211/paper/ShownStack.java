// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;

/**
 * One view of the stack of an item entity that a pickup event showed (ADR-067), with the rules of
 * Paper's mirror of a game stack: at count 0 it reads as empty and keeps its item, so a count
 * brings it back, and {@code setType(AIR)} only lets go of it (the {@link LiveStack} contract). All
 * views of one {@link ShownObject} see each other's edits.
 */
final class ShownStack implements LiveStack {

    private ShownObject object;

    ShownStack(ShownObject object) {
        this.object = object;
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
        ItemSnapshot now = object.read();
        return now.isEmpty() ? ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0) : now;
    }

    @Override
    public void setCount(int count) {
        object.write(object.read().withCount(Math.max(0, count)));
    }

    @Override
    public void set(ItemSnapshot stack) {
        if (stack.isEmpty()) {
            setCount(0);
        } else {
            object.write(stack);
        }
    }

    @Override
    public void detach() {
        object = object.copy();
    }
}
