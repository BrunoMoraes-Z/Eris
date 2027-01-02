// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockPhysics;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PhysicsMixinSupport;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModBlocks;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The physics hook of ADR-071 H1. Every test subscribes and closes its listener in the same tick,
 * except where a scheduled tick of the game is awaited.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class PhysicsGameTests {

    private static final String BATCH = "eris_physics";

    private PhysicsGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static Subscription listen(GameTestHelper helper, Consumer<BlockPhysics> listener) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.blocks().hooks().physics().subscribe(listener);
    }

    /** Places without any update. */
    private static void put(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, 2 | 16);
    }

    /** Air above a stone floor, with no entities left over. */
    private static BlockPos room(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = helper.absolutePos(new BlockPos(3, 3, 3));
        for (BlockPos pos :
                BlockPos.betweenClosed(centre.offset(-3, -2, -3), centre.offset(3, 3, 3))) {
            put(
                    level,
                    pos,
                    pos.getY() == centre.getY() - 2
                            ? Blocks.STONE.defaultBlockState()
                            : Blocks.AIR.defaultBlockState());
        }
        items(level, centre).forEach(ItemEntity::discard);
        return centre;
    }

    private static List<ItemEntity> items(ServerLevel level, BlockPos centre) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(centre).inflate(6));
    }

    private static boolean at(BlockPhysics physics, BlockPos pos) {
        return physics.block().pos().equals(new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
    }

    private static BlockPos pos(BlockCoord coord) {
        return new BlockPos(coord.x(), coord.y(), coord.z());
    }

    private static int count(List<ItemEntity> items, net.minecraft.world.item.Item item) {
        return items.stream()
                .map(ItemEntity::getItem)
                .filter(stack -> stack.is(item))
                .mapToInt(ItemStack::getCount)
                .sum();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void thePhysicsMixinsAreApplied(GameTestHelper helper) {
        for (String mixin :
                new String[] {
                    "NeighborUpdaterPhysicsMixin",
                    "LevelPhysicsMixin",
                    "BushBlockPhysicsMixin",
                    "DoublePlantPhysicsMixin"
                }) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        require(helper, PhysicsMixinSupport.handler() == null, "a handler with no listener");
        try (Subscription one = listen(helper, physics -> {})) {
            require(helper, PhysicsMixinSupport.handler() != null, "no handler with a listener");
        }
        require(helper, PhysicsMixinSupport.handler() == null, "the handler stayed");
        helper.succeed();
    }

    /** One update of the six neighbours, and a chain that grows while it runs. */
    private static List<BlockPos> order(GameTestHelper helper, BlockPos centre, boolean chain) {
        ServerLevel level = helper.getLevel();
        TestModBlocks.PROBED.clear();
        TestModBlocks.CHAINING.clear();
        for (Direction direction : Direction.values()) {
            BlockPos next = centre.relative(direction);
            put(level, next, TestModBlocks.PROBE.defaultBlockState());
            if (chain) {
                put(level, next.relative(direction), TestModBlocks.PROBE.defaultBlockState());
                TestModBlocks.CHAINING.add(next);
            }
        }
        level.updateNeighborsAt(centre, Blocks.STONE);
        return List.copyOf(TestModBlocks.PROBED);
    }

    /** The game's order, with no listener and with one that only looks: Create depends on it. */
    @GameTest(template = "empty", batch = BATCH)
    public static void theUpdateOrderIsTheGames(GameTestHelper helper) {
        BlockPos centre = room(helper);
        List<BlockPos> single = order(helper, centre, false);
        List<BlockPos> expected =
                List.of(
                        centre.west(),
                        centre.east(),
                        centre.below(),
                        centre.above(),
                        centre.north(),
                        centre.south());
        require(helper, single.equals(expected), "order without a listener " + single);
        List<BlockPos> chain = order(helper, centre, true);
        // A chain is run depth first: what a neighbour causes comes before its next sibling.
        List<BlockPos> deep = new ArrayList<>();
        for (BlockPos neighbour : expected) {
            deep.add(neighbour);
            deep.add(neighbour.offset(neighbour.subtract(centre)));
        }
        require(helper, chain.equals(deep), "chain without a listener " + chain);

        List<BlockPos> asked = new ArrayList<>();
        try (Subscription one = listen(helper, physics -> asked.add(pos(physics.block().pos())))) {
            List<BlockPos> heard = order(helper, centre, false);
            require(helper, heard.equals(single), "order with a listener " + heard);
            require(helper, asked.equals(single), "asked in another order " + asked);
            asked.clear();
            List<BlockPos> heardChain = order(helper, centre, true);
            require(helper, heardChain.equals(chain), "chain with a listener " + heardChain);
            require(
                    helper,
                    asked.stream()
                            .filter(p -> helper.getLevel().getBlockState(p).is(TestModBlocks.PROBE))
                            .toList()
                            .equals(chain),
                    "chain asked in another order " + asked);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aCancelledUpdateNeverReachesTheBlock(GameTestHelper helper) {
        BlockPos centre = room(helper);
        try (Subscription one = listen(helper, physics -> physics.cancelled(true))) {
            List<BlockPos> heard = order(helper, centre, false);
            require(helper, heard.isEmpty(), "a refused update ran " + heard);
        }
        helper.succeed();
    }

    /** The event names the block, its state and the block that changed. */
    @GameTest(template = "empty", batch = BATCH)
    public static void thePayloadNamesTheBlockItsStateAndTheSource(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = room(helper);
        put(level, centre.east(), Blocks.OAK_DOOR.defaultBlockState());
        List<String> seen = new ArrayList<>();
        try (Subscription one =
                listen(
                        helper,
                        physics ->
                                seen.add(
                                        physics.block().pos()
                                                + " "
                                                + physics.changed()
                                                + " "
                                                + physics.source().pos()))) {
            level.neighborChanged(centre.east(), Blocks.STONE, centre);
        }
        String door =
                new BlockCoord(centre.getX() + 1, centre.getY(), centre.getZ())
                        + " "
                        + McBlocks.format(level.getBlockState(centre.east()));
        String from = new BlockCoord(centre.getX(), centre.getY(), centre.getZ()).toString();
        require(helper, seen.contains(door + " " + from), "not asked about the door " + seen);
        helper.succeed();
    }

    /** Sand falls from a shape update, which only the change of the block below can refuse. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 100)
    public static void aRefusedChangeKeepsSandAndTorchInTheAir(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = room(helper);
        BlockPos sand = centre.west(2);
        BlockPos torch = centre.east(2);
        for (BlockPos pos : new BlockPos[] {sand, torch}) {
            put(level, pos.below(), Blocks.STONE.defaultBlockState());
        }
        put(level, sand, Blocks.SAND.defaultBlockState());
        put(level, torch, Blocks.TORCH.defaultBlockState());
        // Sand ticks once for its own placement: let that pass over solid ground first.
        helper.runAfterDelay(
                5,
                () -> {
                    try (Subscription one = listen(helper, physics -> physics.cancelled(true))) {
                        level.setBlock(sand.below(), Blocks.AIR.defaultBlockState(), 3);
                        level.setBlock(torch.below(), Blocks.AIR.defaultBlockState(), 3);
                    }
                });
        helper.runAfterDelay(
                40,
                () -> {
                    require(helper, level.getBlockState(sand).is(Blocks.SAND), "the sand fell");
                    require(
                            helper,
                            level.getBlockState(torch).is(Blocks.TORCH),
                            "the torch popped");
                    require(helper, items(level, centre).isEmpty(), "something dropped");
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anAcceptedChangeDropsTheTorchOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = room(helper);
        put(level, centre.below(), Blocks.STONE.defaultBlockState());
        put(level, centre, Blocks.TORCH.defaultBlockState());
        try (Subscription one = listen(helper, physics -> {})) {
            level.setBlock(centre.below(), Blocks.AIR.defaultBlockState(), 3);
        }
        require(helper, level.getBlockState(centre).isAir(), "the torch stayed");
        require(helper, count(items(level, centre), Items.TORCH) == 1, "not one torch");
        helper.succeed();
    }

    /** A refused change still tells the points of interest. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedChangeStillUpdatesPointsOfInterest(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = room(helper);
        try (Subscription one = listen(helper, physics -> physics.cancelled(true))) {
            level.setBlock(centre, Blocks.COMPOSTER.defaultBlockState(), 3);
        }
        require(
                helper,
                level.getPoiManager()
                        .getType(centre)
                        .filter(type -> type.is(PoiTypes.FARMER))
                        .isPresent(),
                "no point of interest");
        level.setBlock(centre, Blocks.AIR.defaultBlockState(), 3);
        helper.succeed();
    }

    /** A plant that lost its ground: removed when accepted, kept when refused. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedPlantSurvivesItsShapeUpdate(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = room(helper);
        put(level, centre, Blocks.POPPY.defaultBlockState());
        BlockState poppy = level.getBlockState(centre);
        List<BlockPos> asked = new ArrayList<>();
        try (Subscription one =
                listen(
                        helper,
                        physics -> {
                            asked.add(pos(physics.block().pos()));
                            physics.cancelled(true);
                        })) {
            BlockState after =
                    poppy.updateShape(
                            Direction.DOWN,
                            Blocks.AIR.defaultBlockState(),
                            level,
                            centre,
                            centre.below());
            require(helper, after == poppy, "a refused plant was removed");
        }
        require(helper, asked.equals(List.of(centre)), "asked " + asked);
        try (Subscription one = listen(helper, physics -> {})) {
            BlockState after =
                    poppy.updateShape(
                            Direction.DOWN,
                            Blocks.AIR.defaultBlockState(),
                            level,
                            centre,
                            centre.below());
            require(helper, after.isAir(), "an accepted plant stayed");
        }
        helper.succeed();
    }

    /** A handler that puts a filled chest where the rail was: the rail's reaction is dropped. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatReplacesTheBlockKeepsWhatItPut(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = room(helper);
        put(level, centre.below(), Blocks.STONE.defaultBlockState());
        put(level, centre, Blocks.RAIL.defaultBlockState());
        try (Subscription one =
                listen(
                        helper,
                        physics -> {
                            if (at(physics, centre)
                                    && level.getBlockState(centre).is(Blocks.RAIL)) {
                                put(level, centre, Blocks.CHEST.defaultBlockState());
                                ((ChestBlockEntity) level.getBlockEntity(centre))
                                        .setItem(0, new ItemStack(Items.DIAMOND, 7));
                            }
                        })) {
            level.setBlock(centre.below(), Blocks.AIR.defaultBlockState(), 3);
        }
        require(
                helper,
                level.getBlockEntity(centre) instanceof ChestBlockEntity chest
                        && chest.getItem(0).is(Items.DIAMOND)
                        && chest.getItem(0).getCount() == 7,
                "the chest did not survive " + level.getBlockState(centre));
        require(helper, items(level, centre).isEmpty(), "something dropped");
        helper.succeed();
    }

    /** A handler that changes another block on every event ends: no stack growth in a chain. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aHandlerThatWritesOnEveryEventOfAChainEnds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = room(helper);
        // Away from the probes: a write next to one would feed itself, on Paper too.
        BlockPos elsewhere = centre.offset(3, 3, 3);
        int[] asked = new int[1];
        boolean[] writing = new boolean[1];
        try (Subscription one =
                listen(
                        helper,
                        physics -> {
                            asked[0]++;
                            // Only for a probe's update, so the write's own updates end there.
                            if (!writing[0]
                                    && level.getBlockState(pos(physics.block().pos()))
                                            .is(TestModBlocks.PROBE)) {
                                writing[0] = true;
                                level.setBlock(
                                        elsewhere,
                                        level.getBlockState(elsewhere).isAir()
                                                ? Blocks.GLASS.defaultBlockState()
                                                : Blocks.AIR.defaultBlockState(),
                                        3);
                                writing[0] = false;
                            }
                        })) {
            order(helper, centre, true);
        }
        require(helper, asked[0] > 12, "asked " + asked[0]);
        require(helper, asked[0] < 1000, "asked " + asked[0]);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void nothingIsAskedOffTheServerThread(GameTestHelper helper)
            throws InterruptedException {
        ServerLevel level = helper.getLevel();
        BlockPos centre = room(helper);
        int[] asked = new int[1];
        boolean[] refused = new boolean[1];
        try (Subscription one = listen(helper, physics -> asked[0]++)) {
            PhysicsMixinSupport.Handler handler = PhysicsMixinSupport.handler();
            Thread thread =
                    new Thread(() ->
                            refused[0] =
                                    handler.refused(
                                            level,
                                            Blocks.STONE.defaultBlockState(),
                                            centre,
                                            centre,
                                            true));
            thread.start();
            thread.join();
        }
        require(helper, asked[0] == 0 && !refused[0], "asked off the server thread");
        helper.succeed();
    }

    /** An update naming a block of a chunk that is not loaded loads nothing. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anUpdateInAnUnloadedChunkLoadsNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos far = helper.absolutePos(BlockPos.ZERO).offset(16 * 500, 0, 16 * 500);
        int[] asked = new int[1];
        try (Subscription one = listen(helper, physics -> asked[0]++)) {
            PhysicsMixinSupport.Handler handler = PhysicsMixinSupport.handler();
            handler.refused(level, Blocks.STONE.defaultBlockState(), far, far, true);
            handler.refused(level, null, far, far, true);
        }
        require(
                helper,
                level.getChunkSource().getChunkNow(far.getX() >> 4, far.getZ() >> 4) == null,
                "the chunk was loaded");
        // The state is known in the first question, and read from the world in the second.
        require(helper, asked[0] == 1, "asked " + asked[0]);
        helper.succeed();
    }

    /** In creative the bottom half goes with the top one unless a plugin refuses. */
    @GameTest(template = "empty", batch = BATCH)
    @SuppressWarnings("removal") // the only way to a creative player in the level
    public static void aRefusedDoublePlantKeepsItsBottomHalfForTheGame(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = room(helper);
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-p-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        try {
            player.setGameMode(GameType.CREATIVE);
            player.teleportTo(centre.getX(), centre.getY(), centre.getZ() + 2);
            // A sunflower's method, and a door, which calls it too.
            for (var block : new Block[] {Blocks.SUNFLOWER, Blocks.OAK_DOOR}) {
                int accepted = brokenTop(helper, player, centre, block, false);
                int refused = brokenTop(helper, player, centre, block, true);
                require(
                        helper,
                        accepted == 0,
                        block + ": the game's own creative break dropped " + accepted);
                require(
                        helper,
                        refused == 1,
                        block + ": a refusal leaves the lower half to drop: " + refused);
            }
        } finally {
            level.getServer().getPlayerList().remove(player);
            channel.close();
        }
        helper.succeed();
    }

    private static int brokenTop(
            GameTestHelper helper,
            ServerPlayer player,
            BlockPos centre,
            Block block,
            boolean refuse) {
        ServerLevel level = helper.getLevel();
        items(level, centre).forEach(ItemEntity::discard);
        put(level, centre.below(), Blocks.GRASS_BLOCK.defaultBlockState());
        put(level, centre, block.defaultBlockState());
        put(
                level,
                centre.above(),
                block.defaultBlockState()
                        .setValue(
                                BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
        // Only the first question about the top half, which is the bottom half's: the later
        // ones are about the removal of the top.
        int[] asked = new int[1];
        try (Subscription one =
                listen(
                        helper,
                        physics -> {
                            if (refuse && at(physics, centre.above()) && asked[0]++ == 0) {
                                physics.cancelled(true);
                            }
                        })) {
            player.gameMode.destroyBlock(centre.above());
        }
        require(helper, level.getBlockState(centre.above()).isAir(), "the top stayed");
        return count(items(level, centre), block.asItem());
    }
}
