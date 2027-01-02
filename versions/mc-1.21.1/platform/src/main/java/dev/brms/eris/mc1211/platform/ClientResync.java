// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.mc1211.platform.mixin.TrackedEntityAccess;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.bundle.PacketAndPayloadAcceptor;

/** What a client is told again after a plugin refused something it had predicted. */
public final class ClientResync {

    private ClientResync() {}

    /** Sends {@code player} its inventory and, if it sees it, all of {@code entity} again. */
    public static void entityAndInventory(ServerPlayer player, Entity entity) {
        try {
            send(player, entity);
        } catch (RuntimeException e) {
            // The refusal stands even if the client cannot be told (a mod's menu or entity).
            System.getLogger("eris")
                    .log(System.Logger.Level.WARNING, "Could not resend an entity: " + e);
        }
    }

    private static void send(ServerPlayer player, Entity entity) {
        if (player.connection == null) {
            return;
        }
        player.containerMenu.sendAllDataToRemote();
        if (entity.isRemoved() || !(entity.level() instanceof ServerLevel level)) {
            return;
        }
        Object tracked = level.getChunkSource().chunkMap.entityMap.get(entity.getId());
        if (!(tracked instanceof TrackedEntityAccess access)
                || !access.eris$seenBy().contains(player.connection)) {
            return;
        }
        List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>();
        access.eris$serverEntity()
                .sendPairingData(player, new PacketAndPayloadAcceptor<>(packets::add));
        player.connection.send(new ClientboundBundlePacket(packets));
    }
}
