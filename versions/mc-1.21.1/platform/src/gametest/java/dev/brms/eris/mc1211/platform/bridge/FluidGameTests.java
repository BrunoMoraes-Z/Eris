// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockFlow;
import dev.brms.eris.bridge.BlockForm;
import dev.brms.eris.bridge.BlockHooks;
import dev.brms.eris.bridge.BlockIgnite;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.PlayerBucket;
import dev.brms.eris.bridge.PlayerHooks;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.FluidMixinSupport;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.OrderProbe;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModFluids;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.Cod;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The fluid and bucket hooks of ADR-039. A fluid is ticked by hand, so each test sees one spread;
 * buckets are used with the client's own packet. Each test subscribes and closes its listeners in
 * the same tick, except the one that watches the game's scheduler, which has its own batch.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class FluidGameTests {

    private static final String BATCH = "eris_fluid";

    private FluidGameTests() {}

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

    private static BlockHooks hooks(GameTestHelper helper) {
        return bridge(helper).blocks().hooks();
    }

    private static PlayerHooks players(GameTestHelper helper) {
        return bridge(helper).hooks();
    }

    private static BlockCoord coord(BlockPos pos) {
        return new BlockCoord(pos.getX(), pos.getY(), pos.getZ());
    }

    /** A stone box of 7x6x7 around {@code centre}, hollow above the floor at {@code centre - 1}. */
    private static BlockPos room(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = helper.absolutePos(new BlockPos(3, 3, 3));
        clear(helper, centre);
        for (BlockPos pos :
                BlockPos.betweenClosed(centre.offset(-2, -1, -2), centre.offset(2, -1, 2))) {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 2 | 16);
        }
        return centre;
    }

    private static void clear(GameTestHelper helper, BlockPos centre) {
        ServerLevel level = helper.getLevel();
        for (BlockPos pos :
                BlockPos.betweenClosed(centre.offset(-3, -3, -3), centre.offset(3, 3, 3))) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        level.getEntitiesOfClass(Cod.class, new AABB(centre).inflate(4)).forEach(Cod::discard);
    }

    private static void put(GameTestHelper helper, BlockPos pos, Block block) {
        put(helper, pos, block.defaultBlockState());
    }

    private static void put(GameTestHelper helper, BlockPos pos, BlockState state) {
        helper.getLevel().setBlock(pos, state, 2 | 16);
    }

    private static boolean is(GameTestHelper helper, BlockPos pos, Block block) {
        return helper.getLevel().getBlockState(pos).is(block);
    }

    /** One tick of the fluid at {@code pos}, as the scheduler would run it. */
    private static void tick(GameTestHelper helper, BlockPos pos) {
        ServerLevel level = helper.getLevel();
        level.getFluidState(pos).tick(level, pos);
    }

    // --- the Mixins were applied ------------------------------------------------------------

    private static void applied(GameTestHelper helper, String mixin) {
        require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void flowingFluidMixinApplied(GameTestHelper helper) {
        applied(helper, "FlowingFluidMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bucketItemMixinApplied(GameTestHelper helper) {
        applied(helper, "BucketItemMixin");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void solidBucketCancelMixinApplied(GameTestHelper helper) {
        applied(helper, "SolidBucketCancelMixin");
    }

    // --- switches ----------------------------------------------------------------------------

    private static void requireSwitches(
            GameTestHelper helper, boolean place, boolean flow, boolean bucket, String when) {
        require(
                helper,
                (FluidMixinSupport.place() != null) == place
                        && (FluidMixinSupport.flow() != null) == flow
                        && (FluidMixinSupport.bucket() != null) == bucket,
                "wrong switches with " + when);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eachFluidSiteIsSwitchedOnOnlyByItsOwnListeners(GameTestHelper helper) {
        BlockHooks hooks = hooks(helper);
        requireSwitches(helper, false, false, false, "no listener");
        try (Subscription flow = hooks.flow().subscribe(e -> {})) {
            requireSwitches(helper, false, true, false, "flow only");
        }
        try (Subscription form = hooks.form().subscribe(e -> {})) {
            requireSwitches(helper, true, false, false, "form only");
        }
        try (Subscription ignite = hooks.ignite().subscribe(e -> {})) {
            requireSwitches(helper, true, false, false, "ignite only");
        }
        try (Subscription bucket = players(helper).bucket().subscribe(e -> {})) {
            requireSwitches(helper, false, false, true, "bucket only");
        }
        requireSwitches(helper, false, false, false, "after the listeners left");
        helper.succeed();
    }

    // --- flow --------------------------------------------------------------------------------

    private static List<BlockSide> sides(List<BlockFlow> events, BlockPos source) {
        return events.stream()
                .filter(e -> e.source().equals(coord(source)))
                .map(BlockFlow::direction)
                .sorted()
                .toList();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFlowAsksOncePerSideAndARefusedSideStaysEmpty(GameTestHelper helper) {
        BlockPos centre = room(helper);
        List<BlockFlow> seen = new ArrayList<>();
        BlockSide[] refused = {null};
        try {
            for (Fluid fluid : List.of(Fluids.WATER, Fluids.LAVA, TestModFluids.source)) {
                BlockState source = fluid.defaultFluidState().createLegacyBlock();
                try (Subscription flow =
                        hooks(helper)
                                .flow()
                                .subscribe((BlockFlow e) -> {
                                    seen.add(e);
                                    e.cancelled(e.direction() == refused[0]);
                                })) {
                    for (BlockSide refuse : new BlockSide[] {null, BlockSide.EAST}) {
                        clearRoom(helper, centre);
                        put(helper, centre, source);
                        refused[0] = refuse;
                        seen.clear();
                        tick(helper, centre);
                        String what = fluid + " refused=" + refuse;
                        require(
                                helper,
                                sides(seen, centre)
                                                .equals(
                                                        List.of(
                                                                BlockSide.NORTH,
                                                                BlockSide.SOUTH,
                                                                BlockSide.WEST,
                                                                BlockSide.EAST))
                                        && seen.size() == 4,
                                what + " asked " + sides(seen, centre));
                        for (Direction side : Direction.Plane.HORIZONTAL) {
                            boolean empty =
                                    helper.getLevel().getBlockState(centre.relative(side)).isAir();
                            require(
                                    helper,
                                    empty == (refuse == BlockSide.EAST && side == Direction.EAST),
                                    what + " " + side + " empty=" + empty);
                        }
                    }
                }
                // No listener: the game's own spread.
                clearRoom(helper, centre);
                put(helper, centre, source);
                seen.clear();
                tick(helper, centre);
                require(
                        helper,
                        seen.isEmpty() && !helper.getLevel().getBlockState(centre.east()).isAir(),
                        fluid + " without a listener");
            }
        } finally {
            clear(helper, centre);
        }
        helper.succeed();
    }

    private static void clearRoom(GameTestHelper helper, BlockPos centre) {
        clear(helper, centre);
        room(helper);
    }

    /** A source with three source neighbours, a free east side and air below. */
    private static void overAHole(GameTestHelper helper, BlockPos centre, Fluid fluid) {
        clear(helper, centre);
        BlockState source = fluid.defaultFluidState().createLegacyBlock();
        put(helper, centre.below(2), Blocks.STONE);
        for (BlockPos pos : List.of(centre, centre.north(), centre.south(), centre.west())) {
            put(helper, pos, source);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedDownFlowEndsTheSpread(GameTestHelper helper) {
        BlockPos centre = helper.absolutePos(new BlockPos(3, 3, 3));
        List<BlockFlow> seen = new ArrayList<>();
        boolean[] refuse = {false};
        try (Subscription flow =
                hooks(helper)
                        .flow()
                        .subscribe((BlockFlow e) -> {
                            seen.add(e);
                            e.cancelled(refuse[0] && e.direction() == BlockSide.DOWN);
                        })) {
            for (Fluid fluid : List.of(Fluids.WATER, TestModFluids.source)) {
                // Refused, then allowed again: the memory of a refusal does not stay.
                for (boolean cancel : new boolean[] {true, false}) {
                    overAHole(helper, centre, fluid);
                    refuse[0] = cancel;
                    seen.clear();
                    tick(helper, centre);
                    String what = fluid + " refused=" + cancel;
                    require(
                            helper,
                            sides(seen, centre)
                                    .equals(
                                            cancel
                                                    ? List.of(BlockSide.DOWN)
                                                    : List.of(BlockSide.DOWN, BlockSide.EAST)),
                            what + " asked " + sides(seen, centre));
                    var level = helper.getLevel();
                    require(
                            helper,
                            level.getBlockState(centre.below()).isAir() == cancel
                                    && level.getBlockState(centre.east()).isAir() == cancel,
                            what + " went " + level.getBlockState(centre.east()));
                }
            }
        } finally {
            clear(helper, centre);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedFlowKeepsWhatWasThere(GameTestHelper helper) {
        BlockPos centre = room(helper);
        List<BlockFlow> seen = new ArrayList<>();
        try (Subscription flow =
                hooks(helper)
                        .flow()
                        .subscribe((BlockFlow e) -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            // A torch the water would wash away, and a slab it would waterlog.
            BlockState slab =
                    Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
            put(helper, centre, Blocks.WATER);
            put(helper, centre.east(), Blocks.TORCH);
            put(helper, centre.west(), slab);
            tick(helper, centre);
            require(helper, is(helper, centre.east(), Blocks.TORCH), "the torch went");
            require(
                    helper,
                    helper.getLevel().getBlockState(centre.west()) == slab,
                    "the slab was waterlogged");
            require(helper, seen.size() >= 3, "asked " + seen.size());
            require(
                    helper,
                    helper.getLevel()
                            .getEntitiesOfClass(
                                    net.minecraft.world.entity.item.ItemEntity.class,
                                    new AABB(centre).inflate(2))
                            .isEmpty(),
                    "a refused flow dropped something");
        } finally {
            clear(helper, centre);
        }
        helper.succeed();
    }

    /**
     * The game's own scheduler over 120 ticks, four times the tick delay of lava: a refused border
     * is asked about once and not again, and a settled pool asks nothing.
     */
    @GameTest(template = "empty", batch = "eris_fluid_time", timeoutTicks = 300)
    public static void aRefusedFlowDoesNotRetryEveryTick(GameTestHelper helper) {
        BlockPos centre = room(helper);
        AtomicCount count = new AtomicCount();
        boolean[] refuse = {true};
        Subscription flow =
                hooks(helper)
                        .flow()
                        .subscribe((BlockFlow e) -> {
                            if (e.source().equals(coord(centre))) {
                                count.value++;
                                e.cancelled(refuse[0]);
                            }
                        });
        helper.getLevel().setBlock(centre, Blocks.LAVA.defaultBlockState(), 3);
        int[] early = {0};
        helper.runAfterDelay(50, () -> early[0] = count.value);
        helper.runAfterDelay(
                170,
                () -> {
                    try {
                        require(helper, early[0] == 4, "asked " + early[0] + " times at first");
                        require(helper, count.value == 4, "asked again: " + count.value);
                        require(helper, helper.getLevel().getBlockState(centre.east()).isAir(), "");
                        require(
                                helper,
                                !helper.getLevel()
                                        .getFluidTicks()
                                        .hasScheduledTick(centre, Fluids.LAVA),
                                "a tick is still scheduled");
                        // A neighbour update wakes the fluid, and now it flows.
                        refuse[0] = false;
                        helper.getLevel()
                                .setBlock(centre.above(), Blocks.STONE.defaultBlockState(), 3);
                    } catch (RuntimeException e) {
                        flow.close();
                        clear(helper, centre);
                        throw e;
                    }
                });
        helper.runAfterDelay(
                240,
                () -> {
                    try {
                        require(
                                helper,
                                is(helper, centre.east(), Blocks.LAVA),
                                "it did not flow once allowed");
                    } finally {
                        flow.close();
                        clear(helper, centre);
                    }
                    helper.succeed();
                });
    }

    private static final class AtomicCount {
        int value;
    }

    // --- form --------------------------------------------------------------------------------

    /** One formation: what surrounds the fluid, what is placed last, and what must form. */
    private record Formation(
            String name, Consumer<BlockPos> prepare, BlockState placed, Block result) {}

    private static List<Formation> formations(GameTestHelper helper) {
        Consumer<BlockPos> water = centre -> put(helper, centre.east(), Blocks.WATER);
        return List.of(
                new Formation("obsidian", water, Blocks.LAVA.defaultBlockState(), Blocks.OBSIDIAN),
                new Formation(
                        "cobblestone",
                        water,
                        Fluids.FLOWING_LAVA.getFlowing(4, false).createLegacyBlock(),
                        Blocks.COBBLESTONE),
                new Formation(
                        "basalt",
                        centre -> {
                            put(helper, centre.below(), Blocks.SOUL_SOIL);
                            put(helper, centre.east(), Blocks.BLUE_ICE);
                        },
                        Blocks.LAVA.defaultBlockState(),
                        Blocks.BASALT),
                new Formation(
                        "mod fluid",
                        water,
                        TestModFluids.block.defaultBlockState(),
                        Blocks.PRISMARINE));
    }

    private static void form(GameTestHelper helper, BlockPos centre, Formation formation) {
        clearRoom(helper, centre);
        formation.prepare().accept(centre);
        // The game looks for the interaction as the block is placed.
        put(helper, centre, formation.placed());
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFormationAsksOnceAndCanBeRefusedOrChanged(GameTestHelper helper) {
        BlockPos centre = room(helper);
        List<BlockForm> seen = new ArrayList<>();
        String[] states = {null};
        String[] mode = {"allow"};
        try {
            for (Formation formation : formations(helper)) {
                try (Subscription subscription =
                        hooks(helper)
                                .form()
                                .subscribe((BlockForm e) -> {
                                    seen.add(e);
                                    states[0] = e.newState();
                                    switch (mode[0]) {
                                        case "refuse" -> e.cancelled(true);
                                        case "change" -> e.newState("minecraft:glass");
                                        case "garbage" -> e.newState("no:such_block[");
                                        default -> {}
                                    }
                                })) {
                    for (String wanted : List.of("allow", "refuse", "change", "garbage")) {
                        mode[0] = wanted;
                        seen.clear();
                        form(helper, centre, formation);
                        String what = formation.name() + " " + wanted;
                        require(
                                helper,
                                seen.size() == 1 && seen.get(0).position().equals(coord(centre)),
                                what + " events " + seen.size());
                        require(
                                helper,
                                states[0].equals(
                                        McBlocks.format(formation.result().defaultBlockState())),
                                what + " proposed " + states[0]);
                        BlockState expected =
                                switch (wanted) {
                                    case "refuse" -> formation.placed();
                                    case "change" -> Blocks.GLASS.defaultBlockState();
                                    default -> formation.result().defaultBlockState();
                                };
                        BlockState now = helper.getLevel().getBlockState(centre);
                        require(helper, now == expected, what + " is " + now);
                    }
                }
                // No listener: the game's own result.
                seen.clear();
                form(helper, centre, formation);
                require(
                        helper,
                        seen.isEmpty() && is(helper, centre, formation.result()),
                        formation.name() + " without a listener");
            }
        } finally {
            clear(helper, centre);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFormationReadsTheStateModListenersChose(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Formation obsidian = formations(helper).get(0);
        List<String> seen = new ArrayList<>();
        BlockState[] chosen = {null};
        Consumer<BlockEvent.FluidPlaceBlockEvent> mod =
                event -> {
                    if (event.getPos().equals(centre)) {
                        event.setNewState(chosen[0] == null ? event.getOriginalState() : chosen[0]);
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, BlockEvent.FluidPlaceBlockEvent.class, mod);
        try (Subscription form =
                hooks(helper).form().subscribe((BlockForm e) -> seen.add(e.newState()))) {
            chosen[0] = Blocks.GOLD_BLOCK.defaultBlockState();
            form(helper, centre, obsidian);
            require(helper, seen.equals(List.of("minecraft:gold_block")), "saw " + seen);
            require(helper, is(helper, centre, Blocks.GOLD_BLOCK), "the mod's block");
            // The mod puts back what was there: nothing forms, so nothing is asked.
            seen.clear();
            chosen[0] = null;
            form(helper, centre, obsidian);
            require(helper, seen.isEmpty() && is(helper, centre, Blocks.LAVA), "saw " + seen);
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
            clear(helper, centre);
        }
        helper.succeed();
    }

    /** Lava flowing down into water: first the flow, then the stone. */
    @GameTest(template = "empty", batch = BATCH)
    public static void lavaOntoWaterAsksTheFlowThenTheStone(GameTestHelper helper) {
        BlockPos centre = room(helper);
        List<String> seen = new ArrayList<>();
        String[] refuse = {""};
        try (Subscription flow =
                        hooks(helper)
                                .flow()
                                .subscribe((BlockFlow e) -> {
                                    if (e.direction() == BlockSide.DOWN) {
                                        seen.add("flow");
                                        e.cancelled(refuse[0].equals("flow"));
                                    }
                                });
                Subscription form =
                        hooks(helper)
                                .form()
                                .subscribe((BlockForm e) -> {
                                    seen.add("form " + e.newState());
                                    e.cancelled(refuse[0].equals("form"));
                                })) {
            for (String wanted : List.of("", "flow", "form")) {
                clearRoom(helper, centre);
                put(helper, centre.below(), Blocks.WATER);
                put(helper, centre, Blocks.LAVA);
                refuse[0] = wanted;
                seen.clear();
                tick(helper, centre);
                require(
                        helper,
                        seen.equals(
                                wanted.equals("flow")
                                        ? List.of("flow")
                                        : List.of("flow", "form minecraft:stone")),
                        wanted + " asked " + seen);
                require(
                        helper,
                        is(helper, centre.below(), wanted.isEmpty() ? Blocks.STONE : Blocks.WATER),
                        wanted + " left " + helper.getLevel().getBlockState(centre.below()));
            }
        } finally {
            clear(helper, centre);
        }
        helper.succeed();
    }

    /** A fire result of the placement hook is an ignite, never a form. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aFireResultIsAnIgniteAndNotAForm(GameTestHelper helper) {
        BlockPos centre = room(helper);
        List<String> seen = new ArrayList<>();
        try (Subscription form = hooks(helper).form().subscribe((BlockForm e) -> seen.add("form"));
                Subscription ignite =
                        hooks(helper)
                                .ignite()
                                .subscribe((BlockIgnite e) -> {
                                    seen.add("ignite");
                                    e.cancelled(true);
                                })) {
            BlockState result =
                    net.neoforged.neoforge.event.EventHooks.fireFluidPlaceBlockEvent(
                            helper.getLevel(),
                            centre,
                            centre.east(),
                            Blocks.FIRE.defaultBlockState());
            require(helper, result.isAir(), "a refused fire answered " + result);
            require(helper, seen.equals(List.of("ignite")), "asked " + seen);
        } finally {
            clear(helper, centre);
        }
        helper.succeed();
    }

    // --- buckets -----------------------------------------------------------------------------

    private record Mock(ServerPlayer player, EmbeddedChannel channel) {}

    private static Mock mock(GameTestHelper helper) {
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
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        return new Mock(player, channel);
    }

    private static void remove(GameTestHelper helper, Mock mock) {
        helper.getLevel().getServer().getPlayerList().remove(mock.player());
    }

    /** Puts the player two blocks above {@code floor}, looking straight down at it. */
    private static void lookDownAt(ServerPlayer player, BlockPos floor) {
        player.moveTo(floor.getX() + 0.5, floor.getY() + 2, floor.getZ() + 0.5, 0f, 90f);
    }

    /** The client's "use item" packet. */
    private static void use(ServerPlayer player, InteractionHand hand) {
        player.connection.handleUseItem(new ServerboundUseItemPacket(hand, 1, 0f, 90f));
    }

    /**
     * One use of a bucket. The player looks down at {@code clicked}, which {@code prepare} built at
     * the room's floor; {@code target} is the block that changes.
     */
    private record Use(
            String name,
            Consumer<BlockPos> prepare,
            ItemStack held,
            InteractionHand hand,
            GameType mode,
            PlayerBucket.Kind kind,
            int clickedUp,
            int targetUp,
            String result) {}

    private static List<Use> uses(GameTestHelper helper) {
        Consumer<BlockPos> floor = centre -> {};
        BlockState slab =
                Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        InteractionHand main = InteractionHand.MAIN_HAND;
        GameType survival = GameType.SURVIVAL;
        var empty = PlayerBucket.Kind.EMPTY;
        var fill = PlayerBucket.Kind.FILL;
        String bucket = "minecraft:bucket";
        return List.of(
                new Use(
                        "water",
                        floor,
                        new ItemStack(Items.WATER_BUCKET),
                        main,
                        survival,
                        empty,
                        -1,
                        0,
                        bucket),
                new Use(
                        "lava",
                        floor,
                        new ItemStack(Items.LAVA_BUCKET),
                        main,
                        survival,
                        empty,
                        -1,
                        0,
                        bucket),
                new Use(
                        "mod fluid",
                        floor,
                        new ItemStack(TestModFluids.bucket),
                        main,
                        survival,
                        empty,
                        -1,
                        0,
                        bucket),
                new Use(
                        "fish",
                        floor,
                        new ItemStack(Items.COD_BUCKET),
                        main,
                        survival,
                        empty,
                        -1,
                        0,
                        bucket),
                new Use(
                        "off hand",
                        floor,
                        new ItemStack(Items.WATER_BUCKET),
                        InteractionHand.OFF_HAND,
                        survival,
                        empty,
                        -1,
                        0,
                        bucket),
                new Use(
                        "creative",
                        floor,
                        new ItemStack(Items.WATER_BUCKET),
                        main,
                        GameType.CREATIVE,
                        empty,
                        -1,
                        0,
                        bucket),
                new Use(
                        "waterlog",
                        centre -> put(helper, centre, slab),
                        new ItemStack(Items.WATER_BUCKET),
                        main,
                        survival,
                        empty,
                        0,
                        0,
                        bucket),
                new Use(
                        "fill water",
                        centre -> put(helper, centre, Blocks.WATER),
                        new ItemStack(Items.BUCKET),
                        main,
                        survival,
                        fill,
                        0,
                        0,
                        "minecraft:water_bucket"),
                new Use(
                        "fill lava from a stack",
                        centre -> put(helper, centre, Blocks.LAVA),
                        new ItemStack(Items.BUCKET, 16),
                        main,
                        survival,
                        fill,
                        0,
                        0,
                        "minecraft:lava_bucket"),
                new Use(
                        "fill mod fluid",
                        centre -> put(helper, centre, TestModFluids.block),
                        new ItemStack(Items.BUCKET),
                        main,
                        survival,
                        fill,
                        0,
                        0,
                        "erismod:sludge_bucket"),
                new Use(
                        "fill waterlogged",
                        centre ->
                                put(
                                        helper,
                                        centre,
                                        slab.setValue(BlockStateProperties.WATERLOGGED, true)),
                        new ItemStack(Items.BUCKET),
                        main,
                        survival,
                        fill,
                        0,
                        0,
                        "minecraft:water_bucket"),
                new Use(
                        "fill powder snow",
                        centre -> put(helper, centre, Blocks.POWDER_SNOW),
                        new ItemStack(Items.BUCKET),
                        main,
                        survival,
                        fill,
                        0,
                        0,
                        "minecraft:powder_snow_bucket"));
    }

    private static String inventory(ServerPlayer player) {
        List<String> stacks = new ArrayList<>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty()) {
                stacks.add(i + "=" + stack.getCount() + "x" + stack.getItem());
            }
        }
        return String.join(",", stacks);
    }

    private static String scene(GameTestHelper helper, BlockPos centre) {
        StringBuilder text = new StringBuilder();
        for (BlockPos pos :
                BlockPos.betweenClosed(centre.offset(-1, -1, -1), centre.offset(1, 1, 1))) {
            BlockState state = helper.getLevel().getBlockState(pos);
            if (!state.isAir()) {
                text.append(pos.subtract(centre)).append(state).append(';');
            }
        }
        text.append(
                helper.getLevel()
                        .getEntitiesOfClass(Cod.class, new AABB(centre).inflate(2))
                        .size());
        return text.toString();
    }

    private static int used(ServerPlayer player, ItemStack held) {
        return player.getStats().getValue(Stats.ITEM_USED.get(held.getItem()));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aBucketAsksBeforeAnythingChangesAndARefusalLeavesAll(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        Mock watcher = mock(helper);
        List<PlayerBucket> seen = new ArrayList<>();
        boolean[] refuse = {false};
        try (Subscription bucket =
                players(helper)
                        .bucket()
                        .subscribe((PlayerBucket e) -> {
                            seen.add(e);
                            e.cancelled(refuse[0]);
                        })) {
            for (Use use : uses(helper)) {
                for (boolean cancel : new boolean[] {true, false}) {
                    clearRoom(helper, centre);
                    use.prepare().accept(centre);
                    BlockPos clicked = centre.above(use.clickedUp());
                    BlockPos target = centre.above(use.targetUp());
                    ServerPlayer player = mock.player();
                    player.setGameMode(use.mode());
                    player.getInventory().clearContent();
                    player.getInventory().selected = 0;
                    ItemStack held = use.held().copy();
                    player.setItemInHand(use.hand(), held);
                    lookDownAt(player, clicked);
                    watcher.player()
                            .moveTo(centre.getX() + 0.5, centre.getY() + 1, centre.getZ() + 2.5);
                    refuse[0] = cancel;
                    seen.clear();
                    String world = scene(helper, centre);
                    String items = inventory(player);
                    int uses = used(player, use.held());
                    mock.channel().runPendingTasks();
                    mock.channel().outboundMessages().clear();
                    watcher.channel().runPendingTasks();
                    watcher.channel().outboundMessages().clear();
                    use(player, use.hand());
                    mock.channel().runPendingTasks();
                    watcher.channel().runPendingTasks();
                    String what = use.name() + " refused=" + cancel;
                    require(helper, seen.size() == 1, what + " events " + seen.size());
                    PlayerBucket event = seen.get(0);
                    require(
                            helper,
                            event.kind() == use.kind()
                                    && event.position().equals(coord(target))
                                    && event.clicked().equals(coord(clicked))
                                    && event.face() == BlockSide.UP
                                    && event.offHand() == (use.hand() == InteractionHand.OFF_HAND)
                                    && event.resultKey().equals(use.result())
                                    && event.player().uuid().equals(player.getUUID()),
                            what
                                    + " was "
                                    + event.kind()
                                    + " "
                                    + event.position()
                                    + " "
                                    + event.clicked()
                                    + " "
                                    + event.face()
                                    + " "
                                    + event.resultKey());
                    boolean changed = !scene(helper, centre).equals(world);
                    require(
                            helper,
                            changed == !cancel,
                            what + " world " + world + " -> " + scene(helper, centre));
                    var packets = mock.channel().outboundMessages();
                    if (cancel) {
                        require(
                                helper,
                                inventory(player).equals(items),
                                what + " items " + items + " -> " + inventory(player));
                        require(helper, used(player, use.held()) == uses, what + " counted");
                        for (BlockPos resent : List.of(clicked, clicked.above())) {
                            require(
                                    helper,
                                    packets.stream()
                                            .anyMatch(p ->
                                                    p instanceof ClientboundBlockUpdatePacket u
                                                            && u.getPos().equals(resent)),
                                    what + " did not resend " + resent);
                        }
                        require(
                                helper,
                                packets.stream()
                                        .anyMatch(
                                                ClientboundContainerSetContentPacket.class
                                                        ::isInstance),
                                what + " did not resend the inventory");
                        require(
                                helper,
                                watcher.channel().outboundMessages().stream()
                                        .noneMatch(ClientboundSoundPacket.class::isInstance),
                                what + " made a sound");
                    } else {
                        require(
                                helper,
                                used(player, use.held()) == uses + 1,
                                what + " not counted");
                        // The refusal check above means something only if this arrives.
                        require(
                                helper,
                                watcher.channel().outboundMessages().stream()
                                        .anyMatch(ClientboundSoundPacket.class::isInstance),
                                what + " made no sound for others");
                        requireOutcome(helper, player, use, what);
                    }
                }
            }
        } finally {
            remove(helper, mock);
            remove(helper, watcher);
            clear(helper, centre);
        }
        helper.succeed();
    }

    /** What an allowed use leaves in the player's inventory. */
    private static void requireOutcome(
            GameTestHelper helper, ServerPlayer player, Use use, String what) {
        ItemStack hand = player.getItemInHand(use.hand());
        if (use.mode() == GameType.CREATIVE) {
            require(helper, hand.is(use.held().getItem()), what + " holds " + hand);
            return;
        }
        if (use.kind() == PlayerBucket.Kind.EMPTY) {
            require(helper, hand.is(Items.BUCKET) && hand.getCount() == 1, what + " holds " + hand);
            return;
        }
        int filled = 0;
        int empty = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(use.result())) {
                filled += stack.getCount();
            } else if (stack.is(Items.BUCKET)) {
                empty += stack.getCount();
            }
        }
        require(
                helper,
                filled == 1 && empty == use.held().getCount() - 1,
                what + " inventory " + inventory(player));
    }

    /** A cauldron takes and gives fluid by its own interaction, which this hook does not see. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCauldronIsNotABucketUse(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        List<PlayerBucket> seen = new ArrayList<>();
        try (Subscription bucket =
                players(helper)
                        .bucket()
                        .subscribe((PlayerBucket e) -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            ServerPlayer player = mock.player();
            InteractionHand main = InteractionHand.MAIN_HAND;
            put(helper, centre, Blocks.CAULDRON);
            lookDownAt(player, centre);
            var hit = new BlockHitResult(Vec3.atCenterOf(centre), Direction.UP, centre, false);
            for (var step :
                    List.of(
                            Map.entry(Items.WATER_BUCKET, Blocks.WATER_CAULDRON),
                            Map.entry(Items.BUCKET, Blocks.CAULDRON))) {
                player.getInventory().clearContent();
                player.setItemInHand(main, new ItemStack(step.getKey()));
                player.gameMode.useItemOn(
                        player, helper.getLevel(), player.getItemInHand(main), main, hit);
                require(
                        helper,
                        is(helper, centre, step.getValue()),
                        "cauldron " + helper.getLevel().getBlockState(centre));
                require(
                        helper,
                        !player.getItemInHand(main).is(step.getKey()),
                        "the hand kept " + player.getItemInHand(main));
            }
            require(helper, seen.isEmpty(), "asked for a cauldron");
        } finally {
            remove(helper, mock);
            clear(helper, centre);
        }
        helper.succeed();
    }

    /** Uses that change nothing, or are not a player's, are not asked about. */
    @GameTest(template = "empty", batch = BATCH)
    public static void onlyARealPlayersEffectiveBucketUseIsAsked(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        List<PlayerBucket> seen = new ArrayList<>();
        try (Subscription bucket =
                players(helper)
                        .bucket()
                        .subscribe((PlayerBucket e) -> {
                            seen.add(e);
                            e.cancelled(true);
                        })) {
            ServerPlayer player = mock.player();
            InteractionHand main = InteractionHand.MAIN_HAND;
            BlockState slab =
                    Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
            for (BlockState state :
                    List.of(
                            slab,
                            Blocks.STONE.defaultBlockState(),
                            Blocks.BARRIER.defaultBlockState())) {
                clearRoom(helper, centre);
                put(helper, centre, state);
                player.setItemInHand(main, new ItemStack(Items.BUCKET));
                lookDownAt(player, centre);
                use(player, main);
                require(helper, seen.isEmpty(), "asked for an empty bucket on " + state);
            }
            // Neither the clicked block nor the one beside it takes the water.
            clearRoom(helper, centre);
            put(helper, centre, Blocks.STONE);
            require(
                    helper,
                    !FluidMixinSupport.bucket()
                                    .bucketRefused(
                                            bucketHolder(player, main),
                                            helper.getLevel(),
                                            main,
                                            new BlockHitResult(
                                                    Vec3.atCenterOf(centre.below()),
                                                    Direction.UP,
                                                    centre.below(),
                                                    false),
                                            false)
                            && seen.isEmpty(),
                    "asked although nothing takes the water");
            // Adventure mode: the game itself refuses first.
            clearRoom(helper, centre);
            player.setGameMode(GameType.ADVENTURE);
            player.setItemInHand(main, new ItemStack(Items.WATER_BUCKET));
            lookDownAt(player, centre.below());
            use(player, main);
            require(helper, seen.isEmpty() && is(helper, centre, Blocks.AIR), "adventure");
            // A machine keeps its bucket (ADR-016).
            FakePlayer fake = FakePlayerFactory.getMinecraft(helper.getLevel());
            lookDownAt(fake, centre.below());
            fake.setItemInHand(main, new ItemStack(Items.WATER_BUCKET));
            fake.gameMode.useItem(fake, helper.getLevel(), fake.getItemInHand(main), main);
            require(helper, seen.isEmpty(), "asked for a fake player");
            require(helper, is(helper, centre, Blocks.WATER), "the machine's water");
            fake.setItemInHand(main, ItemStack.EMPTY);
        } finally {
            remove(helper, mock);
            clear(helper, centre);
        }
        helper.succeed();
    }

    // --- other mods' hooks of the same value ---------------------------------------------------

    /**
     * Mods that hook the bucket guard or the source count, below and above the Eris priority, and
     * try to answer "go on": the Eris value hooks run after both, so a refusal is final.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusalIsFinalAfterModsValueHooks(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        try (Subscription flow =
                        hooks(helper)
                                .flow()
                                .subscribe((BlockFlow e) -> {
                                    OrderProbe.TRACE.add("flow " + e.direction());
                                    e.cancelled(true);
                                });
                Subscription bucket =
                        players(helper)
                                .bucket()
                                .subscribe((PlayerBucket e) -> {
                                    OrderProbe.TRACE.add("bucket");
                                    e.cancelled(true);
                                })) {
            OrderProbe.TRACE.clear();
            OrderProbe.FLUID_ARMED = true;
            overAHole(helper, centre, Fluids.WATER);
            tick(helper, centre);
            List<String> spread = List.copyOf(OrderProbe.TRACE);
            require(
                    helper,
                    spread.equals(List.of("flow DOWN", "SourceHigh:3", "SourceLow:3"))
                            && is(helper, centre.east(), Blocks.AIR),
                    "flow order " + spread);

            clearRoom(helper, centre);
            OrderProbe.TRACE.clear();
            ServerPlayer player = mock.player();
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
            lookDownAt(player, centre.below());
            use(player, InteractionHand.MAIN_HAND);
            List<String> used = List.copyOf(OrderProbe.TRACE);
            require(
                    helper,
                    used.equals(List.of("BucketHigh:true", "BucketLow:true", "bucket"))
                            && is(helper, centre, Blocks.AIR),
                    "bucket order " + used);
        } finally {
            OrderProbe.FLUID_ARMED = false;
            OrderProbe.TRACE.clear();
            remove(helper, mock);
            clear(helper, centre);
        }
        helper.succeed();
    }

    private static ServerPlayer bucketHolder(ServerPlayer player, InteractionHand hand) {
        player.setItemInHand(hand, new ItemStack(Items.WATER_BUCKET));
        return player;
    }

    // --- cost with a listener (ADR-039 section 9) ---------------------------------------------

    private static final int LAKE = 62;
    private static final int LAKE_SWEEPS = 9;
    private static final int LAKE_RUNS = 9;

    private record Load(long nanos, long bytes, int events, int cells) {}

    /**
     * A flat floor of 62x62 flooded by 64 sources, the fluid ticked by hand sweep after sweep, so
     * that two runs do the same work. Returns the cost of the fluid ticks alone.
     */
    private static Load flood(GameTestHelper helper, BlockPos base, int[] events) {
        ServerLevel level = helper.getLevel();
        drain(helper, base);
        for (BlockPos pos :
                BlockPos.betweenClosed(base.below(), base.offset(LAKE - 1, -1, LAKE - 1))) {
            put(helper, pos, Blocks.STONE);
        }
        for (int x = 3; x < LAKE; x += 8) {
            for (int z = 3; z < LAKE; z += 8) {
                put(helper, base.offset(x, 0, z), Blocks.WATER);
            }
        }
        var bean =
                (com.sun.management.ThreadMXBean)
                        java.lang.management.ManagementFactory.getThreadMXBean();
        long nanos = 0;
        long bytes = 0;
        int cells = 0;
        events[0] = 0;
        for (int sweep = 0; sweep < LAKE_SWEEPS; sweep++) {
            List<BlockPos> wet = new ArrayList<>();
            for (BlockPos pos : BlockPos.betweenClosed(base, base.offset(LAKE - 1, 0, LAKE - 1))) {
                if (!level.getFluidState(pos).isEmpty()) {
                    wet.add(pos.immutable());
                }
            }
            cells = wet.size();
            long allocated = bean.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            for (BlockPos pos : wet) {
                tick(helper, pos);
            }
            nanos += System.nanoTime() - start;
            bytes += bean.getCurrentThreadAllocatedBytes() - allocated;
        }
        return new Load(nanos, bytes, events[0], cells);
    }

    /** Air over the lake and one block around it, without neighbour updates. */
    private static void drain(GameTestHelper helper, BlockPos base) {
        for (BlockPos pos :
                BlockPos.betweenClosed(base.offset(-1, -1, -1), base.offset(LAKE, 0, LAKE))) {
            put(helper, pos, Blocks.AIR);
        }
    }

    private static Load best(GameTestHelper helper, BlockPos base, int[] events) {
        Load best = null;
        for (int run = 0; run < LAKE_RUNS; run++) {
            Load load = flood(helper, base, events);
            best =
                    best == null
                            ? load
                            : new Load(
                                    Math.min(best.nanos(), load.nanos()),
                                    Math.min(best.bytes(), load.bytes()),
                                    load.events(),
                                    load.cells());
        }
        return best;
    }

    /** A flowing lake without and with an empty flow listener. Reported, not asserted. */
    @GameTest(template = "empty", batch = "eris_fluid_load", timeoutTicks = 2400)
    public static void aFlowingLake(GameTestHelper helper) {
        BlockPos base = helper.absolutePos(new BlockPos(0, 30, 0));
        int[] events = {0};
        try {
            Load none = best(helper, base, events);
            Load listened;
            try (Subscription flow = hooks(helper).flow().subscribe(e -> events[0]++)) {
                listened = best(helper, base, events);
            }
            require(
                    helper,
                    listened.events() > 2000 && listened.cells() > 2000,
                    "too small: " + listened);
            System.out.println(
                    "ERIS-LOAD fluid lake sweeps="
                            + LAKE_SWEEPS
                            + " cells="
                            + listened.cells()
                            + " events="
                            + listened.events()
                            + " none[ns="
                            + none.nanos()
                            + " B="
                            + none.bytes()
                            + "] listened[ns="
                            + listened.nanos()
                            + " B="
                            + listened.bytes()
                            + "]");
        } finally {
            drain(helper, base);
        }
        helper.succeed();
    }

    private static final int EVENT_CALLS = 100_000;

    /** Keeps the measured answers alive. */
    private static volatile Object answer;

    /** Smallest of several rounds of {@code call}, as {@code {bytes, nanos}} per call. */
    private static long[] perEvent(Runnable call) {
        var bean =
                (com.sun.management.ThreadMXBean)
                        java.lang.management.ManagementFactory.getThreadMXBean();
        for (int i = 0; i < 3 * EVENT_CALLS; i++) {
            call.run();
        }
        long bytes = Long.MAX_VALUE;
        long nanos = Long.MAX_VALUE;
        for (int round = 0; round < 5; round++) {
            long allocated = bean.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            for (int i = 0; i < EVENT_CALLS; i++) {
                call.run();
            }
            nanos = Math.min(nanos, System.nanoTime() - start);
            bytes = Math.min(bytes, bean.getCurrentThreadAllocatedBytes() - allocated);
        }
        return new long[] {bytes / EVENT_CALLS, nanos / EVENT_CALLS};
    }

    /**
     * Eris's share of one flow and one form event with an empty plugin handler (ADR-039 section 9:
     * 400 B and 1 us), each with only that event subscribed. The bytes are asserted, the times only
     * reported.
     */
    @GameTest(template = "empty", batch = "eris_fluid_load", timeoutTicks = 1200)
    public static void eachFluidEventStaysInItsBudget(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = room(helper);
        BlockState stone = Blocks.STONE.defaultBlockState();
        try {
            try (Subscription flow = hooks(helper).flow().subscribe(e -> {})) {
                var handler = FluidMixinSupport.flow();
                budget(
                        helper,
                        "flow",
                        () -> answer = handler.flowRefused(level, centre, Direction.EAST));
            }
            try (Subscription form = hooks(helper).form().subscribe(e -> {})) {
                var handler = FluidMixinSupport.place();
                budget(
                        helper,
                        "form",
                        () -> answer = handler.placed(level, centre, centre.east(), stone));
            }
        } finally {
            clear(helper, centre);
        }
        helper.succeed();
    }

    private static void budget(GameTestHelper helper, String name, Runnable call) {
        long[] cost = perEvent(call);
        System.out.println("ERIS-LOAD fluid event '" + name + "' B=" + cost[0] + " ns=" + cost[1]);
        require(helper, cost[0] <= 400, name + " costs " + cost[0] + " B");
    }

    // --- powder snow placement ---------------------------------------------------------------

    /**
     * Emptying a powder snow bucket is a block placement. A plugin that refuses it must not cost
     * the player the bucket, which the game's item swaps before NeoForge asks.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedPowderSnowPlacementKeepsTheBucket(GameTestHelper helper) {
        BlockPos centre = room(helper);
        BlockPos floor = centre.below();
        Mock mock = mock(helper);
        boolean[] refuse = {true};
        int[] asked = {0};
        try (Subscription place =
                hooks(helper)
                        .placeBlock()
                        .subscribe(e -> {
                            asked[0]++;
                            e.cancelled(refuse[0]);
                        })) {
            ServerPlayer player = mock.player();
            for (InteractionHand hand : InteractionHand.values()) {
                for (boolean cancel : new boolean[] {true, false}) {
                    clearRoom(helper, centre);
                    player.getInventory().clearContent();
                    player.setItemInHand(hand, new ItemStack(Items.POWDER_SNOW_BUCKET));
                    refuse[0] = cancel;
                    asked[0] = 0;
                    mock.channel().runPendingTasks();
                    mock.channel().outboundMessages().clear();
                    ItemStack stack = player.getItemInHand(hand);
                    player.gameMode.useItemOn(
                            player,
                            helper.getLevel(),
                            stack,
                            hand,
                            new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false));
                    mock.channel().runPendingTasks();
                    String what = hand + " refused=" + cancel;
                    require(helper, asked[0] == 1, what + " asked " + asked[0]);
                    require(
                            helper,
                            is(helper, centre, Blocks.POWDER_SNOW) != cancel,
                            what + " " + helper.getLevel().getBlockState(centre));
                    ItemStack after = player.getItemInHand(hand);
                    require(
                            helper,
                            after.is(cancel ? Items.POWDER_SNOW_BUCKET : Items.BUCKET)
                                    && after.getCount() == 1,
                            what + " holds " + after + " in " + inventory(player));
                    require(
                            helper,
                            inventory(player).split(",").length == 1,
                            what + " inventory " + inventory(player));
                }
            }
        } finally {
            remove(helper, mock);
            clear(helper, centre);
        }
        helper.succeed();
    }
}
