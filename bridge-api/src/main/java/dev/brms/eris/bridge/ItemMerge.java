// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Two item entities are about to become one, fired on the main thread for every source after the
 * game and the mods agreed that they may (ADR-044; Bukkit {@code ItemMergeEvent}). A cancel leaves
 * both as they are; the game asks again at its next search.
 *
 * <p>Not {@link Vetoable}: no NeoForge event exists. Main-thread confined: a handler must not
 * retain the instance.
 */
public final class ItemMerge {

    private final EntityBridge item;
    private final EntityBridge target;
    private boolean cancelled;

    public ItemMerge(EntityBridge item, EntityBridge target) {
        this.item = item;
        this.target = target;
    }

    /** The item entity that gives its stack away and disappears. */
    public EntityBridge item() {
        return item;
    }

    /** The item entity that grows. */
    public EntityBridge target() {
        return target;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
