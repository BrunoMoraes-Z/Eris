// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.UUID;

/**
 * Where an entity was first added to a world (ADR-051), Paper's {@code Entity#getOrigin}. The world
 * is the UUID Paper saves, not a key: it may name a world that no longer exists, and Paper then
 * answers a location without a world.
 *
 * @param position the coordinates
 * @param worldId the Bukkit UUID of the world, as {@link WorldBridge#uuid()}
 */
public record EntityOrigin(Vec3d position, UUID worldId) {

    public EntityOrigin {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(worldId, "worldId");
    }
}
