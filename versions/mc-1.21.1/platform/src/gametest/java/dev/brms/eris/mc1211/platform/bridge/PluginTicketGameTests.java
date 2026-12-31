// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ChunkCoord;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.bridge.WorldCreation;
import dev.brms.eris.bridge.WorldEnvironment;
import dev.brms.eris.bridge.WorldRequest;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.world.RuntimeLevel;
import dev.brms.eris.mc1211.platform.world.RuntimeLevels;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The chunk tickets of plugins (ADR-066 Amendment A), in chunks far from every other test. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PluginTicketGameTests {

    private static final String BATCH = "plugin_tickets";

    private PluginTicketGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static McWorld overworld(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return (McWorld) bridge.worlds().byKey("minecraft:overworld").orElseThrow();
    }

    private static ServerLevel level(GameTestHelper helper) {
        return helper.getLevel().getServer().getLevel(Level.OVERWORLD);
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aTicketLoadsTheChunkAndItUnloadsAfterTheLastOwner(GameTestHelper helper) {
        McWorld world = overworld(helper);
        ServerLevel level = level(helper);
        require(helper, !level.getChunkSource().hasChunk(2600, 2600), "loaded before");
        require(helper, world.addPluginTicket(2600, 2600, "alpha"), "new");
        require(helper, level.getChunkSource().hasChunk(2600, 2600), "not loaded on return");
        require(helper, !world.addPluginTicket(2600, 2600, "alpha"), "twice");
        require(helper, world.addPluginTicket(2600, 2600, "beta"), "second owner");
        require(
                helper,
                world.pluginTicketOwners(2600, 2600).equals(List.of("alpha", "beta")),
                "owners " + world.pluginTicketOwners(2600, 2600));
        require(helper, world.pluginTicketOwners(2601, 2600).isEmpty(), "a neighbour");
        require(
                helper,
                world.pluginTickets().get("beta").equals(List.of(new ChunkCoord(2600, 2600))),
                "map " + world.pluginTickets());
        require(helper, world.removePluginTicket(2600, 2600, "alpha"), "removed");
        require(helper, !world.removePluginTicket(2600, 2600, "alpha"), "removed twice");
        require(helper, world.pluginTicketRecord().keepsTicking(), "beta still holds");
        // Entity ticking waits for the neighbours, which generate off the server thread, and the
        // GameTest server does not pace its ticks: a delay in ticks is no time for them.
        for (int x = 2598; x <= 2602; x++) {
            for (int z = 2598; z <= 2602; z++) {
                level.getChunk(x, z);
            }
        }
        helper.runAfterDelay(
                100,
                () -> {
                    require(
                            helper,
                            level.getChunkSource().hasChunk(2600, 2600),
                            "unloaded under the second owner");
                    require(
                            helper,
                            level.isPositionEntityTicking(
                                    new ChunkPos(2600, 2600).getWorldPosition()),
                            "not entity ticking");
                    world.removePluginTickets("beta");
                    require(helper, world.pluginTickets().isEmpty(), "left");
                    require(helper, !world.pluginTicketRecord().keepsTicking(), "a listener left");
                    helper.succeedWhen(() ->
                            require(
                                    helper,
                                    !level.getChunkSource().hasChunk(2600, 2600),
                                    "still loaded"));
                });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    public static void aForcedChunkAndATicketDoNotRemoveEachOther(GameTestHelper helper) {
        McWorld world = overworld(helper);
        ServerLevel level = level(helper);
        world.addPluginTicket(2700, 2700, "alpha");
        require(helper, world.forcedChunks().stream().noneMatch(c -> c.x() == 2700), "saved mark");
        require(helper, world.setChunkForced(2700, 2700, true), "marked");
        world.removePluginTickets("alpha");
        require(helper, level.getForcedChunks().contains(ChunkPos.asLong(2700, 2700)), "mark gone");
        world.addPluginTicket(2700, 2700, "alpha");
        require(helper, world.setChunkForced(2700, 2700, false), "unmarked");
        require(
                helper,
                world.pluginTicketOwners(2700, 2700).equals(List.of("alpha")),
                "ticket gone");
        helper.runAfterDelay(
                40,
                () -> {
                    require(helper, level.getChunkSource().hasChunk(2700, 2700), "unloaded");
                    world.removePluginTickets("alpha");
                    helper.succeed();
                });
    }

    /**
     * A world of its own, so that no player and no forced chunk keeps it ticking: with a ticket an
     * entity still ticks after 400 ticks, without one the game stops it after 300.
     */
    @GameTest(template = "empty", batch = "plugin_tickets_idle", timeoutTicks = 1500)
    public static void anEmptyWorldKeepsTickingOnlyWithATicket(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ErisGameBridge bridge = new ErisGameBridge(server, System.getLogger("eris-test"));
        Path container = temporary();
        ErisWorldLifecycle lifecycle =
                new ErisWorldLifecycle(
                        server, bridge.mcWorlds(), bridge.worldHooksImpl(), container, () -> true);
        WorldCreation created =
                lifecycle.create(
                        new WorldRequest(
                                "ticket_idle",
                                "minecraft:ticket_idle",
                                WorldEnvironment.NORMAL,
                                1L,
                                WorldRequest.Terrain.FLAT,
                                "",
                                false,
                                false,
                                true));
        require(helper, created instanceof WorldCreation.Ready, created.toString());
        WorldBridge world = ((WorldCreation.Ready) created).world();
        ServerLevel level = bridge.mcWorlds().find(world.key()).orElseThrow().levelOrNull();
        require(helper, world.addPluginTicket(40, 40, "alpha"), "ticket");
        ArmorStand held = stand(level, new BlockPos(648, 70, 648));
        int[] ticks = new int[1];
        helper.runAfterDelay(400, () -> ticks[0] = held.tickCount);
        helper.runAfterDelay(
                440,
                () -> {
                    require(helper, held.tickCount >= ticks[0] + 39, "stopped: " + held.tickCount);
                    world.removePluginTickets("alpha");
                    ArmorStand idle = stand(level, level.getSharedSpawnPos().above());
                    helper.runAfterDelay(400, () -> ticks[0] = idle.tickCount);
                    helper.runAfterDelay(
                            440,
                            () -> {
                                require(helper, ticks[0] > 0, "never ticked");
                                require(
                                        helper,
                                        idle.tickCount == ticks[0],
                                        "still ticking without a ticket");
                                RuntimeLevels.discard(server, (RuntimeLevel) level, true);
                                bridge.close();
                                delete(container);
                                helper.succeed();
                            });
                });
    }

    private static ArmorStand stand(ServerLevel level, BlockPos at) {
        ArmorStand stand = EntityType.ARMOR_STAND.create(level);
        stand.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        stand.setNoGravity(true);
        level.addFreshEntity(stand);
        return stand;
    }

    private static Path temporary() {
        try {
            return Files.createTempDirectory("eris-tickets");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void delete(Path root) {
        try (var paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
