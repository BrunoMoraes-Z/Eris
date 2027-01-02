// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import java.util.Set;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.network.ServerPlayerConnection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * ADR-071 I4: the tracker of one entity, to send its pairing data again to a client that already
 * removed it on a use the server refused. Read only.
 */
@Mixin(value = ChunkMap.TrackedEntity.class, priority = ProtectionMixinPriority.VALUE)
public interface TrackedEntityAccess {

    @Accessor("serverEntity")
    ServerEntity eris$serverEntity();

    @Accessor("seenBy")
    Set<ServerPlayerConnection> eris$seenBy();
}
