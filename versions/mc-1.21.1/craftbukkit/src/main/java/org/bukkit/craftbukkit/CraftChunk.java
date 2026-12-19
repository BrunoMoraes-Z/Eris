// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.mc1211.paper.ErisChunk;
import dev.brms.eris.mc1211.paper.ErisServer;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * The {@code Chunk} of a server with the CraftBukkit facade (ADR-012). Paper 1.21.1 has {@code
 * ChunkAccess getHandle(ChunkStatus)} (verified with {@code javap}); here the status is ignored
 * because a bridge chunk is a fully loaded one.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftChunk extends ErisChunk {

    public CraftChunk(ErisServer server, ChunkBridge bridge) {
        super(server, bridge);
    }

    /**
     * The live chunk.
     *
     * @throws IllegalStateException when the chunk is not loaded
     */
    public ChunkAccess getHandle(ChunkStatus status) {
        Object handle = bridge().nativeHandle();
        if (!(handle instanceof LevelChunk chunk)) {
            throw new IllegalStateException(
                    "Chunk " + getX() + "," + getZ() + " is not loaded");
        }
        return chunk;
    }
}
