// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockChanges;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockFertilize;
import dev.brms.eris.bridge.BlockHooks;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.GrowthHooks;
import dev.brms.eris.bridge.StructureGrow;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.BoneMealSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.BlockGrowFeatureEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of trees and bone meal (ADR-064 section 3): {@code StructureGrowEvent}, {@code
 * BlockFertilizeEvent} and the placement event that bone meal must no longer fire. The scenes are
 * high above the test floor and one per test, so trees do not meet.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class BoneMealGameTests {

    private static final String BATCH = "eris_bonemeal";

    private BoneMealGameTests() {}

    // --- harness -----------------------------------------------------------------------------

    /** Records the three events and answers them; subscribes only what a test asks for. */
    private static final class Listener implements AutoCloseable {
        final List<String> order = new ArrayList<>();
        final List<StructureGrow> structures = new ArrayList<>();
        final List<BlockFertilize> fertilizes = new ArrayList<>();
        final List<BlockPlace> places = new ArrayList<>();
        Consumer<StructureGrow> onStructure = e -> {};
        Consumer<BlockFertilize> onFertilize = e -> {};
        Consumer<BlockPlace> onPlace = e -> {};
        private final List<Subscription> subscriptions = new ArrayList<>();

        Listener(boolean structure, boolean fertilize, boolean place) {
            BlockHooks hooks = hooks();
            GrowthHooks growth = hooks.growth();
            if (structure) {
                subscriptions.add(
                        growth.structure()
                                .subscribe(e -> {
                                    order.add("structure");
                                    structures.add(e);
                                    onStructure.accept(e);
                                }));
            }
            if (fertilize) {
                subscriptions.add(
                        growth.fertilize()
                                .subscribe(e -> {
                                    order.add("fertilize");
                                    fertilizes.add(e);
                                    onFertilize.accept(e);
                                }));
            }
            if (place) {
                subscriptions.add(
                        hooks.placeBlock()
                                .subscribe(e -> {
                                    order.add("place");
                                    places.add(e);
                                    onPlace.accept(e);
                                }));
            }
        }

        void refuse() {
            onStructure = e -> e.cancelled(true);
            onFertilize = e -> e.cancelled(true);
            onPlace = e -> e.cancelled(true);
        }

        void clear() {
            order.clear();
            structures.clear();
            fertilizes.clear();
            places.clear();
        }

        @Override
        public void close() {
            subscriptions.forEach(Subscription::close);
        }
    }

    private static BlockHooks hooks() {
        return PluginService.bridge().blocks().hooks();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static void set(GameTestHelper helper, BlockPos pos, BlockState state) {
        helper.getLevel().setBlock(pos, state, 2 | 16);
    }

    private static BlockState at(GameTestHelper helper, BlockPos pos) {
        return helper.getLevel().getBlockState(pos);
    }

    private static BlockCoord coord(BlockPos pos) {
        return new BlockCoord(pos.getX(), pos.getY(), pos.getZ());
    }

    private static void clear(GameTestHelper helper, BlockPos pos) {
        ServerLevel level = helper.getLevel();
        for (BlockPos each : BlockPos.betweenClosed(pos.offset(-6, -2, -6), pos.offset(6, 14, 6))) {
            level.setBlock(each, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(8))
                .forEach(ItemEntity::discard);
    }

    /** An empty place of a test's own, {@code slot} apart from the others. */
    private static BlockPos scene(GameTestHelper helper, int slot) {
        BlockPos pos = helper.absolutePos(new BlockPos(2, 12 + 17 * slot, 2));
        clear(helper, pos);
        return pos;
    }

    private static BlockPos sapling(GameTestHelper helper, int slot) {
        BlockPos pos = scene(helper, slot);
        set(helper, pos.below(), Blocks.DIRT.defaultBlockState());
        set(helper, pos, readySapling());
        return pos;
    }

    private static BlockState readySapling() {
        return Blocks.OAK_SAPLING.defaultBlockState().setValue(BlockStateProperties.STAGE, 1);
    }

    private static BlockPos crop(GameTestHelper helper, int slot) {
        BlockPos pos = scene(helper, slot);
        set(helper, pos.below(), Blocks.FARMLAND.defaultBlockState());
        set(helper, pos, Blocks.WHEAT.defaultBlockState());
        return pos;
    }

    private static ServerPlayer player(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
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
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static void useOn(ServerPlayer player, ItemStack stack, BlockPos clicked) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        stack.useOn(
                new UseOnContext(
                        player,
                        InteractionHand.MAIN_HAND,
                        new BlockHitResult(
                                Vec3.atCenterOf(clicked), Direction.UP, clicked, false)));
    }

    /**
     * Uses a fresh stack of ten until {@code done}: saplings and fungi fail by chance. Returns the
     * stack of the last use.
     */
    private static ItemStack boneMeal(
            GameTestHelper helper, ServerPlayer player, BlockPos pos, Predicate<ItemStack> done) {
        for (int i = 0; i < 400; i++) {
            ItemStack stack = new ItemStack(Items.BONE_MEAL, 10);
            useOn(player, stack, pos);
            if (done.test(stack)) {
                return stack;
            }
        }
        helper.fail("bone meal never did anything");
        return ItemStack.EMPTY;
    }

    private static boolean logAbove(GameTestHelper helper, BlockPos pos) {
        return at(helper, pos.above()).is(net.minecraft.tags.BlockTags.LOGS);
    }

    private static String describe(BlockChanges blocks) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < blocks.size(); i++) {
            text.append(blocks.position(i)).append('=').append(blocks.state(i)).append(' ');
        }
        return text.toString();
    }

    private static int indexOf(BlockChanges blocks, BlockPos pos) {
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.position(i).equals(coord(pos))) {
                return i;
            }
        }
        return -1;
    }

    private static void requireEmptyAbove(GameTestHelper helper, BlockPos pos) {
        for (BlockPos each : BlockPos.betweenClosed(pos.offset(-4, 1, -4), pos.offset(4, 12, 4))) {
            require(helper, at(helper, each).isAir(), at(helper, each) + " was left at " + each);
        }
    }

    // --- which event a bone meal fires -------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void bonemealWithPlaceListenersOnlyStillFiresPlace(GameTestHelper helper) {
        BlockPos pos = crop(helper, 0);
        ServerPlayer player = player(helper);
        try (Listener listener = new Listener(false, false, true)) {
            listener.refuse();
            ItemStack stack = boneMeal(helper, player, pos, s -> !listener.places.isEmpty());
            require(helper, listener.places.size() == 1, "place " + listener.places.size());
            require(helper, at(helper, pos) == Blocks.WHEAT.defaultBlockState(), "grew");
            require(helper, stack.getCount() == 10, "bone meal used: " + stack.getCount());
        } finally {
            leave(helper, player);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bonemealOnCropIsFertilizeAndNotPlace(GameTestHelper helper) {
        BlockPos pos = crop(helper, 1);
        ServerPlayer player = player(helper);
        BlockState young = Blocks.WHEAT.defaultBlockState();
        try (Listener listener = new Listener(false, true, true)) {
            listener.refuse();
            listener.onFertilize =
                    e -> {
                        require(helper, at(helper, pos) == young, "the world changed early");
                        e.cancelled(true);
                    };
            ItemStack stack = boneMeal(helper, player, pos, s -> !listener.fertilizes.isEmpty());
            require(helper, listener.order.equals(List.of("fertilize")), "" + listener.order);
            BlockFertilize event = listener.fertilizes.get(0);
            require(helper, event.position().equals(coord(pos)), "position");
            require(helper, event.player().isPresent(), "player");
            require(
                    helper,
                    event.blocks().size() == 1,
                    "blocks " + describe(event.blocks()) + " at " + pos);
            require(helper, at(helper, pos) == young, "refused crop grew");
            require(helper, stack.getCount() == 10, "bone meal used: " + stack.getCount());

            listener.onFertilize = e -> e.blocks().remove(0);
            stack = new ItemStack(Items.BONE_MEAL, 10);
            useOn(player, stack, pos);
            require(helper, at(helper, pos) == young, "removed block changed");
            require(helper, stack.getCount() == 10, "a single removed block is a refusal");

            listener.onFertilize = e -> e.blocks().replace(0, "minecraft:wheat[age=7]");
            stack = new ItemStack(Items.BONE_MEAL, 10);
            useOn(player, stack, pos);
            require(
                    helper,
                    at(helper, pos).getValue(BlockStateProperties.AGE_7) == 7,
                    "edited " + at(helper, pos));
            require(helper, stack.getCount() == 9, "count " + stack.getCount());
            require(helper, listener.places.isEmpty(), "place fired");
        } finally {
            leave(helper, player);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bonemealWithoutATreeKeepsPlaceForStructureListeners(GameTestHelper helper) {
        BlockPos pos = crop(helper, 2);
        ServerPlayer player = player(helper);
        try (Listener listener = new Listener(true, false, true)) {
            listener.refuse();
            ItemStack stack = boneMeal(helper, player, pos, s -> !listener.places.isEmpty());
            require(helper, listener.order.equals(List.of("place")), "" + listener.order);
            require(helper, at(helper, pos) == Blocks.WHEAT.defaultBlockState(), "grew");
            require(helper, stack.getCount() == 10, "used " + stack.getCount());

            // A stage change of a sapling is no tree either.
            clear(helper, pos);
            set(helper, pos.below(), Blocks.DIRT.defaultBlockState());
            set(helper, pos, Blocks.OAK_SAPLING.defaultBlockState());
            listener.clear();
            boneMeal(helper, player, pos, s -> !listener.places.isEmpty());
            require(helper, listener.order.equals(List.of("place")), "stage: " + listener.order);
        } finally {
            leave(helper, player);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bonemealTreeRefusedWithEachHookAlone(GameTestHelper helper) {
        BlockPos pos = sapling(helper, 3);
        ServerPlayer player = player(helper);
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        try {
            for (boolean structure : new boolean[] {true, false}) {
                try (Listener listener = new Listener(structure, !structure, false)) {
                    listener.refuse();
                    channel.outboundMessages().clear();
                    ItemStack stack = boneMeal(helper, player, pos, s -> !listener.order.isEmpty());
                    require(helper, listener.order.size() == 1, "" + listener.order);
                    require(helper, at(helper, pos) == readySapling(), "" + at(helper, pos));
                    requireEmptyAbove(helper, pos);
                    require(helper, stack.getCount() == 10, "used " + stack.getCount());
                    require(
                            helper,
                            channel.outboundMessages().stream()
                                    .anyMatch(
                                            p -> p instanceof ClientboundContainerSetContentPacket),
                            "the hand was not sent again");
                }
            }
            try (Listener listener = new Listener(true, false, true)) {
                listener.refuse();
                boneMeal(helper, player, pos, s -> !listener.order.isEmpty());
                require(helper, listener.order.equals(List.of("structure")), "" + listener.order);
                StructureGrow event = listener.structures.get(0);
                require(helper, event.position().equals(coord(pos)), "position");
                require(helper, event.fromBonemeal() && event.player().isPresent(), "who");
                require(
                        helper,
                        event.featureKey().orElse("").startsWith("minecraft:"),
                        "feature " + event.featureKey());
                require(helper, event.blocks().size() > 5, "blocks " + event.blocks().size());
                require(helper, indexOf(event.blocks(), pos) >= 0, "the sapling is not listed");
            }
        } finally {
            leave(helper, player);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bonemealTreeAsksStructureThenFertilize(GameTestHelper helper) {
        BlockPos pos = sapling(helper, 4);
        ServerPlayer player = player(helper);
        try (Listener listener = new Listener(true, true, true)) {
            boolean[] preCancelled = {false};
            listener.onStructure = e -> e.cancelled(true);
            listener.onFertilize =
                    e -> {
                        preCancelled[0] = e.cancelled();
                        e.cancelled(false);
                    };
            boneMeal(helper, player, pos, s -> !listener.order.isEmpty());
            require(
                    helper,
                    listener.order.equals(List.of("structure", "fertilize")),
                    "" + listener.order);
            require(helper, preCancelled[0], "fertilize did not start cancelled");
            require(
                    helper,
                    listener.structures.get(0).blocks() == listener.fertilizes.get(0).blocks(),
                    "not the same list");
            require(helper, logAbove(helper, pos), "taken back, so the tree grows");
        } finally {
            leave(helper, player);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bonemealTreePartlyRemovedAndEdited(GameTestHelper helper) {
        BlockPos pos = sapling(helper, 5);
        ServerPlayer player = player(helper);
        try (Listener listener = new Listener(true, false, false)) {
            // The root is removed, and set to air inside the event as WorldGuard does.
            listener.onStructure =
                    e -> {
                        e.blocks().remove(indexOf(e.blocks(), pos));
                        e.blocks().replace(indexOf(e.blocks(), pos.above()), "minecraft:stone");
                    };
            boneMeal(helper, player, pos, s -> !listener.order.isEmpty());
            require(helper, at(helper, pos) == readySapling(), "root " + at(helper, pos));
            require(helper, at(helper, pos.above()).is(Blocks.STONE), "" + at(helper, pos.above()));
            require(
                    helper,
                    at(helper, pos.above(2)).is(net.minecraft.tags.BlockTags.LOGS),
                    "trunk");

            clear(helper, pos);
            set(helper, pos.below(), Blocks.DIRT.defaultBlockState());
            set(helper, pos, readySapling());
            listener.clear();
            listener.onStructure =
                    e -> {
                        set(helper, pos, Blocks.AIR.defaultBlockState());
                        e.blocks().remove(indexOf(e.blocks(), pos));
                    };
            boneMeal(helper, player, pos, s -> !listener.order.isEmpty());
            require(helper, at(helper, pos).isAir(), "a handler's air was overwritten");
            require(helper, logAbove(helper, pos), "the trunk above the root is missing");
        } finally {
            leave(helper, player);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bonemealModVetoFiresNothing(GameTestHelper helper) {
        BlockPos pos = crop(helper, 6);
        ServerPlayer player = player(helper);
        Consumer<BlockEvent.EntityPlaceEvent> veto =
                event -> {
                    if (event.getEntity() == player) {
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, BlockEvent.EntityPlaceEvent.class, veto);
        try (Listener listener = new Listener(true, true, false)) {
            useOn(player, new ItemStack(Items.BONE_MEAL, 10), pos);
            require(helper, listener.order.isEmpty(), "" + listener.order);
            require(helper, at(helper, pos) == Blocks.WHEAT.defaultBlockState(), "grew");
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
            leave(helper, player);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bonemealWithoutAPlacementCapture(GameTestHelper helper) {
        BlockPos pos = sapling(helper, 7);
        ServerLevel level = helper.getLevel();
        try (Listener listener = new Listener(true, true, false)) {
            listener.refuse();
            ItemStack stack = machine(helper, pos, () -> !listener.order.isEmpty());
            require(helper, stack.getCount() == 10, "a refused machine used bone meal");
            require(helper, listener.fertilizes.get(0).player().isEmpty(), "player");
            require(helper, at(helper, pos) == readySapling(), "" + at(helper, pos));
            requireEmptyAbove(helper, pos);
            require(helper, level.capturedBlockSnapshots.isEmpty(), "snapshots left");
            require(helper, !level.captureBlockSnapshots, "capture left on");

            // Inside a capture of a mod: a refusal leaves it as it was, growth stays in it.
            level.captureBlockSnapshots = true;
            try {
                listener.clear();
                machine(helper, pos, () -> !listener.order.isEmpty());
                require(helper, level.capturedBlockSnapshots.isEmpty(), "refused in a capture");
                require(helper, level.captureBlockSnapshots, "outer capture switched off");
                listener.clear();
                listener.onStructure = e -> {};
                listener.onFertilize = e -> {};
                machine(helper, pos, () -> !listener.order.isEmpty());
                require(helper, !level.capturedBlockSnapshots.isEmpty(), "outer capture empty");
                require(helper, level.captureBlockSnapshots, "outer capture switched off");
            } finally {
                level.captureBlockSnapshots = false;
                level.capturedBlockSnapshots.clear();
            }
        }
        clear(helper, pos);
        helper.succeed();
    }

    private static ItemStack machine(
            GameTestHelper helper, BlockPos pos, java.util.function.BooleanSupplier done) {
        for (int i = 0; i < 400; i++) {
            ItemStack stack = new ItemStack(Items.BONE_MEAL, 10);
            BoneMealItem.applyBonemeal(stack, helper.getLevel(), pos, null);
            if (done.getAsBoolean()) {
                return stack;
            }
        }
        helper.fail("bone meal never did anything");
        return ItemStack.EMPTY;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bonemealOfAFakePlayerNamesNoPlayer(GameTestHelper helper) {
        BlockPos pos = crop(helper, 8);
        var fake = FakePlayerFactory.getMinecraft(helper.getLevel());
        try (Listener listener = new Listener(false, true, true)) {
            listener.refuse();
            ItemStack stack = new ItemStack(Items.BONE_MEAL, 10);
            useOn(fake, stack, pos);
            require(helper, listener.order.equals(List.of("fertilize")), "" + listener.order);
            require(helper, listener.fertilizes.get(0).player().isEmpty(), "player");
            require(helper, at(helper, pos) == Blocks.WHEAT.defaultBlockState(), "grew");
            require(helper, stack.getCount() == 10, "used " + stack.getCount());
        } finally {
            fake.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bonemealFromADispenser(GameTestHelper helper) {
        BlockPos pos = sapling(helper, 9);
        BlockPos dispenser = pos.west();
        ServerLevel level = helper.getLevel();
        set(
                helper,
                dispenser,
                Blocks.DISPENSER
                        .defaultBlockState()
                        .setValue(DispenserBlock.FACING, Direction.EAST));
        DispenserBlockEntity entity = (DispenserBlockEntity) level.getBlockEntity(dispenser);
        entity.setItem(0, new ItemStack(Items.BONE_MEAL, 64));
        try (Listener listener = new Listener(true, true, false)) {
            listener.refuse();
            for (int i = 0; i < 60 && listener.order.isEmpty(); i++) {
                entity.getItem(0).setCount(10);
                at(helper, dispenser).tick(level, dispenser, level.random);
            }
            require(
                    helper,
                    listener.order.equals(List.of("structure", "fertilize")),
                    "" + listener.order);
            require(helper, !listener.structures.get(0).fromBonemeal(), "isFromBonemeal");
            require(helper, listener.structures.get(0).player().isEmpty(), "player");
            require(helper, entity.getItem(0).getCount() == 10, "used " + entity.getItem(0));
            require(helper, at(helper, pos) == readySapling(), "" + at(helper, pos));
            requireEmptyAbove(helper, pos);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bonemealWaterPlants(GameTestHelper helper) {
        BlockPos floor = scene(helper, 10);
        BlockPos water = floor.above();
        ServerPlayer player = player(helper);
        ServerLevel level = helper.getLevel();
        // A basin, so that the water stays one source block.
        set(helper, floor, Blocks.SAND.defaultBlockState());
        for (Direction side : Direction.Plane.HORIZONTAL) {
            set(helper, water.relative(side), Blocks.GLASS.defaultBlockState());
        }
        set(helper, water, Blocks.WATER.defaultBlockState());
        BlockPos dispenser = water.above();
        set(
                helper,
                dispenser,
                Blocks.DISPENSER
                        .defaultBlockState()
                        .setValue(DispenserBlock.FACING, Direction.DOWN));
        DispenserBlockEntity entity = (DispenserBlockEntity) level.getBlockEntity(dispenser);
        entity.setItem(0, new ItemStack(Items.BONE_MEAL, 10));
        try (Listener listener = new Listener(false, true, true)) {
            listener.refuse();
            at(helper, dispenser).tick(level, dispenser, level.random);
            require(helper, listener.order.equals(List.of("fertilize")), "" + listener.order);
            require(helper, at(helper, water).is(Blocks.WATER), "" + at(helper, water));
            require(helper, entity.getItem(0).getCount() == 10, "used " + entity.getItem(0));

            set(helper, dispenser, Blocks.AIR.defaultBlockState());
            listener.clear();
            ItemStack stack = new ItemStack(Items.BONE_MEAL, 10);
            useOn(player, stack, floor);
            require(helper, listener.order.equals(List.of("fertilize")), "" + listener.order);
            require(helper, at(helper, water).is(Blocks.WATER), "" + at(helper, water));
            require(helper, stack.getCount() == 10, "used " + stack.getCount());
        } finally {
            leave(helper, player);
        }
        clear(helper, floor);
        helper.succeed();
    }

    // --- natural growth ----------------------------------------------------------------------

    private static void advance(GameTestHelper helper, BlockPos pos) {
        ((SaplingBlock) at(helper, pos).getBlock())
                .advanceTree(helper.getLevel(), pos, at(helper, pos), helper.getLevel().random);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void naturalTreeRefusedPartlyRemovedAndAllowed(GameTestHelper helper) {
        BlockPos pos = sapling(helper, 11);
        try (Listener listener = new Listener(true, true, false)) {
            listener.refuse();
            advance(helper, pos);
            require(helper, listener.order.equals(List.of("structure")), "" + listener.order);
            StructureGrow event = listener.structures.get(0);
            require(helper, !event.fromBonemeal() && event.player().isEmpty(), "who");
            int root = indexOf(event.blocks(), pos);
            require(helper, root >= 0, "the sapling is not listed");
            require(helper, at(helper, pos) == readySapling(), "" + at(helper, pos));
            requireEmptyAbove(helper, pos);

            listener.onStructure = e -> e.blocks().remove(indexOf(e.blocks(), pos));
            advance(helper, pos);
            require(helper, at(helper, pos) == readySapling(), "root " + at(helper, pos));
            require(helper, logAbove(helper, pos), "no trunk");

            clear(helper, pos);
            set(helper, pos.below(), Blocks.DIRT.defaultBlockState());
            set(helper, pos, readySapling());
            listener.onStructure = e -> {};
            advance(helper, pos);
            require(helper, at(helper, pos).is(net.minecraft.tags.BlockTags.LOGS), "no tree");
            require(helper, helper.getLevel().capturedBlockSnapshots.isEmpty(), "snapshots left");
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void naturalTreeOfFourSaplings(GameTestHelper helper) {
        BlockPos pos = scene(helper, 12);
        BlockState sapling =
                Blocks.DARK_OAK_SAPLING.defaultBlockState().setValue(BlockStateProperties.STAGE, 1);
        List<BlockPos> four = List.of(pos, pos.east(), pos.south(), pos.east().south());
        for (BlockPos each : four) {
            set(helper, each.below(), Blocks.DIRT.defaultBlockState());
            set(helper, each, sapling);
        }
        try (Listener listener = new Listener(true, false, false)) {
            listener.refuse();
            advance(helper, pos);
            require(helper, listener.structures.size() == 1, "" + listener.order);
            for (BlockPos each : four) {
                require(helper, indexOf(listener.structures.get(0).blocks(), each) >= 0, "" + each);
                require(helper, at(helper, each) == sapling, "" + at(helper, each));
            }
            listener.onStructure = e -> {};
            advance(helper, pos);
            require(helper, at(helper, pos).is(Blocks.DARK_OAK_LOG), "" + at(helper, pos));
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void hugeMushroomAndFungus(GameTestHelper helper) {
        BlockPos pos = scene(helper, 13);
        ServerLevel level = helper.getLevel();
        ServerPlayer player = player(helper);
        BlockState mushroom = Blocks.RED_MUSHROOM.defaultBlockState();
        set(helper, pos.below(), Blocks.MYCELIUM.defaultBlockState());
        set(helper, pos, mushroom);
        try (Listener listener = new Listener(true, false, false)) {
            listener.refuse();
            boolean grown =
                    ((MushroomBlock) mushroom.getBlock())
                            .growMushroom(level, pos, mushroom, level.random);
            require(helper, !grown && listener.structures.size() == 1, "" + listener.order);
            require(helper, at(helper, pos) == mushroom, "" + at(helper, pos));
            requireEmptyAbove(helper, pos);

            clear(helper, pos);
            set(helper, pos.below(), Blocks.CRIMSON_NYLIUM.defaultBlockState());
            set(helper, pos, Blocks.CRIMSON_FUNGUS.defaultBlockState());
            listener.clear();
            ItemStack stack = boneMeal(helper, player, pos, s -> !listener.order.isEmpty());
            require(
                    helper,
                    listener.structures.get(0).featureKey().orElse("").contains("crimson"),
                    "feature " + listener.structures.get(0).featureKey());
            require(helper, at(helper, pos).is(Blocks.CRIMSON_FUNGUS), "" + at(helper, pos));
            requireEmptyAbove(helper, pos);
            require(helper, stack.getCount() == 10, "used " + stack.getCount());
        } finally {
            leave(helper, player);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void treeWithABeeNestKeepsItsBees(GameTestHelper helper) {
        BlockPos pos = sapling(helper, 14);
        ResourceKey<net.minecraft.world.level.levelgen.feature.ConfiguredFeature<?, ?>> bees =
                ResourceKey.create(
                        Registries.CONFIGURED_FEATURE,
                        ResourceLocation.withDefaultNamespace("fancy_oak_bees"));
        // A mod chooses another feature: the event names it.
        Consumer<BlockGrowFeatureEvent> swap =
                event -> {
                    if (event.getPos().equals(pos)) {
                        event.setFeature(bees);
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, BlockGrowFeatureEvent.class, swap);
        try (Listener listener = new Listener(true, false, false)) {
            // A crown can leave no free side for a nest: grow until the tree has one.
            String listed = "";
            for (int attempt = 0; attempt < 20 && !listed.contains("bee_nest"); attempt++) {
                clear(helper, pos);
                set(helper, pos.below(), Blocks.DIRT.defaultBlockState());
                set(helper, pos, readySapling());
                listener.clear();
                advance(helper, pos);
                listed = describe(listener.structures.get(0).blocks());
            }
            require(helper, listed.contains("bee_nest"), "no tree had a nest");
            require(
                    helper,
                    listener.structures.get(0).featureKey().orElse("").endsWith("fancy_oak_bees"),
                    "feature " + listener.structures.get(0).featureKey());
            int occupants = -1;
            for (BlockPos each :
                    BlockPos.betweenClosed(pos.offset(-4, 0, -4), pos.offset(4, 14, 4))) {
                if (helper.getLevel().getBlockEntity(each) instanceof BeehiveBlockEntity nest) {
                    occupants = nest.getOccupantCount();
                }
            }
            require(helper, occupants > 0, "bees in the nest: " + occupants);
        } finally {
            NeoForge.EVENT_BUS.unregister(swap);
        }
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aContainerTakenBackSpillsNothing(GameTestHelper helper) {
        BlockPos pos = scene(helper, 15);
        ServerLevel level = helper.getLevel();
        set(helper, pos.below(), Blocks.STONE.defaultBlockState());
        // The spawn listener is installed with the first tree or bone meal listener.
        new Listener(true, false, false).close();
        level.captureBlockSnapshots = true;
        try {
            level.setBlock(pos, Blocks.CHEST.defaultBlockState(), 3);
            ((ChestBlockEntity) level.getBlockEntity(pos))
                    .setItem(0, new ItemStack(Items.DIAMOND, 5));
        } finally {
            level.captureBlockSnapshots = false;
        }
        var captured = new ArrayList<>(level.capturedBlockSnapshots);
        level.capturedBlockSnapshots.clear();
        var changes = GrowthCapture.changes(level, captured, null, List.of());
        GrowthCapture.revert(level, changes);
        require(helper, at(helper, pos).isAir(), "not taken back");
        GrowthCapture.write(level, changes, GrowthCapture.view(changes));
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(pos);
        require(helper, chest.getItem(0).getCount() == 5, "content " + chest.getItem(0));
        require(
                helper,
                level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2)).isEmpty(),
                "the content spilled");
        chest.clearContent();
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aThrowingHandlerLeavesTheCaptureAsItWas(GameTestHelper helper) {
        BlockPos pos = sapling(helper, 16);
        ServerLevel level = helper.getLevel();
        try (Listener listener = new Listener(true, false, false)) {
            listener.onStructure =
                    e -> {
                        throw new IllegalStateException("the failing handler of this test");
                    };
            advance(helper, pos);
            require(helper, listener.structures.size() == 1, "not asked");
            require(helper, !level.captureBlockSnapshots, "capture left on");
            require(helper, !level.restoringBlockSnapshots, "restoring left on");
            require(helper, level.capturedBlockSnapshots.isEmpty(), "snapshots left");
            require(helper, at(helper, pos).is(net.minecraft.tags.BlockTags.LOGS), "no tree");
        }
        clear(helper, pos);
        helper.succeed();
    }

    // --- what spawns during a growth ----------------------------------------------------------

    private static int onGround(
            GameTestHelper helper, BlockPos pos, net.minecraft.world.item.Item item) {
        return helper
                .getLevel()
                .getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(9))
                .stream()
                .filter(e -> e.getItem().is(item))
                .mapToInt(e -> e.getItem().getCount())
                .sum();
    }

    private enum Answer {
        ALLOW,
        REFUSE,
        REMOVE_CHEST
    }

    /** A huge mushroom that grows through a chest holding five diamonds. */
    private static void mushroomThroughChest(
            GameTestHelper helper, BlockPos pos, Answer answer, boolean bonemeal) {
        ServerLevel level = helper.getLevel();
        BlockPos chest = pos.offset(2, 3, 0);
        String what = answer + " bonemeal=" + bonemeal;
        boolean[] listed = {false};
        try (Listener listener = new Listener(true, false, false)) {
            listener.onStructure =
                    e -> {
                        int index = indexOf(e.blocks(), chest);
                        listed[0] |= index >= 0;
                        if (answer == Answer.REMOVE_CHEST && index >= 0) {
                            e.blocks().remove(index);
                        }
                        e.cancelled(answer == Answer.REFUSE);
                    };
            for (int i = 0; i < 200 && !listed[0]; i++) {
                clearContainer(helper, chest);
                clear(helper, pos);
                set(helper, pos.below(), Blocks.MYCELIUM.defaultBlockState());
                BlockState mushroom = Blocks.RED_MUSHROOM.defaultBlockState();
                set(helper, pos, mushroom);
                set(helper, chest, Blocks.CHEST.defaultBlockState());
                ((ChestBlockEntity) level.getBlockEntity(chest))
                        .setItem(0, new ItemStack(Items.DIAMOND, 5));
                if (bonemeal) {
                    BoneMealItem.applyBonemeal(
                            new ItemStack(Items.BONE_MEAL, 10), level, pos, null);
                } else {
                    ((MushroomBlock) mushroom.getBlock())
                            .growMushroom(level, pos, mushroom, level.random);
                }
            }
        }
        require(helper, listed[0], "the mushroom never reached the chest: " + what);
        int inside =
                level.getBlockEntity(chest) instanceof ChestBlockEntity entity
                        ? entity.getItem(0).getCount()
                        : 0;
        int ground = onGround(helper, pos, Items.DIAMOND);
        require(
                helper,
                answer == Answer.ALLOW ? inside == 0 && ground == 5 : inside == 5 && ground == 0,
                what + ": chest " + inside + ", ground " + ground);
        clearContainer(helper, chest);
        clear(helper, pos);
    }

    private static void clearContainer(GameTestHelper helper, BlockPos pos) {
        net.minecraft.world.Clearable.tryClear(helper.getLevel().getBlockEntity(pos));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aReplacedChestKeepsOneCopyOfItsContent(GameTestHelper helper) {
        BlockPos pos = scene(helper, 17);
        for (Answer answer : Answer.values()) {
            mushroomThroughChest(helper, pos, answer, false);
            mushroomThroughChest(helper, pos, answer, true);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aThrowingModListenerLosesNoDrops(GameTestHelper helper) {
        BlockPos pos = scene(helper, 20);
        BlockPos chest = pos.offset(2, 3, 0);
        ServerLevel level = helper.getLevel();
        ServerPlayer player = player(helper);
        player.moveTo(pos.getX() + 100, pos.getY(), pos.getZ());
        boolean[] thrown = {false};
        Consumer<BlockEvent.EntityMultiPlaceEvent> mod =
                event -> {
                    if (event.getReplacedBlockSnapshots().stream()
                            .anyMatch(snapshot -> snapshot.getPos().equals(chest))) {
                        thrown[0] = true;
                        throw new IllegalStateException("the failing mod listener of this test");
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, BlockEvent.EntityMultiPlaceEvent.class, mod);
        try (Listener listener = new Listener(true, false, false)) {
            for (int i = 0; i < 400 && !thrown[0]; i++) {
                clearContainer(helper, chest);
                clear(helper, pos);
                set(helper, pos.below(), Blocks.MYCELIUM.defaultBlockState());
                set(helper, pos, Blocks.RED_MUSHROOM.defaultBlockState());
                set(helper, chest, Blocks.CHEST.defaultBlockState());
                ((ChestBlockEntity) level.getBlockEntity(chest))
                        .setItem(0, new ItemStack(Items.DIAMOND, 5));
                try {
                    useOn(player, new ItemStack(Items.BONE_MEAL, 10), pos);
                } catch (IllegalStateException expected) {
                    require(helper, thrown[0], "threw for another reason: " + expected);
                }
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
            leave(helper, player);
        }
        require(helper, thrown[0], "the mushroom never reached the chest");
        // The end of the tick is what finds the use the throw left behind.
        helper.runAfterDelay(
                2,
                () -> {
                    int ground = onGround(helper, pos, Items.DIAMOND);
                    require(helper, ground == 5, "diamonds left: " + ground);
                    clear(helper, pos);
                    helper.succeed();
                });
    }

    private static void fungusUnderRoots(GameTestHelper helper, BlockPos pos) {
        clear(helper, pos);
        set(helper, pos.below(), Blocks.CRIMSON_NYLIUM.defaultBlockState());
        set(helper, pos, Blocks.CRIMSON_FUNGUS.defaultBlockState());
        set(helper, pos.above(), Blocks.CRIMSON_ROOTS.defaultBlockState());
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedGrowthDropsNothingItBroke(GameTestHelper helper) {
        BlockPos pos = scene(helper, 18);
        ServerLevel level = helper.getLevel();
        ServerPlayer player = player(helper);
        player.moveTo(pos.getX() + 100, pos.getY(), pos.getZ());
        try (Listener listener = new Listener(false, true, false)) {
            listener.refuse();
            fungusUnderRoots(helper, pos);
            machine(helper, pos, () -> listener.fertilizes.size() >= 3);
            require(helper, at(helper, pos.above()).is(Blocks.CRIMSON_ROOTS), "roots broken");
            require(helper, onGround(helper, pos, Items.CRIMSON_ROOTS) == 0, "a root dropped");

            listener.clear();
            fungusUnderRoots(helper, pos);
            boneMeal(helper, player, pos, s -> !listener.fertilizes.isEmpty());
            require(helper, at(helper, pos.above()).is(Blocks.CRIMSON_ROOTS), "player: broken");
            require(helper, onGround(helper, pos, Items.CRIMSON_ROOTS) == 0, "player: dropped");

            listener.onFertilize = e -> {};
            listener.clear();
            boneMeal(helper, player, pos, s -> !listener.fertilizes.isEmpty());
            require(helper, !at(helper, pos.above()).is(Blocks.CRIMSON_ROOTS), "roots stayed");
            require(helper, onGround(helper, pos, Items.CRIMSON_ROOTS) == 1, "player: no drop");

            listener.clear();
            fungusUnderRoots(helper, pos);
            machine(helper, pos, () -> !listener.fertilizes.isEmpty());
            require(helper, onGround(helper, pos, Items.CRIMSON_ROOTS) == 1, "machine: no drop");
        } finally {
            leave(helper, player);
        }
        require(helper, !BoneMealSupport.holding(), "still holding spawns");
        clear(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aLootChestTakenBackSpillsNothing(GameTestHelper helper) {
        BlockPos pos = scene(helper, 19);
        ServerLevel level = helper.getLevel();
        set(helper, pos.below(), Blocks.STONE.defaultBlockState());
        new Listener(true, false, false).close();
        level.captureBlockSnapshots = true;
        try {
            level.setBlock(pos, Blocks.CHEST.defaultBlockState(), 3);
            ((ChestBlockEntity) level.getBlockEntity(pos))
                    .setLootTable(
                            net.minecraft.world.level.storage.loot.BuiltInLootTables.SIMPLE_DUNGEON,
                            42L);
        } finally {
            level.captureBlockSnapshots = false;
        }
        var captured = new ArrayList<>(level.capturedBlockSnapshots);
        level.capturedBlockSnapshots.clear();
        var changes = GrowthCapture.changes(level, captured, null, List.of());
        GrowthCapture.revert(level, changes);
        require(
                helper,
                level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(4)).isEmpty(),
                "the loot spilled");
        require(helper, at(helper, pos).isAir(), "not taken back");
        clear(helper, pos);
        helper.succeed();
    }

    // --- switches and mixins -----------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void treeSitesAreSwitchedOnOnlyByTheirListeners(GameTestHelper helper) {
        require(helper, BoneMealSupport.trees() == null, "on without a listener");
        try (Listener listener = new Listener(false, false, true)) {
            require(helper, BoneMealSupport.trees() == null, "a place listener switched it on");
        }
        try (Listener listener = new Listener(true, false, false)) {
            require(helper, BoneMealSupport.trees() != null, "structure alone");
        }
        try (Listener listener = new Listener(false, true, false)) {
            require(helper, BoneMealSupport.trees() != null, "fertilize alone");
        }
        require(helper, BoneMealSupport.trees() == null, "after the listeners left");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void treeMixinsApplied(GameTestHelper helper) {
        for (String mixin :
                new String[] {
                    "BoneMealItemMixin",
                    "BoneMealDispenseMixin",
                    "TreeGrowerMixin",
                    "MushroomBlockMixin",
                    "GrowFeatureNoteMixin",
                    "ExperienceOrbHoldMixin",
                    "PlacementContextMixin"
                }) {
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }
}
