// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;

/**
 * A piglin is about to hand out its barter. Main thread; a handler must not retain the instance.
 */
public final class PiglinBarter {

    private final EntityBridge piglin;
    private final ItemSnapshot input;
    private List<ItemSnapshot> items;
    private boolean cancelled;

    public PiglinBarter(EntityBridge piglin, ItemSnapshot input, List<ItemSnapshot> items) {
        this.piglin = Objects.requireNonNull(piglin, "piglin");
        this.input = Objects.requireNonNull(input, "input");
        this.items = List.copyOf(items);
    }

    public EntityBridge piglin() {
        return piglin;
    }

    public ItemSnapshot input() {
        return input;
    }

    public List<ItemSnapshot> items() {
        return items;
    }

    public void items(List<ItemSnapshot> items) {
        this.items = List.copyOf(items);
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
