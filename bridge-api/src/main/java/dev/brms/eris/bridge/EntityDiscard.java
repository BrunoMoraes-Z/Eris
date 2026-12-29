// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An entity is being removed for good or unloaded. Only reports. Main thread; a handler must not
 * retain the instance.
 */
public record EntityDiscard(EntityBridge entity, Cause cause) {

    /** Why. */
    public enum Cause {
        DEATH,
        DESPAWN,
        DROP,
        ENTER_BLOCK,
        EXPLODE,
        HIT,
        MERGE,
        OUT_OF_WORLD,
        PICKUP,
        PLAYER_QUIT,
        PLUGIN,
        TRANSFORMATION,
        UNLOAD,
        DISCARD
    }

    public EntityDiscard {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(cause, "cause");
    }
}
