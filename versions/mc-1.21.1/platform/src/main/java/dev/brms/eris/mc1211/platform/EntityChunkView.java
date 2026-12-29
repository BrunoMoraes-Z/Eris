// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import net.minecraft.world.entity.Entity;

/**
 * The entities of a chunk as the entity manager holds them, hidden sections included; players are
 * left out. Added to {@code PersistentEntitySectionManager} by a Mixin (ADR-070 track K).
 */
public interface EntityChunkView {

    List<Entity> eris$entitiesOfChunk(long pos);

    boolean eris$entitiesLoaded(long pos);
}
