// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An entity a line of sight meets (ADR-066).
 *
 * @param entity the entity
 * @param position where the line enters its box
 */
public record EntityHit(EntityBridge entity, Vec3d position) {

    public EntityHit {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(position, "position");
    }
}
