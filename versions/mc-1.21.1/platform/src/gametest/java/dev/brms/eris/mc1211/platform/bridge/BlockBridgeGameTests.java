// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PistonReaction;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModBlocks;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the block half of M3 (ADR-022): block facts and state text, writes through the
 * bridge, the block-entity guard (a plugin write must never orphan or corrupt a block entity), the
 * block break and place hooks with cancel, fake players staying out of the hooks, and the Player
 * and World basics.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BlockBridgeGameTests {

    private static final String OVERWORLD = "minecraft:overworld";

    private BlockBridgeGameTests() {}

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

    private static WorldBridge overworld(GameTestHelper helper) {
        return bridge(helper).worlds().byKey(OVERWORLD).orElseThrow();
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        return mockPlayer(helper, UUID.randomUUID());
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper, UUID id) {
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-b-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        return player;
    }

    private static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static BlockPos spot(GameTestHelper helper, int dx, int dy, int dz) {
        return helper.absolutePos(new BlockPos(dx, 2 + dy, dz));
    }

    @GameTest(template = "empty")
    public static void blockFactsAndStateTextComeFromTheGame(GameTestHelper helper) {
        var blocks = bridge(helper).blocks();
        var stone = blocks.type("minecraft:stone").orElseThrow();
        require(helper, stone.solid() && stone.occluding() && !stone.air(), "stone facts " + stone);
        var air = blocks.type("minecraft:air").orElseThrow();
        require(helper, air.air() && !air.solid(), "air facts " + air);
        var chest = blocks.type("minecraft:chest").orElseThrow();
        require(helper, chest.hasBlockEntity(), "a chest owns a block entity");
        require(
                helper,
                chest.properties().get("facing").containsAll(java.util.List.of("north", "south")),
                "chest properties " + chest.properties());
        require(
                helper,
                chest.defaultState()
                        .equals("minecraft:chest[facing=north,type=single,waterlogged=false]"),
                "canonical default state: " + chest.defaultState());
        require(helper, blocks.type("minecraft:nothing").isEmpty(), "unknown block");
        require(
                helper,
                blocks.parseState("oak_log[axis=x]").orElse("").equals("minecraft:oak_log[axis=x]"),
                "namespace defaults to minecraft");
        require(
                helper,
                blocks.parseState("minecraft:oak_log")
                        .orElse("")
                        .equals("minecraft:oak_log[axis=y]"),
                "a bare key is the default state");
        require(helper, blocks.parseState("minecraft:oak_log[axis=q]").isEmpty(), "bad value");
        require(helper, blocks.parseState("#minecraft:logs").isEmpty(), "tags are refused");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void pistonReactionsAreTheGamesOwn(GameTestHelper helper) {
        var blocks = bridge(helper).blocks();
        var expected =
                java.util.Map.of(
                        Blocks.STONE, PistonReaction.NORMAL,
                        Blocks.TORCH, PistonReaction.DESTROY,
                        Blocks.ANVIL, PistonReaction.BLOCK,
                        Blocks.WHITE_GLAZED_TERRACOTTA, PistonReaction.PUSH_ONLY);
        expected.forEach((block, wanted) -> {
            var state = block.defaultBlockState();
            var answer = blocks.pistonReaction(McBlocks.format(state)).orElseThrow();
            require(
                    helper,
                    answer == wanted && answer.name().equals(state.getPistonPushReaction().name()),
                    "piston reaction of " + state + ": " + answer);
        });
        require(
                helper,
                blocks.pistonReaction("erismod:shifter[powered=false]")
                        .equals(Optional.of(PistonReaction.DESTROY)),
                "the mod block answers for its unpowered state");
        require(
                helper,
                blocks.pistonReaction("erismod:shifter[powered=true]")
                        .equals(Optional.of(PistonReaction.BLOCK)),
                "the mod block answers for its powered state");
        require(helper, blocks.pistonReaction("minecraft:nothing").isEmpty(), "invalid state");
        var elsewhere =
                java.util.concurrent.CompletableFuture.supplyAsync(
                                () -> blocks.pistonReaction("minecraft:anvil[facing=north]"))
                        .join();
        require(
                helper,
                elsewhere.equals(Optional.of(PistonReaction.BLOCK)),
                "a call from another thread " + elsewhere);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPluginWritesAndReadsBlocksThroughTheBridge(GameTestHelper helper) {
        WorldBridge world = overworld(helper);
        BlockPos pos = spot(helper, 0, 1, 0);
        require(
                helper,
                world.setBlockState(
                        pos.getX(), pos.getY(), pos.getZ(), "minecraft:oak_log[axis=x]", true),
                "a write inside the world succeeds");
        require(
                helper,
                world.blockState(pos.getX(), pos.getY(), pos.getZ())
                        .equals("minecraft:oak_log[axis=x]"),
                "the state reads back");
        require(
                helper,
                helper.getLevel().getBlockState(pos).is(Blocks.OAK_LOG),
                "the game holds the state");
        require(
                helper,
                world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "minecraft:stone", false),
                "a write without physics succeeds");
        require(
                helper,
                !world.setBlockState(pos.getX(), 100_000, pos.getZ(), "minecraft:stone", true),
                "outside the build height fails");
        require(
                helper,
                !world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "minecraft:nothing", true),
                "an invalid state fails");
        require(
                helper,
                world.highestBlockY(pos.getX(), pos.getZ(), "MOTION_BLOCKING") >= pos.getY(),
                "the highest block is at or above the stone");
        require(helper, world.seaLevel() == 63, "sea level " + world.seaLevel());
        world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "minecraft:air", true);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aBlockEntityNeverOutlivesItsBlockAndKeepsItsContents(GameTestHelper helper) {
        WorldBridge world = overworld(helper);
        BlockPos pos = spot(helper, 1, 1, 0);
        helper.getLevel().setBlock(pos, Blocks.CHEST.defaultBlockState(), 3);
        ChestBlockEntity chest = (ChestBlockEntity) helper.getLevel().getBlockEntity(pos);
        chest.setItem(0, new ItemStack(Items.DIAMOND, 7));
        require(helper, world.hasBlockEntity(pos.getX(), pos.getY(), pos.getZ()), "chest has one");

        // Same block, another property: the block entity and its contents stay.
        world.setBlockState(
                pos.getX(),
                pos.getY(),
                pos.getZ(),
                "minecraft:chest[facing=south,type=single,waterlogged=false]",
                true);
        ChestBlockEntity after = (ChestBlockEntity) helper.getLevel().getBlockEntity(pos);
        require(
                helper,
                after != null && after.getItem(0).getCount() == 7,
                "a property change keeps the block entity and its contents");
        require(
                helper,
                helper.getLevel().getBlockState(pos).getValue(ChestBlock.FACING) == Direction.SOUTH,
                "the property changed");

        // Another block: the old block entity is removed, none lingers under stone.
        world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "minecraft:stone", true);
        require(
                helper,
                helper.getLevel().getBlockEntity(pos) == null,
                "no block entity under a block that owns none");
        require(
                helper,
                !world.hasBlockEntity(pos.getX(), pos.getY(), pos.getZ()),
                "the bridge agrees");

        // Back to a chest, then to air without physics.
        world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "minecraft:chest", true);
        require(helper, helper.getLevel().getBlockEntity(pos) != null, "a fresh chest gets one");
        world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "minecraft:air", false);
        require(helper, helper.getLevel().getBlockEntity(pos) == null, "air owns none");
        helper.succeed();
    }

    /**
     * A mod's machine keeps its cleanup: a plugin write that replaces it must let {@code onRemove}
     * run with the block entity still in place (ADR-022: the vanilla-only block-entity guard), and
     * no block entity may outlive the block.
     */
    @GameTest(template = "empty")
    public static void aModdedBlockEntityKeepsItsCleanupWhenAPluginReplacesIt(
            GameTestHelper helper) {
        WorldBridge world = overworld(helper);
        var info = bridge(helper).blocks().type("erismod:machine").orElse(null);
        require(helper, info != null && info.hasBlockEntity(), "the mod's block is a block");
        require(
                helper,
                bridge(helper).blocks().parseState("erismod:machine").isPresent(),
                "its state parses");
        BlockPos pos = spot(helper, 6, 1, 0);

        TestModBlocks.cleanup = "none";
        require(
                helper,
                world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "erismod:machine", true),
                "placing the machine");
        require(helper, helper.getLevel().getBlockEntity(pos) != null, "it owns a block entity");
        world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "minecraft:stone", true);
        require(
                helper,
                TestModBlocks.cleanup.equals("ran:true"),
                "the cleanup ran with its block entity present: " + TestModBlocks.cleanup);
        require(
                helper,
                helper.getLevel().getBlockEntity(pos) == null,
                "and the block entity is gone with the block");

        // Without physics, and replaced by air, the same.
        world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "erismod:machine", false);
        TestModBlocks.cleanup = "none";
        world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "minecraft:air", false);
        require(
                helper,
                TestModBlocks.cleanup.equals("ran:true")
                        && helper.getLevel().getBlockEntity(pos) == null,
                "air without physics: " + TestModBlocks.cleanup);

        // A cancelled plugin break leaves the machine and its block entity untouched; an allowed
        // one
        // runs the cleanup.
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "erismod:machine", true);
        boolean[] cancel = {true};
        Subscription subscription =
                bridge.blocks()
                        .hooks()
                        .breakBlock()
                        .subscribe((BlockBreak event) -> event.cancelled(cancel[0]));
        try {
            TestModBlocks.cleanup = "none";
            player.gameMode.destroyBlock(pos);
            require(
                    helper,
                    helper.getLevel().getBlockState(pos).is(TestModBlocks.MACHINE)
                            && helper.getLevel().getBlockEntity(pos) != null
                            && TestModBlocks.cleanup.equals("none"),
                    "a cancelled break leaves the machine alone");
            cancel[0] = false;
            player.gameMode.destroyBlock(pos);
            require(
                    helper,
                    helper.getLevel().getBlockState(pos).isAir()
                            && helper.getLevel().getBlockEntity(pos) == null
                            && TestModBlocks.cleanup.equals("ran:true"),
                    "an allowed break runs the cleanup: " + TestModBlocks.cleanup);
        } finally {
            subscription.close();
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    /**
     * What lies around a block position as {@code item=count}, items and experience, then cleared.
     */
    private static java.util.Map<String, Integer> collectDrops(
            GameTestHelper helper, BlockPos pos) {
        var box = new net.minecraft.world.phys.AABB(pos).inflate(1.5);
        java.util.Map<String, Integer> drops = new java.util.TreeMap<>();
        for (var item :
                helper.getLevel()
                        .getEntitiesOfClass(
                                net.minecraft.world.entity.item.ItemEntity.class, box)) {
            drops.merge(
                    net.minecraft.core.registries.BuiltInRegistries.ITEM
                            .getKey(item.getItem().getItem())
                            .toString(),
                    item.getItem().getCount(),
                    Integer::sum);
            item.discard();
        }
        for (var orb :
                helper.getLevel()
                        .getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class, box)) {
            drops.merge("experience", ExperienceOrbs.total(orb), Integer::sum);
            orb.discard();
        }
        return drops;
    }

    @GameTest(template = "empty")
    public static void breakNaturallyRunsTheBlocksOwnDropLogicOnceLikeAPlayerBreak(
            GameTestHelper helper) {
        WorldBridge world = overworld(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos natural = spot(helper, 1, 1, 1);
        BlockPos dug = spot(helper, 6, 1, 1);
        TestModBlocks.dropsOn = true;
        try {
            // A mod's machine: loot rolled with its block entity, its contents thrown out when it
            // is removed, experience. The same set as when a player digs it, and no duplicate.
            world.setBlockState(
                    natural.getX(), natural.getY(), natural.getZ(), "erismod:machine", true);
            world.setBlockState(dug.getX(), dug.getY(), dug.getZ(), "erismod:machine", true);
            TestModBlocks.cleanup = "none";
            boolean broke =
                    world.breakNaturally(
                            natural.getX(), natural.getY(), natural.getZ(), null, true, true);
            var naturalDrops = collectDrops(helper, natural);
            String naturalCleanup = TestModBlocks.cleanup;
            TestModBlocks.cleanup = "none";
            player.gameMode.destroyBlock(dug);
            var dugDrops = collectDrops(helper, dug);
            require(helper, broke, "the machine dropped its loot");
            require(
                    helper,
                    naturalDrops.equals(
                            java.util.Map.of(
                                    "minecraft:iron_ingot",
                                    1,
                                    "minecraft:diamond",
                                    1,
                                    "experience",
                                    7)),
                    "one loot roll, the block entity contents once and the experience: "
                            + naturalDrops);
            require(
                    helper,
                    naturalDrops.equals(dugDrops),
                    "the same as a player break: " + naturalDrops + " against " + dugDrops);
            require(
                    helper,
                    naturalCleanup.equals("ran:true") && TestModBlocks.cleanup.equals("ran:true"),
                    "the cleanup ran with its block entity present in both");
            require(
                    helper,
                    helper.getLevel().getBlockState(natural).isAir()
                            && helper.getLevel().getBlockEntity(natural) == null,
                    "the machine and its block entity are gone");

            // Without experience: the items stay, the experience does not.
            world.setBlockState(
                    natural.getX(), natural.getY(), natural.getZ(), "erismod:machine", true);
            world.breakNaturally(
                    natural.getX(), natural.getY(), natural.getZ(), null, false, false);
            var noExperience = collectDrops(helper, natural);
            require(
                    helper,
                    noExperience.equals(
                            java.util.Map.of("minecraft:iron_ingot", 1, "minecraft:diamond", 1)),
                    "no experience when asked not to: " + noExperience);

            // Air, and a position outside the world, break nothing.
            require(
                    helper,
                    !world.breakNaturally(
                                    natural.getX(),
                                    natural.getY(),
                                    natural.getZ(),
                                    null,
                                    true,
                                    true)
                            && !world.breakNaturally(
                                    natural.getX(), 5000, natural.getZ(), null, true, true),
                    "air and the void are not broken");
        } finally {
            TestModBlocks.dropsOn = false;
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void breakNaturallyAppliesTheCorrectToolRuleOnlyWithATool(GameTestHelper helper) {
        WorldBridge world = overworld(helper);
        BlockPos pos = spot(helper, 2, 1, 2);
        // Stone needs a pickaxe to drop. Regardless of the tool (null): it drops.
        world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "minecraft:stone", true);
        boolean regardless =
                world.breakNaturally(pos.getX(), pos.getY(), pos.getZ(), null, false, false);
        var withoutTool = collectDrops(helper, pos);
        require(
                helper,
                regardless && withoutTool.equals(java.util.Map.of("minecraft:cobblestone", 1)),
                "no tool given drops regardless: " + regardless + " " + withoutTool);
        // A stick is a tool, and the wrong one: nothing drops, the block still goes.
        world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "minecraft:stone", true);
        boolean wrong =
                world.breakNaturally(
                        pos.getX(),
                        pos.getY(),
                        pos.getZ(),
                        ItemSnapshot.of("minecraft:stick", 1),
                        false,
                        false);
        var wrongDrops = collectDrops(helper, pos);
        require(
                helper,
                !wrong && wrongDrops.isEmpty() && helper.getLevel().getBlockState(pos).isAir(),
                "the wrong tool drops nothing but the block is removed: "
                        + wrong
                        + " "
                        + wrongDrops);
        // The right one drops.
        world.setBlockState(pos.getX(), pos.getY(), pos.getZ(), "minecraft:stone", true);
        boolean right =
                world.breakNaturally(
                        pos.getX(),
                        pos.getY(),
                        pos.getZ(),
                        ItemSnapshot.of("minecraft:iron_pickaxe", 1),
                        false,
                        false);
        var rightDrops = collectDrops(helper, pos);
        require(
                helper,
                right && rightDrops.equals(java.util.Map.of("minecraft:cobblestone", 1)),
                "a pickaxe drops: " + right + " " + rightDrops);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void breakNaturallyDropsASignAndLeavesNoSign(GameTestHelper helper) {
        WorldBridge world = overworld(helper);
        BlockPos pos = spot(helper, 2, 1, 5);
        // The refused ChestShop sign: a wall sign that nothing holds, written without physics.
        world.setBlockState(
                pos.getX(), pos.getY(), pos.getZ(), "minecraft:oak_wall_sign[facing=south]", false);
        // With a plugin listening to entity spawns, as on a real server: the hook sees the item
        // and the item must still be there.
        java.util.List<String> seen = new java.util.ArrayList<>();
        Subscription spawns =
                bridge(helper)
                        .entityHooks()
                        .spawn()
                        .subscribe(spawn -> seen.add(spawn.entity().typeKey()));
        boolean dropped;
        try {
            dropped = world.breakNaturally(pos.getX(), pos.getY(), pos.getZ(), null, true, true);
        } finally {
            spawns.close();
        }
        var drops = collectDrops(helper, pos);
        require(
                helper,
                dropped
                        && helper.getLevel().getBlockState(pos).isAir()
                        && drops.equals(java.util.Map.of("minecraft:oak_sign", 1))
                        && seen.equals(java.util.List.of("minecraft:item")),
                "a sign drops itself once: " + dropped + " " + drops + " " + seen);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aNestedBreakKeepsTheOuterBreaksExperienceSetting(GameTestHelper helper) {
        WorldBridge world = overworld(helper);
        BlockPos outer = spot(helper, 1, 1, 7);
        BlockPos inner = spot(helper, 5, 1, 7);
        TestModBlocks.dropsOn = true;
        java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockDropsEvent> nested =
                event -> {
                    if (event.getPos().equals(outer)) {
                        // A drop handler that breaks another block, asking for its experience.
                        world.breakNaturally(
                                inner.getX(), inner.getY(), inner.getZ(), null, false, true);
                    }
                };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.bus.api.EventPriority.HIGHEST, nested);
        try {
            world.setBlockState(outer.getX(), outer.getY(), outer.getZ(), "erismod:machine", true);
            world.setBlockState(inner.getX(), inner.getY(), inner.getZ(), "erismod:machine", true);
            // The first no-experience break installs the guard; the nested break runs inside it.
            world.breakNaturally(outer.getX(), outer.getY(), outer.getZ(), null, false, false);
            var outerDrops = collectDrops(helper, outer);
            var innerDrops = collectDrops(helper, inner);
            require(
                    helper,
                    !outerDrops.containsKey("experience"),
                    "the outer break asked for no experience: " + outerDrops);
            require(
                    helper,
                    java.lang.Integer.valueOf(7).equals(innerDrops.get("experience")),
                    "the nested break asked for it: " + innerDrops);
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(nested);
            TestModBlocks.dropsOn = false;
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aChunkListsItsBlockEntityPositions(GameTestHelper helper) {
        WorldBridge world = overworld(helper);
        BlockPos chest = spot(helper, 3, 1, 3);
        BlockPos machine = spot(helper, 4, 1, 3);
        world.setBlockState(chest.getX(), chest.getY(), chest.getZ(), "minecraft:chest", true);
        world.setBlockState(
                machine.getX(), machine.getY(), machine.getZ(), "erismod:machine", true);
        // The test is placed at a random spot, so the two neighbouring blocks may straddle a chunk
        // boundary: each one is looked up in its own chunk.
        var chestChunk = world.chunk(chest.getX() >> 4, chest.getZ() >> 4, false).orElseThrow();
        var machineChunk =
                world.chunk(machine.getX() >> 4, machine.getZ() >> 4, false).orElseThrow();
        var chestFound = chestChunk.blockEntities();
        var machineFound = machineChunk.blockEntities();
        require(
                helper,
                chestFound.contains(
                        new dev.brms.eris.bridge.BlockCoord(
                                chest.getX(), chest.getY(), chest.getZ())),
                "the chest is listed: " + chestFound);
        require(
                helper,
                machineFound.contains(
                        new dev.brms.eris.bridge.BlockCoord(
                                machine.getX(), machine.getY(), machine.getZ())),
                "the machine is listed: " + machineFound);
        world.setBlockState(chest.getX(), chest.getY(), chest.getZ(), "minecraft:air", true);
        require(
                helper,
                !chestChunk
                        .blockEntities()
                        .contains(
                                new dev.brms.eris.bridge.BlockCoord(
                                        chest.getX(), chest.getY(), chest.getZ())),
                "a removed chest is not listed");
        world.setBlockState(machine.getX(), machine.getY(), machine.getZ(), "minecraft:air", true);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aCancelledBreakKeepsTheBlockEntityAndItsContents(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos pos = spot(helper, 2, 1, 0);
        helper.getLevel().setBlock(pos, Blocks.CHEST.defaultBlockState(), 3);
        ((ChestBlockEntity) helper.getLevel().getBlockEntity(pos))
                .setItem(3, new ItemStack(Items.EMERALD, 5));
        AtomicInteger fired = new AtomicInteger();
        boolean[] cancel = {true};
        int[] exp = {-1};
        boolean[] drops = {true};
        Subscription subscription =
                bridge.blocks()
                        .hooks()
                        .breakBlock()
                        .subscribe((BlockBreak event) -> {
                            fired.incrementAndGet();
                            event.cancelled(cancel[0]);
                            if (exp[0] >= 0) {
                                event.exp(exp[0]);
                            }
                            event.dropItems(drops[0]);
                        });
        try {
            boolean broken = player.gameMode.destroyBlock(pos);
            require(helper, fired.get() == 1, "the hook fired once: " + fired.get());
            require(helper, !broken, "a cancelled break reports false");
            require(
                    helper,
                    helper.getLevel().getBlockState(pos).is(Blocks.CHEST),
                    "the chest is still there");
            ChestBlockEntity kept = (ChestBlockEntity) helper.getLevel().getBlockEntity(pos);
            require(
                    helper,
                    kept != null
                            && kept.getItem(3).is(Items.EMERALD)
                            && kept.getItem(3).getCount() == 5,
                    "the contents survived the cancelled break");

            // Not cancelled, drops off: the block breaks and nothing is dropped from the break.
            cancel[0] = false;
            drops[0] = false;
            player.gameMode.destroyBlock(pos);
            require(helper, fired.get() == 2, "fired again");
            require(
                    helper,
                    helper.getLevel().getBlockState(pos).isAir(),
                    "an allowed break removes the block");
            require(helper, helper.getLevel().getBlockEntity(pos) == null, "and its block entity");
        } finally {
            subscription.close();
            removePlayer(helper, player);
        }
        require(helper, !bridge.blocks().hooks().breakBlock().hasSubscribers(), "unsubscribed");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aCancelledPlaceRestoresTheBlockAndTheStack(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos floor = spot(helper, 3, 0, 0);
        BlockPos target = floor.above();
        helper.getLevel().setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(target, Blocks.AIR.defaultBlockState(), 3);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_LOG, 8));
        AtomicInteger fired = new AtomicInteger();
        boolean[] cancel = {true};
        BlockPlace[] last = new BlockPlace[1];
        Subscription subscription =
                bridge.blocks()
                        .hooks()
                        .placeBlock()
                        .subscribe((BlockPlace event) -> {
                            fired.incrementAndGet();
                            last[0] = event;
                            event.cancelled(cancel[0]);
                        });
        try {
            UseOnContext context =
                    new UseOnContext(
                            player,
                            InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false));
            player.getMainHandItem().useOn(context);
            require(helper, fired.get() == 1, "the hook fired once: " + fired.get());
            require(
                    helper,
                    last[0].placed().startsWith("minecraft:oak_log")
                            && last[0].replaced().equals("minecraft:air")
                            && last[0].againstY() == floor.getY()
                            && !last[0].offHand()
                            && last[0].item().count() == 8,
                    "payload: placed="
                            + last[0].placed()
                            + " replaced="
                            + last[0].replaced()
                            + " against="
                            + last[0].againstY()
                            + " item="
                            + last[0].item().count());
            require(
                    helper,
                    helper.getLevel().getBlockState(target).isAir(),
                    "a cancelled placement leaves air");
            require(
                    helper,
                    player.getMainHandItem().getCount() == 8,
                    "and the stack keeps its count: " + player.getMainHandItem().getCount());

            cancel[0] = false;
            player.getMainHandItem().useOn(context);
            require(
                    helper,
                    helper.getLevel().getBlockState(target).is(Blocks.OAK_LOG),
                    "an allowed placement places");
            require(helper, player.getMainHandItem().getCount() == 7, "and uses one");
        } finally {
            subscription.close();
            removePlayer(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void fakePlayersStayOutOfTheBlockHooks(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        BlockPos pos = spot(helper, 4, 1, 0);
        helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        AtomicInteger fired = new AtomicInteger();
        Subscription subscription =
                bridge.blocks().hooks().breakBlock().subscribe(event -> fired.incrementAndGet());
        try {
            var fake = FakePlayerFactory.getMinecraft(helper.getLevel());
            fake.gameMode.destroyBlock(pos);
            require(helper, fired.get() == 0, "no hook for a fake player (ADR-016 default)");
            require(helper, helper.getLevel().getBlockState(pos).isAir(), "the machine broke it");
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void worldActionsSpawnStrikeExplodeAndBorder(GameTestHelper helper) {
        WorldBridge world = overworld(helper);
        BlockPos pos = spot(helper, 5, 3, 0);
        var at =
                new dev.brms.eris.bridge.LocationRecord(
                        OVERWORLD, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
        var zombie = world.spawnEntity(at, "minecraft:zombie");
        require(
                helper,
                zombie.isPresent() && zombie.get().typeKey().equals("minecraft:zombie"),
                "spawn");
        require(
                helper,
                world.spawnEntity(at, "minecraft:player").isEmpty(),
                "players cannot spawn");
        require(helper, world.spawnEntity(at, "minecraft:nothing").isEmpty(), "unknown type");
        zombie.get().remove();
        var bolt = world.strikeLightning(at, true);
        require(helper, bolt.isPresent(), "an effect-only bolt");
        bolt.get().remove();
        BlockPos stone = spot(helper, 5, 0, 2);
        helper.getLevel().setBlock(stone, Blocks.STONE.defaultBlockState(), 3);
        require(
                helper,
                world.explode(
                        new dev.brms.eris.bridge.LocationRecord(
                                OVERWORLD,
                                stone.getX() + 0.5,
                                stone.getY() + 0.5,
                                stone.getZ() + 0.5,
                                0,
                                0),
                        1f,
                        false,
                        false,
                        null),
                "an explosion that breaks nothing");
        require(
                helper,
                helper.getLevel().getBlockState(stone).is(Blocks.STONE),
                "no block interaction keeps the block");
        var border = world.border();
        double size = border.size();
        border.setSize(size);
        require(helper, border.size() == size, "border size round trip");
        border.setWarningDistance(7);
        require(helper, border.warningDistance() == 7, "warning distance");
        border.setWarningDistance(5);
        world.setRainTime(1234);
        require(helper, world.rainTime() == 1234, "rain time");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void playerBasicsRoundTrip(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer game = mockPlayer(helper);
        try {
            PlayerBridge player = bridge.wrap(game);
            player.setWalkSpeed(0.4f);
            player.setFlySpeed(0.3f);
            require(
                    helper,
                    Math.abs(player.walkSpeed() - 0.4f) < 1e-6
                            && Math.abs(player.flySpeed() - 0.3f) < 1e-6,
                    "speeds " + player.walkSpeed() + " " + player.flySpeed());
            player.setWalkSpeed(0.2f);
            player.setFlySpeed(0.1f);
            // Hide and show another player: no exception, the state follows, nothing else moves.
            ServerPlayer other = mockPlayer(helper);
            try {
                PlayerBridge watched = bridge.wrap(other);
                require(helper, player.canSee(watched), "visible at first");
                player.setCanSee(watched, false);
                require(helper, !player.canSee(watched), "hidden");
                player.setCanSee(watched, true);
                require(helper, player.canSee(watched), "visible again");
                require(
                        helper,
                        game.serverLevel().players().contains(other)
                                && other.serverLevel() == game.serverLevel(),
                        "showing a player leaves both in the world");
            } finally {
                removePlayer(helper, other);
            }
            player.setLevel(7);
            player.setExp(0.25f);
            player.setTotalExperience(77);
            require(
                    helper,
                    player.level() == 7 && player.exp() == 0.25f && player.totalExperience() == 77,
                    "experience");
            player.setFireTicks(60);
            require(helper, player.fireTicks() == 60, "fire ticks " + player.fireTicks());
            player.setFireTicks(0);
            player.setFreezeTicks(30);
            require(helper, player.freezeTicks() == 30 && player.maxFreezeTicks() > 0, "freeze");
            player.setFreezeTicks(0);
            require(helper, player.eyeHeight() > 1.0, "eye height " + player.eyeHeight());
            require(helper, player.locale() != null, "locale");

            require(
                    helper,
                    player.addEffect(new EffectInfo("minecraft:speed", 200, 1, false, true, true)),
                    "add effect");
            require(
                    helper,
                    player.effects().size() == 1
                            && player.effects().get(0).key().equals("minecraft:speed")
                            && player.effects().get(0).amplifier() == 1,
                    "effects " + player.effects());
            require(
                    helper,
                    !player.addEffect(
                            new EffectInfo("minecraft:nothing", 20, 0, false, true, true)),
                    "unknown effect refused");
            require(helper, player.removeEffect("minecraft:speed"), "remove effect");
            require(helper, player.effects().isEmpty(), "no effects left");

            player.setEquipment(
                    EquipmentSlotKind.HEAD, ItemSnapshot.of("minecraft:diamond_helmet", 1));
            require(
                    helper,
                    player.equipment(EquipmentSlotKind.HEAD)
                            .typeKey()
                            .equals("minecraft:diamond_helmet"),
                    "equipment");
            player.setEquipment(EquipmentSlotKind.HEAD, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
            require(helper, player.equipment(EquipmentSlotKind.HEAD).isEmpty(), "cleared");

            player.sendTitle("A", "B", 5, 20, 5);
            player.clearTitle(true);
            player.playSound(
                    player.location(), "minecraft:entity.player.levelup", "MASTER", 1f, 1f, 1L);
            player.playSound(player.location(), "custom:thing", "PLAYERS", 1f, 1f, 2L);
            player.stopSound(null, null);
            player.setTabListComponents("{\"text\":\"head\"}", "{\"text\":\"foot\"}");
            player.setTabListName("Nick");
            require(helper, player.tabListName().orElse("").equals("Nick"), "tab name");
            player.setTabListName(null);
            player.setClientTime(6000, true);
            player.resetClientTime();
            player.setClientWeather(true);
            player.resetClientWeather();
            player.setCompassTarget(player.location());
            player.updateCommands();
            player.setStatistic("minecraft:custom", "minecraft:leave_game", 4);
            require(
                    helper,
                    player.statistic("minecraft:custom", "minecraft:leave_game") == 4,
                    "statistic");
            require(
                    helper,
                    player.openWorkstation("minecraft:crafting", "Crafting")
                            && game.containerMenu
                                    instanceof net.minecraft.world.inventory.CraftingMenu
                            && game.containerMenu.stillValid(game),
                    "a block-less workbench stays valid");
            player.closeInventory();
            require(helper, !player.openWorkstation("minecraft:nothing", "x"), "unknown menu");
        } finally {
            removePlayer(helper, game);
        }
        helper.succeed();
    }

    /** What a mock player's connection was sent since the last call, bundles unwrapped. */
    private static java.util.List<net.minecraft.network.protocol.Packet<?>> sent(
            ServerPlayer player) {
        java.util.List<net.minecraft.network.protocol.Packet<?>> out = new java.util.ArrayList<>();
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        // The channel's event loop only runs its queued writes when told to.
        channel.runPendingTasks();
        channel.flush();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            if (packet instanceof net.minecraft.network.protocol.game.ClientboundBundlePacket b) {
                b.subPackets().forEach(out::add);
            } else if (packet instanceof net.minecraft.network.protocol.Packet<?> p) {
                out.add(p);
            }
        }
        return out;
    }

    private static boolean added(
            java.util.List<net.minecraft.network.protocol.Packet<?>> packets, ServerPlayer target) {
        return packets.stream()
                .anyMatch(p ->
                        p
                                        instanceof
                                        net.minecraft.network.protocol.game
                                                        .ClientboundAddEntityPacket
                                                add
                                && add.getId() == target.getId());
    }

    /**
     * A hidden player stays unpaired: the tracker is asked to pair it again (what the game does
     * when the viewer comes back into range) and the Mixin refuses; a rejoin of the target keeps it
     * hidden and removes the tab entry the game sent; show pairs it again. The tracking events
     * follow the game's own pairing and unpairing.
     */
    @GameTest(template = "empty")
    public static void aHiddenPlayerStaysHiddenUntilShown(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer viewer = mockPlayer(helper);
        UUID targetId = UUID.randomUUID();
        ServerPlayer target = mockPlayer(helper, targetId);
        // Let the game send the viewer its chunks first: only then does it pair entities.
        helper.runAfterDelay(60, () -> hiddenPlayerBody(helper, bridge, viewer, target, targetId));
    }

    private static void hiddenPlayerBody(
            GameTestHelper helper,
            ErisGameBridge bridge,
            ServerPlayer viewer,
            ServerPlayer target,
            UUID targetId) {
        AtomicInteger stops = new AtomicInteger();
        AtomicInteger starts = new AtomicInteger();
        java.util.function.Consumer<
                        net.neoforged.neoforge.event.entity.player.PlayerEvent.StopTracking>
                stopListener = e -> stops.incrementAndGet();
        java.util.function.Consumer<
                        net.neoforged.neoforge.event.entity.player.PlayerEvent.StartTracking>
                startListener = e -> starts.incrementAndGet();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(stopListener);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(startListener);
        ServerPlayer again = null;
        try {
            PlayerBridge viewerBridge = bridge.wrap(viewer);
            PlayerBridge targetBridge = bridge.wrap(target);
            var tracked = helper.getLevel().getChunkSource().chunkMap.entityMap.get(target.getId());
            require(helper, tracked != null, "the target is tracked");
            // A mock player has no chunk view: give both one so the game would pair them.
            viewer.setChunkTrackingView(
                    net.minecraft.server.level.ChunkTrackingView.of(viewer.chunkPosition(), 4));
            target.setChunkTrackingView(
                    net.minecraft.server.level.ChunkTrackingView.of(target.chunkPosition(), 4));
            tracked.updatePlayer(viewer);
            var firstPackets = sent(viewer);
            require(
                    helper,
                    added(firstPackets, target),
                    "paired before hiding: "
                            + firstPackets.stream()
                                    .map(p -> p.getClass().getSimpleName())
                                    .filter(n -> n.contains("Entit"))
                                    .toList()
                            + " viewer="
                            + viewer.position()
                            + " target="
                            + target.position()
                            + " ids="
                            + viewer.getId()
                            + "/"
                            + target.getId());

            int stopBefore = stops.get();
            viewerBridge.setCanSee(targetBridge, false);
            require(helper, !viewerBridge.canSee(targetBridge), "canSee says hidden");
            require(helper, stops.get() > stopBefore, "hiding unpairs through the tracker");
            var hide = sent(viewer);
            require(
                    helper,
                    hide.stream()
                            .anyMatch(p ->
                                    p
                                            instanceof
                                            net.minecraft.network.protocol.game
                                                    .ClientboundPlayerInfoRemovePacket),
                    "the tab entry is removed");

            // The viewer leaves range and returns: the game asks the tracker to pair again.
            tracked.removePlayer(viewer);
            tracked.updatePlayer(viewer);
            require(
                    helper,
                    !added(sent(viewer), target),
                    "a hidden player is not paired when the viewer returns");

            // The target logs out and in again: still hidden.
            removePlayer(helper, target);
            sent(viewer);
            again = mockPlayer(helper, targetId);
            again.setChunkTrackingView(
                    net.minecraft.server.level.ChunkTrackingView.of(again.chunkPosition(), 4));
            var rejoin = sent(viewer);
            helper.getLevel()
                    .getChunkSource()
                    .chunkMap
                    .entityMap
                    .get(again.getId())
                    .updatePlayer(viewer);
            rejoin.addAll(sent(viewer));
            require(helper, !added(rejoin, again), "a rejoined hidden player is not paired");
            require(
                    helper,
                    rejoin.stream()
                            .anyMatch(p ->
                                    p
                                                    instanceof
                                                    net.minecraft.network.protocol.game
                                                                    .ClientboundPlayerInfoRemovePacket
                                                            remove
                                            && remove.profileIds().contains(targetId)),
                    "the tab entry the game sent for the rejoin is removed again");
            require(helper, !viewerBridge.canSee(bridge.wrap(again)), "still hidden");

            int startBefore = starts.get();
            viewerBridge.setCanSee(bridge.wrap(again), true);
            require(helper, viewerBridge.canSee(bridge.wrap(again)), "visible again");
            require(helper, added(sent(viewer), again), "showing pairs the player again");
            require(helper, starts.get() > startBefore, "showing starts tracking");
        } finally {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(stopListener);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(startListener);
            if (again != null) {
                removePlayer(helper, again);
            } else {
                removePlayer(helper, target);
            }
            removePlayer(helper, viewer);
        }
        require(
                helper,
                dev.brms.eris.mc1211.platform.MixinAudit.isApplied("ChunkMapTrackedEntityMixin"),
                "ChunkMapTrackedEntityMixin was applied");
        helper.succeed();
    }

    /**
     * A read from another thread, made again when a stalled server thread could not serve it. A
     * stall in which the server thread is serving a read is not excused: the read caused it.
     */
    private static <T> T patiently(
            GameTestHelper helper, Thread serverThread, java.util.function.Supplier<T> read) {
        var server = helper.getLevel().getServer();
        var retries = new AtomicInteger();
        while (true) {
            int asked = server.getTickCount();
            try {
                return read.get();
            } catch (IllegalStateException e) {
                if (ServerStalls.servingARead(serverThread)
                        || !ServerStalls.excuse(
                                e, server, asked, ServerStalls.STALLED_TICKS, retries)) {
                    throw e;
                }
                // A read after a stall gives up at once until a tick has ended.
                awaitNextTick(server);
            }
        }
    }

    private static void awaitNextTick(net.minecraft.server.MinecraftServer server) {
        int tick = server.getTickCount();
        while (server.getTickCount() == tick) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    /**
     * A WorldEdit-style scan from another thread: loaded terrain is read without waiting for the
     * server thread, unloaded chunks cost bounded hops, nothing deadlocks, and the server keeps
     * ticking while it runs.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void anAsyncScanNeitherDeadlocksNorStarvesTheTick(GameTestHelper helper) {
        WorldBridge world = overworld(helper);
        BlockPos near = spot(helper, 0, 0, 0);
        helper.getLevel().setBlock(near, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
        AtomicInteger scanned = new AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<String> failure =
                new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean done =
                new java.util.concurrent.atomic.AtomicBoolean();
        Thread serverThread = Thread.currentThread();
        Thread scan =
                new Thread(
                        () -> {
                            try {
                                // Loaded and published: a racy read.
                                for (int i = 0; i < 2000; i++) {
                                    String state =
                                            world.blockState(near.getX(), near.getY(), near.getZ());
                                    if (!state.equals("minecraft:gold_block")) {
                                        failure.set("read " + state);
                                        return;
                                    }
                                    scanned.incrementAndGet();
                                }
                                // Unloaded: bounded hops, several chunks.
                                for (int chunk = 0; chunk < 3; chunk++) {
                                    int x = near.getX() + 6400 + chunk * 16;
                                    patiently(
                                            helper,
                                            serverThread,
                                            () -> world.blockState(x, near.getY(), near.getZ()));
                                    patiently(
                                            helper,
                                            serverThread,
                                            () ->
                                                    world.highestBlockY(
                                                            x, near.getZ(), "MOTION_BLOCKING"));
                                    scanned.incrementAndGet();
                                }
                            } catch (Throwable t) {
                                failure.set(t.toString());
                            } finally {
                                done.set(true);
                            }
                        },
                        "eris-test-scan");
        scan.setDaemon(true);
        scan.start();
        long startTick = helper.getLevel().getServer().getTickCount();
        helper.succeedWhen(() -> {
            helper.assertTrue(done.get(), "the scan is still running");
            helper.assertTrue(failure.get() == null, "scan failed: " + failure.get());
            helper.assertTrue(
                    helper.getLevel().getServer().getTickCount() > startTick + 2,
                    "the server kept ticking");
            helper.assertTrue(scanned.get() == 2003, "scanned " + scanned.get());
        });
    }

    /**
     * A door is two captured snapshots: a cancel restores both; a damaged tool keeps its damage.
     */
    @GameTest(template = "empty")
    public static void aCancelledPlaceRestoresEveryCapturedSnapshot(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = mockPlayer(helper);
        BlockPos floor = spot(helper, 7, 0, 0);
        BlockPos lower = floor.above();
        helper.getLevel().setBlock(floor, Blocks.STONE.defaultBlockState(), 3);
        helper.getLevel().setBlock(lower, Blocks.AIR.defaultBlockState(), 3);
        helper.getLevel().setBlock(lower.above(), Blocks.AIR.defaultBlockState(), 3);
        Subscription subscription =
                bridge.blocks().hooks().placeBlock().subscribe((BlockPlace e) -> e.cancelled(true));
        try {
            UseOnContext context =
                    new UseOnContext(
                            player,
                            InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false));
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_DOOR, 3));
            player.getMainHandItem().useOn(context);
            require(
                    helper,
                    helper.getLevel().getBlockState(lower).isAir()
                            && helper.getLevel().getBlockState(lower.above()).isAir(),
                    "both halves of the door are restored");
            require(helper, player.getMainHandItem().getCount() == 3, "and the stack is whole");

            ItemStack flint = new ItemStack(Items.FLINT_AND_STEEL);
            flint.setDamageValue(5);
            player.setItemInHand(InteractionHand.MAIN_HAND, flint);
            player.getMainHandItem().useOn(context);
            require(
                    helper,
                    helper.getLevel().getBlockState(lower).isAir(),
                    "the fire was not left behind");
            require(
                    helper,
                    player.getMainHandItem().getDamageValue() == 5,
                    "the tool keeps its damage: " + player.getMainHandItem().getDamageValue());
        } finally {
            subscription.close();
            removePlayer(helper, player);
        }
        helper.succeed();
    }
}
