// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModBlocks;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerXpEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The world writes, power reads, experience and world folder of ADR-055 against the game. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorldWritesGameTests {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";

    private WorldWritesGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static WorldBridge world(GameTestHelper helper, String key) {
        return bridge(helper).worlds().byKey(key).orElseThrow();
    }

    /** Loads a chunk far from the tests and holds it until {@link #release}. */
    private static LevelChunk hold(GameTestHelper helper, int chunkX, int chunkZ) {
        ServerLevel level = helper.getLevel().getServer().getLevel(Level.OVERWORLD);
        level.setChunkForced(chunkX, chunkZ, true);
        return level.getChunk(chunkX, chunkZ);
    }

    private static void release(GameTestHelper helper, int chunkX, int chunkZ) {
        helper.getLevel()
                .getServer()
                .getLevel(Level.OVERWORLD)
                .setChunkForced(chunkX, chunkZ, false);
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-w-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    @GameTest(template = "empty")
    public static void oneBiomeCellIsWrittenAndItsNeighboursAreNot(GameTestHelper helper) {
        int chunkX = -3100;
        int chunkZ = -3200;
        LevelChunk chunk = hold(helper, chunkX, chunkZ);
        WorldBridge world = world(helper, OVERWORLD);
        // A cell inside a section that is not the lowest one, at negative coordinates.
        int x = (chunkX << 4) + 5;
        int y = 70;
        int z = (chunkZ << 4) + 9;
        int[][] near = {
            {x - 4, y, z}, {x + 4, y, z}, {x, y - 4, z}, {x, y + 4, z}, {x, y, z - 4}, {x, y, z + 4}
        };
        // The test world is kept between runs: start from a biome of our own.
        world.setBiome(x, y, z, "minecraft:plains");
        world.setBiome(x, world.maxHeight() - 1, z, "minecraft:plains");
        String[] before = new String[near.length];
        for (int i = 0; i < near.length; i++) {
            before[i] = world.biome(near[i][0], near[i][1], near[i][2]);
        }
        chunk.setUnsaved(false);
        require(helper, world.setBiome(x, y, z, "erismod:glow"), "the cell changes");
        require(helper, chunk.isUnsaved(), "the chunk is saved");
        require(helper, world.biome(x, y, z).equals("erismod:glow"), "the mod biome is stored");
        for (int i = 0; i < near.length; i++) {
            require(
                    helper,
                    world.biome(near[i][0], near[i][1], near[i][2]).equals(before[i]),
                    "a neighbour changed: " + i);
        }
        chunk.setUnsaved(false);
        require(helper, !world.setBiome(x, y, z, "erismod:glow"), "nothing to change");
        require(helper, !chunk.isUnsaved(), "an unchanged chunk is not marked");
        require(helper, world.setBiome(x, 10_000, z, "erismod:glow"), "Y is clamped to the top");
        require(
                helper,
                world.biome(x, world.maxHeight() - 1, z).equals("erismod:glow"),
                "the top cell");
        for (String key : List.of("erismod:nothing", "Not A Key")) {
            try {
                world.setBiome(x, y, z, key);
                helper.fail("an unknown biome is refused: " + key);
            } catch (IllegalArgumentException expected) {
                // as the contract says
            }
        }
        release(helper, chunkX, chunkZ);
        require(
                helper,
                !world.setBiome(5_000_000, 70, 5_000_000, "erismod:glow"),
                "an unloaded chunk is left alone");
        require(helper, !world.isChunkLoaded(5_000_000 >> 4, 5_000_000 >> 4), "and not loaded");
        helper.succeed();
    }

    /** The chunk packets for {@code pos} on the wire, bundled ones included. */
    private static long chunkPackets(EmbeddedChannel channel, ChunkPos pos) {
        long found = 0;
        for (Object message : channel.outboundMessages()) {
            Iterable<?> packets =
                    message instanceof ClientboundBundlePacket bundle
                            ? bundle.subPackets()
                            : List.of(message);
            for (Object packet : packets) {
                if (packet instanceof ClientboundLevelChunkWithLightPacket chunk
                        && chunk.getX() == pos.x
                        && chunk.getZ() == pos.z) {
                    found++;
                }
            }
        }
        return found;
    }

    @GameTest(template = "empty")
    public static void aRefreshSendsTheChunkToWhoHasItAgain(GameTestHelper helper) {
        WorldBridge world = world(helper, helper.getLevel().dimension().location().toString());
        require(helper, !world.refreshChunk(312_500, 312_500), "an unloaded chunk");
        ServerPlayer player = mockPlayer(helper);
        BlockPos at = helper.absolutePos(new BlockPos(0, 1, 0));
        player.teleportTo(helper.getLevel(), at.getX(), at.getY(), at.getZ(), 0, 0);
        helper.getLevel().getChunkSource().move(player);
        ChunkPos pos = new ChunkPos(at);
        // The mock connection acknowledges no batch: take the chunk out of the pending ones.
        player.connection.chunkSender.dropChunk(player, pos);
        AtomicInteger sent = new AtomicInteger();
        Consumer<ChunkWatchEvent.Sent> listener =
                event -> {
                    if (event.getPlayer() == player && event.getPos().equals(pos)) {
                        sent.incrementAndGet();
                    }
                };
        NeoForge.EVENT_BUS.addListener(listener);
        var channel = (EmbeddedChannel) player.connection.getConnection().channel();
        channel.runPendingTasks();
        channel.outboundMessages().clear();
        try {
            require(helper, world.refreshChunk(pos.x, pos.z), "a loaded chunk");
            require(helper, sent.get() == 1, "sent once, not " + sent.get());
            channel.runPendingTasks();
            long packets = chunkPackets(channel, pos);
            require(helper, packets == 1, "one chunk packet, not " + packets);
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void powerIsReadFromTheGameAndFromModBlocks(GameTestHelper helper) {
        int chunkX = -3300;
        int chunkZ = -3400;
        hold(helper, chunkX, chunkZ);
        ServerLevel level = helper.getLevel().getServer().getLevel(Level.OVERWORLD);
        WorldBridge world = world(helper, OVERWORLD);
        BlockPos base = new BlockPos((chunkX << 4) + 2, 120, (chunkZ << 4) + 2);
        BlockState stone = Blocks.STONE.defaultBlockState();

        // A floor lever powers the block it stands on strongly.
        level.setBlock(base, stone, 3);
        level.setBlock(
                base.above(),
                Blocks.LEVER
                        .defaultBlockState()
                        .setValue(LeverBlock.FACE, AttachFace.FLOOR)
                        .setValue(LeverBlock.POWERED, true),
                3);
        require(helper, world.directSignalTo(base.getX(), base.getY(), base.getZ()) == 15, "lever");
        require(
                helper,
                world.signal(base.getX(), base.getY(), base.getZ(), BlockSide.EAST) == 15,
                "a powered solid block gives its strong power");
        require(
                helper,
                world.hasNeighborSignal(base.getX() + 1, base.getY(), base.getZ()),
                "beside the powered block");

        // Wire next to a redstone block: it powers the block below, never the one above.
        BlockPos source = base.offset(6, 0, 0);
        BlockPos wire = source.east();
        level.setBlock(wire.below(), stone, 3);
        level.setBlock(source, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        level.setBlock(wire, Blocks.REDSTONE_WIRE.defaultBlockState(), 3);
        String state = world.blockState(wire.getX(), wire.getY(), wire.getZ());
        require(helper, state.contains("power=15"), "wire state " + state);
        require(
                helper,
                world.signal(wire.getX(), wire.getY(), wire.getZ(), BlockSide.UP) == 15,
                "towards the block below");
        require(
                helper,
                world.signal(wire.getX(), wire.getY(), wire.getZ(), BlockSide.DOWN) == 0,
                "towards the block above");

        BlockPos repeater = base.offset(0, 0, 6);
        level.setBlock(repeater.below(), stone, 3);
        level.setBlock(
                repeater,
                Blocks.REPEATER.defaultBlockState().setValue(RepeaterBlock.POWERED, true),
                2 | 16);
        var facing =
                level.getBlockState(repeater)
                        .getValue(
                                net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING);
        BlockSide out = BlockSide.values()[facing.get3DDataValue()];
        BlockSide back = BlockSide.values()[facing.getOpposite().get3DDataValue()];
        require(
                helper,
                world.signal(repeater.getX(), repeater.getY(), repeater.getZ(), out) == 15,
                "repeater output");
        require(
                helper,
                world.signal(repeater.getX(), repeater.getY(), repeater.getZ(), back) == 0,
                "repeater input side");

        BlockPos mod = base.offset(6, 0, 6);
        level.setBlock(mod, TestModBlocks.EMITTER.defaultBlockState(), 3);
        require(
                helper,
                world.signal(mod.getX(), mod.getY(), mod.getZ(), BlockSide.EAST) == 9,
                "the mod's getSignal");
        require(
                helper,
                world.signal(mod.getX(), mod.getY(), mod.getZ(), BlockSide.WEST) == 0,
                "the mod's other side");
        require(
                helper,
                world.hasNeighborSignal(mod.getX() - 1, mod.getY(), mod.getZ()),
                "west of the mod block");
        require(
                helper,
                !world.hasNeighborSignal(mod.getX() + 1, mod.getY(), mod.getZ()),
                "east of the mod block");

        for (BlockPos pos : List.of(base.above(), wire, source, repeater, mod)) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        release(helper, chunkX, chunkZ);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void gameRulesAreOneSharedSetWithCallbacksAndRanges(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        WorldBridge overworld = world(helper, OVERWORLD);
        WorldBridge nether = world(helper, NETHER);
        GameRules rules = server.getGameRules();
        String mod = TestModBlocks.MOD_RULE.getId();
        try {
            int changes = TestModBlocks.RULE_CHANGES.get();
            require(helper, nether.setGameRule(mod, "7"), "a mod's rule, set on the nether");
            require(helper, TestModBlocks.RULE_CHANGES.get() == changes + 1, "the callback ran");
            require(
                    helper,
                    overworld.gameRule(mod).orElseThrow().equals("7"),
                    "shows in the overworld");
            require(helper, !overworld.setGameRule(mod, "seven"), "text is refused");
            require(helper, !overworld.setGameRule(mod, "7x"), "trailing text is refused");
            require(helper, overworld.gameRule(mod).orElseThrow().equals("7"), "unchanged");
            String radius = overworld.gameRule("spawnChunkRadius").orElseThrow();
            require(helper, !overworld.setGameRule("spawnChunkRadius", "100"), "out of range");
            require(helper, !overworld.setGameRule("spawnChunkRadius", "-1"), "below the range");
            require(
                    helper,
                    overworld.gameRule("spawnChunkRadius").orElseThrow().equals(radius),
                    "the range holds");
            require(helper, !overworld.setGameRule("noSuchRule", "1"), "unknown rule");
            String messages = overworld.gameRule("announceAdvancements").orElseThrow();
            require(helper, overworld.setGameRule("announceAdvancements", "yes"), "boolean");
            require(
                    helper,
                    overworld.gameRule("announceAdvancements").orElseThrow().equals("false"),
                    "anything but true is false");
            overworld.setGameRule("announceAdvancements", messages);
        } finally {
            rules.getRule(TestModBlocks.MOD_RULE).set(1, server);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void experienceUsesTheGameAndItsEvents(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        try {
            PlayerBridge wrapped = bridge(helper).player(player.getUUID()).orElseThrow();
            wrapped.giveExperience(100);
            require(helper, player.experienceLevel > 0, "level up");
            require(helper, player.totalExperience == 100, "total " + player.totalExperience);
            wrapped.giveExperience(-40);
            require(helper, player.totalExperience == 60, "taken back " + player.totalExperience);
            Consumer<PlayerXpEvent.XpChange> veto =
                    event -> {
                        if (event.getEntity() == player) {
                            event.setCanceled(true);
                        }
                    };
            NeoForge.EVENT_BUS.addListener(veto);
            try {
                wrapped.giveExperience(50);
                require(helper, player.totalExperience == 60, "a mod refused it");
            } finally {
                NeoForge.EVENT_BUS.unregister(veto);
            }

            require(helper, wrapped.applyMending(10) == 10, "nothing to repair");
            var mending =
                    helper.getLevel()
                            .registryAccess()
                            .registryOrThrow(Registries.ENCHANTMENT)
                            .getHolderOrThrow(Enchantments.MENDING);
            ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
            pickaxe.enchant(mending, 1);
            player.setItemInHand(InteractionHand.MAIN_HAND, pickaxe);
            require(helper, wrapped.applyMending(10) == 10, "an undamaged item");
            pickaxe.setDamageValue(6);
            // Two durability for a point: 6 damage takes 3 of the 10 points.
            int left = wrapped.applyMending(10);
            require(helper, left == 7, "left over " + left);
            require(helper, pickaxe.getDamageValue() == 0, "repaired");
            pickaxe.setDamageValue(30);
            require(helper, wrapped.applyMending(10) == 0, "all used");
            require(helper, pickaxe.getDamageValue() == 10, "20 durability repaired");
            require(helper, wrapped.applyMending(-5) == -5, "negative points repair nothing");
            require(helper, pickaxe.getDamageValue() == 10, "and damage nothing");
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theWorldFolderIsTheOneInsideTheLiveLevel(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var levelDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        require(helper, world(helper, OVERWORLD).folder().equals(levelDir), "overworld");
        require(
                helper,
                world(helper, NETHER).folder().equals(levelDir.resolve("DIM-1")),
                "nether " + world(helper, NETHER).folder());
        // A nested level-name: the folder comes from the level folder, whatever lies next to it.
        var nested = levelDir.resolve("worlds").resolve("main");
        require(
                helper,
                McWorldWrites.folderOf(Level.OVERWORLD, nested).equals(nested),
                "nested overworld");
        require(
                helper,
                McWorldWrites.folderOf(Level.END, nested).equals(nested.resolve("DIM1")),
                "nested end");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theNewWritesAndReadsAreRefusedOffTheServerThread(GameTestHelper helper) {
        WorldBridge world = world(helper, OVERWORLD);
        ServerPlayer player = mockPlayer(helper);
        try {
            PlayerBridge wrapped = bridge(helper).player(player.getUUID()).orElseThrow();
            List<Runnable> calls =
                    List.of(
                            () -> world.setBiome(0, 64, 0, "minecraft:plains"),
                            () -> world.refreshChunk(0, 0),
                            () -> world.setGameRule("doDaylightCycle", "true"),
                            () -> world.signal(0, 64, 0, BlockSide.UP),
                            () -> world.directSignalTo(0, 64, 0),
                            () -> world.hasNeighborSignal(0, 64, 0),
                            () -> wrapped.giveExperience(1),
                            () -> wrapped.applyMending(1));
            AtomicReference<String> wrong = new AtomicReference<>();
            Thread thread =
                    new Thread(
                            () -> {
                                for (int i = 0; i < calls.size(); i++) {
                                    try {
                                        calls.get(i).run();
                                        wrong.set("call " + i + " was accepted");
                                    } catch (IllegalStateException expected) {
                                        // Asynchronous ...!
                                    } catch (RuntimeException | Error other) {
                                        wrong.set("call " + i + ": " + other);
                                    }
                                }
                                // The folder is answered on any thread.
                                world.folder();
                            },
                            "eris-test-offthread");
            thread.start();
            try {
                thread.join(10_000);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            require(helper, !thread.isAlive() && wrong.get() == null, String.valueOf(wrong.get()));
        } finally {
            removePlayer(helper, player);
        }
        helper.succeed();
    }
}
