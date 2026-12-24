// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * An item entity is about to disappear because of its age, fired on the main thread after the mods
 * had the chance to give it more time (ADR-044; Bukkit {@code ItemDespawnEvent}). A cancel sets its
 * age back to 0, as Paper does. Items that are picked up, merged or destroyed do not come here.
 *
 * <p>Not {@link Vetoable}: a mod that gave it more time leaves nothing to deliver. Main-thread
 * confined: a handler must not retain the instance.
 */
public final class ItemDespawn {

    private final EntityBridge item;
    private boolean cancelled;

    public ItemDespawn(EntityBridge item) {
        this.item = item;
    }

    public EntityBridge item() {
        return item;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
