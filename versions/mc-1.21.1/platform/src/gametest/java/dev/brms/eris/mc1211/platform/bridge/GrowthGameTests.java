// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockFade;
import dev.brms.eris.bridge.BlockGrow;
import dev.brms.eris.bridge.GrowthHooks;
import dev.brms.eris.bridge.LeavesDecay;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.ScriptedRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the growth and fade hooks of ADR-064. Hooks are global, so the tests run in
 * their own batch and keep to their own blocks.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class GrowthGameTests {

    private static final String BATCH = "eris_growth";
    private static final int FLAGS = 2 | 16;

    private GrowthGameTests() {}

    // --- harness -----------------------------------------------------------------------------

    /** Every payload of the three hooks, and what the handlers answer. */
    private static final class Listener implements AutoCloseable {
        final List<BlockGrow> grows = new ArrayList<>();
        final List<BlockFade> fades = new ArrayList<>();
        final List<LeavesDecay> decays = new ArrayList<>();
        boolean refuse;
        String edit;
        private final Subscription grow;
        private final Subscription fade;
        private final Subscription decay;

        Listener(GameTestHelper helper) {
            GrowthHooks hooks = hooks(helper);
            grow =
                    hooks.grow()
                            .subscribe(event -> {
                                grows.add(event);
                                if (edit != null) {
                                    event.newState(edit);
                                }
                                event.cancelled(refuse);
                            });
            fade =
                    hooks.fade()
                            .subscribe(event -> {
                                fades.add(event);
                                event.cancelled(refuse);
                            });
            decay =
                    hooks.leavesDecay()
                            .subscribe(event -> {
                                decays.add(event);
                                event.cancelled(refuse);
                            });
        }

        @Override
        public void close() {
            grow.close();
            fade.close();
            decay.close();
        }
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static GrowthHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.blocks().hooks().growth();
    }

    private static BlockPos scene(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 3, 2));
        for (BlockPos pos :
                BlockPos.betweenClosed(origin.offset(-2, -2, -2), origin.offset(2, 4, 2))) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
        }
        return origin;
    }

    private static void set(GameTestHelper helper, BlockPos pos, BlockState state) {
        helper.getLevel().setBlock(pos, state, FLAGS);
    }

    private static BlockState at(GameTestHelper helper, BlockPos pos) {
        return helper.getLevel().getBlockState(pos);
    }

    private static void randomTick(GameTestHelper helper, BlockPos pos) {
        at(helper, pos).randomTick(helper.getLevel(), pos, new ScriptedRandom());
    }

    private static void tick(GameTestHelper helper, BlockPos pos) {
        at(helper, pos).tick(helper.getLevel(), pos, new ScriptedRandom());
    }

    private static void bonemeal(GameTestHelper helper, BlockPos pos) {
        BlockState state = at(helper, pos);
        ((BonemealableBlock) state.getBlock())
                .performBonemeal(helper.getLevel(), helper.getLevel().random, pos, state);
    }

    /** Repeats {@code action} until {@code done}: some ticks roll on the level's own random. */
    private static void until(
            GameTestHelper helper, java.util.function.BooleanSupplier done, Runnable action) {
        for (int i = 0; i < 40000 && !done.getAsBoolean(); i++) {
            action.run();
        }
        require(helper, done.getAsBoolean(), "the game never reached the site");
    }

    private static BlockCoord coord(BlockPos pos) {
        return new BlockCoord(pos.getX(), pos.getY(), pos.getZ());
    }

    private static String text(BlockState state) {
        return McBlocks.format(state);
    }

    /** Counts NeoForge's post event, which must not announce a refused growth. */
    private static int postsDuring(Runnable action) {
        int[] posts = {0};
        Consumer<CropGrowEvent.Post> listener = event -> posts[0]++;
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, CropGrowEvent.Post.class, listener);
        try {
            action.run();
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
        }
        return posts[0];
    }

    /**
     * Runs one growth site refused, then allowed: one question with the expected state, nothing
     * changed and no post event when refused, {@code grown} at {@code target} when allowed.
     */
    private static void grows(
            GameTestHelper helper,
            Listener listener,
            BlockPos target,
            BlockState grown,
            Runnable action) {
        BlockState before = at(helper, target);
        listener.grows.clear();
        listener.refuse = true;
        int posts = postsDuring(action);
        require(helper, listener.grows.size() == 1, "asked " + listener.grows.size() + " times");
        BlockGrow asked = listener.grows.get(0);
        require(helper, asked.position().equals(coord(target)), "position " + asked.position());
        require(helper, asked.newState().equals(text(grown)), "state " + asked.newState());
        require(helper, at(helper, target) == before, "refused growth wrote " + at(helper, target));
        require(helper, posts == 0, "refused growth was announced");
        listener.grows.clear();
        listener.refuse = false;
        action.run();
        require(helper, listener.grows.size() == 1, "allowed: asked " + listener.grows.size());
        require(helper, at(helper, target) == grown, "allowed growth gave " + at(helper, target));
    }

    /** Runs one fade site refused, then allowed. */
    private static void fades(
            GameTestHelper helper,
            Listener listener,
            BlockPos target,
            BlockState newState,
            Runnable action) {
        BlockState before = at(helper, target);
        listener.fades.clear();
        listener.refuse = true;
        action.run();
        require(helper, listener.fades.size() == 1, "asked " + listener.fades.size() + " times");
        BlockFade asked = listener.fades.get(0);
        require(helper, asked.position().equals(coord(target)), "position " + asked.position());
        require(helper, asked.newState().equals(text(newState)), "state " + asked.newState());
        require(helper, at(helper, target) == before, "refused fade left " + at(helper, target));
        listener.fades.clear();
        listener.refuse = false;
        set(helper, target, before);
        action.run();
        require(helper, listener.fades.size() == 1, "allowed: asked " + listener.fades.size());
        require(helper, at(helper, target) != before, "allowed fade changed nothing");
    }

    private static List<ItemEntity> items(GameTestHelper helper, BlockPos pos) {
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1.5));
    }

    // --- growth ------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void growthCropByTickAndByBoneMeal(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        set(helper, pos.below(), Blocks.FARMLAND.defaultBlockState());
        BlockState wheat = Blocks.WHEAT.defaultBlockState();
        set(helper, pos, wheat);
        try (Listener listener = new Listener(helper)) {
            grows(
                    helper,
                    listener,
                    pos,
                    wheat.setValue(BlockStateProperties.AGE_7, 1),
                    () -> randomTick(helper, pos));
            listener.grows.clear();
            listener.refuse = true;
            BlockState before = at(helper, pos);
            bonemeal(helper, pos);
            require(helper, listener.grows.size() == 1, "bone meal asked");
            require(helper, at(helper, pos) == before, "refused bone meal grew the crop");
            listener.refuse = false;
            listener.edit = "minecraft:wheat[age=6]";
            bonemeal(helper, pos);
            require(
                    helper,
                    at(helper, pos) == wheat.setValue(BlockStateProperties.AGE_7, 6),
                    "edited state " + at(helper, pos));
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void growthCocoaNetherWartAndBerries(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        try (Listener listener = new Listener(helper)) {
            BlockState cocoa = Blocks.COCOA.defaultBlockState();
            set(helper, pos, cocoa);
            listener.refuse = true;
            require(
                    helper,
                    postsDuring(() ->
                            until(
                                    helper,
                                    () -> !listener.grows.isEmpty(),
                                    () -> randomTick(helper, pos)))
                            == 0,
                    "refused cocoa announced");
            require(helper, at(helper, pos) == cocoa, "refused cocoa grew");
            listener.refuse = false;
            listener.grows.clear();
            until(helper, () -> at(helper, pos) != cocoa, () -> randomTick(helper, pos));
            listener.refuse = true;
            BlockState older = at(helper, pos);
            bonemeal(helper, pos);
            require(helper, at(helper, pos) == older, "refused cocoa bone meal grew");

            set(helper, pos.below(), Blocks.SOUL_SAND.defaultBlockState());
            BlockState wart = Blocks.NETHER_WART.defaultBlockState();
            set(helper, pos, wart);
            grows(
                    helper,
                    listener,
                    pos,
                    wart.setValue(BlockStateProperties.AGE_3, 1),
                    () -> randomTick(helper, pos));

            set(helper, pos.below(), Blocks.GRASS_BLOCK.defaultBlockState());
            BlockState bush = Blocks.SWEET_BERRY_BUSH.defaultBlockState();
            set(helper, pos, bush);
            grows(
                    helper,
                    listener,
                    pos,
                    bush.setValue(BlockStateProperties.AGE_3, 1),
                    () -> randomTick(helper, pos));
            listener.refuse = true;
            BlockState berries = at(helper, pos);
            bonemeal(helper, pos);
            require(helper, at(helper, pos) == berries, "refused berry bone meal grew");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void growthPitcherCropRefusedHasNoUpperHalf(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        set(helper, pos.below(), Blocks.FARMLAND.defaultBlockState());
        BlockState crop =
                Blocks.PITCHER_CROP.defaultBlockState().setValue(BlockStateProperties.AGE_4, 2);
        set(helper, pos, crop);
        try (Listener listener = new Listener(helper)) {
            listener.refuse = true;
            randomTick(helper, pos);
            require(helper, listener.grows.size() == 1, "asked " + listener.grows.size());
            require(helper, at(helper, pos) == crop, "refused pitcher grew");
            require(helper, at(helper, pos.above()).isAir(), "refused pitcher has an upper half");
            listener.refuse = false;
            randomTick(helper, pos);
            require(helper, at(helper, pos.above()).is(Blocks.PITCHER_CROP), "no upper half");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void growthStemAgesAndBearsFruit(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        BlockPos beside = pos.north();
        set(helper, pos.below(), Blocks.FARMLAND.defaultBlockState());
        set(helper, beside.below(), Blocks.DIRT.defaultBlockState());
        BlockState stem = Blocks.MELON_STEM.defaultBlockState();
        set(helper, pos, stem);
        try (Listener listener = new Listener(helper)) {
            grows(
                    helper,
                    listener,
                    pos,
                    stem.setValue(BlockStateProperties.AGE_7, 1),
                    () -> randomTick(helper, pos));

            BlockState ripe = stem.setValue(BlockStateProperties.AGE_7, 7);
            set(helper, pos, ripe);
            listener.grows.clear();
            listener.refuse = true;
            int posts = postsDuring(() -> randomTick(helper, pos));
            require(helper, listener.grows.size() == 1, "fruit asked " + listener.grows.size());
            require(helper, listener.grows.get(0).position().equals(coord(beside)), "fruit place");
            require(helper, at(helper, beside).isAir(), "refused fruit appeared");
            require(helper, at(helper, pos) == ripe, "refused fruit attached the stem");
            require(helper, posts == 0, "refused fruit was announced");

            // Bone meal reaching full age ticks the stem: a refused age asks once and bears none.
            BlockState young = stem.setValue(BlockStateProperties.AGE_7, 6);
            set(helper, pos, young);
            listener.grows.clear();
            bonemeal(helper, pos);
            require(helper, listener.grows.size() == 1, "bone meal asked " + listener.grows.size());
            require(helper, at(helper, pos) == young, "refused stem bone meal grew");
            require(helper, at(helper, beside).isAir(), "refused stem bone meal bore fruit");

            listener.refuse = false;
            set(helper, pos, ripe);
            randomTick(helper, pos);
            require(helper, at(helper, beside).is(Blocks.MELON), "no melon");
            require(helper, at(helper, pos).is(Blocks.ATTACHED_MELON_STEM), "stem not attached");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void growthSugarCaneAndCactusStillResetTheirAge(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        try (Listener listener = new Listener(helper)) {
            for (Block block : new Block[] {Blocks.SUGAR_CANE, Blocks.CACTUS}) {
                set(helper, pos.below(), Blocks.SAND.defaultBlockState());
                set(helper, pos.above(), Blocks.AIR.defaultBlockState());
                BlockState old =
                        block.defaultBlockState().setValue(BlockStateProperties.AGE_15, 15);
                set(helper, pos, old);
                listener.grows.clear();
                listener.refuse = true;
                int posts = postsDuring(() -> randomTick(helper, pos));
                require(helper, listener.grows.size() == 1, block + " asked");
                require(
                        helper,
                        listener.grows.get(0).position().equals(coord(pos.above())),
                        block + " position");
                require(helper, at(helper, pos.above()).isAir(), "refused " + block + " grew");
                require(helper, at(helper, pos) == block.defaultBlockState(), block + " age kept");
                require(helper, posts == 0, "refused " + block + " announced");
                // A later tick that only ages is announced again, and asks nothing.
                listener.grows.clear();
                int later = postsDuring(() -> randomTick(helper, pos));
                require(helper, listener.grows.isEmpty(), block + " asked for its age");
                require(helper, block != Blocks.CACTUS || later == 1, "age tick not announced");
                listener.refuse = false;
                set(helper, pos, old);
                randomTick(helper, pos);
                require(helper, at(helper, pos.above()).is(block), "allowed " + block);
                set(helper, pos.above(), Blocks.AIR.defaultBlockState());
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void growthVineChorusAndAmethyst(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        ServerLevel level = helper.getLevel();
        try (Listener listener = new Listener(helper)) {
            // A vine under a solid block gets a face on top of itself.
            set(helper, pos.north(), Blocks.STONE.defaultBlockState());
            set(helper, pos.above(), Blocks.STONE.defaultBlockState());
            BlockState vine =
                    Blocks.VINE.defaultBlockState().setValue(BlockStateProperties.NORTH, true);
            set(helper, pos, vine);
            listener.refuse = true;
            until(
                    helper,
                    () -> !listener.grows.isEmpty(),
                    () -> {
                        ScriptedRandom random = new ScriptedRandom();
                        random.first = Direction.UP.ordinal();
                        vine.randomTick(level, pos, random);
                    });
            require(helper, at(helper, pos) == vine, "refused vine grew");
            require(helper, listener.grows.get(0).position().equals(coord(pos)), "vine position");

            scene(helper);
            set(helper, pos.below(), Blocks.STONE.defaultBlockState());
            BlockState flower =
                    Blocks.CHORUS_FLOWER
                            .defaultBlockState()
                            .setValue(BlockStateProperties.AGE_5, 4);
            set(helper, pos, flower);
            grows(
                    helper,
                    listener,
                    pos,
                    flower.setValue(BlockStateProperties.AGE_5, 5),
                    () -> randomTick(helper, pos));

            scene(helper);
            set(helper, pos, Blocks.BUDDING_AMETHYST.defaultBlockState());
            BlockState small =
                    Blocks.SMALL_AMETHYST_BUD
                            .defaultBlockState()
                            .setValue(BlockStateProperties.FACING, Direction.DOWN);
            set(helper, pos.below(), small);
            BlockState medium =
                    Blocks.MEDIUM_AMETHYST_BUD
                            .defaultBlockState()
                            .setValue(BlockStateProperties.FACING, Direction.DOWN);
            grows(helper, listener, pos.below(), medium, () -> randomTick(helper, pos));
            set(helper, pos.below(), Blocks.AIR.defaultBlockState());
            listener.grows.clear();
            randomTick(helper, pos);
            require(helper, listener.grows.isEmpty(), "a new small bud is a spread, not a growth");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void growthTurtleEggCracksAndHatches(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        set(helper, pos.below(), Blocks.SAND.defaultBlockState());
        BlockState egg = Blocks.TURTLE_EGG.defaultBlockState();
        set(helper, pos, egg);
        try (Listener listener = new Listener(helper)) {
            listener.refuse = true;
            until(helper, () -> !listener.grows.isEmpty(), () -> randomTick(helper, pos));
            require(helper, at(helper, pos) == egg, "refused egg cracked");
            listener.refuse = false;
            listener.edit = text(egg.setValue(BlockStateProperties.HATCH, 2));
            until(helper, () -> at(helper, pos) != egg, () -> randomTick(helper, pos));
            require(
                    helper,
                    at(helper, pos) == egg.setValue(BlockStateProperties.HATCH, 2),
                    "edited egg " + at(helper, pos));
            listener.edit = null;
            listener.refuse = true;
            until(helper, () -> !listener.fades.isEmpty(), () -> randomTick(helper, pos));
            require(helper, at(helper, pos).is(Blocks.TURTLE_EGG), "refused egg hatched");
            require(
                    helper,
                    listener.fades.get(0).newState().equals(text(Blocks.AIR.defaultBlockState())),
                    "hatch state");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void growthSnifferEggRefusedHatchesLater(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        ServerLevel level = helper.getLevel();
        set(helper, pos.below(), Blocks.STONE.defaultBlockState());
        BlockState egg = Blocks.SNIFFER_EGG.defaultBlockState();
        set(helper, pos, egg);
        try (Listener listener = new Listener(helper)) {
            for (int hatch = 0; hatch <= 2; hatch++) {
                BlockState now = egg.setValue(BlockStateProperties.HATCH, hatch);
                set(helper, pos, now);
                level.getBlockTicks().clearArea(new BoundingBox(pos));
                listener.refuse = true;
                tick(helper, pos);
                require(helper, at(helper, pos) == now, "refused egg changed at " + hatch);
                require(
                        helper,
                        level.getBlockTicks().hasScheduledTick(pos, Blocks.SNIFFER_EGG),
                        "refused egg has no next tick at " + hatch);
                listener.refuse = false;
                tick(helper, pos);
                require(helper, at(helper, pos) != now, "egg did not go on at " + hatch);
            }
            require(
                    helper,
                    listener.grows.size() == 4 && listener.fades.size() == 2,
                    "grow " + listener.grows.size() + ", fade " + listener.fades.size());
        }
        level.getEntitiesOfClass(
                        net.minecraft.world.entity.animal.sniffer.Sniffer.class,
                        new AABB(pos).inflate(3))
                .forEach(net.minecraft.world.entity.Entity::discard);
        level.getBlockTicks().clearArea(new BoundingBox(pos));
        helper.succeed();
    }

    // --- fade --------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void fadeFrostedIceCoralAndRedstoneOre(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        set(helper, pos.below(), Blocks.STONE.defaultBlockState());
        set(helper, pos.north(), Blocks.STONE.defaultBlockState());
        // Frosted ice melts only in raw brightness above 7 (FrostedIceBlock#tick), and the
        // GameTest server runs the daylight cycle: pin noon, or a long run reaches dusk.
        ServerLevel level = helper.getLevel();
        long before = level.getDayTime();
        level.setDayTime(6000);
        level.updateSkyBrightness();
        try (Listener listener = new Listener(helper)) {
            BlockState ice =
                    Blocks.FROSTED_ICE.defaultBlockState().setValue(BlockStateProperties.AGE_3, 3);
            set(helper, pos, ice);
            fades(helper, listener, pos, Blocks.WATER.defaultBlockState(), () -> tick(helper, pos));
            set(helper, pos, Blocks.AIR.defaultBlockState());

            Block[][] coral = {
                {Blocks.TUBE_CORAL_BLOCK, Blocks.DEAD_TUBE_CORAL_BLOCK},
                {Blocks.TUBE_CORAL, Blocks.DEAD_TUBE_CORAL},
                {Blocks.TUBE_CORAL_FAN, Blocks.DEAD_TUBE_CORAL_FAN},
                {Blocks.TUBE_CORAL_WALL_FAN, Blocks.DEAD_TUBE_CORAL_WALL_FAN}
            };
            for (Block[] pair : coral) {
                BlockState alive = pair[0].defaultBlockState();
                BlockState dead = pair[1].defaultBlockState();
                if (alive.hasProperty(BlockStateProperties.WATERLOGGED)) {
                    alive = alive.setValue(BlockStateProperties.WATERLOGGED, false);
                    dead = dead.setValue(BlockStateProperties.WATERLOGGED, false);
                }
                set(helper, pos, alive);
                fades(helper, listener, pos, dead, () -> tick(helper, pos));
            }

            BlockState ore = Blocks.REDSTONE_ORE.defaultBlockState();
            set(helper, pos, ore.setValue(BlockStateProperties.LIT, true));
            fades(helper, listener, pos, ore, () -> randomTick(helper, pos));
        } finally {
            level.setDayTime(before);
            level.updateSkyBrightness();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fadeFarmlandGrassAndNylium(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        BlockState dirt = Blocks.DIRT.defaultBlockState();
        try (Listener listener = new Listener(helper)) {
            BlockState farm = Blocks.FARMLAND.defaultBlockState();
            set(helper, pos, farm);
            fades(
                    helper,
                    listener,
                    pos,
                    dirt,
                    () -> FarmBlock.turnToDirt(null, at(helper, pos), helper.getLevel(), pos));
            set(helper, pos.above(), Blocks.STONE.defaultBlockState());
            set(helper, pos, farm);
            fades(helper, listener, pos, dirt, () -> tick(helper, pos));
            set(helper, pos, Blocks.GRASS_BLOCK.defaultBlockState());
            fades(helper, listener, pos, dirt, () -> randomTick(helper, pos));
            set(helper, pos, Blocks.CRIMSON_NYLIUM.defaultBlockState());
            fades(
                    helper,
                    listener,
                    pos,
                    Blocks.NETHERRACK.defaultBlockState(),
                    () -> randomTick(helper, pos));
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fadeScaffoldingAndFrogspawn(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        ServerLevel level = helper.getLevel();
        BlockState air = Blocks.AIR.defaultBlockState();
        try (Listener listener = new Listener(helper)) {
            // Far from support already: it falls. Fresh without support: it breaks.
            for (int distance : new int[] {7, 0}) {
                set(
                        helper,
                        pos,
                        Blocks.SCAFFOLDING
                                .defaultBlockState()
                                .setValue(BlockStateProperties.STABILITY_DISTANCE, distance));
                fades(helper, listener, pos, air, () -> tick(helper, pos));
            }
            level.getEntitiesOfClass(FallingBlockEntity.class, new AABB(pos).inflate(3))
                    .forEach(net.minecraft.world.entity.Entity::discard);
            items(helper, pos).forEach(net.minecraft.world.entity.Entity::discard);

            scene(helper);
            set(helper, pos.below(2), Blocks.STONE.defaultBlockState());
            set(helper, pos.below(), Blocks.WATER.defaultBlockState());
            set(helper, pos, Blocks.FROGSPAWN.defaultBlockState());
            fades(helper, listener, pos, air, () -> tick(helper, pos));
        }
        level.getEntitiesOfClass(
                        net.minecraft.world.entity.animal.frog.Tadpole.class,
                        new AABB(pos).inflate(3))
                .forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fadeFireGoesOut(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        ServerLevel level = helper.getLevel();
        BlockState air = Blocks.AIR.defaultBlockState();
        var rule =
                level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOFIRETICK);
        boolean before = rule.get();
        rule.set(true, level.getServer());
        try (Listener listener = new Listener(helper)) {
            set(helper, pos.below(), Blocks.STONE.defaultBlockState());
            BlockState old =
                    Blocks.FIRE.defaultBlockState().setValue(BlockStateProperties.AGE_15, 4);
            set(helper, pos, old);
            fades(helper, listener, pos, air, () -> tick(helper, pos));

            // The support goes: the shape update answers the fire itself on a refusal.
            set(helper, pos, old);
            set(helper, pos.below(), air);
            listener.fades.clear();
            listener.refuse = true;
            BlockState kept =
                    at(helper, pos).updateShape(Direction.DOWN, air, level, pos, pos.below());
            require(helper, kept == old, "refused shape update gave " + kept);
            require(helper, listener.fades.size() == 1, "asked " + listener.fades.size());
            listener.refuse = false;
            require(
                    helper,
                    at(helper, pos)
                            .updateShape(Direction.DOWN, air, level, pos, pos.below())
                            .isAir(),
                    "allowed shape update");

            // Placed in mid-air.
            set(helper, pos, air);
            listener.fades.clear();
            listener.refuse = true;
            level.setBlock(pos, Blocks.FIRE.defaultBlockState(), 2);
            require(helper, at(helper, pos).is(Blocks.FIRE), "refused fire went out on placement");
            require(helper, !listener.fades.isEmpty(), "placement never asked");
            set(helper, pos, air);
        } finally {
            rule.set(before, level.getServer());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 1200)
    public static void fadeSnowAndIceByBlockLight(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        BlockPos snow = pos;
        BlockPos ice = pos.east(2);
        set(helper, snow.below(), Blocks.STONE.defaultBlockState());
        set(helper, ice.below(), Blocks.STONE.defaultBlockState());
        set(helper, snow, Blocks.SNOW.defaultBlockState());
        set(helper, ice, Blocks.ICE.defaultBlockState());
        set(helper, snow.north(), Blocks.GLOWSTONE.defaultBlockState());
        set(helper, ice.north(), Blocks.GLOWSTONE.defaultBlockState());
        // The light engine works on its own thread and the test server does not pace its
        // ticks, so wait for the light itself instead of a number of ticks.
        helper.startSequence()
                .thenWaitUntil(() -> {
                    var level = helper.getLevel();
                    require(
                            helper,
                            level.getBrightness(LightLayer.BLOCK, snow) > 11
                                    && level.getBrightness(LightLayer.BLOCK, ice) > 11,
                            "glowstone light not computed yet");
                })
                .thenExecute(() -> {
                    try (Listener listener = new Listener(helper)) {
                        listener.refuse = true;
                        items(helper, snow).forEach(net.minecraft.world.entity.Entity::discard);
                        randomTick(helper, snow);
                        require(helper, listener.fades.size() == 1, "snow never asked");
                        require(helper, at(helper, snow).is(Blocks.SNOW), "refused snow melted");
                        require(helper, items(helper, snow).isEmpty(), "refused snow dropped");
                        listener.refuse = false;
                        randomTick(helper, snow);
                        require(helper, at(helper, snow).isAir(), "snow stayed");
                        fades(
                                helper,
                                listener,
                                ice,
                                Blocks.WATER.defaultBlockState(),
                                () -> randomTick(helper, ice));
                        set(helper, ice, Blocks.AIR.defaultBlockState());
                    }
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fadeLeavesDecay(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState();
        set(helper, pos, leaves);
        try (Listener listener = new Listener(helper)) {
            listener.refuse = true;
            randomTick(helper, pos);
            require(helper, listener.decays.size() == 1, "asked " + listener.decays.size());
            require(helper, listener.decays.get(0).position().equals(coord(pos)), "position");
            require(helper, at(helper, pos) == leaves, "refused leaves decayed");
            listener.refuse = false;
            try (Subscription replace =
                    hooks(helper)
                            .leavesDecay()
                            .subscribe(e -> set(helper, pos, Blocks.STONE.defaultBlockState()))) {
                randomTick(helper, pos);
                require(helper, at(helper, pos).is(Blocks.STONE), "a handler's block was removed");
            }
            set(helper, pos, leaves);
            randomTick(helper, pos);
            require(helper, at(helper, pos).isAir(), "leaves stayed");
        }
        items(helper, pos).forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    // --- switches, threads, mixins -----------------------------------------------------------

    private static boolean switches(boolean grow, boolean fade, boolean decay) {
        return (GrowthMixinSupport.grow() != null) == grow
                && (GrowthMixinSupport.fade() != null) == fade
                && (GrowthMixinSupport.decay() != null) == decay;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void growthSitesAreSwitchedOnOnlyByTheirOwnListeners(GameTestHelper helper) {
        GrowthHooks hooks = hooks(helper);
        require(helper, switches(false, false, false), "a switch is on without a listener");
        try (Subscription grow = hooks.grow().subscribe(e -> {})) {
            require(helper, switches(true, false, false), "grow only");
        }
        try (Subscription fade = hooks.fade().subscribe(e -> {})) {
            require(helper, switches(false, true, false), "fade only");
        }
        try (Subscription decay = hooks.leavesDecay().subscribe(e -> {})) {
            require(helper, switches(false, false, true), "decay only");
        }
        require(helper, switches(false, false, false), "after the listeners left");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void growthOffThreadAsksNothing(GameTestHelper helper) {
        BlockPos pos = scene(helper);
        ServerLevel level = helper.getLevel();
        try (Listener listener = new Listener(helper)) {
            listener.refuse = true;
            boolean refused =
                    CompletableFuture.supplyAsync(() ->
                                    GrowthMixinSupport.fadeRefused(
                                            level, pos, Blocks.AIR.defaultBlockState()))
                            .join();
            require(helper, !refused && listener.fades.isEmpty(), "asked off the server thread");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void growthMixinsApplied(GameTestHelper helper) {
        for (String mixin :
                new String[] {
                    "CropGrowMixin",
                    "CocoaGrowMixin",
                    "NetherWartGrowMixin",
                    "PitcherCropGrowMixin",
                    "StemGrowMixin",
                    "SugarCaneGrowMixin",
                    "CactusGrowMixin",
                    "SweetBerryGrowMixin",
                    "CropGrowPostMixin",
                    "VineGrowMixin",
                    "ChorusFlowerGrowMixin",
                    "BuddingAmethystGrowMixin",
                    "TurtleEggHatchMixin",
                    "SnifferEggHatchMixin",
                    "CoralFadeMixin",
                    "IceFadeMixin",
                    "SnowLayerFadeMixin",
                    "GrassFadeMixin",
                    "NyliumFadeMixin",
                    "RedStoneOreFadeMixin",
                    "ScaffoldingFadeMixin",
                    "FrogspawnFadeMixin",
                    "BaseFireFadeMixin",
                    "FireFadeMixin",
                    "FarmFadeMixin",
                    "LeavesDecayMixin"
                }) {
            // Mixins apply when their target loads: the block registry loaded them all.
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }
}
