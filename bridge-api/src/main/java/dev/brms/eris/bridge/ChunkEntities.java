// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;

/** The entities of a chunk, loaded or about to be unloaded (ADR-070). */
public record ChunkEntities(ChunkBridge chunk, List<EntityBridge> entities) {
    public ChunkEntities {
        entities = List.copyOf(entities);
    }
}
