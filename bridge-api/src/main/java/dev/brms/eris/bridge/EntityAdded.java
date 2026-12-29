// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An entity was added to a world. Only reports. Main thread; a handler must not retain the
 * instance.
 */
public record EntityAdded(EntityBridge entity, WorldBridge world) {

    public EntityAdded {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(world, "world");
    }
}
