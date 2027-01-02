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
import dev.brms.eris.mc1211.platform.PlacementFrames;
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
    public static void placementContextMixinApplied(GameTestHelper helper) {
        applied(helper, "PlacementContextMixin");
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

    /** A refusal does not stay behind for a later spread that nothing asks about. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedDownFlowDoesNotOutliveItsListener(GameTestHelper helper) {
        BlockPos centre = helper.absolutePos(new BlockPos(3, 3, 3));
        try {
            overAHole(helper, centre, Fluids.WATER);
            try (Subscription flow =
                    hooks(helper).flow().subscribe((BlockFlow e) -> e.cancelled(true))) {
                tick(helper, centre);
            }
            require(helper, is(helper, centre.east(), Blocks.AIR), "refused, yet it went east");
            overAHole(helper, centre, Fluids.WATER);
            tick(helper, centre);
            require(
                    helper,
                    !is(helper, centre.below(), Blocks.AIR)
                            && !is(helper, centre.east(), Blocks.AIR),
                    "no listener, yet the spread was cut short");
        } finally {
            clear(helper, centre);
        }
        helper.succeed();
    }

    /** A slab between two sources becomes a waterlogged source, unless that flow is refused. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedFlowDoesNotWaterlog(GameTestHelper helper) {
        BlockPos centre = room(helper);
        BlockState slab =
                Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        try {
            for (boolean refuse : new boolean[] {false, true}) {
                clearRoom(helper, centre);
                // A trench: the water can only go west.
                for (BlockPos wall : List.of(centre.north(), centre.south(), centre.east())) {
                    put(helper, wall, Blocks.STONE);
                }
                put(helper, centre, Blocks.WATER);
                put(helper, centre.west(), slab);
                put(helper, centre.west(2), Blocks.WATER);
                try (Subscription flow =
                        refuse
                                ? hooks(helper).flow().subscribe((BlockFlow e) -> e.cancelled(true))
                                : null) {
                    tick(helper, centre);
                }
                BlockState now = helper.getLevel().getBlockState(centre.west());
                require(
                        helper,
                        refuse ? now == slab : now.getValue(BlockStateProperties.WATERLOGGED),
                        "refused=" + refuse + " left " + now);
            }
        } finally {
            clear(helper, centre);
        }
        helper.succeed();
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

    /** A cauldron takes and gives fluid by its own interaction, which asks the same events. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCauldronAsksTheBucketEvents(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        List<PlayerBucket> seen = new ArrayList<>();
        boolean[] refuse = {true};
        try (Subscription bucket =
                players(helper)
                        .bucket()
                        .subscribe((PlayerBucket e) -> {
                            seen.add(e);
                            e.cancelled(refuse[0]);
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
                var before = helper.getLevel().getBlockState(centre);
                refuse[0] = true;
                player.gameMode.useItemOn(
                        player, helper.getLevel(), player.getItemInHand(main), main, hit);
                require(
                        helper,
                        helper.getLevel().getBlockState(centre) == before
                                && player.getItemInHand(main).is(step.getKey()),
                        "refused " + helper.getLevel().getBlockState(centre));
                refuse[0] = false;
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
            require(helper, seen.size() == 4, "asked " + seen.size());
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

    /**
     * A bucket used while the level records block snapshots (a mod placing from inside an item
     * use): what a plugin writes during the question is not recorded with them.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aListenersWritesStayOutOfACapturedPlacement(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos centre = room(helper);
        BlockPos written = centre.above(2);
        Mock mock = mock(helper);
        try (Subscription bucket =
                players(helper)
                        .bucket()
                        .subscribe((PlayerBucket e) -> {
                            level.setBlock(written, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
                            e.cancelled(true);
                        })) {
            ServerPlayer player = mock.player();
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
            lookDownAt(player, centre.below());
            level.captureBlockSnapshots = true;
            try {
                use(player, InteractionHand.MAIN_HAND);
                require(
                        helper,
                        level.capturedBlockSnapshots.isEmpty(),
                        "recorded " + level.capturedBlockSnapshots.size());
                require(helper, level.captureBlockSnapshots, "recording was not resumed");
            } finally {
                level.captureBlockSnapshots = false;
                level.capturedBlockSnapshots.clear();
            }
            require(helper, is(helper, written, Blocks.GOLD_BLOCK), "the write was lost");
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

    /** What the player holds, by slot. */
    private static final String FULL = "0=1xminecraft:powder_snow_bucket";

    private static final String EMPTIED = "0=1xminecraft:bucket";

    /** Right clicks {@code on} with what the hand holds. */
    private static void useOn(
            ServerPlayer player, InteractionHand hand, BlockPos on, Direction face) {
        player.gameMode.useItemOn(
                player,
                player.serverLevel(),
                player.getItemInHand(hand),
                hand,
                new BlockHitResult(Vec3.atCenterOf(on), face, on, false));
    }

    /** A survival player with one powder snow bucket in the first slot. */
    private static ServerPlayer withPowderSnow(Mock mock) {
        ServerPlayer player = mock.player();
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.getInventory().selected = 0;
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.POWDER_SNOW_BUCKET));
        return player;
    }

    private static int bucketsOnTheGround(GameTestHelper helper, BlockPos centre) {
        var drops =
                helper.getLevel()
                        .getEntitiesOfClass(
                                net.minecraft.world.entity.item.ItemEntity.class,
                                new AABB(centre).inflate(4));
        int buckets =
                drops.stream()
                        .filter(drop -> drop.getItem().is(Items.BUCKET))
                        .mapToInt(drop -> drop.getItem().getCount())
                        .sum();
        drops.forEach(net.minecraft.world.entity.item.ItemEntity::discard);
        return buckets;
    }

    /** What a plugin does to the player while asked, and what must be held afterwards. */
    private record Meddling(
            String name, Consumer<ServerPlayer> act, String refused, String allowed) {}

    private static List<Meddling> meddlings() {
        Consumer<ServerPlayer> otherSlot =
                player -> {
                    player.getInventory().setItem(3, new ItemStack(Items.DIAMOND, 7));
                    player.getInventory().selected = 3;
                };
        return List.of(
                new Meddling("nothing", player -> {}, FULL, EMPTIED),
                new Meddling(
                        "other slot",
                        otherSlot,
                        FULL + ",3=7xminecraft:diamond",
                        EMPTIED + ",3=7xminecraft:diamond"),
                new Meddling(
                        "diamonds in the hand",
                        player ->
                                player.setItemInHand(
                                        InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND, 5)),
                        "0=5xminecraft:diamond",
                        "0=5xminecraft:diamond,1=1xminecraft:bucket"),
                new Meddling(
                        "cleared hand",
                        player -> player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY),
                        "",
                        EMPTIED),
                new Meddling(
                        "hand set again",
                        player ->
                                player.setItemInHand(
                                        InteractionHand.MAIN_HAND, player.getMainHandItem().copy()),
                        FULL,
                        EMPTIED));
    }

    /**
     * Paper asks before the powder snow bucket is exchanged. The plugin sees the full one, a
     * refusal leaves the hand to what the plugin made of it, and the exchange after an allowed
     * placement overwrites nothing the plugin put there.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aPluginMayChangeTheHandWhileAskedAboutPowderSnow(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        Meddling[] current = {null};
        boolean[] refuse = {false};
        String[] during = {""};
        try (Subscription place =
                hooks(helper)
                        .placeBlock()
                        .subscribe(e -> {
                            during[0] = inventory(mock.player()) + " " + e.item().typeKey();
                            current[0].act().accept(mock.player());
                            e.cancelled(refuse[0]);
                        })) {
            for (Meddling meddling : meddlings()) {
                for (boolean cancel : new boolean[] {true, false}) {
                    clearRoom(helper, centre);
                    ServerPlayer player = withPowderSnow(mock);
                    current[0] = meddling;
                    refuse[0] = cancel;
                    mock.channel().runPendingTasks();
                    mock.channel().outboundMessages().clear();
                    useOn(player, InteractionHand.MAIN_HAND, centre.below(), Direction.UP);
                    mock.channel().runPendingTasks();
                    String what = meddling.name() + " refused=" + cancel;
                    require(
                            helper,
                            during[0].equals(FULL + " minecraft:powder_snow_bucket"),
                            what + " asked with " + during[0]);
                    require(
                            helper,
                            is(helper, centre, Blocks.POWDER_SNOW) != cancel,
                            what + " block");
                    String expected = cancel ? meddling.refused() : meddling.allowed();
                    require(
                            helper,
                            inventory(player).equals(expected),
                            what + " holds " + inventory(player));
                    require(
                            helper,
                            !cancel
                                    || mock.channel().outboundMessages().stream()
                                            .anyMatch(
                                                    ClientboundContainerSetContentPacket.class
                                                            ::isInstance),
                            what + " did not resend the inventory");
                }
            }
            // No room for the empty bucket: it is dropped.
            clearRoom(helper, centre);
            ServerPlayer player = withPowderSnow(mock);
            for (int slot = 1; slot < 36; slot++) {
                player.getInventory().setItem(slot, new ItemStack(Items.DIRT, 64));
            }
            current[0] = meddlings().get(2);
            refuse[0] = false;
            // A dropped item appears where the player is.
            player.moveTo(centre.getX() + 0.5, centre.getY(), centre.getZ() + 1.5);
            bucketsOnTheGround(helper, centre);
            useOn(player, InteractionHand.MAIN_HAND, centre.below(), Direction.UP);
            require(
                    helper,
                    player.getMainHandItem().is(Items.DIAMOND),
                    "full inventory holds " + player.getMainHandItem());
            require(helper, bucketsOnTheGround(helper, centre) == 1, "no empty bucket dropped");
            // Creative keeps the full bucket either way.
            for (boolean cancel : new boolean[] {true, false}) {
                clearRoom(helper, centre);
                player = withPowderSnow(mock);
                player.setGameMode(GameType.CREATIVE);
                current[0] = meddlings().get(0);
                refuse[0] = cancel;
                useOn(player, InteractionHand.MAIN_HAND, centre.below(), Direction.UP);
                require(helper, inventory(player).equals(FULL), "creative " + inventory(player));
            }
        } finally {
            remove(helper, mock);
            clear(helper, centre);
        }
        helper.succeed();
    }

    /** A plugin that kicks and refuses: the player's saved data still has the full bucket. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aKickDuringARefusedPlacementSavesTheFullBucket(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = withPowderSnow(mock);
        var server = helper.getLevel().getServer();
        try (Subscription place =
                hooks(helper)
                        .placeBlock()
                        .subscribe(e -> {
                            player.connection.disconnect(
                                    net.minecraft.network.chat.Component.literal("kicked"));
                            e.cancelled(true);
                        })) {
            useOn(player, InteractionHand.MAIN_HAND, centre.below(), Direction.UP);
            // The removal comes after the use (ADR-009 amendment I): what the server does next.
            player.connection.getConnection().handleDisconnection();
            require(
                    helper,
                    server.getPlayerList().getPlayer(player.getUUID()) == null,
                    "still online");
            require(helper, is(helper, centre, Blocks.AIR), "the snow stayed");
            var saved =
                    net.minecraft.nbt.NbtIo.readCompressed(
                                    server.getWorldPath(
                                                    net.minecraft.world.level.storage.LevelResource
                                                            .PLAYER_DATA_DIR)
                                            .resolve(player.getStringUUID() + ".dat"),
                                    net.minecraft.nbt.NbtAccounter.unlimitedHeap())
                            .getList("Inventory", net.minecraft.nbt.Tag.TAG_COMPOUND);
            require(
                    helper,
                    saved.size() == 1
                            && saved.getCompound(0)
                                    .getString("id")
                                    .equals("minecraft:powder_snow_bucket"),
                    "saved " + saved);
        } catch (java.io.IOException e) {
            helper.fail("no saved data: " + e);
        } finally {
            if (server.getPlayerList().getPlayer(player.getUUID()) != null) {
                remove(helper, mock);
            }
            clear(helper, centre);
        }
        helper.succeed();
    }

    /** A mod's cancel is the game's own, and a veto switched off leaves a mod the last word. */
    @GameTest(template = "empty", batch = BATCH)
    public static void modsKeepTheirSayOverAPowderSnowPlacement(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        boolean[] refuse = {false};
        Boolean[] cancels = {null};
        Consumer<BlockEvent.EntityPlaceEvent> mod =
                event -> {
                    if (event.getPos().equals(centre) && cancels[0] != null) {
                        event.setCanceled(cancels[0]);
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, true, BlockEvent.EntityPlaceEvent.class, mod);
        boolean veto = VetoSettings.blocks;
        try (Subscription place =
                hooks(helper).placeBlock().subscribe(e -> e.cancelled(refuse[0]))) {
            // As on official NeoForge: a mod's cancel costs the bucket.
            cancels[0] = true;
            ServerPlayer player = withPowderSnow(mock);
            useOn(player, InteractionHand.MAIN_HAND, centre.below(), Direction.UP);
            require(
                    helper,
                    is(helper, centre, Blocks.AIR) && inventory(player).equals(EMPTIED),
                    "a mod's cancel left " + inventory(player));
            // The plugin refuses, the veto is off and the mod lets it through after all.
            VetoSettings.blocks = false;
            refuse[0] = true;
            cancels[0] = false;
            clearRoom(helper, centre);
            player = withPowderSnow(mock);
            useOn(player, InteractionHand.MAIN_HAND, centre.below(), Direction.UP);
            require(
                    helper,
                    is(helper, centre, Blocks.POWDER_SNOW) && inventory(player).equals(EMPTIED),
                    "un-cancelled, the player holds " + inventory(player));
        } finally {
            VetoSettings.blocks = veto;
            NeoForge.EVENT_BUS.unregister(mod);
            remove(helper, mock);
            clear(helper, centre);
        }
        helper.succeed();
    }

    /** Puts a south facing wall north of {@code centre} and the player south of it, facing it. */
    private static void wallScene(GameTestHelper helper, BlockPos centre, ServerPlayer player) {
        clearRoom(helper, centre);
        for (int x = -1; x <= 1; x++) {
            put(helper, centre.north().offset(x, 0, 0), Blocks.STONE);
        }
        player.moveTo(centre.getX() + 0.5, centre.getY(), centre.getZ() + 1.5, 180f, 0f);
        player.getInventory().clearContent();
        player.getInventory().selected = 0;
    }

    /** The hand and the item of the place event are the ones the player used. */
    @GameTest(template = "empty", batch = BATCH)
    public static void thePlaceEventNamesTheHandAndItemUsed(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        List<String> seen = new ArrayList<>();
        try (Subscription place =
                hooks(helper)
                        .placeBlock()
                        .subscribe(e ->
                                seen.add(
                                        (e.offHand() ? "off " : "main ")
                                                + e.item().typeKey()
                                                + " "
                                                + e.item().count()))) {
            ServerPlayer player = mock.player();
            for (var item :
                    List.of(
                            Items.POWDER_SNOW_BUCKET,
                            Items.TORCH,
                            Items.OAK_SIGN,
                            Items.WHITE_BANNER,
                            Items.SKELETON_SKULL)) {
                for (InteractionHand hand : InteractionHand.values()) {
                    wallScene(helper, centre, player);
                    boolean off = hand == InteractionHand.OFF_HAND;
                    // The other hand holds something a guess would settle on.
                    player.setItemInHand(
                            off ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND,
                            off ? ItemStack.EMPTY : new ItemStack(Items.STONE, 9));
                    player.setItemInHand(hand, new ItemStack(item));
                    seen.clear();
                    useOn(player, hand, centre.north(), Direction.SOUTH);
                    String expected =
                            (off ? "off " : "main ") + BuiltInRegistries.ITEM.getKey(item) + " 1";
                    require(helper, seen.equals(List.of(expected)), expected + " seen as " + seen);
                }
            }
        } finally {
            remove(helper, mock);
            clear(helper, centre);
        }
        helper.succeed();
    }

    /** A placement made while another is being asked about does not take its hand and item. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aNestedPlacementLeavesTheOuterHandAndItem(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = mock.player();
        List<String> seen = new ArrayList<>();
        boolean[] own = {false};
        Consumer<BlockEvent.EntityPlaceEvent> mod =
                event -> {
                    if (!event.getPos().equals(centre)) {
                        return;
                    }
                    if (own[0]) {
                        // A stone block the mod reports by itself.
                        BlockPos other = centre.east(2);
                        put(helper, other, Blocks.STONE);
                        net.neoforged.neoforge.event.EventHooks.onBlockPlace(
                                player,
                                net.neoforged.neoforge.common.util.BlockSnapshot.create(
                                        helper.getLevel().dimension(), helper.getLevel(), other),
                                Direction.UP);
                    } else {
                        useOn(
                                player,
                                InteractionHand.OFF_HAND,
                                centre.east().north(),
                                Direction.SOUTH);
                    }
                };
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, BlockEvent.EntityPlaceEvent.class, mod);
        try (Subscription place =
                hooks(helper)
                        .placeBlock()
                        .subscribe(e ->
                                seen.add((e.offHand() ? "off " : "main ") + e.item().typeKey()))) {
            wallScene(helper, centre, player);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TORCH));
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.OAK_SIGN));
            useOn(player, InteractionHand.MAIN_HAND, centre.north(), Direction.SOUTH);
            require(
                    helper,
                    seen.equals(List.of("off minecraft:oak_sign", "main minecraft:torch")),
                    "saw " + seen);
            // An event a mod posts on its own, in the middle of this placement, is not this one's.
            wallScene(helper, centre, player);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TORCH));
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.OAK_SIGN));
            seen.clear();
            own[0] = true;
            useOn(player, InteractionHand.MAIN_HAND, centre.north(), Direction.SOUTH);
            require(
                    helper,
                    seen.equals(List.of("off minecraft:oak_sign", "main minecraft:torch")),
                    "a mod's own event was seen as " + seen);
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
            remove(helper, mock);
            clear(helper, centre);
        }
        helper.succeed();
    }

    /** What a plugin does to the player's inventory while asked about a powder snow bucket. */
    private record Action(
            String name, Consumer<ServerPlayer> act, String allowed, String refused) {}

    private static ItemStack renamedBucket() {
        ItemStack stack = new ItemStack(Items.POWDER_SNOW_BUCKET);
        stack.set(
                net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("renamed"));
        return stack;
    }

    /**
     * The totals are "full buckets, empty buckets, powder snow blocks". An allowed placement leaves
     * one bucket, empty, for one block; a refused one leaves what the plugin made of the inventory.
     */
    private static List<Action> actions(GameTestHelper helper, BlockPos second) {
        InteractionHand main = InteractionHand.MAIN_HAND;
        return List.of(
                new Action("nothing", player -> {}, "0 1 1", "1 0 0"),
                new Action(
                        "copy",
                        player -> player.setItemInHand(main, player.getMainHandItem().copy()),
                        "0 1 1",
                        "1 0 0"),
                new Action(
                        "renamed copy",
                        player -> player.setItemInHand(main, renamedBucket()),
                        "0 1 1",
                        "1 0 0"),
                new Action(
                        "renamed in place",
                        player ->
                                player.getMainHandItem()
                                        .set(
                                                net.minecraft.core.component.DataComponents
                                                        .CUSTOM_NAME,
                                                net.minecraft.network.chat.Component.literal("x")),
                        "0 1 1",
                        "1 0 0"),
                // Paper writes over the hand: the plugin's second copy goes.
                new Action(
                        "count 2",
                        player ->
                                player.setItemInHand(
                                        main, new ItemStack(Items.POWDER_SNOW_BUCKET, 2)),
                        "0 1 1",
                        "2 0 0"),
                new Action(
                        "empty bucket",
                        player -> player.setItemInHand(main, new ItemStack(Items.BUCKET)),
                        "0 1 1",
                        "0 1 0"),
                new Action(
                        "other item",
                        player -> player.setItemInHand(main, new ItemStack(Items.DIAMOND, 5)),
                        "0 1 1",
                        "0 0 0"),
                new Action(
                        "cleared",
                        player -> player.setItemInHand(main, ItemStack.EMPTY),
                        "0 1 1",
                        "0 0 0"),
                new Action(
                        "slot change",
                        player -> player.getInventory().selected = 3,
                        "0 1 1",
                        "1 0 0"),
                new Action(
                        "moved to another slot",
                        player -> {
                            player.getInventory().setItem(5, player.getMainHandItem());
                            player.getInventory().setItem(0, ItemStack.EMPTY);
                        },
                        "0 1 1",
                        "1 0 0"),
                // The player's own buckets, moved into the hand: none of them goes.
                new Action(
                        "stack of empty buckets swapped in",
                        player -> {
                            ItemStack full = player.getMainHandItem();
                            player.setItemInHand(main, new ItemStack(Items.BUCKET, 16));
                            player.getInventory().setItem(3, full);
                        },
                        "0 17 1",
                        "1 16 0"),
                // A full copy that a plugin makes elsewhere stays, as on Paper.
                new Action(
                        "copied to another slot, hand cleared",
                        player -> {
                            player.getInventory().setItem(5, player.getMainHandItem().copy());
                            player.setItemInHand(main, ItemStack.EMPTY);
                        },
                        "1 1 1",
                        "1 0 0"),
                new Action(
                        "copied to another slot, empty buckets in hand",
                        player -> {
                            player.getInventory().setItem(5, player.getMainHandItem().copy());
                            player.setItemInHand(main, new ItemStack(Items.BUCKET, 16));
                        },
                        "1 17 1",
                        "1 16 0"),
                // The plugin gives a second full bucket and swaps the two by copies: the one in
                // the hand is used up.
                new Action(
                        "second full bucket swapped in by copies",
                        player -> {
                            player.getInventory()
                                    .setItem(3, new ItemStack(Items.POWDER_SNOW_BUCKET));
                            ItemStack first = player.getMainHandItem().copy();
                            player.setItemInHand(main, player.getInventory().getItem(3).copy());
                            player.getInventory().setItem(3, first);
                        },
                        "1 1 1",
                        "2 0 0"),
                // Two blocks from one bucket, as on Paper, and one bucket back.
                new Action(
                        "nested use",
                        player -> useOn(player, main, second, Direction.UP),
                        "0 1 2",
                        "0 1 1"));
    }

    private static String totals(
            GameTestHelper helper, ServerPlayer player, BlockPos centre, BlockPos second) {
        List<ItemStack> stacks = new ArrayList<>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            stacks.add(player.getInventory().getItem(i));
        }
        var drops =
                helper.getLevel()
                        .getEntitiesOfClass(
                                net.minecraft.world.entity.item.ItemEntity.class,
                                new AABB(centre).inflate(5));
        drops.forEach(drop -> stacks.add(drop.getItem().copy()));
        drops.forEach(net.minecraft.world.entity.item.ItemEntity::discard);
        int full = 0;
        int empty = 0;
        for (ItemStack stack : stacks) {
            if (stack.is(Items.POWDER_SNOW_BUCKET)) {
                full += stack.getCount();
            } else if (stack.is(Items.BUCKET)) {
                empty += stack.getCount();
            }
        }
        int snow = 0;
        for (BlockPos pos : List.of(centre, second)) {
            snow += is(helper, pos, Blocks.POWDER_SNOW) ? 1 : 0;
        }
        return full + " " + empty + " " + snow;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void powderSnowBucketsAreConservedWhateverAPluginDoes(GameTestHelper helper) {
        BlockPos centre = room(helper);
        BlockPos second = centre.east();
        Mock mock = mock(helper);
        Action[] current = {null};
        boolean[] refuse = {false};
        boolean[] asked = {false};
        try (Subscription place =
                hooks(helper)
                        .placeBlock()
                        .subscribe(e -> {
                            // A nested placement is allowed and left alone.
                            if (!asked[0]) {
                                asked[0] = true;
                                current[0].act().accept(mock.player());
                                e.cancelled(refuse[0]);
                            }
                        })) {
            for (Action action : actions(helper, second.below())) {
                for (boolean cancel : new boolean[] {false, true}) {
                    clearRoom(helper, centre);
                    ServerPlayer player = withPowderSnow(mock);
                    player.moveTo(centre.getX() + 0.5, centre.getY(), centre.getZ() + 1.5);
                    totals(helper, player, centre, second);
                    player = withPowderSnow(mock);
                    current[0] = action;
                    refuse[0] = cancel;
                    asked[0] = false;
                    useOn(player, InteractionHand.MAIN_HAND, centre.below(), Direction.UP);
                    String expected = cancel ? action.refused() : action.allowed();
                    String now = totals(helper, player, centre, second);
                    require(
                            helper,
                            now.equals(expected),
                            action.name() + " refused=" + cancel + ": " + now);
                }
            }
        } finally {
            remove(helper, mock);
            clear(helper, centre);
        }
        helper.succeed();
    }

    /** A mod that replaces the empty bucket with an equal one does not cost the full one. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusalSurvivesAModReplacingTheHandStack(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = withPowderSnow(mock);
        Consumer<BlockEvent.EntityPlaceEvent> mod =
                event -> {
                    if (event.getPos().equals(centre)) {
                        player.setItemInHand(
                                InteractionHand.MAIN_HAND, player.getMainHandItem().copy());
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, BlockEvent.EntityPlaceEvent.class, mod);
        try (Subscription place = hooks(helper).placeBlock().subscribe(e -> e.cancelled(true))) {
            useOn(player, InteractionHand.MAIN_HAND, centre.below(), Direction.UP);
            require(helper, inventory(player).equals(FULL), "holds " + inventory(player));
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
            remove(helper, mock);
            clear(helper, centre);
        }
        helper.succeed();
    }

    /** A plugin sets a copy and refuses, the veto is off and a mod lets the block through. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anUncancelledPlacementUsesUpACopyToo(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = withPowderSnow(mock);
        Consumer<BlockEvent.EntityPlaceEvent> mod = event -> event.setCanceled(false);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, true, BlockEvent.EntityPlaceEvent.class, mod);
        boolean veto = VetoSettings.blocks;
        VetoSettings.blocks = false;
        try (Subscription place =
                hooks(helper)
                        .placeBlock()
                        .subscribe(e -> {
                            player.setItemInHand(InteractionHand.MAIN_HAND, renamedBucket());
                            e.cancelled(true);
                        })) {
            useOn(player, InteractionHand.MAIN_HAND, centre.below(), Direction.UP);
            require(
                    helper,
                    is(helper, centre, Blocks.POWDER_SNOW) && inventory(player).equals(EMPTIED),
                    "holds " + inventory(player));
        } finally {
            VetoSettings.blocks = veto;
            NeoForge.EVENT_BUS.unregister(mod);
            remove(helper, mock);
            clear(helper, centre);
        }
        helper.succeed();
    }

    /**
     * A mod places from inside the place event, that placement throws and the mod catches it: the
     * outer one keeps its hand, item and bucket, and its end takes the stale record with it.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aThrowingNestedPlacementLeavesTheOuterOneIntact(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = withPowderSnow(mock);
        List<String> seen = new ArrayList<>();
        boolean[] nested = {false};
        Consumer<BlockEvent.EntityPlaceEvent> mod = throwingNested(helper, player, centre, nested);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, BlockEvent.EntityPlaceEvent.class, mod);
        try (Subscription place =
                hooks(helper)
                        .placeBlock()
                        .subscribe(e -> {
                            seen.add((e.offHand() ? "off " : "main ") + e.item().typeKey());
                            e.cancelled(true);
                        })) {
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STONE, 3));
            int before = PlacementFrames.depth();
            useOn(player, InteractionHand.MAIN_HAND, centre.below(), Direction.UP);
            require(helper, nested[0], "the nested placement did not throw");
            require(
                    helper,
                    seen.equals(List.of("main minecraft:powder_snow_bucket")),
                    "saw " + seen);
            require(
                    helper,
                    player.getMainHandItem().is(Items.POWDER_SNOW_BUCKET),
                    "holds " + inventory(player));
            require(helper, PlacementFrames.depth() == before, "a record stayed");
        } finally {
            helper.getLevel().captureBlockSnapshots = false;
            helper.getLevel().capturedBlockSnapshots.clear();
            NeoForge.EVENT_BUS.unregister(mod);
            remove(helper, mock);
            clear(helper, centre);
        }
        helper.succeed();
    }

    /** On the event at {@code centre}, places a second block whose own event throws. */
    private static Consumer<BlockEvent.EntityPlaceEvent> throwingNested(
            GameTestHelper helper, ServerPlayer player, BlockPos centre, boolean[] thrown) {
        return event -> {
            if (!event.getPos().equals(centre)) {
                throw new IllegalStateException("the nested placement of this test");
            }
            try {
                useOn(player, InteractionHand.OFF_HAND, centre.east().below(), Direction.UP);
            } catch (IllegalStateException e) {
                thrown[0] = true;
            }
        };
    }

    /** A placement that throws with nothing around it is forgotten at the end of the tick. */
    @GameTest(template = "empty", batch = "eris_fluid_stale")
    public static void aStaleRecordIsForgottenAtTheEndOfTheTick(GameTestHelper helper) {
        BlockPos centre = room(helper);
        Mock mock = mock(helper);
        ServerPlayer player = withPowderSnow(mock);
        Consumer<BlockEvent.EntityPlaceEvent> mod =
                event -> {
                    throw new IllegalStateException("the placement of this test");
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, BlockEvent.EntityPlaceEvent.class, mod);
        try (Subscription place = hooks(helper).placeBlock().subscribe(e -> {})) {
            boolean threw = false;
            try {
                useOn(player, InteractionHand.MAIN_HAND, centre.below(), Direction.UP);
            } catch (IllegalStateException e) {
                threw = true;
            }
            require(helper, threw && PlacementFrames.depth() == 1, "no stale record to forget");
        } finally {
            helper.getLevel().captureBlockSnapshots = false;
            helper.getLevel().capturedBlockSnapshots.clear();
            NeoForge.EVENT_BUS.unregister(mod);
            remove(helper, mock);
            clear(helper, centre);
        }
        helper.runAfterDelay(
                2,
                () -> {
                    require(helper, PlacementFrames.depth() == 0, "the record stayed");
                    helper.succeed();
                });
    }
}
