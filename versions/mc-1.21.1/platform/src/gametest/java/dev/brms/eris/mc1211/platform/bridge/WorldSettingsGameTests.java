// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.LevelPvpOverride;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The world settings of ADR-058 T1 against the game. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorldSettingsGameTests {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";

    private WorldSettingsGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static WorldBridge world(GameTestHelper helper, String key) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.worlds().byKey(key).orElseThrow();
    }

    private static ServerPlayer player(ServerLevel level) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-s-" + id.toString().substring(0, 8)), false);
        return new ServerPlayer(
                level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
    }

    @GameTest(template = "empty")
    public static void pvpIsSetPerDimension(GameTestHelper helper) {
        require(helper, MixinAudit.isApplied("ServerPlayerPvpMixin"), "ServerPlayerPvpMixin");
        require(helper, MixinAudit.isApplied("ServerLevelPvpMixin"), "ServerLevelPvpMixin");
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        ServerLevel nether = server.getLevel(Level.NETHER);
        WorldBridge netherWorld = world(helper, NETHER);
        WorldBridge overworldWorld = world(helper, OVERWORLD);
        ServerPlayer a = player(overworld);
        ServerPlayer b = player(overworld);
        ServerPlayer c = player(nether);
        ServerPlayer d = player(nether);
        boolean rule = server.isPvpAllowed();
        try {
            // Unset, the server's rule decides, both ways.
            for (boolean value : new boolean[] {true, false}) {
                server.setPvpAllowed(value);
                require(helper, a.canHarmPlayer(b) == value, "overworld follows the rule " + value);
                require(helper, c.canHarmPlayer(d) == value, "nether follows the rule " + value);
                require(helper, netherWorld.pvpAllowed() == value, "read follows the rule");
            }
            server.setPvpAllowed(true);
            netherWorld.setPvpAllowed(false);
            require(helper, !c.canHarmPlayer(d), "refused in the nether");
            require(helper, a.canHarmPlayer(b), "allowed in the overworld");
            require(helper, !netherWorld.pvpAllowed() && overworldWorld.pvpAllowed(), "reads");
            server.setPvpAllowed(false);
            netherWorld.setPvpAllowed(true);
            require(helper, c.canHarmPlayer(d), "allowed over a server that refuses");
            require(helper, !a.canHarmPlayer(b), "the overworld still follows the server");
        } finally {
            server.setPvpAllowed(rule);
            ((LevelPvpOverride) nether).eris$pvpOverride(null);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void onlyTheOverworldSetsTheDifficulty(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        WorldBridge overworld = world(helper, OVERWORLD);
        WorldBridge nether = world(helper, NETHER);
        Difficulty before = server.getWorldData().getDifficulty();
        try {
            WorldBridge.Difficulty current = WorldBridge.Difficulty.valueOf(before.name());
            WorldBridge.Difficulty other =
                    current == WorldBridge.Difficulty.HARD
                            ? WorldBridge.Difficulty.NORMAL
                            : WorldBridge.Difficulty.HARD;
            require(helper, nether.difficulty() == current, "read");
            require(helper, nether.setDifficulty(current), "the current value is no change");
            require(helper, !nether.setDifficulty(other), "the nether is refused");
            require(helper, server.getWorldData().getDifficulty() == before, "unchanged");
            require(helper, overworld.setDifficulty(other), "the overworld is accepted");
            require(helper, nether.difficulty() == other, "one difficulty for all");
        } finally {
            server.setDifficulty(before, true);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void dimensionFactsAndRuleDefaults(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        WorldBridge overworld = world(helper, OVERWORLD);
        WorldBridge nether = world(helper, NETHER);
        require(helper, nether.coordinateScale() == 8.0, "nether scale");
        require(helper, overworld.coordinateScale() == 1.0, "overworld scale");
        require(helper, overworld.hasSkyLight() && !nether.hasSkyLight(), "sky light");
        require(helper, overworld.isFlat() == server.getLevel(Level.OVERWORLD).isFlat(), "flat");
        require(
                helper,
                overworld.generatesStructures()
                        == server.getWorldData().worldGenOptions().generateStructures(),
                "structures");
        GameRules.IntegerValue live = server.getGameRules().getRule(GameRules.RULE_RANDOMTICKING);
        int before = live.get();
        try {
            live.set(before + 7, server);
            require(
                    helper,
                    overworld.gameRuleDefault("randomTickSpeed").orElse("").equals("3"),
                    "the default, not the live value");
        } finally {
            live.set(before, server);
        }
        require(helper, overworld.gameRuleDefault("noSuchRule").isEmpty(), "unknown rule");
        helper.succeed();
    }

    /** A spawn set outside the overworld would keep chunks loaded and move every compass. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void theNetherRefusesASpawn(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel nether = server.getLevel(Level.NETHER);
        WorldBridge netherWorld = world(helper, NETHER);
        ChunkPos refused = new ChunkPos(2900, 2900);
        ChunkPos control = new ChunkPos(-2900, -2900);
        ServerPlayer player = player(helper.getLevel());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        server.getPlayerList()
                .placeNewPlayer(
                        connection,
                        player,
                        CommonListenerCookie.createInitial(player.getGameProfile(), false));
        try {
            channel.runPendingTasks();
            channel.outboundMessages().clear();
            require(
                    helper,
                    !netherWorld.setSpawn(
                            new LocationRecord(
                                    NETHER,
                                    refused.getMiddleBlockX(),
                                    70,
                                    refused.getMiddleBlockZ(),
                                    0,
                                    0)),
                    "refused");
            channel.runPendingTasks();
            require(helper, spawnPackets(channel) == 0, "no compass packet");
            // The control of the packet check: the overworld sends one.
            WorldBridge overworld = world(helper, OVERWORLD);
            LocationRecord old = overworld.spawn();
            require(
                    helper,
                    overworld.setSpawn(
                            new LocationRecord(OVERWORLD, old.x() + 1, old.y(), old.z(), 0, 0)),
                    "overworld accepted");
            channel.runPendingTasks();
            require(helper, spawnPackets(channel) == 1, "overworld compass packet");
            overworld.setSpawn(old);
        } finally {
            server.getPlayerList().remove(player);
        }
        // The control of the ticket check: a ticket makes the chunk known to the chunk map.
        nether.setChunkForced(control.x, control.z, true);
        helper.runAfterDelay(
                5,
                () -> {
                    boolean held =
                            !"null".equals(nether.getChunkSource().getChunkDebugData(control));
                    nether.setChunkForced(control.x, control.z, false);
                    require(helper, held, "control chunk is held");
                    require(
                            helper,
                            "null".equals(nether.getChunkSource().getChunkDebugData(refused)),
                            "a ticket keeps the refused spawn loaded");
                    helper.succeed();
                });
    }

    private static int spawnPackets(EmbeddedChannel channel) {
        int found = 0;
        for (Object message : channel.outboundMessages()) {
            if (message instanceof ClientboundSetDefaultSpawnPositionPacket) {
                found++;
            } else if (message instanceof ClientboundBundlePacket bundle) {
                for (var inner : bundle.subPackets()) {
                    if (inner instanceof ClientboundSetDefaultSpawnPositionPacket) {
                        found++;
                    }
                }
            }
        }
        channel.outboundMessages().clear();
        return found;
    }
}
