// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.blockEntity;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.describe;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.expect;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.mockPlayer;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.named;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.removePlayer;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.require;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.snapshot;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.succeed;
import static dev.brms.eris.mc1211.platform.bridge.InventoryViewGameTests.wrap;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.mixin.BaseContainerAccess;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChiseledBookShelfBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ChiseledBookShelfBlockEntity;
import net.minecraft.world.level.block.entity.DecoratedPotBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * How a container learns of a write through a live stack (ADR-049 section 3 and track V5): through
 * {@code setItem}, which clamps and keeps a mod's bookkeeping, and with the last word when it
 * refuses, copies or throws.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class InventoryViewWriteGameTests {

    private static final String BATCH = "eris_inventory_writes";

    private InventoryViewWriteGameTests() {}

    // --- the count limit ---------------------------------------------------------------------

    /** Sets 127 by both writes through a view and asserts what every view and the slot read. */
    private static void setsTooMany(
            GameTestHelper helper, Container container, int slot, int expected) {
        setsTooMany(
                helper,
                wrap(helper, container).live(slot),
                wrap(helper, container).live(slot),
                () -> container.getItem(slot),
                expected);
    }

    private static void setsTooMany(
            GameTestHelper helper,
            LiveStack view,
            LiveStack second,
            java.util.function.Supplier<ItemStack> held,
            int expected) {
        view.setCount(127);
        requireCounts(helper, "setCount", view, second, held.get(), expected);
        view.setCount(3);
        view.set(ItemSnapshot.of("minecraft:diamond", 127));
        requireCounts(helper, "set", view, second, held.get(), expected);
    }

    private static void requireCounts(
            GameTestHelper helper,
            String what,
            LiveStack view,
            LiveStack second,
            ItemStack held,
            int expected) {
        require(
                helper,
                held.getCount() == expected
                        && view.count() == expected
                        && second.count() == expected,
                what
                        + " 127: slot "
                        + held.getCount()
                        + ", views "
                        + view.count()
                        + " and "
                        + second.count()
                        + ", expected "
                        + expected);
    }

    /** Saves the block entity, loads it again and asserts the diamonds are still there. */
    private static void reloads(GameTestHelper helper, BlockEntity saved, int slot, int expected) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        BlockEntity loaded =
                BlockEntity.loadStatic(
                        saved.getBlockPos(),
                        saved.getBlockState(),
                        saved.saveWithFullMetadata(registries),
                        registries);
        ItemStack stack = ((Container) loaded).getItem(slot);
        require(
                helper,
                stack.is(Items.DIAMOND) && stack.getCount() == expected,
                "loaded " + describe(stack) + " from slot " + slot);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theContainersOfTheGameClampAViewsWrite(GameTestHelper helper) {
        BlockPos left = new BlockPos(1, 2, 1);
        BlockPos right = new BlockPos(2, 2, 1);
        BlockPos third = new BlockPos(3, 2, 1);
        helper.setBlock(left, Blocks.CHEST);
        helper.setBlock(right, Blocks.CHEST);
        helper.setBlock(third, Blocks.BARREL);
        ChestBlockEntity first = blockEntity(helper, left, ChestBlockEntity.class);
        ChestBlockEntity other = blockEntity(helper, right, ChestBlockEntity.class);
        BarrelBlockEntity barrel = blockEntity(helper, third, BarrelBlockEntity.class);

        first.setItem(1, new ItemStack(Items.DIAMOND, 5));
        setsTooMany(helper, first, 1, 64);
        reloads(helper, first, 1, 64);

        CompoundContainer both = new CompoundContainer(first, other);
        both.setItem(0, new ItemStack(Items.DIAMOND, 5));
        both.setItem(53, new ItemStack(Items.DIAMOND, 5));
        setsTooMany(helper, both, 0, 64);
        setsTooMany(helper, both, 53, 64);
        reloads(helper, first, 0, 64);
        reloads(helper, other, 26, 64);

        barrel.setItem(2, new ItemStack(Items.DIAMOND, 5));
        setsTooMany(helper, barrel, 2, 64);
        reloads(helper, barrel, 2, 64);

        MinecartChest cart = helper.spawn(EntityType.CHEST_MINECART, new BlockPos(2, 2, 3));
        cart.setItem(0, new ItemStack(Items.DIAMOND, 5));
        setsTooMany(helper, cart, 0, 64);
        MinecartChest loaded = EntityType.CHEST_MINECART.create(helper.getLevel());
        loaded.load(cart.saveWithoutId(new CompoundTag()));
        require(
                helper,
                loaded.getItem(0).getCount() == 64,
                "the minecart loaded " + describe(loaded.getItem(0)));

        cart.clearContent();
        cart.discard();
        first.clearContent();
        other.clearContent();
        barrel.clearContent();
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aViewStopsAt99WhereNothingClamps(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        try {
            player.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 5));
            var inventory = bridge(helper).wrap(player).inventory();
            LiveStack view = inventory.live(0);
            setsTooMany(
                    helper, view, inventory.live(0), () -> player.getInventory().getItem(0), 99);
            ListTag saved = player.getInventory().save(new ListTag());
            Inventory loaded = new Inventory(player);
            loaded.load(saved);
            require(
                    helper,
                    loaded.getItem(0).getCount() == 99,
                    "the player loaded " + describe(loaded.getItem(0)));

            view.detach();
            view.setCount(127);
            require(helper, view.count() == 127, "a detached stack has no limit");
            require(helper, player.getInventory().getItem(0).getCount() == 99, "slot untouched");
        } finally {
            player.getInventory().clearContent();
            removePlayer(helper, player);
        }
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anObjectThatHasMovedStopsAt99(GameTestHelper helper) {
        BlockPos from = new BlockPos(1, 2, 1);
        BlockPos to = new BlockPos(3, 2, 1);
        helper.setBlock(from, Blocks.CHEST);
        helper.setBlock(to, Blocks.CHEST);
        ChestBlockEntity first = blockEntity(helper, from, ChestBlockEntity.class);
        ChestBlockEntity second = blockEntity(helper, to, ChestBlockEntity.class);
        ItemStack stack = new ItemStack(Items.DIAMOND, 5);
        first.setItem(0, stack);
        LiveStack view = wrap(helper, first).live(0);
        LiveStack other = wrap(helper, first).live(0);

        second.setItem(5, stack);
        first.setItem(0, ItemStack.EMPTY);
        setsTooMany(helper, view, other, () -> second.getItem(5), 99);

        reloads(helper, second, 5, 99);
        second.clearContent();
        succeed(helper);
    }

    // --- what setItem sees -------------------------------------------------------------------

    private static String name(ItemStack stack) {
        return stack.isEmpty() ? "empty" : describe(stack);
    }

    /** As Refined Storage's inventories: it learns of a change from setItem, not setChanged. */
    private static final class Recording extends SimpleContainer {
        final List<String> calls = new ArrayList<>();

        Recording() {
            super(3);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            calls.add(name(getItem(slot)) + " <- " + name(stack));
            super.setItem(slot, stack);
        }

        void expectCalls(GameTestHelper helper, String what, String... expected) {
            require(
                    helper,
                    calls.equals(List.of(expected)),
                    what + ": expected " + List.of(expected) + " got " + calls);
            calls.clear();
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aWriteReachesSetItem(GameTestHelper helper) {
        Recording chest = new Recording();
        chest.setItem(0, named("a", Items.DIAMOND, 5));
        chest.calls.clear();
        LiveStack view = wrap(helper, chest).live(0);

        view.setCount(3);
        chest.expectCalls(helper, "count", "3x minecraft:diamond a <- 3x minecraft:diamond a");
        view.set(snapshot(helper, named("b", Items.DIAMOND, 2)));
        chest.expectCalls(helper, "data", "2x minecraft:diamond b <- 2x minecraft:diamond b");
        view.setCount(0);
        chest.expectCalls(helper, "emptied", "2x minecraft:diamond b <- empty", "empty <- empty");
        view.setCount(0);
        chest.expectCalls(helper, "already empty");
        view.setCount(4);
        chest.expectCalls(helper, "back", "4x minecraft:diamond b <- 4x minecraft:diamond b");
        expect(helper, chest, "after", "0: 4x minecraft:diamond b");
        succeed(helper);
    }

    /** As Ars Nouveau's repository: a cache of what is stored, kept by setItem. */
    private static final class Caching extends BarrelBlockEntity {
        final Set<Integer> occupied = new HashSet<>();

        Caching() {
            super(BlockPos.ZERO, Blocks.BARREL.defaultBlockState());
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            super.setItem(slot, stack);
            if (stack.isEmpty()) {
                occupied.remove(slot);
            } else {
                occupied.add(slot);
            }
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aModsCacheFollowsEmptyingAndBringingBack(GameTestHelper helper) {
        Caching repository = new Caching();
        ItemStack stack = new ItemStack(Items.DIAMOND, 5);
        repository.setItem(0, stack);
        LiveStack view = wrap(helper, repository).live(0);

        view.setCount(0);
        require(helper, repository.occupied.isEmpty(), "after emptying " + repository.occupied);
        view.setCount(2);
        require(helper, repository.getItem(0) == stack, "the same object");
        require(
                helper,
                repository.occupied.equals(Set.of(0)),
                "after bringing back " + repository.occupied);
        succeed(helper);
    }

    /**
     * The shelf is not one of the containers that keep their own stacks, so it is written as an
     * adapter, whose view lets go of the slot once emptied.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void anEmptiedBookShelfStaysEmpty(GameTestHelper helper) {
        BlockPos at = new BlockPos(1, 2, 1);
        helper.setBlock(at, Blocks.CHISELED_BOOKSHELF);
        ChiseledBookShelfBlockEntity shelf =
                blockEntity(helper, at, ChiseledBookShelfBlockEntity.class);
        shelf.setItem(0, new ItemStack(Items.BOOK));
        var occupied = ChiseledBookShelfBlock.SLOT_OCCUPIED_PROPERTIES.get(0);
        require(helper, helper.getBlockState(at).getValue(occupied), "a book is shown");
        LiveStack view = wrap(helper, shelf).live(0);

        view.setCount(0);
        require(helper, shelf.getItem(0).isEmpty(), "the slot is empty");
        require(helper, !helper.getBlockState(at).getValue(occupied), "no book is shown");
        view.setCount(1);
        require(helper, shelf.getItem(0).isEmpty(), "the slot stays empty");
        require(helper, !helper.getBlockState(at).getValue(occupied), "still no book");
        require(helper, view.count() == 1, "the view reads " + view.count());
        succeed(helper);
    }

    // --- bulk storage and the count limit ----------------------------------------------------

    /** A mod's storage that declares its own limit and does not clamp. */
    private static class Stored implements Container {
        final NonNullList<ItemStack> items = NonNullList.withSize(3, ItemStack.EMPTY);
        int limit = 99;
        boolean refusesOtherItems;
        boolean frozen;
        int atLeast;
        ItemStack refill = ItemStack.EMPTY;

        @Override
        public int getContainerSize() {
            return items.size();
        }

        @Override
        public boolean isEmpty() {
            return items.stream().allMatch(ItemStack::isEmpty);
        }

        @Override
        public ItemStack getItem(int slot) {
            return items.get(slot);
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            return items.get(slot).split(amount);
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            return items.set(slot, ItemStack.EMPTY);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            ItemStack old = items.get(slot);
            if (frozen
                    || refusesOtherItems
                            && !old.isEmpty()
                            && !stack.isEmpty()
                            && stack.getItem() != old.getItem()) {
                return;
            }
            if (!stack.isEmpty() && stack.getCount() < atLeast) {
                stack.setCount(atLeast);
            }
            items.set(slot, stack.isEmpty() && !refill.isEmpty() ? refill.copy() : stack);
        }

        @Override
        public int getMaxStackSize() {
            return limit;
        }

        @Override
        public void setChanged() {}

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {
            items.clear();
        }
    }

    /** The same storage, as one of the containers that keep their own stacks. */
    private static final class Own extends SimpleContainer {
        final Stored storage = new Stored();

        Own() {
            super(3);
        }

        @Override
        public ItemStack getItem(int slot) {
            return storage.getItem(slot);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            storage.setItem(slot, stack);
        }

        @Override
        public int getMaxStackSize() {
            return storage.getMaxStackSize();
        }
    }

    private static void holds(GameTestHelper helper, Container container, LiveStack view, int n) {
        require(
                helper,
                container.getItem(0).getCount() == n && view.count() == n,
                "expected "
                        + n
                        + ": slot "
                        + container.getItem(0).getCount()
                        + ", view "
                        + view.count());
    }

    private static void bulk(GameTestHelper helper, Container container, Stored storage) {
        for (int limit : new int[] {4096, 99}) {
            storage.limit = limit;
            storage.items.set(0, new ItemStack(Items.DIAMOND, 2048));
            LiveStack view = wrap(helper, container).live(0);

            view.setCount(2047);
            holds(helper, container, view, 2047);
            view.set(ItemSnapshot.of("minecraft:diamond", 2046));
            holds(helper, container, view, 2046);
            view.setCount(3000);
            holds(helper, container, view, limit == 4096 ? 3000 : 2046);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bulkStorageKeepsItsCounts(GameTestHelper helper) {
        Own own = new Own();
        bulk(helper, own, own.storage);
        Stored adapter = new Stored();
        bulk(helper, adapter, adapter);
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDecoratedPotHoldsWhatItCanSave(GameTestHelper helper) {
        BlockPos at = new BlockPos(1, 2, 1);
        helper.setBlock(at, Blocks.DECORATED_POT);
        DecoratedPotBlockEntity pot = blockEntity(helper, at, DecoratedPotBlockEntity.class);
        pot.setTheItem(new ItemStack(Items.DIAMOND, 5));
        LiveStack view = wrap(helper, pot).live(0);

        view.setCount(127);

        holds(helper, pot, view, 99);
        reloads(helper, pot, 0, 99);
        pot.clearContent();
        succeed(helper);
    }

    // --- adapter views -----------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void anEmptiedAdapterViewLetsGoOfTheSlot(GameTestHelper helper) {
        for (boolean outOfDate : new boolean[] {false, true}) {
            Stored storage = new Stored();
            storage.items.set(0, new ItemStack(Items.DIAMOND, 5));
            LiveStack view = wrap(helper, storage).live(0);
            if (outOfDate) {
                storage.items.set(0, new ItemStack(Items.EMERALD, 2));
            }
            view.setCount(0);
            if (outOfDate) {
                expect(helper, storage, "not its slot", "0: 2x minecraft:emerald");
            }
            // The game fills the slot and takes it all again.
            storage.items.set(0, new ItemStack(Items.IRON_INGOT, 3));
            storage.items.set(0, ItemStack.EMPTY);
            view.setCount(5);
            expect(helper, storage, "nothing is created, out of date " + outOfDate);
            require(helper, view.count() == 5, "the view reads " + view.count());
        }
        succeed(helper);
    }

    private static void refusesAnotherItem(
            GameTestHelper helper, Container container, Stored storage) {
        storage.items.set(0, new ItemStack(Items.DIAMOND, 5));
        storage.refusesOtherItems = true;
        LiveStack view = wrap(helper, container).live(0);

        view.set(ItemSnapshot.of("minecraft:stone", 7));

        require(helper, view.typeKey().equals("minecraft:diamond"), view.typeKey());
        holds(helper, container, view, 5);
        view.setCount(3);
        expect(helper, container, "still its slot", "0: 3x minecraft:diamond");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aRefusedItemChangeLeavesTheViewOnTheOldStack(GameTestHelper helper) {
        Own own = new Own();
        refusesAnotherItem(helper, own, own.storage);
        Stored adapter = new Stored();
        refusesAnotherItem(helper, adapter, adapter);
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anAdapterViewReadsWhatTheSlotHolds(GameTestHelper helper) {
        Stored storage = new Stored();
        storage.items.set(0, named("ore", Items.DIAMOND, 5));
        LiveStack view = wrap(helper, storage).live(0);
        storage.frozen = true;

        view.setCount(3);
        holds(helper, storage, view, 5);
        view.setCount(0);
        holds(helper, storage, view, 5);
        view.set(snapshot(helper, named("bar", Items.DIAMOND, 2)));
        holds(helper, storage, view, 5);
        require(
                helper,
                view.get().equals(snapshot(helper, named("ore", Items.DIAMOND, 5))),
                "the old data: " + view.get());

        // Still attached, and a container that stores more is followed as one that stores less.
        storage.frozen = false;
        storage.atLeast = 8;
        view.setCount(2);
        holds(helper, storage, view, 8);
        storage.atLeast = 0;
        view.setCount(6);
        holds(helper, storage, view, 6);
        succeed(helper);
    }

    private static void refillsItself(GameTestHelper helper, Container container, Stored storage) {
        storage.items.set(0, new ItemStack(Items.DIAMOND, 5));
        storage.refill = new ItemStack(Items.IRON_INGOT, 1);
        LiveStack view = wrap(helper, container).live(0);

        view.setCount(0);
        require(helper, view.count() == 0, "the view is empty: " + view.count());
        expect(helper, container, "refilled", "0: 1x minecraft:iron_ingot");
        view.setCount(5);
        expect(helper, container, "left alone", "0: 1x minecraft:iron_ingot");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aContainerThatRefillsItselfIsLeftAlone(GameTestHelper helper) {
        Own own = new Own();
        refillsItself(helper, own, own.storage);
        Stored adapter = new Stored();
        refillsItself(helper, adapter, adapter);
        succeed(helper);
    }

    // --- zero and back -----------------------------------------------------------------------

    private static void zeroAndBack(GameTestHelper helper, Container container) {
        ItemStack stack = named("a", Items.DIAMOND, 5);
        container.setItem(0, stack);
        LiveStack view = wrap(helper, container).live(0);
        view.setCount(0);
        require(helper, container.getItem(0).isEmpty(), "emptied");
        view.setCount(5);
        require(helper, container.getItem(0) == stack, "the same object is back");
        require(helper, stack.getCount() == 5, "count " + stack.getCount());

        // The game fills the slot and takes it all again: the items are not created twice.
        view.setCount(0);
        container.setItem(0, new ItemStack(Items.IRON_INGOT, 3));
        container.removeItem(0, 3);
        view.setCount(5);
        require(helper, container.getItem(0).isEmpty(), name(container.getItem(0)));
        require(helper, view.count() == 5, "the view has its stack: " + view.count());
        container.clearContent();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void zeroAndBackRestoresOnlyWhileTheObjectIsThere(GameTestHelper helper) {
        BlockPos at = new BlockPos(1, 2, 1);
        helper.setBlock(at, Blocks.CHEST);
        zeroAndBack(helper, blockEntity(helper, at, ChestBlockEntity.class));
        ServerPlayer player = mockPlayer(helper);
        try {
            zeroAndBack(helper, player.getInventory());
        } finally {
            removePlayer(helper, player);
        }
        succeed(helper);
    }

    private static int cookTime(GameTestHelper helper, FurnaceBlockEntity furnace) {
        return furnace.saveWithoutMetadata(helper.getLevel().registryAccess()).getShort("CookTime");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aFurnaceKeepsCookingUntilTheInputIsEmptied(GameTestHelper helper) {
        BlockPos at = new BlockPos(1, 2, 1);
        helper.setBlock(at, Blocks.FURNACE);
        FurnaceBlockEntity furnace = blockEntity(helper, at, FurnaceBlockEntity.class);
        furnace.setItem(0, new ItemStack(Items.RAW_IRON, 5));
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        CompoundTag tag = furnace.saveWithoutMetadata(registries);
        tag.putShort("CookTime", (short) 50);
        furnace.loadWithComponents(tag, registries);
        // After loading, which replaces the stack objects.
        LiveStack view = wrap(helper, furnace).live(0);

        view.setCount(2);
        require(helper, cookTime(helper, furnace) == 50, "kept " + cookTime(helper, furnace));
        view.setCount(0);
        require(helper, cookTime(helper, furnace) == 0, "reset " + cookTime(helper, furnace));
        furnace.clearContent();
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void emptyingAndBringingBackKeepsLootPending(GameTestHelper helper) {
        BlockPos at = new BlockPos(1, 2, 1);
        helper.setBlock(at, Blocks.CHEST);
        ChestBlockEntity chest = blockEntity(helper, at, ChestBlockEntity.class);
        chest.setLootTable(BuiltInLootTables.SIMPLE_DUNGEON);
        NonNullList<ItemStack> stored = ((BaseContainerAccess) chest).eris$getItems();
        ItemStack stack = new ItemStack(Items.DIAMOND, 5);
        ItemStack neighbour = new ItemStack(Items.EMERALD, 2);
        stored.set(3, stack);
        stored.set(7, neighbour);
        LiveStack view = wrap(helper, chest).peekLive(3);

        for (int count : new int[] {4, 0, 6}) {
            view.setCount(count);
            require(helper, chest.getLootTable() != null, "pending after " + count);
            require(helper, stored.get(3) == stack, "the stored object after " + count);
            require(helper, stack.getCount() == count, "count " + stack.getCount());
            require(helper, stored.get(7) == neighbour && neighbour.getCount() == 2, "neighbour");
            require(helper, stored.stream().filter(s -> !s.isEmpty()).count() <= 2, "no loot");
        }
        chest.setLootTable(null);
        chest.clearContent();
        succeed(helper);
    }

    // --- containers that have the last word --------------------------------------------------

    private static final class Refusing extends SimpleContainer {
        Refusing() {
            super(3);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (!stack.isEmpty()) {
                super.setItem(slot, stack);
            }
        }
    }

    private static final class Copying extends SimpleContainer {
        Copying() {
            super(3);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            super.setItem(slot, stack.copy());
        }
    }

    private enum Failure {
        NONE,
        BEFORE_STORING,
        AFTER_STORING,
        ON_PUTTING_BACK_EMPTY
    }

    private static final class Throwing extends SimpleContainer {
        Failure failure = Failure.NONE;

        Throwing() {
            super(3);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (failure == Failure.BEFORE_STORING
                    || failure == Failure.ON_PUTTING_BACK_EMPTY
                            && stack != ItemStack.EMPTY
                            && stack.isEmpty()) {
                throw new IllegalStateException("refused to store");
            }
            super.setItem(slot, stack);
            if (failure == Failure.AFTER_STORING) {
                throw new IllegalStateException("refused to store");
            }
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aContainerThatRefusesToEmptyKeepsTheCount(GameTestHelper helper) {
        Refusing chest = new Refusing();
        ItemStack stack = new ItemStack(Items.DIAMOND, 5);
        chest.setItem(0, stack);
        LiveStack view = wrap(helper, chest).live(0);

        view.setCount(0);
        require(helper, view.count() == 5, "the view keeps its count: " + view.count());
        view.set(ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
        require(helper, chest.getItem(0) == stack, "the same object");
        expect(helper, chest, "after", "0: 5x minecraft:diamond");
        view.setCount(3);
        expect(helper, chest, "another write", "0: 3x minecraft:diamond");
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aViewMovesOnToTheCopyAContainerStored(GameTestHelper helper) {
        Copying chest = new Copying();
        chest.setItem(0, new ItemStack(Items.DIAMOND, 5));
        ItemStack original = chest.getItem(0);
        LiveStack view = wrap(helper, chest).live(0);

        view.setCount(3);
        require(helper, chest.getItem(0) != original, "setItem stored a copy");
        view.setCount(4);
        expect(helper, chest, "count", "0: 4x minecraft:diamond");
        view.set(snapshot(helper, named("a", Items.DIAMOND, 2)));
        view.setCount(6);
        expect(helper, chest, "data", "0: 6x minecraft:diamond a");
        view.set(ItemSnapshot.of("minecraft:stone", 7));
        view.setCount(8);
        expect(helper, chest, "another item", "0: 8x minecraft:stone");
        view.setCount(0);
        expect(helper, chest, "emptied");
        view.setCount(5);
        expect(helper, chest, "the copy of nothing is not held");
        require(helper, view.count() == 5, "count " + view.count());
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aThrowingContainerIsLeftAsItWas(GameTestHelper helper) {
        Throwing chest = new Throwing();
        ItemStack stack = named("ore", Items.DIAMOND, 5);
        stack.set(DataComponents.CREATIVE_SLOT_LOCK, net.minecraft.util.Unit.INSTANCE);
        chest.setItem(0, stack);
        LiveStack view = wrap(helper, chest).live(0);
        ItemSnapshot renamed = snapshot(helper, named("bar", Items.DIAMOND, 2)).withoutOrigin();
        ItemSnapshot stone = ItemSnapshot.of("minecraft:stone", 7);

        for (Failure failure : new Failure[] {Failure.BEFORE_STORING, Failure.AFTER_STORING}) {
            chest.failure = failure;
            unchanged(helper, chest, stack, view, failure + " count", () -> view.setCount(3));
            unchanged(helper, chest, stack, view, failure + " data", () -> view.set(renamed));
            unchanged(helper, chest, stack, view, failure + " empty", () -> view.setCount(0));
            unchanged(helper, chest, stack, view, failure + " item", () -> view.set(stone));
        }
        chest.failure = Failure.ON_PUTTING_BACK_EMPTY;
        unchanged(helper, chest, stack, view, "second emptying call", () -> view.setCount(0));

        // Also a stack that was empty keeps its components.
        chest.failure = Failure.NONE;
        view.setCount(0);
        chest.failure = Failure.BEFORE_STORING;
        throwsUp(helper, "data on an emptied stack", () -> view.set(renamed));
        chest.failure = Failure.NONE;
        view.setCount(5);
        expect(helper, chest, "back", "0: 5x minecraft:diamond ore");
        require(helper, stack.has(DataComponents.CREATIVE_SLOT_LOCK), "component");
        succeed(helper);
    }

    private static void throwsUp(GameTestHelper helper, String what, Runnable write) {
        try {
            write.run();
            helper.fail(what + ": the exception did not reach the caller");
        } catch (IllegalStateException thrown) {
            require(helper, thrown.getMessage().equals("refused to store"), thrown.getMessage());
        }
    }

    private static void unchanged(
            GameTestHelper helper,
            Container chest,
            ItemStack stack,
            LiveStack view,
            String what,
            Runnable write) {
        throwsUp(helper, what, write);
        require(helper, chest.getItem(0) == stack, what + ": the object left the slot");
        expect(helper, chest, what, "0: 5x minecraft:diamond ore");
        require(helper, stack.has(DataComponents.CREATIVE_SLOT_LOCK), what + ": component");
        require(
                helper,
                view.count() == 5 && view.typeKey().equals("minecraft:diamond"),
                what + ": the view reads " + view.count() + "x " + view.typeKey());
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = dev.brms.eris.mc1211.platform.PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }
}
