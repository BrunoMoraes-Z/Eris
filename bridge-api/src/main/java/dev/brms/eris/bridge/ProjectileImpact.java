// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * What a projectile hit (ADR-065): an entity, or a face of a block, never both.
 *
 * @param entity the entity hit
 * @param block the block hit
 * @param face the face hit, present exactly when {@code block} is
 */
public record ProjectileImpact(
        Optional<EntityBridge> entity, Optional<BlockRef> block, Optional<BlockSide> face) {

    public ProjectileImpact {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(face, "face");
        if (entity.isPresent() == block.isPresent() || block.isPresent() != face.isPresent()) {
            throw new IllegalArgumentException("either an entity, or a block with its face");
        }
    }

    public static ProjectileImpact onEntity(EntityBridge entity) {
        return new ProjectileImpact(Optional.of(entity), Optional.empty(), Optional.empty());
    }

    public static ProjectileImpact onBlock(BlockRef block, BlockSide face) {
        return new ProjectileImpact(Optional.empty(), Optional.of(block), Optional.of(face));
    }
}
