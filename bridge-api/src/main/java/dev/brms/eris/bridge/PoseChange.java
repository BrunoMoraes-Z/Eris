// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * The pose of an entity changes. Main thread; a handler must not retain the instance.
 *
 * @param pose the enum name of the game's {@code Pose}, such as {@code CROUCHING}; the game gives
 *     poses no serialized name. A value with no Bukkit constant means the event is not fired.
 */
public record PoseChange(EntityBridge entity, String pose) {

    public PoseChange {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(pose, "pose");
    }
}
