// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/** An entity is about to be dyed. Main thread; a handler must not retain the instance. */
public final class EntityDye {

    private final EntityBridge entity;
    private String color;
    private final Optional<PlayerBridge> player;
    private boolean cancelled;

    public EntityDye(EntityBridge entity, String color, Optional<PlayerBridge> player) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.color = Objects.requireNonNull(color, "color");
        this.player = Objects.requireNonNull(player, "player");
    }

    public EntityBridge entity() {
        return entity;
    }

    /**
     * The serialized name of the game's {@code DyeColor}, such as {@code light_gray}. A value with
     * no Bukkit constant means the event is not fired; a written value the platform does not know
     * leaves the game's value.
     */
    public String color() {
        return color;
    }

    public void color(String color) {
        this.color = Objects.requireNonNull(color, "color");
    }

    public Optional<PlayerBridge> player() {
        return player;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
