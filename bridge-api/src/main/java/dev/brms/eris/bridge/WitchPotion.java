// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A witch is about to ready, drink or throw a potion. Main thread; a handler must not retain the
 * instance.
 */
public final class WitchPotion {

    /** What she does. */
    public enum Kind {
        READY,
        DRINK,
        THROW
    }

    private final EntityBridge witch;
    private final Kind kind;
    private ItemSnapshot item;
    private final Optional<LivingEntityBridge> target;
    private boolean cancelled;

    public WitchPotion(
            EntityBridge witch, Kind kind, ItemSnapshot item, Optional<LivingEntityBridge> target) {
        this.witch = Objects.requireNonNull(witch, "witch");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.item = Objects.requireNonNull(item, "item");
        this.target = Objects.requireNonNull(target, "target");
    }

    public EntityBridge witch() {
        return witch;
    }

    public Kind kind() {
        return kind;
    }

    public ItemSnapshot item() {
        return item;
    }

    public void item(ItemSnapshot item) {
        this.item = Objects.requireNonNull(item, "item");
    }

    public Optional<LivingEntityBridge> target() {
        return target;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
