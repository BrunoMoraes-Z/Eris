// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockHit;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.Box3d;
import dev.brms.eris.bridge.ChunkCoord;
import dev.brms.eris.bridge.DimensionTraits;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.ParticleBurst;
import dev.brms.eris.bridge.ParticleData;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.RayFluids;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.DustColorTransitionOptions;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SculkChargeParticleOptions;
import net.minecraft.core.particles.ShriekParticleOption;
import net.minecraft.core.particles.VibrationParticleOption;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ForcedChunksSavedData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.IOUtilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The rays, particles, forced chunks, dimension facts and features of ADR-066 in the game. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorldBatchGameTests {

    private static final String OVERWORLD = "minecraft:overworld";

    private WorldBatchGameTests() {}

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

    private static ServerLevel level(GameTestHelper helper) {
        return helper.getLevel().getServer().getLevel(Level.OVERWORLD);
    }

    /** Loads a chunk far from the tests and holds it until {@link #release}. */
    private static void hold(GameTestHelper helper, int chunkX, int chunkZ) {
        level(helper).setChunkForced(chunkX, chunkZ, true);
        level(helper).getChunk(chunkX, chunkZ);
    }

    private static void release(GameTestHelper helper, int chunkX, int chunkZ) {
        level(helper).setChunkForced(chunkX, chunkZ, false);
    }

    private static void set(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    private static Vec3d middle(BlockPos pos) {
        return new Vec3d(pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5);
    }

    private static BlockCoord coord(BlockPos pos) {
        return new BlockCoord(pos.getX(), pos.getY(), pos.getZ());
    }

    @GameTest(template = "empty")
    public static void aRayMeetsGrassWaterAndWhatTheFilterAllows(GameTestHelper helper) {
        int chunkX = -3300;
        int chunkZ = -3400;
        hold(helper, chunkX, chunkZ);
        ServerLevel level = level(helper);
        BlockPos start = new BlockPos((chunkX << 4) + 1, 200, (chunkZ << 4) + 8);
        for (int i = 0; i < 12; i++) {
            set(level, start.east(i), Blocks.AIR.defaultBlockState());
        }
        BlockPos grass = start.east(2);
        BlockPos water = start.east(4);
        BlockPos stone = start.east(6);
        set(level, grass.below(), Blocks.DIRT.defaultBlockState());
        set(level, grass, Blocks.SHORT_GRASS.defaultBlockState());
        set(level, water, Blocks.WATER.defaultBlockState());
        set(level, stone, Blocks.STONE.defaultBlockState());
        WorldBridge world = world(helper, OVERWORLD);
        Vec3d from = middle(start);
        Vec3d to = middle(start.east(10));

        Optional<BlockHit> outline = world.rayTraceBlocks(from, to, RayFluids.NEVER, false, null);
        require(
                helper,
                outline.map(BlockHit::block).equals(Optional.of(coord(grass))),
                "the outline of grass counts: " + outline);
        BlockHit solid = world.rayTraceBlocks(from, to, RayFluids.NEVER, true, null).orElseThrow();
        require(helper, solid.block().equals(coord(stone)), "grass has no collision: " + solid);
        require(helper, solid.side() == BlockSide.WEST, "entered from the west: " + solid);
        require(
                helper,
                Math.abs(solid.position().x() - stone.getX()) < 1.0E-6,
                "the entry point: " + solid);
        BlockHit fluid =
                world.rayTraceBlocks(from, to, RayFluids.SOURCE_ONLY, true, null).orElseThrow();
        require(helper, fluid.block().equals(coord(water)), "a source stops it: " + fluid);

        List<BlockCoord> asked = new ArrayList<>();
        Optional<BlockHit> filtered =
                world.rayTraceBlocks(
                        from,
                        to,
                        RayFluids.NEVER,
                        false,
                        at -> {
                            asked.add(at);
                            return at.equals(coord(stone));
                        });
        require(
                helper,
                filtered.map(BlockHit::block).equals(Optional.of(coord(stone))),
                "only what the filter allows: " + filtered);
        require(
                helper,
                asked.equals(List.of(coord(grass), coord(water), coord(stone))),
                "asked in the order of the ray and never for air: " + asked);

        require(helper, world.hasCollisions(box(stone, 0.2)), "a block with a collision shape");
        require(helper, !world.hasCollisions(box(start.above(), 0.2)), "air");
        require(helper, !world.hasCollisions(box(grass, 0.2)), "grass collides with nothing");
        // In the test's own area: entities of a chunk forced this tick are not looked up yet.
        BlockPos near = helper.absolutePos(new BlockPos(0, 20, 0));
        ServerLevel testLevel = helper.getLevel();
        require(helper, !world.hasCollisions(box(near, 0.2)), "nothing there yet");
        var boat = EntityType.BOAT.create(testLevel);
        boat.setPos(near.getX() + 0.5, near.getY(), near.getZ() + 0.5);
        testLevel.addFreshEntity(boat);
        boolean hit = world.hasCollisions(box(near, 0.2));
        boat.discard();
        require(helper, hit, "a boat is collided with");

        for (BlockPos pos : List.of(grass.below(), grass, water, stone)) {
            set(level, pos, Blocks.AIR.defaultBlockState());
        }
        release(helper, chunkX, chunkZ);
        helper.succeed();
    }

    private static Box3d box(BlockPos pos, double inset) {
        return new Box3d(
                new Vec3d(pos.getX() + inset, pos.getY() + inset, pos.getZ() + inset),
                new Vec3d(pos.getX() + 1 - inset, pos.getY() + 1 - inset, pos.getZ() + 1 - inset));
    }

    @GameTest(template = "empty")
    public static void aRayIntoAnUnloadedChunkEndsAndLoadsNothing(GameTestHelper helper) {
        int chunkX = -3500;
        int chunkZ = -3600;
        hold(helper, chunkX, chunkZ);
        ServerLevel level = level(helper);
        WorldBridge world = world(helper, OVERWORLD);
        BlockPos start = new BlockPos((chunkX << 4) + 8, 250, (chunkZ << 4) + 8);
        BlockPos far = start.east(16 * 40);
        require(
                helper,
                level.getChunkSource().getChunkNow(chunkX + 40, chunkZ) == null,
                "the far chunk starts unloaded");
        require(
                helper,
                world.rayTraceBlocks(middle(start), middle(far), RayFluids.ALWAYS, false, null)
                        .isEmpty(),
                "no hit");
        require(
                helper,
                world.rayTraceBlocks(middle(far), middle(start), RayFluids.ALWAYS, false, null)
                        .isEmpty(),
                "nor from there");
        for (int i = 5; i <= 40; i++) {
            require(
                    helper,
                    level.getChunkSource().getChunkNow(chunkX + i, chunkZ) == null,
                    "chunk " + i + " was loaded by the ray");
        }
        release(helper, chunkX, chunkZ);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aForcedMarkSurvivesASecondIdenticalCallAndASave(GameTestHelper helper)
            throws IOException {
        int chunkX = -3700;
        int chunkZ = -3800;
        ServerLevel level = level(helper);
        WorldBridge world = world(helper, OVERWORLD);
        ChunkCoord coord = new ChunkCoord(chunkX, chunkZ);
        require(helper, !world.forcedChunks().contains(coord), "not marked yet");
        level.getDataStorage().save();
        require(helper, world.setChunkForced(chunkX, chunkZ, true), "a new mark");
        var data = level.getDataStorage().get(ForcedChunksSavedData.factory(), "chunks");
        require(helper, data.isDirty(), "to be saved");
        require(helper, !world.setChunkForced(chunkX, chunkZ, true), "nothing to change");
        require(helper, data.isDirty(), "the second call made the game forget the mark");
        require(helper, world.forcedChunks().contains(coord), "marked");
        level.getDataStorage().save();
        IOUtilities.waitUntilIOWorkerComplete();
        var file =
                level.getServer()
                        .getWorldPath(LevelResource.ROOT)
                        .resolve("data")
                        .resolve("chunks.dat");
        long[] saved =
                NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap())
                        .getCompound("data")
                        .getLongArray("Forced");
        boolean found = false;
        for (long packed : saved) {
            found |= packed == ChunkPos.asLong(chunkX, chunkZ);
        }
        require(helper, found, "the mark is in the saved file");

        require(helper, world.setChunkForced(chunkX, chunkZ, false), "removed");
        require(helper, !world.setChunkForced(chunkX, chunkZ, false), "nothing to remove");
        require(helper, data.isDirty(), "the removal is still to be saved");
        require(helper, !world.forcedChunks().contains(coord), "unmarked");
        level.getDataStorage().save();
        helper.succeed();
    }

    private static ParticleBurst burst(String key, ParticleData data) {
        return new ParticleBurst(key, data, Vec3d.ZERO, 1, Vec3d.ZERO, 1, false);
    }

    @GameTest(template = "empty")
    public static void eachParticleDataFormBuildsItsOptions(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ParticleData block = new ParticleData.Block("minecraft:stone");
        record Case(String key, ParticleData data, Class<? extends ParticleOptions> type) {}
        List<Case> cases =
                List.of(
                        new Case(
                                "minecraft:dust",
                                new ParticleData.Dust(0xFF0000, 1),
                                DustParticleOptions.class),
                        new Case(
                                "minecraft:dust_color_transition",
                                new ParticleData.DustTransition(0xFF0000, 0xFF, 1),
                                DustColorTransitionOptions.class),
                        new Case("minecraft:block", block, BlockParticleOption.class),
                        new Case("minecraft:block_marker", block, BlockParticleOption.class),
                        new Case("minecraft:falling_dust", block, BlockParticleOption.class),
                        new Case("minecraft:dust_pillar", block, BlockParticleOption.class),
                        new Case(
                                "minecraft:item",
                                new ParticleData.Item(ItemSnapshot.of("minecraft:diamond", 1)),
                                ItemParticleOption.class),
                        new Case(
                                "minecraft:entity_effect",
                                new ParticleData.Tint(0x7F010203),
                                ColorParticleOption.class),
                        new Case(
                                "minecraft:sculk_charge",
                                new ParticleData.Roll(1),
                                SculkChargeParticleOptions.class),
                        new Case(
                                "minecraft:shriek",
                                new ParticleData.Delay(3),
                                ShriekParticleOption.class),
                        new Case(
                                "minecraft:vibration",
                                new ParticleData.VibrationToBlock(new BlockCoord(1, 2, 3), 4),
                                VibrationParticleOption.class));
        for (Case one : cases) {
            ParticleOptions options = McParticles.options(bridge, burst(one.key(), one.data()));
            require(helper, one.type().isInstance(options), one.key() + " gave " + options);
            require(
                    helper,
                    options.getType()
                            == net.minecraft.core.registries.BuiltInRegistries.PARTICLE_TYPE.get(
                                    net.minecraft.resources.ResourceLocation.parse(one.key())),
                    "the type of " + one.key());
        }
        require(
                helper,
                McParticles.options(bridge, burst("minecraft:flame", ParticleData.NONE))
                        == ParticleTypes.FLAME,
                "a simple type is its own options");
        for (ParticleBurst wrong :
                List.of(
                        burst("minecraft:flame", block),
                        burst("minecraft:dust", ParticleData.NONE),
                        burst("minecraft:block", new ParticleData.Delay(1)),
                        burst("minecraft:block", new ParticleData.Block("minecraft:nothing")),
                        burst("minecraft:nothing", ParticleData.NONE))) {
            try {
                McParticles.options(bridge, wrong);
                helper.fail("accepted " + wrong);
            } catch (IllegalArgumentException expected) {
                // as the contract says
            }
        }
        helper.succeed();
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-p-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        level(helper),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    /** The particle packets on the player's wire since the last call, bundled ones included. */
    private static long particles(ServerPlayer player) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        channel.runPendingTasks();
        long found = 0;
        Object message;
        while ((message = channel.readOutbound()) != null) {
            Iterable<?> packets =
                    message instanceof ClientboundBundlePacket bundle
                            ? bundle.subPackets()
                            : List.of(message);
            for (Object packet : packets) {
                if (packet instanceof ClientboundLevelParticlesPacket) {
                    found++;
                }
            }
        }
        return found;
    }

    @GameTest(template = "empty")
    public static void particlesKeepTheRangeAndAHiddenSource(GameTestHelper helper) {
        WorldBridge world = world(helper, OVERWORLD);
        ServerPlayer viewer = mockPlayer(helper);
        ServerPlayer source = mockPlayer(helper);
        viewer.setPos(1000.5, 100, 1000.5);
        PlayerBridge watcher = bridge(helper).wrap(viewer);
        PlayerBridge origin = bridge(helper).wrap(source);
        particles(viewer);
        particles(source);

        world.spawnParticles(at(1020, false), List.of(watcher), null);
        require(helper, particles(viewer) == 1, "within 32 blocks");
        world.spawnParticles(at(1040, false), List.of(watcher), null);
        require(helper, particles(viewer) == 0, "beyond 32 blocks");
        world.spawnParticles(at(1400, true), List.of(watcher), null);
        require(helper, particles(viewer) == 1, "forced: within 512 blocks");
        world.spawnParticles(at(1600, true), List.of(watcher), null);
        require(helper, particles(viewer) == 0, "forced: beyond 512 blocks");
        require(helper, particles(source) == 0, "not among the receivers");
        world.spawnParticles(at(1001, false), null, null);
        require(helper, particles(viewer) == 1, "everyone");

        world.spawnParticles(at(1001, false), List.of(watcher), origin);
        require(helper, particles(viewer) == 1, "from a visible player");
        watcher.setCanSee(origin, false);
        particles(viewer);
        world.spawnParticles(at(1001, false), List.of(watcher), origin);
        require(helper, particles(viewer) == 0, "from a hidden player");
        watcher.setCanSee(origin, true);
        particles(viewer);

        world(helper, "minecraft:the_nether").spawnParticles(at(1001, false), null, null);
        require(helper, particles(viewer) == 0, "another world");
        watcher.spawnParticles(at(1_000_000, false));
        require(helper, particles(viewer) == 1, "a player's own call always sends");

        helper.getLevel().getServer().getPlayerList().remove(viewer);
        helper.getLevel().getServer().getPlayerList().remove(source);
        helper.succeed();
    }

    private static ParticleBurst at(double x, boolean force) {
        return new ParticleBurst(
                "minecraft:flame",
                ParticleData.NONE,
                new Vec3d(x, 100, 1000.5),
                1,
                Vec3d.ZERO,
                1,
                force);
    }

    @GameTest(template = "empty")
    public static void anOakAMushroomAndChorusArePlaced(GameTestHelper helper) {
        int chunkX = -3900;
        int chunkZ = -4000;
        hold(helper, chunkX, chunkZ);
        ServerLevel level = level(helper);
        WorldBridge world = world(helper, OVERWORLD);
        BlockPos ground = new BlockPos((chunkX << 4) + 8, 200, (chunkZ << 4) + 8);
        record Case(String key, Block trunk) {}
        for (Case one :
                List.of(
                        new Case("minecraft:oak", Blocks.OAK_LOG),
                        new Case("minecraft:huge_red_mushroom", Blocks.MUSHROOM_STEM),
                        new Case("minecraft:chorus_plant", Blocks.CHORUS_PLANT))) {
            clear(level, ground);
            set(level, ground, Blocks.DIRT.defaultBlockState());
            BlockPos at = ground.above();
            require(
                    helper,
                    world.placeFeature(
                            at.getX(), at.getY(), at.getZ(), one.key(), new java.util.Random(1)),
                    "not placed: " + one.key());
            require(
                    helper,
                    level.getBlockState(at).is(one.trunk()),
                    one.key() + " gave " + level.getBlockState(at));
        }
        clear(level, ground);
        for (String unknown : List.of("minecraft:nothing", "Not A Key")) {
            require(
                    helper,
                    !world.placeFeature(
                            ground.getX(),
                            ground.getY() + 1,
                            ground.getZ(),
                            unknown,
                            new java.util.Random(1)),
                    "placed " + unknown);
        }
        release(helper, chunkX, chunkZ);
        helper.succeed();
    }

    private static void clear(ServerLevel level, BlockPos ground) {
        for (BlockPos pos :
                BlockPos.betweenClosed(ground.offset(-6, 0, -6), ground.offset(6, 30, 6))) {
            if (!level.getBlockState(pos).isAir()) {
                set(level, pos, Blocks.AIR.defaultBlockState());
            }
        }
    }

    @GameTest(template = "empty")
    public static void theThreeDimensionsAnswerTheirFacts(GameTestHelper helper) {
        require(
                helper,
                world(helper, OVERWORLD)
                        .dimensionTraits()
                        .equals(
                                new DimensionTraits(
                                        true, true, false, false, false, false, true, false)),
                "overworld: " + world(helper, OVERWORLD).dimensionTraits());
        WorldBridge nether = world(helper, "minecraft:the_nether");
        require(
                helper,
                nether.dimensionTraits()
                        .equals(
                                new DimensionTraits(
                                        false, false, true, true, true, true, false, true)),
                "nether: " + nether.dimensionTraits());
        WorldBridge end = world(helper, "minecraft:the_end");
        require(
                helper,
                end.dimensionTraits()
                        .equals(
                                new DimensionTraits(
                                        false, false, false, false, false, false, true, true)),
                "end: " + end.dimensionTraits());
        require(helper, !nether.isDay(), "no day where time is fixed");
        require(helper, !nether.isHardcore(), "the test server is not hardcore");

        boolean monsters = end.spawnsMonsters();
        boolean animals = end.spawnsAnimals();
        end.setSpawnFlags(false, true);
        require(helper, !end.spawnsMonsters() && end.spawnsAnimals(), "monsters off");
        end.setSpawnFlags(true, false);
        require(helper, end.spawnsMonsters() && !end.spawnsAnimals(), "animals off");
        end.setSpawnFlags(monsters, animals);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theNewMainThreadCallsRefuseOtherThreads(GameTestHelper helper)
            throws InterruptedException {
        WorldBridge world = world(helper, OVERWORLD);
        ServerPlayer player = mockPlayer(helper);
        PlayerBridge viewer = bridge(helper).wrap(player);
        ParticleBurst flame = at(0, false);
        List<Runnable> calls =
                List.of(
                        () ->
                                world.rayTraceBlocks(
                                        Vec3d.ZERO,
                                        new Vec3d(1, 1, 1),
                                        RayFluids.NEVER,
                                        true,
                                        null),
                        () -> world.hasCollisions(new Box3d(Vec3d.ZERO, new Vec3d(1, 1, 1))),
                        () -> world.spawnParticles(flame, null, null),
                        () -> viewer.spawnParticles(flame),
                        world::forcedChunks,
                        () -> world.setChunkForced(0, 0, true),
                        () -> world.setSpawnFlags(true, true),
                        () ->
                                world.placeFeature(
                                        0, 0, 0, "minecraft:oak", new java.util.Random(1)));
        List<Integer> allowed = new ArrayList<>();
        Thread other =
                new Thread(() -> {
                    for (int i = 0; i < calls.size(); i++) {
                        try {
                            calls.get(i).run();
                            allowed.add(i);
                        } catch (IllegalStateException expected) {
                            // as the contract says
                        }
                    }
                });
        other.start();
        other.join();
        helper.getLevel().getServer().getPlayerList().remove(player);
        require(helper, allowed.isEmpty(), "allowed off the server thread: " + allowed);
        helper.succeed();
    }
}
