// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * An entity is about to form a block at {@code position}: a snow golem's trail, frosted ice under
 * an enchanted boot, a wither rose. Fired on the main thread before the block changes (ADR-045;
 * Bukkit {@code EntityBlockFormEvent}). A cancel leaves the block as it is. A block formed without
 * an entity is {@link BlockForm}.
 *
 * <p>Not {@link Vetoable}: there is no NeoForge event. Main-thread confined: a handler must not
 * retain the instance.
 */
public final class EntityBlockForm {

    private final EntityBridge entity;
    private final String worldKey;
    private final BlockCoord position;
    private final Supplier<String> original;
    private String originalText;
    private String replacement;
    private boolean cancelled;

    /**
     * @param newState gives the state the game is about to set, in the command form; called at most
     *     once, on the main thread, and only when a handler reads {@link #newState()}
     */
    public EntityBlockForm(
            EntityBridge entity, String worldKey, BlockCoord position, Supplier<String> newState) {
        this.entity = entity;
        this.worldKey = worldKey;
        this.position = position;
        this.original = newState;
    }

    /** The mob or the real player that forms the block. */
    public EntityBridge entity() {
        return entity;
    }

    public String worldKey() {
        return worldKey;
    }

    /** The block that changes. */
    public BlockCoord position() {
        return position;
    }

    /** The state to be set: a plugin's replacement, or else the game's own. */
    public String newState() {
        if (replacement != null) {
            return replacement;
        }
        if (originalText == null) {
            originalText = original.get();
        }
        return originalText;
    }

    /** Replaces the state to be set. */
    public void newState(String state) {
        this.replacement = Objects.requireNonNull(state, "state");
    }

    /**
     * Whether a plugin replaced the state. When false the platform sets the game's own state object
     * and no text was parsed.
     */
    public boolean edited() {
        return replacement != null;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
