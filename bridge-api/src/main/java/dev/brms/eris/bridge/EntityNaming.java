// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A player is about to name an entity with a name tag. Main thread; a handler must not retain the
 * instance.
 */
public final class EntityNaming {

    private final PlayerBridge player;
    private LivingEntityBridge entity;
    private Optional<String> nameJson;
    private boolean persistent;
    private boolean cancelled;

    public EntityNaming(
            PlayerBridge player,
            LivingEntityBridge entity,
            Optional<String> nameJson,
            boolean persistent) {
        this.player = Objects.requireNonNull(player, "player");
        this.entity = Objects.requireNonNull(entity, "entity");
        this.nameJson = Objects.requireNonNull(nameJson, "nameJson");
        this.persistent = persistent;
    }

    public PlayerBridge player() {
        return player;
    }

    /** Who gets the name. */
    public LivingEntityBridge entity() {
        return entity;
    }

    public void entity(LivingEntityBridge entity) {
        this.entity = Objects.requireNonNull(entity, "entity");
    }

    public Optional<String> nameJson() {
        return nameJson;
    }

    public void nameJson(Optional<String> nameJson) {
        this.nameJson = Objects.requireNonNull(nameJson, "nameJson");
    }

    public boolean persistent() {
        return persistent;
    }

    public void persistent(boolean persistent) {
        this.persistent = persistent;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
