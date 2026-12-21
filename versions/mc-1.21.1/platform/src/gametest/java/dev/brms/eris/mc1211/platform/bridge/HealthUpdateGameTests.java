// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** In-game tests of ADR-035 Amendment C: {@code PlayerBridge#sendHealthUpdate}. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HealthUpdateGameTests {

    private HealthUpdateGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-hu-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.moveTo(0, 100, 0);
        return player;
    }

    private static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** The health packets a mock player's connection was sent since the last call. */
    private static List<ClientboundSetHealthPacket> healthPackets(ServerPlayer player) {
        List<ClientboundSetHealthPacket> out = new ArrayList<>();
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        channel.runPendingTasks();
        channel.flush();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            if (packet instanceof ClientboundBundlePacket bundle) {
                for (Packet<?> sub : bundle.subPackets()) {
                    if (sub instanceof ClientboundSetHealthPacket e) {
                        out.add(e);
                    }
                }
            } else if (packet instanceof ClientboundSetHealthPacket e) {
                out.add(e);
            }
        }
        return out;
    }

    private static PlayerBridge wrapped(GameTestHelper helper, ServerPlayer player) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.player(player.getUUID()).orElseThrow();
    }

    @GameTest(template = "empty")
    public static void healthUpdateSendsOneUnclampedPacketAndKeepsState(GameTestHelper helper) {
        ServerPlayer target = mockPlayer(helper);
        ServerPlayer other = mockPlayer(helper);
        try {
            healthPackets(target);
            healthPackets(other);
            float health = target.getHealth();
            int food = target.getFoodData().getFoodLevel();
            float saturation = target.getFoodData().getSaturationLevel();

            // Out-of-range values on purpose: nothing may be clamped or validated.
            wrapped(helper, target).sendHealthUpdate(123.456789012345, 99, -7.5f);

            List<ClientboundSetHealthPacket> got = healthPackets(target);
            require(helper, got.size() == 1, "one packet, got " + got.size());
            ClientboundSetHealthPacket p = got.get(0);
            require(helper, p.getHealth() == (float) 123.456789012345, "health " + p.getHealth());
            require(helper, p.getFood() == 99, "food " + p.getFood());
            require(helper, p.getSaturation() == -7.5f, "saturation " + p.getSaturation());
            require(helper, healthPackets(other).isEmpty(), "the other player gets nothing");
            require(helper, target.getHealth() == health, "health state unchanged");
            require(helper, target.getFoodData().getFoodLevel() == food, "food state unchanged");
            require(
                    helper,
                    target.getFoodData().getSaturationLevel() == saturation,
                    "saturation state unchanged");
        } finally {
            removePlayer(helper, target);
            removePlayer(helper, other);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void healthUpdateRefusesToRunOffTheServerThread(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        try {
            PlayerBridge view = wrapped(helper, player);
            healthPackets(player);
            AtomicReference<Throwable> thrown = new AtomicReference<>();
            Thread thread =
                    new Thread(
                            () -> {
                                try {
                                    view.sendHealthUpdate(10, 10, 1f);
                                } catch (Throwable t) {
                                    thrown.set(t);
                                }
                            },
                            "eris-hu-offthread");
            thread.start();
            thread.join(10_000);
            require(
                    helper,
                    thrown.get() instanceof IllegalStateException,
                    "off-thread: " + thrown.get());
            require(helper, healthPackets(player).isEmpty(), "no packet was sent");
        } catch (InterruptedException e) {
            helper.fail("interrupted");
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }
}
