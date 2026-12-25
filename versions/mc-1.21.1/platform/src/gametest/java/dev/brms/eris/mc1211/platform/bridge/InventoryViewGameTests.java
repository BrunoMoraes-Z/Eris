// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.PlayerDeath;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.mixin.BaseContainerAccess;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.Unit;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * The live stacks behind inventory views (ADR-049, track V2). Every test states what each slot
 * holds before and after, so that an item lost or copied shows, and that {@code ItemStack.EMPTY} is
 * still empty.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class InventoryViewGameTests {

    private static final String BATCH = "eris_inventory_views";

    private InventoryViewGameTests() {}

    // --- fixture -----------------------------------------------------------------------------

    static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    static InventoryBridge wrap(GameTestHelper helper, Container container) {
        return McInventory.ofContainer(bridge(helper), container, null);
    }

    static ItemSnapshot snapshot(GameTestHelper helper, ItemStack stack) {
        return bridge(helper).itemCodec().snapshot(stack);
    }

    static ItemStack named(String name, Item item, int count) {
        ItemStack stack = new ItemStack(item, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    /** Count, item and custom name of every non-empty slot, in slot order. */
    static List<String> contents(Container container) {
        List<String> all = new ArrayList<>();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty()) {
                all.add(slot + ": " + describe(stack));
            }
        }
        return all;
    }

    static String describe(ItemStack stack) {
        Component name = stack.get(DataComponents.CUSTOM_NAME);
        return stack.getCount()
                + "x "
                + stack.getItem()
                + (name == null ? "" : " " + name.getString());
    }

    static void expect(
            GameTestHelper helper, Container container, String what, String... expected) {
        require(
                helper,
                contents(container).equals(List.of(expected)),
                what + ": expected " + List.of(expected) + " got " + contents(container));
    }

    static void succeed(GameTestHelper helper) {
        require(helper, emptyCount() == 0, "ItemStack.EMPTY was changed: " + emptyCount());
        helper.succeed();
    }

    /** The stored count of {@code ItemStack.EMPTY}: its getters answer 0 whatever it holds. */
    private static int emptyCount() {
        try {
            Field count = ItemStack.class.getDeclaredField("count");
            count.setAccessible(true);
            return count.getInt(ItemStack.EMPTY);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static ServerPlayer mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-v-" + id.toString().substring(0, 8)), false);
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
        var at = helper.absolutePos(new BlockPos(2, 3, 2)).getBottomCenter();
        player.moveTo(at.x, at.y, at.z);
        return player;
    }

    static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    static <T extends BlockEntity> T blockEntity(
            GameTestHelper helper, BlockPos at, Class<T> type) {
        return type.cast(helper.getLevel().getBlockEntity(helper.absolutePos(at)));
    }

    /** A container over an item handler, as the adapters of mods are. */
    private static class Adapter implements Container {
        final ItemStackHandler handler = new ItemStackHandler(3);
        private final boolean answersCopies;
        private final boolean savesOnChange;
        private final int limit;
        int changes;

        Adapter(boolean answersCopies, boolean savesOnChange, int limit) {
            this.answersCopies = answersCopies;
            this.savesOnChange = savesOnChange;
            this.limit = limit;
        }

        @Override
        public int getContainerSize() {
            return handler.getSlots();
        }

        @Override
        public boolean isEmpty() {
            return contents(this).isEmpty();
        }

        @Override
        public ItemStack getItem(int slot) {
            ItemStack stack = handler.getStackInSlot(slot);
            return answersCopies ? stack.copy() : stack;
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            return handler.extractItem(slot, amount, false);
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            return handler.extractItem(slot, Integer.MAX_VALUE, false);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            stack.limitSize(limit);
            handler.setStackInSlot(slot, stack);
        }

        @Override
        public void setChanged() {
            if (savesOnChange) {
                changes++;
            }
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public void clearContent() {
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                handler.setStackInSlot(slot, ItemStack.EMPTY);
            }
        }
    }

    // --- the object, not the slot ------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aViewKeepsItsObjectWhenTheSlotIsReplaced(GameTestHelper helper) {
        SimpleContainer chest = new SimpleContainer(9);
        ItemStack first = new ItemStack(Items.DIAMOND, 5);
        chest.setItem(0, first);
        InventoryBridge inventory = wrap(helper, chest);
        expect(helper, chest, "before", "0: 5x minecraft:diamond");
        require(helper, inventory.live(1) == null, "an empty slot has no live stack");
        require(helper, inventory.peekLive(1) == null, "an empty slot has no peeked stack");
        LiveStack view = inventory.live(0);

        // A mod puts another stack into the slot.
        chest.setItem(0, new ItemStack(Items.IRON_INGOT, 16));
        view.setCount(2);
        view.set(snapshot(helper, named("kept", Items.DIAMOND, 3)));

        expect(helper, chest, "after", "0: 16x minecraft:iron_ingot");
        require(helper, first.getCount() == 3, "the old object took the write: " + first);
        require(helper, view.count() == 3, "the view reads its object: " + view.count());

        // A type change of a stack that is in no slot reaches no slot either.
        view.set(snapshot(helper, new ItemStack(Items.STONE, 1)));
        expect(helper, chest, "after a type change", "0: 16x minecraft:iron_ingot");
        require(helper, view.typeKey().equals("minecraft:stone"), view.typeKey());
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aHeldObjectSeesTheWritesAndStaysInTheSlot(GameTestHelper helper) {
        SimpleContainer chest = new SimpleContainer(9);
        ItemStack stack = new ItemStack(Items.DIAMOND, 1);
        stack.set(DataComponents.CREATIVE_SLOT_LOCK, Unit.INSTANCE);
        chest.setItem(0, stack);
        InventoryBridge inventory = wrap(helper, chest);
        ItemStack held = chest.getItem(0);
        LiveStack view = inventory.live(0);
        LiveStack second = inventory.live(0);
        require(helper, view.equals(second), "two views of one object are equal");

        view.setCount(3);
        require(helper, held.getCount() == 3, "the mod sees the amount: " + held.getCount());
        view.set(snapshot(helper, named("renamed", Items.DIAMOND, 2)).withoutOrigin());

        require(helper, chest.getItem(0) == held, "the slot holds the same object");
        expect(helper, chest, "after", "0: 2x minecraft:diamond renamed");
        require(
                helper,
                held.has(DataComponents.CREATIVE_SLOT_LOCK),
                "a component without a codec survives setCount and set");

        // Another type: a new object takes the place, only this view follows.
        view.set(snapshot(helper, new ItemStack(Items.STONE, 4)));
        expect(helper, chest, "after a type change", "0: 4x minecraft:stone");
        require(helper, second.typeKey().equals("minecraft:diamond"), second.typeKey());
        require(helper, !view.equals(second), "they stand for different objects now");
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEmptiedStackComesBack(GameTestHelper helper) {
        SimpleContainer chest = new SimpleContainer(9);
        ItemStack stack = named("phoenix", Items.DIAMOND, 7);
        stack.set(DataComponents.CREATIVE_SLOT_LOCK, Unit.INSTANCE);
        chest.setItem(0, stack);
        LiveStack view = wrap(helper, chest).live(0);
        ItemSnapshot saved = view.get();

        view.setCount(-4);
        expect(helper, chest, "emptied");
        require(helper, view.count() == 0, "count " + view.count());
        require(helper, view.typeKey().equals(ItemSnapshot.EMPTY_KEY), view.typeKey());
        require(helper, view.get().isEmpty(), "an empty snapshot");

        view.setCount(5);
        require(helper, chest.getItem(0) == stack, "the same object is back");
        expect(helper, chest, "revived by setCount", "0: 5x minecraft:diamond phoenix");

        view.set(ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
        expect(helper, chest, "emptied by set");
        view.set(saved.withCount(6).withoutOrigin());
        require(helper, chest.getItem(0) == stack, "the same object is back after set");
        expect(helper, chest, "revived by set", "0: 6x minecraft:diamond phoenix");
        require(helper, stack.has(DataComponents.CREATIVE_SLOT_LOCK), "components are kept");

        // Detached while empty: a private stack, never ItemStack.EMPTY.
        view.setCount(0);
        view.detach();
        view.detach();
        view.setCount(5);
        require(helper, view.count() == 5, "the private copy came back: " + view.count());
        expect(helper, chest, "a detached write reaches no slot");
        succeed(helper);
    }

    // --- containers that adapt another storage -----------------------------------------------

    private static void writesThroughAnAdapter(GameTestHelper helper, Adapter adapter) {
        adapter.handler.setStackInSlot(0, named("ore", Items.DIAMOND, 5));
        ItemStack own = adapter.handler.getStackInSlot(0);
        InventoryBridge inventory = wrap(helper, adapter);
        LiveStack view = inventory.live(0);
        LiveStack stale = inventory.peekLive(0);
        require(helper, view.equals(view) && !view.equals(stale), "a view equals only itself");

        view.setCount(9);
        expect(helper, adapter, "a write arrives", "0: 9x minecraft:diamond ore");
        stale.setCount(1);
        expect(helper, adapter, "an out of date view", "0: 9x minecraft:diamond ore");
        require(helper, stale.count() == 1, "only its copy changed: " + stale.count());

        view.setCount(0);
        expect(helper, adapter, "emptied");
        view.setCount(4);
        expect(helper, adapter, "an emptied view has let go");
        require(helper, view.count() == 4, "only its own stack came back: " + view.count());
        adapter.handler.setStackInSlot(0, named("ore", Items.DIAMOND, 4));
        view = inventory.live(0);
        view.set(snapshot(helper, named("bar", Items.DIAMOND, 2)));
        expect(helper, adapter, "set", "0: 2x minecraft:diamond bar");
        view.set(snapshot(helper, new ItemStack(Items.STONE, 3)));
        expect(helper, adapter, "another type", "0: 3x minecraft:stone");
        view.setCount(8);
        expect(helper, adapter, "after another type", "0: 8x minecraft:stone");

        require(
                helper,
                describe(own).equals("5x minecraft:diamond ore"),
                "the mod's own object was changed: " + describe(own));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anAdapterIsWrittenThroughSetItem(GameTestHelper helper) {
        Adapter adapter = new Adapter(false, true, 64);
        writesThroughAnAdapter(helper, adapter);
        require(helper, adapter.changes > 0, "setChanged was called");
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anAdapterThatAnswersCopiesIsWritten(GameTestHelper helper) {
        writesThroughAnAdapter(helper, new Adapter(true, true, 64));
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anAdapterWithoutSetChangedIsWritten(GameTestHelper helper) {
        writesThroughAnAdapter(helper, new Adapter(false, false, 64));
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aClampingAdapterKeepsItsViewInStep(GameTestHelper helper) {
        Adapter adapter = new Adapter(false, true, 16);
        adapter.handler.setStackInSlot(0, new ItemStack(Items.DIAMOND, 5));
        LiveStack view = wrap(helper, adapter).live(0);

        view.setCount(64);
        require(helper, view.count() == 16, "the view follows the clamp: " + view.count());
        view.setCount(3);
        expect(helper, adapter, "the next write lands", "0: 3x minecraft:diamond");
        succeed(helper);
    }

    // --- the containers of the game ----------------------------------------------------------

    /** Writes through a view and asserts the same object, changed, and the chunks marked. */
    private static void writesInPlace(
            GameTestHelper helper, Container container, BlockPos... blocks) {
        for (int half = 0; half < blocks.length; half++) {
            // One slot in each half: the first and the last.
            int slot = half == 0 ? 0 : container.getContainerSize() - 1;
            ItemStack stack = new ItemStack(Items.COAL, 4);
            container.setItem(slot, stack);
            LiveStack view = wrap(helper, container).live(slot);
            var chunk = helper.getLevel().getChunkAt(helper.absolutePos(blocks[half]));
            chunk.setUnsaved(false);

            view.setCount(9);

            require(helper, container.getItem(slot) == stack, "the game's object in " + slot);
            require(helper, stack.getCount() == 9, "changed in place: " + stack.getCount());
            require(helper, chunk.isUnsaved(), "the chunk is marked unsaved, slot " + slot);
            chunk.setUnsaved(false);
            view.set(snapshot(helper, named("fuel", Items.COAL, 2)));
            require(helper, container.getItem(slot) == stack, "still the game's object");
            require(helper, chunk.isUnsaved(), "set marks the chunk, slot " + slot);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void chestsAndAFurnaceAreWrittenInPlace(GameTestHelper helper) {
        BlockPos left = new BlockPos(1, 2, 1);
        BlockPos right = new BlockPos(2, 2, 1);
        BlockPos furnace = new BlockPos(3, 2, 1);
        helper.setBlock(left, Blocks.CHEST);
        helper.setBlock(right, Blocks.CHEST);
        helper.setBlock(furnace, Blocks.FURNACE);
        ChestBlockEntity first = blockEntity(helper, left, ChestBlockEntity.class);
        ChestBlockEntity second = blockEntity(helper, right, ChestBlockEntity.class);

        writesInPlace(helper, first, left);
        expect(helper, first, "chest", "0: 2x minecraft:coal fuel");
        first.clearContent();

        writesInPlace(helper, new CompoundContainer(first, second), left, right);
        expect(helper, first, "left half", "0: 2x minecraft:coal fuel");
        expect(helper, second, "right half", "26: 2x minecraft:coal fuel");
        require(helper, MixinAudit.isApplied("CompoundContainerAccess"), "accessor");

        FurnaceBlockEntity burner = blockEntity(helper, furnace, FurnaceBlockEntity.class);
        writesInPlace(helper, burner, furnace);
        expect(helper, burner, "furnace", "0: 2x minecraft:coal fuel");
        succeed(helper);
    }

    /** The minecart's {@code setChanged} does nothing: an entity is saved whatever it holds. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aChestMinecartIsWrittenInPlace(GameTestHelper helper) {
        MinecartChest cart = helper.spawn(EntityType.CHEST_MINECART, new BlockPos(2, 2, 2));
        ItemStack stack = new ItemStack(Items.COAL, 4);
        cart.setItem(0, stack);
        LiveStack view = wrap(helper, cart).live(0);

        view.setCount(9);
        view.set(snapshot(helper, named("cargo", Items.COAL, 2)));

        require(helper, cart.getItem(0) == stack, "the game's object");
        expect(helper, cart, "minecart", "0: 2x minecraft:coal cargo");
        CompoundTag saved = cart.saveWithoutId(new CompoundTag());
        require(
                helper,
                saved.getList("Items", 10).getCompound(0).getInt("count") == 2,
                "saved: " + saved);
        cart.clearContent();
        cart.discard();
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void pendingLootIsNotGeneratedByPeekOrWrite(GameTestHelper helper) {
        BlockPos at = new BlockPos(1, 2, 1);
        helper.setBlock(at, Blocks.CHEST);
        ChestBlockEntity chest = blockEntity(helper, at, ChestBlockEntity.class);
        chest.setLootTable(BuiltInLootTables.SIMPLE_DUNGEON);
        NonNullList<ItemStack> stored = ((BaseContainerAccess) chest).eris$getItems();
        ItemStack stack = new ItemStack(Items.DIAMOND, 5);
        stored.set(3, stack);
        InventoryBridge inventory = wrap(helper, chest);

        require(helper, inventory.peekLive(0) == null, "an empty stored slot");
        LiveStack view = inventory.peekLive(3);
        var chunk = helper.getLevel().getChunkAt(helper.absolutePos(at));
        chunk.setUnsaved(false);
        view.setCount(2);
        require(helper, stored.get(3) == stack, "the stored object");
        require(helper, stack.getCount() == 2, "written: " + stack.getCount());
        require(helper, chunk.isUnsaved(), "the chunk is marked unsaved");
        view.set(snapshot(helper, new ItemStack(Items.STONE, 4)));

        require(helper, chest.getLootTable() != null, "the loot is still pending");
        require(
                helper,
                describe(stored.get(3)).equals("4x minecraft:stone"),
                "the stored stack: " + describe(stored.get(3)));
        require(
                helper,
                stored.stream().filter(s -> !s.isEmpty()).count() == 1,
                "nothing else appeared");
        chest.setLootTable(null);
        chest.clearContent();
        succeed(helper);
    }

    // --- the object moves, the player moves --------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void aViewFollowsAMovedObject(GameTestHelper helper) {
        SimpleContainer chest = new SimpleContainer(9);
        ItemStack stack = new ItemStack(Items.DIAMOND, 5);
        chest.setItem(0, stack);
        LiveStack view = wrap(helper, chest).live(0);

        chest.setItem(5, stack);
        chest.setItem(0, ItemStack.EMPTY);
        view.setCount(3);

        expect(helper, chest, "moved", "5: 3x minecraft:diamond");
        require(helper, view.count() == 3, "count " + view.count());
        succeed(helper);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aViewFollowsARespawnAndOutlivesThePlayer(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        InventoryBridge inventory = bridge(helper).wrap(player).inventory();
        ItemStack stack = named("kept", Items.DIAMOND, 5);
        player.getInventory().setItem(0, stack);
        expect(helper, player.getInventory(), "before", "0: 5x minecraft:diamond kept");
        LiveStack view = inventory.live(0);

        GameRules.BooleanValue keep =
                helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean before = keep.get();
        ServerPlayer again;
        keep.set(true, player.server);
        try {
            again =
                    player.server
                            .getPlayerList()
                            .respawn(player, false, Entity.RemovalReason.KILLED);
        } finally {
            keep.set(before, player.server);
        }
        try {
            view.setCount(3);
            require(helper, again.getInventory().getItem(0) == stack, "the object moved over");
            expect(helper, again.getInventory(), "respawned", "0: 3x minecraft:diamond kept");

            // Another type goes into the new inventory, not into the dead one.
            view.set(snapshot(helper, new ItemStack(Items.STONE, 2)));
            expect(helper, again.getInventory(), "type change", "0: 2x minecraft:stone");
        } finally {
            removePlayer(helper, again);
        }

        require(helper, inventory.live(0) == null, "a player who left has no live slot");
        require(helper, view.count() == 2, "the view keeps its content: " + view.count());
        view.setCount(7);
        require(helper, view.count() == 7, "and can still be written");
        require(helper, view.get().typeKey().equals("minecraft:stone"), view.typeKey());
        succeed(helper);
    }

    // --- threads -----------------------------------------------------------------------------

    private static String refusal(Runnable write) {
        try {
            write.run();
            return "no exception";
        } catch (IllegalStateException refused) {
            return refused.getMessage();
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anotherThreadReadsButDoesNotWrite(GameTestHelper helper) {
        SimpleContainer chest = new SimpleContainer(9);
        chest.setItem(0, named("shared", Items.DIAMOND, 5));
        InventoryBridge inventory = wrap(helper, chest);
        LiveStack view = inventory.live(0);
        LiveStack detached = inventory.live(0);
        detached.detach();
        AtomicReference<String> outcome = new AtomicReference<>("not run");
        ItemSnapshot stone = ItemSnapshot.of("minecraft:stone", 1);

        Thread other =
                new Thread(() -> {
                    String read = view.typeKey() + " " + view.count() + " " + view.get().count();
                    String writes =
                            refusal(() -> view.setCount(1))
                                    + " / "
                                    + refusal(() -> view.set(stone))
                                    + " / "
                                    + refusal(view::detach);
                    detached.setCount(2);
                    outcome.set(read + " / " + writes + " / " + detached.count());
                });
        other.start();
        try {
            other.join(10_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        String refused = "Asynchronous item write!";
        String expected =
                "minecraft:diamond 5 5 / " + String.join(" / ", refused, refused, refused) + " / 2";
        require(helper, outcome.get().equals(expected), outcome.get());
        expect(helper, chest, "after", "0: 5x minecraft:diamond shared");
        succeed(helper);
    }

    // --- death -------------------------------------------------------------------------------

    private static List<ItemEntity> near(GameTestHelper helper, ServerPlayer player) {
        return helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(6));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aDeathListsTheRecordedObjects(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        String tag = "view-death-" + player.getUUID();
        ItemStack stack = named(tag, Items.DIAMOND, 5);
        player.getInventory().setItem(0, stack);
        InventoryBridge inventory = bridge(helper).wrap(player).inventory();
        List<String> seen = new ArrayList<>();
        AtomicReference<PlayerDeath> fired = new AtomicReference<>();
        expect(helper, player.getInventory(), "before", "0: 5x minecraft:diamond " + tag);

        try (var subscription =
                bridge(helper)
                        .entityHooks()
                        .playerDeath()
                        .subscribe(event -> {
                            if (!event.player().uuid().equals(player.getUUID())) {
                                return;
                            }
                            fired.set(event);
                            // Emptied through another view and refilled before the list is read.
                            inventory.live(0).setCount(0);
                            player.getInventory().setItem(0, new ItemStack(Items.IRON_INGOT, 2));
                            LiveStack listed = event.drops().live(0);
                            if (listed == null) {
                                seen.add("null");
                                return;
                            }
                            seen.add(listed.typeKey() + " " + listed.count());
                            listed.setCount(4);
                            seen.add(listed.typeKey() + " " + stack.getCount());
                        })) {
            player.kill();
        }

        try {
            require(helper, fired.get() != null, "the death was asked about");
            require(
                    helper,
                    seen.equals(List.of("minecraft:air 0", "minecraft:diamond 4")),
                    "live(0): " + seen);
            // The list says what falls: the recorded stack once, not what refilled the slot.
            List<String> after = new ArrayList<>(contents(player.getInventory()));
            for (ItemEntity lying : near(helper, player)) {
                ItemStack item = lying.getItem();
                if (item.getHoverName().getString().equals(tag) || item.is(Items.IRON_INGOT)) {
                    after.add("ground: " + describe(item));
                }
            }
            require(
                    helper,
                    after.equals(List.of("ground: 4x minecraft:diamond " + tag)),
                    "after: " + after);
        } finally {
            near(helper, player).forEach(ItemEntity::discard);
            removePlayer(helper, player);
        }
        succeed(helper);
    }

    // --- cost -------------------------------------------------------------------------------

    /**
     * What a meta edit with persistent data does to a view (ADR-048 over ADR-049): the object and
     * its count stay, and every tag and component the plugin did not touch is kept exactly.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aPersistentDataEditKeepsTheObjectAndForeignData(GameTestHelper helper) {
        CompoundTag kept = new CompoundTag();
        kept.putInt("other:keep", 7);
        CompoundTag custom = new CompoundTag();
        custom.putString("owner", "a mod");
        custom.putLong("big", 5L);
        custom.putByte("flag", (byte) 1);
        ListTag numbers = new ListTag();
        numbers.add(IntTag.valueOf(1));
        numbers.add(IntTag.valueOf(2));
        custom.put("numbers", numbers);
        custom.put("PublicBukkitValues", kept);
        ItemStack stack = named("old", Items.DIAMOND, 5);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(custom));
        stack.set(DataComponents.CREATIVE_SLOT_LOCK, Unit.INSTANCE);
        SimpleContainer chest = new SimpleContainer(9);
        chest.setItem(0, stack);
        LiveStack view = wrap(helper, chest).live(0);

        CompoundTag written = custom.copy();
        written.getCompound("PublicBukkitValues").putString("eris:added", "yes");
        view.set(
                view.get()
                        .withComponent("minecraft:custom_data", written.toString())
                        .withoutComponent("minecraft:custom_name", false));

        require(helper, chest.getItem(0) == stack, "the slot holds the same object");
        expect(helper, chest, "after", "0: 5x minecraft:diamond");
        CustomData now = stack.get(DataComponents.CUSTOM_DATA);
        require(
                helper,
                now != null && now.copyTag().equals(written),
                "custom data: expected " + written + " got " + now);
        require(
                helper,
                stack.has(DataComponents.CREATIVE_SLOT_LOCK),
                "a component without a codec survives");
        succeed(helper);
    }

    private static volatile Object sink;

    private static long allocatedPerRead(Runnable work) {
        var bean =
                (com.sun.management.ThreadMXBean)
                        java.lang.management.ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().threadId();
        for (int i = 0; i < 20_000; i++) {
            work.run();
        }
        long before = bean.getThreadAllocatedBytes(id);
        for (int i = 0; i < 10_000; i++) {
            work.run();
        }
        return (bean.getThreadAllocatedBytes(id) - before) / 10_000;
    }

    /**
     * The bridge's half of the ADR-049 budget for {@code getContents()} of 41 full slots, beside
     * what the same read cost as snapshots, which is what the binding asked for before.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void readingFullSlotsAsLiveStacksStaysInBudget(GameTestHelper helper) {
        for (boolean withComponents : new boolean[] {false, true}) {
            SimpleContainer container = new SimpleContainer(41);
            for (int slot = 0; slot < 41; slot++) {
                container.setItem(
                        slot,
                        withComponents
                                ? named("Sting", Items.DIAMOND_SWORD, 1)
                                : new ItemStack(Items.DIAMOND, 1 + slot));
            }
            InventoryBridge inventory = wrap(helper, container);
            LiveStack[] lives = new LiveStack[41];
            ItemSnapshot[] copies = new ItemSnapshot[41];
            long live =
                    allocatedPerRead(() -> {
                        for (int slot = 0; slot < 41; slot++) {
                            lives[slot] = inventory.peekLive(slot);
                        }
                        sink = lives;
                    });
            long snapshots =
                    allocatedPerRead(() -> {
                        for (int slot = 0; slot < 41; slot++) {
                            copies[slot] = inventory.peek(slot);
                        }
                        sink = copies;
                    });
            com.mojang.logging.LogUtils.getLogger()
                    .info(
                            "ADR-049 bridge half, 41 {} slots: peekLive {} B, peek {} B",
                            withComponents ? "named" : "plain",
                            live,
                            snapshots);
            require(helper, live <= 2048, "41 live stacks allocate " + live + " B");
        }
        helper.succeed();
    }
}
