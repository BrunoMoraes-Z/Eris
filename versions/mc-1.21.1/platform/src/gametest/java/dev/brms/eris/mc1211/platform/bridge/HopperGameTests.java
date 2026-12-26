// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.InventoryHooks;
import dev.brms.eris.bridge.InventoryMove;
import dev.brms.eris.bridge.InventoryPickup;
import dev.brms.eris.bridge.ItemEndpoint;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.HopperMixinSupport;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModBlocks;
import dev.brms.eris.mc1211.platform.TestModVaults;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.FrontAndTop;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.ChestBoat;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * The hopper hooks of ADR-039. Most tests tick the blocks by hand, so each one sees a known number
 * of attempts; the conservation test gates the track: whatever a plugin refuses or changes, no item
 * is lost or copied.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class HopperGameTests {

    private static final String BATCH = "eris_hopper";

    private HopperGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static InventoryHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.inventoryHooks();
    }

    private static BlockCoord coord(BlockPos pos) {
        return new BlockCoord(pos.getX(), pos.getY(), pos.getZ());
    }

    // --- the world -----------------------------------------------------------------------

    private static BlockPos origin(GameTestHelper helper) {
        BlockPos base = helper.absolutePos(new BlockPos(2, 24, 2));
        wipe(helper.getLevel(), base, 6, 5);
        return base;
    }

    private static void wipe(ServerLevel level, BlockPos base, int wide, int high) {
        for (BlockPos pos :
                BlockPos.betweenClosed(base.offset(-1, -2, -1), base.offset(wide, high, wide))) {
            if (level.getBlockEntity(pos) instanceof Container container) {
                container.clearContent();
            }
            TestModVaults.VAULTS.remove(pos);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        for (var entity :
                level.getEntitiesOfClass(
                        net.minecraft.world.entity.Entity.class,
                        new AABB(Vec3.atLowerCornerOf(base), Vec3.atLowerCornerOf(base))
                                .inflate(wide + 2, high + 2, wide + 2),
                        e -> !(e instanceof net.minecraft.world.entity.player.Player))) {
            entity.discard();
        }
    }

    private static void put(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, 2 | 16);
    }

    private static Container container(ServerLevel level, BlockPos pos, Block block) {
        put(level, pos, block.defaultBlockState());
        return (Container) level.getBlockEntity(pos);
    }

    private static HopperBlockEntity hopper(ServerLevel level, BlockPos pos, Direction facing) {
        put(level, pos, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, facing));
        return (HopperBlockEntity) level.getBlockEntity(pos);
    }

    private static ItemStackHandler vault(ServerLevel level, BlockPos pos, int slots) {
        ItemStackHandler handler = new ItemStackHandler(slots);
        TestModVaults.VAULTS.put(pos.immutable(), handler);
        put(level, pos, Blocks.LODESTONE.defaultBlockState());
        level.invalidateCapabilities(pos);
        return handler;
    }

    private static void tick(ServerLevel level, HopperBlockEntity hopper) {
        hopper.setCooldown(0);
        HopperBlockEntity.pushItemsTick(
                level, hopper.getBlockPos(), hopper.getBlockState(), hopper);
    }

    private static int count(Container container, Item item) {
        return container.countItem(item);
    }

    private static ItemEntity drop(ServerLevel level, Vec3 at, ItemStack stack) {
        ItemEntity entity = new ItemEntity(level, at.x, at.y, at.z, stack, 0, 0, 0);
        level.addFreshEntity(entity);
        return entity;
    }

    private static int lying(ServerLevel level, BlockPos base, Item item) {
        int total = 0;
        for (ItemEntity entity :
                level.getEntitiesOfClass(
                        ItemEntity.class, new AABB(base).inflate(8), e -> e.isAlive())) {
            if (entity.getItem().is(item)) {
                total += entity.getItem().getCount();
            }
        }
        return total;
    }

    // --- events and refusals --------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void mixinsApplied(GameTestHelper helper) {
        for (String mixin :
                List.of(
                        "HopperBlockEntityMixin",
                        "MinecartHopperMixin",
                        "VanillaInventoryCodeHooksMixin")) {
            // Load the targets before asking.
            new MinecartHopper(EntityType.HOPPER_MINECART, helper.getLevel());
            require(helper, MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        helper.succeed();
    }

    /**
     * Push and pull between two ends: allowed moves once, refused moves nothing, with one event per
     * attempt and the hopper's cooldown. {@code vanilla} uses containers without an item handler.
     */
    private static void pushAndPull(GameTestHelper helper, Block end) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            Container above = container(level, base.above(), end);
            HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
            Container below = container(level, base.below(), end);
            above.setItem(0, new ItemStack(Items.STONE, 5));
            hopper.setItem(0, new ItemStack(Items.DIRT, 5));
            List<InventoryMove> events = new ArrayList<>();
            boolean[] refuse = {true};
            try (Subscription moves =
                    hooks(helper)
                            .moveItem()
                            .subscribe(e -> {
                                events.add(e);
                                e.cancelled(refuse[0]);
                            })) {
                tick(level, hopper);
                require(helper, events.size() == 2, "events " + events.size());
                require(
                        helper,
                        count(above, Items.STONE) == 5
                                && count(hopper, Items.DIRT) == 5
                                && count(hopper, Items.STONE) == 0
                                && below.isEmpty(),
                        "a refused move moved");
                require(
                        helper,
                        !hopper.isOnCustomCooldown() && cooling(level, hopper, events),
                        "no cooldown after a refusal");
                InventoryMove push = events.get(0);
                InventoryMove pull = events.get(1);
                require(
                        helper,
                        push.sourceInitiated()
                                && !pull.sourceInitiated()
                                && at(push.source(), base)
                                && at(push.destination(), base.below())
                                && at(pull.source(), base.above())
                                && at(pull.destination(), base)
                                && push.source().container().isPresent()
                                && push.destination().container().isPresent()
                                && pull.source().container().isPresent()
                                && push.item().typeKey().equals("minecraft:dirt")
                                && pull.item().typeKey().equals("minecraft:stone"),
                        "payload");
            }
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    /** A second tick right after a refusal does nothing: the hopper waits. */
    private static boolean cooling(
            ServerLevel level, HopperBlockEntity hopper, List<InventoryMove> events) {
        int before = events.size();
        HopperBlockEntity.pushItemsTick(
                level, hopper.getBlockPos(), hopper.getBlockState(), hopper);
        return events.size() == before;
    }

    private static boolean at(ItemEndpoint end, BlockPos pos) {
        return end instanceof ItemEndpoint.Block block && block.at().pos().equals(coord(pos));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedMoveThroughHandlersStays(GameTestHelper helper) {
        pushAndPull(helper, Blocks.BARREL);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedMoveBetweenPlainContainersStays(GameTestHelper helper) {
        pushAndPull(helper, TestModBlocks.CRATE);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anAllowedMoveMovesOneItem(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            Container above = container(level, base.above(), Blocks.BARREL);
            HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
            Container below = container(level, base.below(), TestModBlocks.CRATE);
            above.setItem(0, new ItemStack(Items.STONE, 5));
            hopper.setItem(0, new ItemStack(Items.DIRT, 5));
            int[] events = {0};
            try (Subscription moves = hooks(helper).moveItem().subscribe(e -> events[0]++)) {
                tick(level, hopper);
            }
            require(
                    helper,
                    events[0] == 2
                            && count(below, Items.DIRT) == 1
                            && count(hopper, Items.STONE) == 1
                            && count(above, Items.STONE) == 4
                            && count(hopper, Items.DIRT) == 4,
                    "events " + events[0]);
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    /** A handler without container (a mod machine), a double chest, a dropper and a crafter. */
    @GameTest(template = "empty", batch = BATCH)
    public static void theEndsAreReported(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            ItemStackHandler machine = vault(level, base.below(), 3);
            HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
            BlockState chest =
                    Blocks.CHEST
                            .defaultBlockState()
                            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
            put(
                    level,
                    base.above(),
                    chest.setValue(BlockStateProperties.CHEST_TYPE, ChestType.LEFT));
            put(
                    level,
                    base.above().east(),
                    chest.setValue(BlockStateProperties.CHEST_TYPE, ChestType.RIGHT));
            ((Container) level.getBlockEntity(base.above())).setItem(0, new ItemStack(Items.STONE));
            hopper.setItem(0, new ItemStack(Items.DIRT, 5));
            List<InventoryMove> events = new ArrayList<>();
            try (Subscription moves =
                    hooks(helper)
                            .moveItem()
                            .subscribe(e -> {
                                events.add(e);
                                e.cancelled(true);
                            })) {
                tick(level, hopper);
            }
            require(helper, events.size() == 2, "events " + events.size());
            require(
                    helper,
                    at(events.get(0).destination(), base.below())
                            && events.get(0).destination().container().isEmpty(),
                    "machine endpoint");
            require(
                    helper,
                    at(events.get(1).source(), base.above())
                            && events.get(1).source().container().orElseThrow().size() == 54,
                    "double chest endpoint");
            require(
                    helper,
                    machine.getStackInSlot(0).isEmpty() && count(hopper, Items.DIRT) == 5,
                    "a refused move moved");
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    private static void dropperAndCrafter(GameTestHelper helper, Block end, boolean machine) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            BlockPos dropperAt = base;
            put(
                    level,
                    dropperAt,
                    Blocks.DROPPER
                            .defaultBlockState()
                            .setValue(BlockStateProperties.FACING, Direction.EAST));
            Container dropper = (Container) level.getBlockEntity(dropperAt);
            dropper.setItem(0, new ItemStack(Items.DIRT, 5));
            Container target = container(level, dropperAt.east(), end);
            BlockPos crafterAt = base.south(3);
            Container crafter = crafter(level, crafterAt);
            crafter.setItem(0, new ItemStack(Items.HONEY_BOTTLE, 2));
            // A crafter only inserts through a handler where there is no container at all.
            ItemStackHandler vault = machine ? vault(level, crafterAt.east(), 4) : null;
            Container plain = machine ? null : container(level, crafterAt.east(), end);
            boolean[] refuse = {true};
            int[] events = {0};
            try (Subscription moves =
                    hooks(helper)
                            .moveItem()
                            .subscribe(e -> {
                                events[0]++;
                                e.cancelled(refuse[0]);
                            })) {
                pulse(level, dropperAt);
                require(
                        helper,
                        events[0] == 1 && count(dropper, Items.DIRT) == 5 && target.isEmpty(),
                        "refused dropper, events " + events[0]);
                pulse(level, crafterAt);
                // Sugar and the bottle share the refusal; both drop, the ingredient is spent.
                require(
                        helper,
                        events[0] == 2
                                && (machine ? total(Items.SUGAR, vault) == 0 : plain.isEmpty())
                                && count(crafter, Items.HONEY_BOTTLE) == 1,
                        "refused crafter, events " + events[0]);
                require(
                        helper,
                        lying(level, crafterAt, Items.SUGAR) == 3
                                && lying(level, crafterAt, Items.GLASS_BOTTLE) == 1,
                        "a refused craft did not drop");
            }
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    private static Container crafter(ServerLevel level, BlockPos pos) {
        put(
                level,
                pos,
                Blocks.CRAFTER
                        .defaultBlockState()
                        .setValue(BlockStateProperties.ORIENTATION, FrontAndTop.EAST_UP));
        return (Container) level.getBlockEntity(pos);
    }

    private static void pulse(ServerLevel level, BlockPos pos) {
        level.getBlockState(pos).tick(level, pos, level.random);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void dropperAndCrafterThroughHandlers(GameTestHelper helper) {
        dropperAndCrafter(helper, Blocks.BARREL, true);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void dropperAndCrafterIntoPlainContainers(GameTestHelper helper) {
        dropperAndCrafter(helper, TestModBlocks.CRATE, false);
    }

    /** The natural tick: a refused hopper asks again after 8 ticks, not every tick. */
    @GameTest(template = "empty", batch = "eris_hopper_cadence", timeoutTicks = 100)
    public static void aRefusedHopperAsksEveryEightTicks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(1, 4, 1));
        wipe(level, base, 2, 2);
        HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
        container(level, base.below(), Blocks.BARREL);
        hopper.setItem(0, new ItemStack(Items.DIRT, 64));
        int[] events = {0};
        Subscription moves =
                hooks(helper)
                        .moveItem()
                        .subscribe(e -> {
                            events[0]++;
                            e.cancelled(true);
                        });
        helper.runAfterDelay(
                40,
                () -> {
                    moves.close();
                    int seen = events[0];
                    boolean kept = count(hopper, Items.DIRT) == 64;
                    wipe(level, base, 2, 2);
                    require(helper, seen >= 4 && seen <= 6, "events in 40 ticks: " + seen);
                    require(helper, kept, "a refused move moved");
                    helper.succeed();
                });
    }

    // --- pickups ---------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedItemStaysAndTheNextIsTaken(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
            Vec3 above = Vec3.atBottomCenterOf(base.above());
            ItemEntity diamond = drop(level, above, new ItemStack(Items.DIAMOND));
            ItemEntity dirt = drop(level, above, new ItemStack(Items.DIRT));
            List<InventoryPickup> events = new ArrayList<>();
            try (Subscription pickups =
                    hooks(helper)
                            .pickupItem()
                            .subscribe(e -> {
                                events.add(e);
                                e.cancelled(e.item().uuid().equals(diamond.getUUID()));
                            })) {
                for (int i = 0; i < 3; i++) {
                    tick(level, hopper);
                }
            }
            require(
                    helper,
                    diamond.isAlive()
                            && !dirt.isAlive()
                            && count(hopper, Items.DIAMOND) == 0
                            && count(hopper, Items.DIRT) == 1,
                    "refused " + diamond.isAlive() + ", taken " + !dirt.isAlive());
            require(helper, !events.isEmpty() && at(events.get(0).inventory(), base), "payload");
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    /** The minecart has a second search of its own, beside the one of every hopper. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedItemIsNotTakenByTheMinecartsSecondSearch(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            put(level, base.below(), Blocks.STONE.defaultBlockState());
            Vec3 at = Vec3.atBottomCenterOf(base);
            MinecartHopper cart = new MinecartHopper(level, at.x, at.y, at.z);
            level.addFreshEntity(cart);
            ItemEntity diamond = drop(level, at.add(0, 0.2, 0), new ItemStack(Items.DIAMOND));
            int[] events = {0};
            try (Subscription pickups =
                    hooks(helper)
                            .pickupItem()
                            .subscribe(e -> {
                                events[0]++;
                                e.cancelled(true);
                            })) {
                cart.suckInItems();
            }
            require(
                    helper,
                    events[0] >= 1 && diamond.isAlive() && count(cart, Items.DIAMOND) == 0,
                    "events " + events[0] + " taken " + !diamond.isAlive());
            require(helper, cart.suckInItems() && !diamond.isAlive(), "allowed, not taken");
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    /** A full hopper ejects, then has room for the item that is falling in: asked first. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aFallingItemIsAskedAfterTheEjectMadeRoom(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
            Container below = container(level, base.below(), Blocks.BARREL);
            for (int i = 0; i < 5; i++) {
                hopper.setItem(i, new ItemStack(Items.DIAMOND, 64));
            }
            ItemEntity diamond =
                    drop(
                            level,
                            Vec3.atBottomCenterOf(base).add(0, 0.8, 0),
                            new ItemStack(Items.DIAMOND));
            int[] events = {0};
            boolean[] refuse = {true};
            try (Subscription pickups =
                    hooks(helper)
                            .pickupItem()
                            .subscribe(e -> {
                                events[0]++;
                                e.cancelled(refuse[0]);
                            })) {
                hopper.setCooldown(0);
                HopperBlockEntity.entityInside(
                        level, base, level.getBlockState(base), diamond, hopper);
                require(
                        helper,
                        events[0] == 1 && diamond.isAlive() && count(below, Items.DIAMOND) == 1,
                        "events " + events[0] + " taken " + !diamond.isAlive());
                refuse[0] = false;
                hopper.setCooldown(0);
                HopperBlockEntity.entityInside(
                        level, base, level.getBlockState(base), diamond, hopper);
                require(helper, events[0] == 2 && !diamond.isAlive(), "allowed, not taken");
            }
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    // --- a plugin that changes things while it is asked ------------------------------------

    private static int total(Item item, Object... ends) {
        int total = 0;
        for (Object end : ends) {
            if (end instanceof Container container) {
                total += container.countItem(item);
            } else if (end instanceof ItemStackHandler handler) {
                for (int i = 0; i < handler.getSlots(); i++) {
                    if (handler.getStackInSlot(i).is(item)) {
                        total += handler.getStackInSlot(i).getCount();
                    }
                }
            } else if (end instanceof ItemEntity entity && entity.isAlive()) {
                total += entity.getItem().getCount();
            }
        }
        return total;
    }

    private static void allowingAfter(
            GameTestHelper helper,
            java.util.function.Consumer<InventoryMove> change,
            Runnable act) {
        try (Subscription moves = hooks(helper).moveItem().subscribe(change::accept)) {
            act.run();
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSlotFilledDuringTheEventKeepsBothItems(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            for (Block end : List.of(Blocks.BARREL, TestModBlocks.CRATE)) {
                HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
                Container below = container(level, base.below(), end);
                below.clearContent();
                hopper.clearContent();
                hopper.setItem(0, new ItemStack(Items.DIRT, 5));
                allowingAfter(
                        helper,
                        e -> {
                            if (below.getItem(0).isEmpty()) {
                                below.setItem(0, new ItemStack(Items.DIAMOND, 3));
                            }
                        },
                        () -> tick(level, hopper));
                require(
                        helper,
                        total(Items.DIRT, hopper, below) == 5
                                && total(Items.DIAMOND, hopper, below) == 3,
                        "push into " + end);
            }
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aSourceEmptiedDuringAPullIsNotCopied(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
            Container above = container(level, base.above(), Blocks.BARREL);
            above.setItem(0, new ItemStack(Items.STONE, 1));
            // Something to merge onto: the game grows that stack whatever the extract gave.
            hopper.setItem(0, new ItemStack(Items.STONE, 2));
            container(level, base.below(), Blocks.STONE);
            allowingAfter(helper, e -> above.clearContent(), () -> tick(level, hopper));
            require(
                    helper,
                    total(Items.STONE, hopper, above) == 2,
                    "stone " + total(Items.STONE, hopper, above));
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDestinationRemovedDuringTheEventLosesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            for (Block end : List.of(Blocks.BARREL, TestModBlocks.CRATE)) {
                HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
                Container below = container(level, base.below(), end);
                below.clearContent();
                hopper.clearContent();
                hopper.setItem(0, new ItemStack(Items.DIRT, 5));
                allowingAfter(
                        helper,
                        e -> put(level, base.below(), Blocks.AIR.defaultBlockState()),
                        () -> tick(level, hopper));
                require(helper, count(hopper, Items.DIRT) == 5, "removed " + end);
            }
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anItemRemovedDuringItsPickupIsNotCopied(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
            ItemEntity diamond =
                    drop(level, Vec3.atBottomCenterOf(base.above()), new ItemStack(Items.DIAMOND));
            try (Subscription pickups =
                    hooks(helper).pickupItem().subscribe(e -> diamond.discard())) {
                tick(level, hopper);
            }
            require(helper, hopper.isEmpty(), "a removed item was taken");
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    /**
     * Removes the block and puts what it dropped where a hopper at {@code at} reaches it: the game
     * drops at a random height, and only some of those are within reach.
     */
    private static void removeAndGather(ServerLevel level, BlockPos at) {
        put(level, at, Blocks.AIR.defaultBlockState());
        Vec3 within = Vec3.atBottomCenterOf(at).add(0, 0.75, 0);
        for (ItemEntity entity :
                level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(2))) {
            entity.setPos(within);
            entity.setDeltaMovement(Vec3.ZERO);
        }
    }

    /**
     * A hopper removed while asked about its push: everything it held is on the floor or in the
     * destination, whatever the answer. The removed hopper must not take its own drop back.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aSourceHopperRemovedDuringAPushLosesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            for (Block end : List.of(Blocks.BARREL, TestModBlocks.CRATE)) {
                for (boolean cancel : new boolean[] {false, true}) {
                    wipe(level, base, 6, 5);
                    HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
                    Container below = container(level, base.below(), end);
                    hopper.setItem(0, new ItemStack(Items.DIRT, 5));
                    allowingAfter(
                            helper,
                            e -> {
                                removeAndGather(level, base);
                                e.cancelled(cancel);
                            },
                            () -> tick(level, hopper));
                    int floor = lying(level, base, Items.DIRT);
                    int moved = count(below, Items.DIRT);
                    require(
                            helper,
                            floor + moved == 5 && (!cancel || moved == 0),
                            end + " cancel " + cancel + ": floor " + floor + ", moved " + moved);
                }
            }
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    /**
     * A dropper's and a crafter's items are still in them while asked, so a removed one has dropped
     * them: moving its item or its result too would copy.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aDropperOrCrafterRemovedDuringItsPushCopiesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            for (Block end : List.of(Blocks.BARREL, TestModBlocks.CRATE)) {
                for (boolean cancel : new boolean[] {false, true}) {
                    wipe(level, base, 6, 5);
                    put(
                            level,
                            base,
                            Blocks.DROPPER
                                    .defaultBlockState()
                                    .setValue(BlockStateProperties.FACING, Direction.EAST));
                    ((Container) level.getBlockEntity(base))
                            .setItem(0, new ItemStack(Items.DIRT, 5));
                    Container target = container(level, base.east(), end);
                    BlockPos crafterAt = base.south(3);
                    crafter(level, crafterAt).setItem(0, new ItemStack(Items.HONEY_BOTTLE, 2));
                    Container out = container(level, crafterAt.east(), end);
                    allowingAfter(
                            helper,
                            e -> {
                                removeAndGather(level, asking(e));
                                e.cancelled(cancel);
                            },
                            () -> {
                                pulse(level, base);
                                pulse(level, crafterAt);
                            });
                    int dirt = lying(level, base, Items.DIRT) + count(target, Items.DIRT);
                    require(helper, dirt == 5, end + " cancel " + cancel + ": dirt " + dirt);
                    int honey = lying(level, crafterAt, Items.HONEY_BOTTLE);
                    int made =
                            lying(level, crafterAt, Items.SUGAR)
                                    + lying(level, crafterAt, Items.GLASS_BOTTLE)
                                    + count(out, Items.SUGAR)
                                    + count(out, Items.GLASS_BOTTLE);
                    require(
                            helper,
                            honey == 2 && made == 0,
                            end + " cancel " + cancel + ": honey " + honey + ", made " + made);
                }
            }
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    private static BlockPos asking(InventoryMove move) {
        BlockCoord at = ((ItemEndpoint.Block) move.initiator()).at().pos();
        return new BlockPos(at.x(), at.y(), at.z());
    }

    /** A hopper removed while asked about a pull takes nothing more, its own drop included. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aHopperRemovedDuringItsPullTakesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            for (Block end : List.of(Blocks.BARREL, TestModBlocks.CRATE)) {
                wipe(level, base, 6, 5);
                HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
                hopper.setItem(0, new ItemStack(Items.DIRT, 3));
                Container above = container(level, base.above(), end);
                above.setItem(0, new ItemStack(Items.STONE, 5));
                // No push: there is nothing below, so the first question is the pull.
                allowingAfter(helper, e -> removeAndGather(level, base), () -> tick(level, hopper));
                require(
                        helper,
                        lying(level, base, Items.DIRT) == 3 && count(above, Items.STONE) == 5,
                        end + ": dirt " + lying(level, base, Items.DIRT));
            }
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    /** A removed minecart takes neither from above nor from beside it. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aMinecartRemovedDuringItsPullTakesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            for (Block end : List.of(Blocks.BARREL, TestModBlocks.CRATE)) {
                wipe(level, base, 6, 5);
                put(level, base.below(), Blocks.STONE.defaultBlockState());
                Vec3 at = Vec3.atBottomCenterOf(base);
                MinecartHopper cart = new MinecartHopper(level, at.x, at.y, at.z);
                level.addFreshEntity(cart);
                cart.setItem(0, new ItemStack(Items.DIRT, 3));
                Container above = container(level, base.above(), end);
                above.setItem(0, new ItemStack(Items.STONE, 5));
                ItemEntity diamond = drop(level, at.add(0, 0.2, 0), new ItemStack(Items.DIAMOND));
                allowingAfter(helper, e -> cart.discard(), () -> cart.suckInItems());
                require(
                        helper,
                        diamond.isAlive()
                                && diamond.getItem().getCount() == 1
                                && lying(level, base, Items.DIRT) == 3
                                && count(above, Items.STONE) == 5,
                        end
                                + ": diamond "
                                + diamond.isAlive()
                                + ", dirt "
                                + lying(level, base, Items.DIRT)
                                + ", stone "
                                + count(above, Items.STONE));
            }
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    /** The other end of a plain pull: the item in transit cannot go back into a removed block. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aPlainSourceRemovedDuringARefusedPullDropsTheItem(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
            Container above = container(level, base.above(), TestModBlocks.CRATE);
            above.setItem(0, new ItemStack(Items.STONE, 5));
            allowingAfter(
                    helper,
                    e -> {
                        put(level, base.above(), Blocks.AIR.defaultBlockState());
                        e.cancelled(true);
                    },
                    () -> tick(level, hopper));
            // The crate drops nothing of its own; only the item in transit is counted.
            require(
                    helper,
                    count(hopper, Items.STONE) == 0 && lying(level, base, Items.STONE) == 1,
                    "floor " + lying(level, base, Items.STONE));
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aPlainSourceRemovedDuringAPullLosesNoMovedItem(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
            Container above = container(level, base.above(), TestModBlocks.CRATE);
            above.setItem(0, new ItemStack(Items.STONE, 5));
            allowingAfter(
                    helper,
                    e -> put(level, base.above(), Blocks.AIR.defaultBlockState()),
                    () -> tick(level, hopper));
            // The crate drops nothing of its own; only the item in transit is counted.
            require(helper, count(hopper, Items.STONE) == 1, "the item in transit was lost");
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHopperRemovedDuringItsPickupLeavesTheItem(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
            ItemEntity diamond =
                    drop(level, Vec3.atBottomCenterOf(base.above()), new ItemStack(Items.DIAMOND));
            try (Subscription pickups =
                    hooks(helper)
                            .pickupItem()
                            .subscribe(e -> put(level, base, Blocks.AIR.defaultBlockState()))) {
                tick(level, hopper);
            }
            require(
                    helper,
                    diamond.isAlive() && diamond.getItem().getCount() == 1,
                    "the item went into a removed hopper");
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    private static ChestBoat chestBoat(ServerLevel level, BlockPos at) {
        Vec3 spot = Vec3.atBottomCenterOf(at).add(0, 0.2, 0);
        ChestBoat boat = new ChestBoat(level, spot.x, spot.y, spot.z);
        boat.setNoGravity(true);
        level.addFreshEntity(boat);
        return boat;
    }

    /**
     * A plugin removes the chest boat it is asked about, destroying or unloading it, on a push into
     * it and on a pull from it: the items stay counted once, and the removed boat's view gives and
     * takes nothing.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aChestBoatRemovedDuringAMoveCopiesAndLosesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            for (boolean push : new boolean[] {true, false}) {
                for (Entity.RemovalReason reason :
                        List.of(
                                Entity.RemovalReason.DISCARDED,
                                Entity.RemovalReason.UNLOADED_TO_CHUNK)) {
                    wipe(level, base, 6, 5);
                    // A pulling hopper keeps what it takes.
                    put(level, base.below(2), Blocks.STONE.defaultBlockState());
                    HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
                    ChestBoat boat = chestBoat(level, push ? base.below() : base.above());
                    if (push) {
                        hopper.setItem(0, new ItemStack(Items.DIRT, 5));
                    } else {
                        boat.setItem(0, new ItemStack(Items.DIRT, 5));
                    }
                    List<String> problems = new ArrayList<>();
                    int[] asked = new int[1];
                    allowingAfter(
                            helper,
                            e -> {
                                asked[0]++;
                                boat.remove(reason);
                                VehicleGameTests.probe(
                                        McInventory.ofContainer(PluginService.bridge(), boat, null),
                                        27,
                                        problems);
                            },
                            () -> tick(level, hopper));
                    String what = (push ? "push, " : "pull, ") + reason;
                    int inHopper = count(hopper, Items.DIRT);
                    int inBoat = boat.countItem(Items.DIRT);
                    int floor = lying(level, base, Items.DIRT);
                    require(helper, asked[0] == 1, what + ": asked " + asked[0]);
                    require(helper, problems.isEmpty(), what + ": " + problems);
                    require(
                            helper,
                            inHopper + inBoat + floor == 5,
                            what + ": " + inHopper + " + " + inBoat + " + " + floor);
                }
            }
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }

    // --- conservation ------------------------------------------------------------------------

    private static final int COPIES = 6;
    private static final int RIGS = 9;
    private static final int WANTED_EVENTS = 10_000;
    private static final int CART_RIG = 7;

    /** What one unit of each item counts, so that a craft conserves the total. */
    private static int weight(ItemStack stack) {
        // Honey bottle (4) gives 3 sugar and the empty bottle.
        return stack.getCount() * (stack.is(Items.HONEY_BOTTLE) ? 4 : 1);
    }

    private static final class Farm {
        final List<Container> containers = new ArrayList<>();
        final List<ItemStackHandler> handlers = new ArrayList<>();
        final List<HopperBlockEntity> hoppers = new ArrayList<>();
        final List<BlockPos> pulsed = new ArrayList<>();
        final List<MinecartHopper> carts = new ArrayList<>();
        final List<Vec3> rain = new ArrayList<>();
        long expected;
    }

    private static <T extends Container> T keep(Farm farm, T container) {
        farm.containers.add(container);
        return container;
    }

    private static void fill(Farm farm, Container container, ItemStack stack, int slots) {
        for (int i = 0; i < slots; i++) {
            container.setItem(i, stack.copy());
            farm.expected += weight(stack);
        }
    }

    private static void build(ServerLevel level, Farm farm, BlockPos at, int kind) {
        put(level, at.below(2), Blocks.STONE.defaultBlockState());
        switch (kind) {
            case 0, 1, 2 -> {
                // Chain through handlers, through plain containers, and of unstackables.
                Block end = kind == 1 ? TestModBlocks.CRATE : Blocks.BARREL;
                Container above = keep(farm, container(level, at.above(), end));
                HopperBlockEntity hopper = hopper(level, at, Direction.DOWN);
                keep(farm, hopper);
                farm.hoppers.add(hopper);
                keep(farm, container(level, at.below(), end));
                if (kind == 2) {
                    fill(farm, above, new ItemStack(Items.IRON_SWORD), 27);
                } else {
                    fill(farm, above, new ItemStack(Items.STONE, 32), 10);
                    fill(farm, hopper, new ItemStack(Items.DIRT, 20), 2);
                }
            }
            case 3 -> {
                // A mod machine above and below.
                ItemStackHandler from = vault(level, at.above(), 4);
                ItemStackHandler to = vault(level, at.below(), 4);
                farm.handlers.add(from);
                farm.handlers.add(to);
                HopperBlockEntity hopper = hopper(level, at, Direction.DOWN);
                keep(farm, hopper);
                farm.hoppers.add(hopper);
                for (int i = 0; i < 4; i++) {
                    from.setStackInSlot(i, new ItemStack(Items.COAL, 64));
                    farm.expected += 64;
                }
            }
            case 4 -> {
                put(
                        level,
                        at,
                        Blocks.DROPPER
                                .defaultBlockState()
                                .setValue(BlockStateProperties.FACING, Direction.EAST));
                Container dropper = keep(farm, (Container) level.getBlockEntity(at));
                fill(farm, dropper, new ItemStack(Items.STICK, 40), 9);
                keep(
                        farm,
                        container(
                                level,
                                at.east(),
                                at.getZ() % 2 == 0 ? Blocks.BARREL : TestModBlocks.CRATE));
                farm.pulsed.add(at);
            }
            case 5, 6 -> {
                Container crafter = keep(farm, crafter(level, at));
                fill(farm, crafter, new ItemStack(Items.HONEY_BOTTLE, 16), 1);
                if (kind == 5) {
                    farm.handlers.add(vault(level, at.east(), 4));
                } else {
                    keep(farm, container(level, at.east(), TestModBlocks.CRATE));
                }
                farm.pulsed.add(at);
            }
            case 7 -> {
                // A hopper minecart under a barrel, with items lying beside it.
                put(level, at.below(), Blocks.STONE.defaultBlockState());
                Container above = keep(farm, container(level, at.above(), Blocks.BARREL));
                fill(farm, above, new ItemStack(Items.FLINT, 32), 5);
                Vec3 pos = Vec3.atBottomCenterOf(at);
                MinecartHopper cart = new MinecartHopper(level, pos.x, pos.y, pos.z);
                level.addFreshEntity(cart);
                keep(farm, cart);
                farm.carts.add(cart);
                farm.rain.add(pos.add(0.6, 0.1, 0));
            }
            default -> {
                // A double chest into a hopper into the side of a furnace, and items falling in.
                BlockState chest =
                        Blocks.CHEST
                                .defaultBlockState()
                                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
                put(
                        level,
                        at.above(),
                        chest.setValue(BlockStateProperties.CHEST_TYPE, ChestType.LEFT));
                put(
                        level,
                        at.above().east(),
                        chest.setValue(BlockStateProperties.CHEST_TYPE, ChestType.RIGHT));
                Container left = keep(farm, (Container) level.getBlockEntity(at.above()));
                Container right = keep(farm, (Container) level.getBlockEntity(at.above().east()));
                fill(farm, left, new ItemStack(Items.COAL, 8), 3);
                fill(farm, right, new ItemStack(Items.COAL, 8), 3);
                HopperBlockEntity hopper = hopper(level, at, Direction.EAST);
                keep(farm, hopper);
                farm.hoppers.add(hopper);
                keep(farm, container(level, at.east(), Blocks.FURNACE));
                HopperBlockEntity open = hopper(level, at.west(2), Direction.DOWN);
                keep(farm, open);
                farm.hoppers.add(open);
                keep(farm, container(level, at.west(2).below(), Blocks.BARREL));
                farm.rain.add(Vec3.atBottomCenterOf(at.west(2).above()));
            }
        }
    }

    private static long held(ServerLevel level, Farm farm, AABB area) {
        long total = 0;
        for (Container container : farm.containers) {
            for (int i = 0; i < container.getContainerSize(); i++) {
                total += weight(container.getItem(i));
            }
        }
        for (ItemStackHandler handler : farm.handlers) {
            for (int i = 0; i < handler.getSlots(); i++) {
                total += weight(handler.getStackInSlot(i));
            }
        }
        for (ItemEntity entity :
                level.getEntitiesOfClass(ItemEntity.class, area, e -> e.isAlive())) {
            total += weight(entity.getItem());
        }
        return total;
    }

    /** Swaps two slots, which keeps every item and replaces the objects the game read. */
    private static void shuffle(Object container, Random random) {
        if (container instanceof Container slots && slots.getContainerSize() > 1) {
            int a = random.nextInt(slots.getContainerSize());
            int b = random.nextInt(3);
            ItemStack first = slots.getItem(a).copy();
            ItemStack second = slots.getItem(b).copy();
            slots.setItem(a, second);
            slots.setItem(b, first);
        }
    }

    /**
     * Over 10 000 questions with random refusals, and plugins that reorder the destination (and the
     * source of a pull from a handler) while asked, every item is in a container or on the floor,
     * checked every tick.
     */
    @GameTest(template = "empty", batch = "eris_hopper_conservation", timeoutTicks = 1200)
    public static void nothingIsLostOrCopied(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(0, 60, 0));
        List<ChunkPos> forced = new ArrayList<>();
        for (int x = (base.getX() - 8) >> 4; x <= (base.getX() + RIGS * 6 + 8) >> 4; x++) {
            for (int z = (base.getZ() - 8) >> 4; z <= (base.getZ() + COPIES * 5 + 8) >> 4; z++) {
                level.setChunkForced(x, z, true);
                forced.add(new ChunkPos(x, z));
            }
        }
        AABB area =
                new AABB(Vec3.atLowerCornerOf(base), Vec3.atLowerCornerOf(base))
                        .expandTowards(RIGS * 6, 4, COPIES * 5)
                        .inflate(10, 40, 10);
        // A floor under everything a refused craft can throw an item to.
        List<BlockPos> floor = new ArrayList<>();
        for (BlockPos pos :
                BlockPos.betweenClosed(
                        base.offset(-8, -2, -8), base.offset(RIGS * 6 + 8, -2, COPIES * 5 + 8))) {
            put(level, pos, Blocks.STONE.defaultBlockState());
            floor.add(pos.immutable());
        }
        Farm farm = new Farm();
        for (int copy = 0; copy < COPIES; copy++) {
            for (int kind = 0; kind < RIGS; kind++) {
                build(level, farm, base.offset(kind * 6 + 2, 0, copy * 5), kind);
            }
        }
        Random random = new Random(39);
        // {questions, refusals, changes, pickups, ticks}
        int[] seen = new int[5];
        Map<String, Integer> kinds = new HashMap<>();
        InventoryHooks hooks = hooks(helper);
        java.util.Set<Integer> asked = new java.util.HashSet<>();
        Subscription moves =
                hooks.moveItem()
                        .subscribe(e -> {
                            seen[0]++;
                            // Which rig asked: a rig that never runs would guard nothing.
                            if (e.initiator() instanceof ItemEndpoint.Block asking) {
                                asked.add((asking.at().pos().x() - base.getX()) / 6);
                            } else {
                                asked.add(CART_RIG);
                            }
                            kinds.merge(e.sourceInitiated() ? "push" : "pull", 1, Integer::sum);
                            if (random.nextInt(8) == 0) {
                                seen[2]++;
                                e.destination()
                                        .container()
                                        .ifPresent(c -> shuffle(c.nativeHandle(), random));
                                if (!e.sourceInitiated() && random.nextBoolean()) {
                                    e.source()
                                            .container()
                                            .filter(c -> handlerSource(c.nativeHandle()))
                                            .ifPresent(c -> shuffle(c.nativeHandle(), random));
                                }
                            }
                            if (random.nextInt(3) == 0) {
                                seen[1]++;
                                e.cancelled(true);
                            }
                        });
        Subscription pickups =
                hooks.pickupItem()
                        .subscribe(e -> {
                            seen[3]++;
                            e.cancelled(random.nextInt(3) == 0);
                        });
        Runnable end =
                () -> {
                    moves.close();
                    pickups.close();
                    for (Container container : farm.containers) {
                        container.clearContent();
                    }
                    for (MinecartHopper cart : farm.carts) {
                        cart.discard();
                    }
                    for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, area)) {
                        item.discard();
                    }
                    for (int copy = 0; copy < COPIES; copy++) {
                        wipeColumn(level, base.offset(0, 0, copy * 5));
                    }
                    floor.forEach(pos -> put(level, pos, Blocks.AIR.defaultBlockState()));
                    forced.forEach(c -> level.setChunkForced(c.x, c.z, false));
                };
        boolean[] done = {false};
        helper.onEachTick(() -> {
            if (done[0]) {
                return;
            }
            int tick = seen[4]++;
            // An item dropped into a chunk that is not entity-ticking yet cannot be counted.
            // Loading is asynchronous, so a number of ticks does not say when it is done.
            if (!forced.stream()
                    .allMatch(c ->
                            level.isPositionEntityTicking(c.getMiddleBlockPosition(base.getY())))) {
                return;
            }
            for (HopperBlockEntity hopper : farm.hoppers) {
                tick(level, hopper);
            }
            for (MinecartHopper cart : farm.carts) {
                cart.suckInItems();
            }
            for (BlockPos pos : farm.pulsed) {
                pulse(level, pos);
            }
            if (tick % 6 == 0) {
                for (Vec3 at : farm.rain) {
                    drop(level, at, new ItemStack(Items.FEATHER, 2));
                    farm.expected += 2;
                }
            }
            long held = held(level, farm, area);
            if (held != farm.expected) {
                done[0] = true;
                end.run();
                helper.fail("tick " + tick + ": " + held + " items, expected " + farm.expected);
                return;
            }
            if (seen[0] >= WANTED_EVENTS && asked.size() < RIGS) {
                done[0] = true;
                end.run();
                helper.fail("only these rigs moved: " + asked);
                return;
            }
            if (seen[0] >= WANTED_EVENTS) {
                done[0] = true;
                System.out.println(
                        "ERIS-HOPPER conservation ticks="
                                + (tick + 1)
                                + " questions="
                                + seen[0]
                                + " refused="
                                + seen[1]
                                + " changed="
                                + seen[2]
                                + " pickups="
                                + seen[3]
                                + " "
                                + kinds
                                + " items="
                                + held);
                end.run();
                helper.succeed();
            }
        });
    }

    private static boolean handlerSource(Object container) {
        return container instanceof net.minecraft.world.CompoundContainer
                || container instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity;
    }

    private static void wipeColumn(ServerLevel level, BlockPos base) {
        for (BlockPos pos :
                BlockPos.betweenClosed(base.offset(-1, -2, -1), base.offset(RIGS * 6, 2, 1))) {
            if (level.getBlockEntity(pos) instanceof Container container) {
                container.clearContent();
            }
            TestModVaults.VAULTS.remove(pos);
            put(level, pos, Blocks.AIR.defaultBlockState());
        }
    }

    // --- cost ------------------------------------------------------------------------------

    private static final int LOAD_SIDE = 32;
    private static final int LOAD_HOPPERS = 1000;
    private static final int LOAD_TICKS = 80;
    private static final int LOAD_RUNS = 15;

    private record Load(long nanos, long bytes) {}

    /**
     * 1000 hoppers, each between a full barrel and an empty one, ticked by hand for 80 game ticks
     * of work (one pull and one push per hopper every 8), without and with an empty listener.
     * Reported, not asserted.
     */
    @GameTest(template = "empty", batch = "eris_hopper_load", timeoutTicks = 2400)
    public static void aThousandRunningHoppers(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(0, 90, 0));
        List<Container> above = new ArrayList<>();
        List<Container> below = new ArrayList<>();
        List<HopperBlockEntity> hoppers = new ArrayList<>();
        for (int i = 0; i < LOAD_HOPPERS; i++) {
            BlockPos at = base.offset(i % LOAD_SIDE, 0, i / LOAD_SIDE);
            above.add(container(level, at.above(), Blocks.BARREL));
            hoppers.add(hopper(level, at, Direction.DOWN));
            below.add(container(level, at.below(), Blocks.BARREL));
        }
        int[] events = {0};
        try {
            Load none = best(level, above, hoppers, below);
            Load listened;
            try (Subscription moves = hooks(helper).moveItem().subscribe(e -> events[0]++)) {
                listened = best(level, above, hoppers, below);
            }
            int perRun = events[0] / (LOAD_RUNS + 1);
            require(helper, perRun >= 2 * LOAD_HOPPERS * LOAD_TICKS / 8 - 2000, "events " + perRun);
            System.out.println(
                    "ERIS-LOAD hoppers="
                            + LOAD_HOPPERS
                            + " ticks="
                            + LOAD_TICKS
                            + " events/run="
                            + perRun
                            + " none[us/tick="
                            + none.nanos() / LOAD_TICKS / 1000
                            + " B/tick="
                            + none.bytes() / LOAD_TICKS
                            + "] listened[us/tick="
                            + listened.nanos() / LOAD_TICKS / 1000
                            + " B/tick="
                            + listened.bytes() / LOAD_TICKS
                            + "] B/event="
                            + (listened.bytes() - none.bytes()) / perRun);
        } finally {
            for (BlockPos pos :
                    BlockPos.betweenClosed(
                            base.below(), base.offset(LOAD_SIDE - 1, 1, LOAD_SIDE - 1))) {
                if (level.getBlockEntity(pos) instanceof Container container) {
                    container.clearContent();
                }
                put(level, pos, Blocks.AIR.defaultBlockState());
            }
        }
        helper.succeed();
    }

    /** The smallest time and allocation of several identical runs, after a warm-up run. */
    private static Load best(
            ServerLevel level,
            List<Container> above,
            List<HopperBlockEntity> hoppers,
            List<Container> below) {
        var bean =
                (com.sun.management.ThreadMXBean)
                        java.lang.management.ManagementFactory.getThreadMXBean();
        long nanos = Long.MAX_VALUE;
        long bytes = Long.MAX_VALUE;
        for (int run = 0; run <= LOAD_RUNS; run++) {
            for (int i = 0; i < hoppers.size(); i++) {
                above.get(i).clearContent();
                above.get(i).setItem(0, new ItemStack(Items.STONE, 64));
                below.get(i).clearContent();
                hoppers.get(i).clearContent();
                hoppers.get(i).setItem(0, new ItemStack(Items.STONE, 1));
                hoppers.get(i).setCooldown(i % 8);
            }
            long allocated = bean.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            for (int tick = 0; tick < LOAD_TICKS; tick++) {
                for (HopperBlockEntity hopper : hoppers) {
                    HopperBlockEntity.pushItemsTick(
                            level, hopper.getBlockPos(), hopper.getBlockState(), hopper);
                }
            }
            long time = System.nanoTime() - start;
            long used = bean.getCurrentThreadAllocatedBytes() - allocated;
            if (run > 0) {
                nanos = Math.min(nanos, time);
                bytes = Math.min(bytes, used);
            }
        }
        return new Load(nanos, bytes);
    }

    private static final int EVENT_CALLS = 100_000;

    /** Keeps the measured answers alive. */
    private static volatile boolean answer;

    private static long[] perEvent(java.util.function.BooleanSupplier call) {
        var bean =
                (com.sun.management.ThreadMXBean)
                        java.lang.management.ManagementFactory.getThreadMXBean();
        for (int i = 0; i < 3 * EVENT_CALLS; i++) {
            answer = call.getAsBoolean();
        }
        long bytes = Long.MAX_VALUE;
        long nanos = Long.MAX_VALUE;
        for (int round = 0; round < 5; round++) {
            long allocated = bean.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            for (int i = 0; i < EVENT_CALLS; i++) {
                answer = call.getAsBoolean();
            }
            nanos = Math.min(nanos, System.nanoTime() - start);
            bytes = Math.min(bytes, bean.getCurrentThreadAllocatedBytes() - allocated);
        }
        return new long[] {bytes / EVENT_CALLS, nanos / EVENT_CALLS};
    }

    /**
     * Eris's share of one move event with an empty plugin handler that does not read the item
     * (ADR-039 section 9: 600 B and 1.5 us), on every path. The bytes are asserted.
     */
    @GameTest(template = "empty", batch = "eris_hopper_load", timeoutTicks = 1200)
    public static void eachMoveEventStaysInItsBudget(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = origin(helper);
        try {
            Container above = container(level, base.above(), Blocks.BARREL);
            HopperBlockEntity hopper = hopper(level, base, Direction.DOWN);
            Container below = container(level, base.below(), Blocks.BARREL);
            above.setItem(0, new ItemStack(Items.STONE, 5));
            ItemStack moved = new ItemStack(Items.STONE);
            var handler =
                    level.getCapability(
                            net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,
                            base.below(),
                            Direction.UP);
            var from =
                    level.getCapability(
                            net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,
                            base.above(),
                            Direction.DOWN);
            var source = level.getBlockEntity(base.above());
            try (Subscription moves = hooks(helper).moveItem().subscribe(e -> {})) {
                HopperMixinSupport.Move move = HopperMixinSupport.move();
                Map<String, java.util.function.BooleanSupplier> paths =
                        new java.util.LinkedHashMap<>();
                paths.put("push", () -> move.pushRefused(hopper, below, handler, moved, 0));
                paths.put("pull", () -> move.pullRefused(hopper, source, from, 0, 0, moved));
                paths.put(
                        "container",
                        () -> move.containerRefused(hopper, below, moved, 0, Direction.UP));
                List<String> over = new ArrayList<>();
                for (var path : paths.entrySet()) {
                    require(helper, !path.getValue().getAsBoolean(), path.getKey() + " refused");
                    long[] cost = perEvent(path.getValue());
                    System.out.println(
                            "ERIS-LOAD hopper event "
                                    + path.getKey()
                                    + " B="
                                    + cost[0]
                                    + " ns="
                                    + cost[1]);
                    if (cost[0] > 600) {
                        over.add(path.getKey() + " " + cost[0] + " B");
                    }
                }
                require(helper, over.isEmpty(), "over budget: " + over);
            }
        } finally {
            wipe(level, base, 6, 5);
        }
        helper.succeed();
    }
}
