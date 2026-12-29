// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** The pose of an entity changes. Main thread; a handler must not retain the instance. */
public record PoseChange(EntityBridge entity, String pose) {

    public PoseChange {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(pose, "pose");
    }
}
