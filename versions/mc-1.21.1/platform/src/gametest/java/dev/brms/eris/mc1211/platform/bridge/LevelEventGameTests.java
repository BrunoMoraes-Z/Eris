// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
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
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of ADR-022 Amendment C: level event packets, the glide and swim flags, the spawn
 * protection radius and the raw registry ids. Packets are captured from the embedded channel of a
 * mock player's connection.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LevelEventGameTests {

    private static final String OVERWORLD = "minecraft:overworld";

    private LevelEventGameTests() {}

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper, double x, double y, double z) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-le-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.moveTo(x, y, z);
        return player;
    }

    private static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** The level event packets a mock player's connection was sent since the last call. */
    private static List<ClientboundLevelEventPacket> events(ServerPlayer player) {
        List<ClientboundLevelEventPacket> out = new ArrayList<>();
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        channel.runPendingTasks();
        channel.flush();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            if (packet instanceof ClientboundBundlePacket bundle) {
                for (Packet<?> sub : bundle.subPackets()) {
                    if (sub instanceof ClientboundLevelEventPacket e) {
                        out.add(e);
                    }
                }
            } else if (packet instanceof ClientboundLevelEventPacket e) {
                out.add(e);
            }
        }
        return out;
    }

    private static PlayerBridge wrapped(GameTestHelper helper, ServerPlayer player) {
        return bridge(helper).player(player.getUUID()).orElseThrow();
    }

    @GameTest(template = "empty")
    public static void playerLevelEventSendsOnePacketToThatPlayerOnly(GameTestHelper helper) {
        ServerPlayer target = mockPlayer(helper, 0, 100, 0);
        ServerPlayer other = mockPlayer(helper, 0, 100, 0);
        try {
            events(target);
            events(other);
            wrapped(helper, target)
                    .playLevelEvent(
                            new LocationRecord(OVERWORLD, 10.7, 64.2, -3.5, 0, 0), 2001, 77);
            List<ClientboundLevelEventPacket> got = events(target);
            require(helper, got.size() == 1, "one packet, got " + got.size());
            ClientboundLevelEventPacket p = got.get(0);
            require(helper, p.getType() == 2001, "event id " + p.getType());
            require(helper, p.getData() == 77, "data " + p.getData());
            require(helper, !p.isGlobalEvent(), "not global");
            require(
                    helper,
                    p.getPos().getX() == 10 && p.getPos().getY() == 64 && p.getPos().getZ() == -4,
                    "block position " + p.getPos());
            require(helper, events(other).isEmpty(), "the other player gets nothing");
        } finally {
            removePlayer(helper, target);
            removePlayer(helper, other);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void worldLevelEventFiltersPlayersByRadius(GameTestHelper helper) {
        ServerPlayer near = mockPlayer(helper, 5, 100, 0);
        ServerPlayer edge = mockPlayer(helper, 10, 100, 0);
        ServerPlayer far = mockPlayer(helper, 11, 100, 0);
        try {
            events(near);
            events(edge);
            events(far);
            var world = bridge(helper).worlds().byKey(OVERWORLD).orElseThrow();
            world.playLevelEvent(new LocationRecord(OVERWORLD, 0, 100, 0, 0, 0), 1010, 3, 10);
            require(helper, events(near).size() == 1, "inside the radius");
            List<ClientboundLevelEventPacket> onEdge = events(edge);
            require(helper, onEdge.size() == 1, "exactly on the radius is included");
            require(
                    helper,
                    onEdge.get(0).getType() == 1010 && onEdge.get(0).getData() == 3,
                    "packet content");
            require(helper, events(far).isEmpty(), "outside the radius");
        } finally {
            removePlayer(helper, near);
            removePlayer(helper, edge);
            removePlayer(helper, far);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void glideAndSwimFlagsRoundTrip(GameTestHelper helper) {
        require(
                helper,
                dev.brms.eris.mc1211.platform.MixinAudit.isApplied("EntityAccess"),
                "EntityAccess applied");
        ServerPlayer player = mockPlayer(helper, 0, 100, 0);
        try {
            LivingEntityBridge living = wrapped(helper, player);
            require(helper, !living.isGliding() && !living.isSwimming(), "both start false");
            living.setGliding(true);
            require(helper, living.isGliding() && player.isFallFlying(), "gliding is flag 7");
            living.setGliding(false);
            require(helper, !living.isGliding() && !player.isFallFlying(), "gliding cleared");
            living.setSwimming(true);
            require(helper, living.isSwimming() && player.isSwimming(), "swimming set");
            living.setSwimming(false);
            require(helper, !living.isSwimming() && !player.isSwimming(), "swimming cleared");
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void offThreadStateSettersThrow(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper, 0, 100, 0);
        try {
            LivingEntityBridge living = wrapped(helper, player);
            AtomicReference<Throwable> glide = new AtomicReference<>();
            AtomicReference<Throwable> swim = new AtomicReference<>();
            Thread thread =
                    new Thread(
                            () -> {
                                try {
                                    living.setGliding(true);
                                } catch (Throwable t) {
                                    glide.set(t);
                                }
                                try {
                                    living.setSwimming(true);
                                } catch (Throwable t) {
                                    swim.set(t);
                                }
                            },
                            "eris-le-offthread");
            thread.start();
            thread.join(10_000);
            require(helper, glide.get() instanceof IllegalStateException, "gliding: " + glide);
            require(helper, swim.get() instanceof IllegalStateException, "swimming: " + swim);
            require(helper, !player.isFallFlying() && !player.isSwimming(), "no state changed");
        } catch (InterruptedException e) {
            helper.fail("interrupted");
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void spawnProtectionRadiusIsReadLive(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        int radius = bridge(helper).serverInfo().spawnProtectionRadius();
        require(
                helper,
                radius == server.getSpawnProtectionRadius(),
                "radius " + radius + " vs " + server.getSpawnProtectionRadius());
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void rawIdsMatchTheGameRegistries(GameTestHelper helper) {
        var blocks = bridge(helper).blocks();
        var items = bridge(helper).items();
        var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        require(
                helper,
                blocks.stateRawId("minecraft:stone")
                        == net.minecraft.world.level.block.Block.getId(stone),
                "stone state id");
        var log =
                net.minecraft.world.level.block.Blocks.OAK_LOG
                        .defaultBlockState()
                        .setValue(
                                net.minecraft.world.level.block.RotatedPillarBlock.AXIS,
                                net.minecraft.core.Direction.Axis.X);
        require(
                helper,
                blocks.stateRawId("oak_log[axis=x]")
                        == net.minecraft.world.level.block.Block.getId(log),
                "property state id");
        require(helper, blocks.stateRawId("minecraft:nothing") == -1, "unknown block");
        require(helper, blocks.stateRawId("not a state[") == -1, "bad text");
        require(
                helper,
                items.itemRawId("minecraft:diamond")
                        == net.minecraft.core.registries.BuiltInRegistries.ITEM.getId(
                                net.minecraft.world.item.Items.DIAMOND),
                "diamond id");
        require(helper, items.itemRawId("minecraft:nothing") == -1, "unknown item");
        require(helper, items.itemRawId("Bad Key") == -1, "malformed key");
        // Safe off the server thread.
        AtomicReference<Integer> off = new AtomicReference<>();
        Thread thread =
                new Thread(
                        () ->
                                off.set(
                                        blocks.stateRawId("minecraft:stone")
                                                + items.itemRawId("minecraft:diamond")),
                        "eris-le-ids");
        thread.start();
        try {
            thread.join(10_000);
        } catch (InterruptedException e) {
            helper.fail("interrupted");
        }
        require(helper, off.get() != null && off.get() > 0, "off-thread read");
        helper.succeed();
    }
}
