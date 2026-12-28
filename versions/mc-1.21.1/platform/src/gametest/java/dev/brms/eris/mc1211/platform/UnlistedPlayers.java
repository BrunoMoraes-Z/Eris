// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/**
 * A real {@code ServerPlayer} that is not in the player list, so a test does not disturb the ones
 * that look players up by name. Not a {@code FakePlayer}: that is a mod machine, for which no
 * permission provider is asked (ADR-040 section 6).
 */
public final class UnlistedPlayers {

    private UnlistedPlayers() {}

    public static ServerPlayer create(GameTestHelper helper, UUID id, String name) {
        MinecraftServer server = helper.getLevel().getServer();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(new GameProfile(id, name), false);
        ServerPlayer player =
                new ServerPlayer(
                        server,
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        // The constructor gives the player its connection; nothing registers it anywhere.
        new ServerGamePacketListenerImpl(server, connection, player, cookie);
        return player;
    }
}
