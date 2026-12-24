// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.InventoryMove;
import dev.brms.eris.bridge.InventoryPickup;
import dev.brms.eris.bridge.ItemEndpoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.Hopper;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The hopper events of ADR-039 over a fake bridge: holders, types, cancels, laziness. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HopperEventsTest {

    private static final String WORLD = "minecraft:overworld";

    /** A block container: no menu type, as the platform's block inventories have none. */
    private static final class Box implements InventoryBridge {
        final FakeSlots slots;
        final AtomicInteger rolls = new AtomicInteger();

        Box(FakeBridge game, int size) {
            slots = new FakeSlots(game, size);
        }

        @Override
        public int size() {
            return slots.size();
        }

        /** {@code get} and {@code live} stand for the game generating pending loot. */
        @Override
        public ItemSnapshot get(int slot) {
            rolls.incrementAndGet();
            return slots.get(slot);
        }

        @Override
        public LiveStack live(int slot) {
            rolls.incrementAndGet();
            return slots.live(slot);
        }

        @Override
        public LiveStack peekLive(int slot) {
            return slots.live(slot);
        }

        @Override
        public ItemSnapshot peek(int slot) {
            return slots.get(slot);
        }

        @Override
        public void set(int slot, ItemSnapshot stack) {
            slots.set(slot, stack);
        }

        @Override
        public int maxStackSize() {
            return 64;
        }

        @Override
        public Optional<String> menuTypeKey() {
            return Optional.empty();
        }

        @Override
        public Optional<EntityBridge> holderEntity() {
            return Optional.empty();
        }

        @Override
        public Optional<LocationRecord> holderBlock() {
            return Optional.empty();
        }

        @Override
        public List<PlayerBridge> viewers() {
            return List.of();
        }

        @Override
        public void clear() {}

        @Override
        public Object nativeHandle() {
            return this;
        }
    }

    private final FakeBridge bridge = new FakeBridge();
    private final Listener marker = new Listener() {};
    private PaperBinding binding;
    private Plugin plugin;
    private int generation;

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        plugin = Bukkit.getPluginManager().getPlugin("Hello");
    }

    /** One binding per JVM, and listeners cannot be removed: older tests' handlers go quiet. */
    @AfterEach
    void forgetListeners() {
        generation++;
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private <E extends Event> void on(Class<E> type, java.util.function.Consumer<E> handler) {
        int registeredIn = generation;
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        marker,
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (registeredIn == generation && type.isInstance(event)) {
                                handler.accept(type.cast(event));
                            }
                        },
                        plugin);
    }

    private <E extends Event> List<E> record(Class<E> type) {
        List<E> seen = new ArrayList<>();
        on(type, seen::add);
        return seen;
    }

    /** Places a block and, with a size, gives it a container. */
    private Box place(int x, String state, int size) {
        var world = bridge.worlds.world(WORLD);
        String at = FakeWorlds.FakeWorld.at(x, 70, 0);
        world.blocks.put(at, state);
        world.blockEntities.add(at);
        Box box = size < 0 ? null : new Box(bridge, size);
        if (box != null) {
            world.containers.put(at, box);
        }
        return box;
    }

    private ItemEndpoint.Block end(int x, InventoryBridge box) {
        return new ItemEndpoint.Block(
                new BlockRef(WORLD, new BlockCoord(x, 70, 0)), Optional.ofNullable(box));
    }

    private static InventoryMove move(ItemEndpoint from, ItemEndpoint to, AtomicInteger reads) {
        return new InventoryMove(
                from,
                to,
                true,
                () -> {
                    reads.incrementAndGet();
                    return ItemSnapshot.of("minecraft:diamond", 1);
                });
    }

    private InventoryMoveItemEvent fire(ItemEndpoint from, ItemEndpoint to) {
        List<InventoryMoveItemEvent> seen = record(InventoryMoveItemEvent.class);
        bridge.inventoryHooks.move.fire(move(from, to, new AtomicInteger()));
        return seen.get(seen.size() - 1);
    }

    @Test
    void aHopperEndHasAHopperHolderAndTheHopperType() {
        Box hopper = place(1, "minecraft:hopper[facing=down,enabled=true]", 5);
        Box chest = place(3, "minecraft:chest[facing=north,type=single,waterlogged=false]", 27);

        InventoryMoveItemEvent event = fire(end(1, hopper), end(3, chest));

        assertThat(event.getEventName()).isEqualTo("InventoryMoveItemEvent");
        assertThat(event.getSource().getHolder(false)).isInstanceOf(Hopper.class);
        assertThat(event.getSource().getHolder()).isInstanceOf(Hopper.class);
        assertThat(event.getSource().getType()).isEqualTo(InventoryType.HOPPER);
        assertThat(event.getSource().getLocation().getBlockX()).isEqualTo(1);
        assertThat(event.getInitiator()).isEqualTo(event.getSource());
        InventoryHolder target = event.getDestination().getHolder(false);
        assertThat(target).isInstanceOf(Chest.class);
        assertThat(((BlockState) target).getBlock().getX()).isEqualTo(3);
        assertThat(((BlockState) target).isPlaced()).isTrue();
        Hopper state = (Hopper) event.getSource().getHolder(false);
        assertThat(state.getInventory().getType()).isEqualTo(InventoryType.HOPPER);
        assertThat(state.getInventory().getHolder()).isSameAs(state);
    }

    @Test
    void aChestAlreadyOpenedByAPlayerStillHasItsHolder() {
        Box hopper = place(5, "minecraft:hopper[facing=down,enabled=true]", 5);
        Box chest = place(7, "minecraft:chest[facing=north,type=single,waterlogged=false]", 27);
        // The wrapper an open event caches for this container has no holder.
        assertThat(((ErisServer) Bukkit.getServer()).objects().inventory(chest).getHolder())
                .isNull();

        InventoryMoveItemEvent event = fire(end(7, chest), end(5, hopper));

        assertThat(event.getSource().getHolder(false)).isInstanceOf(Chest.class);
    }

    @Test
    void aDoubleChestHasAHolderWithBothHalves() {
        Box first = place(10, "minecraft:chest[facing=north,type=right,waterlogged=false]", 27);
        place(9, "minecraft:chest[facing=north,type=left,waterlogged=false]", 27);
        Box hopper = place(12, "minecraft:hopper[facing=down,enabled=true]", 5);

        InventoryMoveItemEvent event = fire(end(10, first), end(12, hopper));

        assertThat(event.getSource().getHolder(false)).isInstanceOf(DoubleChest.class);
        DoubleChest both = (DoubleChest) event.getSource().getHolder(false);
        // The type=right block is the left side; each half is a Chest of its own block.
        assertThat(((Chest) both.getLeftSide()).getBlock().getX()).isEqualTo(10);
        assertThat(((Chest) both.getRightSide()).getBlock().getX()).isEqualTo(9);
        assertThat(both.getLocation().getX()).isEqualTo(9.5);
        assertThat(both.getLocation().getX()).isEqualTo(9.5);
    }

    @Test
    void aBarrelAndAModMachineAreBlockStatesThatHoldTheirInventory() {
        Box barrel = place(14, "minecraft:barrel", 27);
        place(16, "create:depot", -1);

        InventoryMoveItemEvent event = fire(end(14, barrel), end(16, null));

        InventoryHolder source = event.getSource().getHolder(false);
        assertThat(source).isInstanceOf(BlockState.class);
        assertThat(source.getInventory().getSize()).isEqualTo(27);
        assertThat(event.getSource().getType()).isEqualTo(InventoryType.BARREL);
        assertThat(source.getInventory().getType()).isEqualTo(InventoryType.BARREL);
        InventoryHolder machine = event.getDestination().getHolder(false);
        assertThat(machine).isInstanceOf(BlockState.class);
        assertThat(((BlockState) machine).getBlock().getX()).isEqualTo(16);
        assertThat(((BlockState) machine).isPlaced()).isTrue();
        assertThat(event.getDestination().getSize()).isZero();
        assertThat(event.getDestination().getLocation().getBlockX()).isEqualTo(16);
        assertThat(event.getDestination().isEmpty()).isTrue();
    }

    @Test
    void containerMinecartsAreEntityHolders() {
        Box cargo = new Box(bridge, 5);
        Box cargo2 = new Box(bridge, 27);
        var at = new LocationRecord(WORLD, 1, 70, 1, 0, 0);
        var hopperCart = new FakeWorlds.FakeEntity(bridge, "minecraft:hopper_minecart", at);
        var chestCart = new FakeWorlds.FakeEntity(bridge, "minecraft:chest_minecart", at);

        InventoryMoveItemEvent event =
                fire(
                        new ItemEndpoint.Entity(chestCart, Optional.of(cargo2)),
                        new ItemEndpoint.Entity(hopperCart, Optional.of(cargo)));

        assertThat(event.getSource().getHolder(false)).isInstanceOf(StorageMinecart.class);
        InventoryHolder cart = event.getDestination().getHolder(false);
        assertThat(cart).isInstanceOf(HopperMinecart.class);
        assertThat(cart).isInstanceOf(org.bukkit.entity.Entity.class);
        assertThat(cart.getInventory().getSize()).isEqualTo(5);
        assertThat(event.getDestination().getType()).isEqualTo(InventoryType.HOPPER);
        assertThat(event.getSource().getType()).isEqualTo(InventoryType.CHEST);
    }

    @Test
    void theItemAndTheHolderAreBuiltOnlyWhenAsked() {
        Box hopper = place(18, "minecraft:hopper[facing=down,enabled=true]", 5);
        var world = bridge.worlds.world(WORLD);
        world.lootReads.clear();
        AtomicInteger reads = new AtomicInteger();
        List<InventoryMoveItemEvent> seen = record(InventoryMoveItemEvent.class);

        bridge.inventoryHooks.move.fire(move(end(18, hopper), end(18, hopper), reads));

        assertThat(seen).hasSize(1);
        assertThat(reads).hasValue(0);
        assertThat(world.lootReads).isEmpty();
        assertThat(seen.get(0).getItem().getType()).isEqualTo(Material.DIAMOND);
        assertThat(seen.get(0).getItem()).isSameAs(seen.get(0).getItem());
        assertThat(reads).hasValue(1);
    }

    @Test
    void readingAChestDoesNotGenerateItsLoot() {
        Box hopper = place(20, "minecraft:hopper[facing=down,enabled=true]", 5);
        Box chest = place(22, "minecraft:chest[facing=north,type=single,waterlogged=false]", 27);
        bridge.worlds
                .world(WORLD)
                .loot
                .put(FakeWorlds.FakeWorld.at(22, 70, 0), new BlockLoot("minecraft:x", 1L));

        InventoryMoveItemEvent event = fire(end(22, chest), end(20, hopper));
        var source = event.getSource();
        source.getContents();
        source.getStorageContents();
        source.firstEmpty();
        source.contains(Material.DIAMOND);
        source.containsAtLeast(new ItemStack(Material.DIAMOND), 1);
        source.first(Material.DIAMOND);
        source.all(Material.DIAMOND);
        source.getHolder(false);

        assertThat(chest.rolls).hasValue(0);
    }

    @Test
    void aCancelledMoveAndPickupReachThePayload() {
        Box hopper = place(24, "minecraft:hopper[facing=down,enabled=true]", 5);
        on(InventoryMoveItemEvent.class, e -> e.setCancelled(true));
        on(InventoryPickupItemEvent.class, e -> e.setCancelled(true));
        InventoryMove move = move(end(24, hopper), end(24, hopper), new AtomicInteger());
        InventoryPickup pickup =
                new InventoryPickup(
                        end(24, hopper),
                        new FakeItems.FakeItemEntity(
                                bridge, ItemSnapshot.of("minecraft:diamond", 2)));

        bridge.inventoryHooks.move.fire(move);
        bridge.inventoryHooks.pickupItem.fire(pickup);

        assertThat(move.cancelled()).isTrue();
        assertThat(pickup.cancelled()).isTrue();
    }

    @Test
    void aPickupCarriesTheHopperAndTheItemWithItsMetadata() {
        Box hopper = place(26, "minecraft:hopper[facing=down,enabled=true]", 5);
        var item = new FakeItems.FakeItemEntity(bridge, ItemSnapshot.of("minecraft:diamond", 2));
        ((ErisServer) Bukkit.getServer())
                .objects()
                .itemEntity(item)
                .setMetadata(
                        "GP_ITEMOWNER",
                        new org.bukkit.metadata.FixedMetadataValue(plugin, "owner"));
        List<InventoryPickupItemEvent> seen = record(InventoryPickupItemEvent.class);

        bridge.inventoryHooks.pickupItem.fire(new InventoryPickup(end(26, hopper), item));

        InventoryPickupItemEvent event = seen.get(0);
        // GriefPrevention returns at once unless the type is HOPPER.
        assertThat(event.getInventory().getType()).isEqualTo(InventoryType.HOPPER);
        assertThat(event.getInventory().getHolder()).isInstanceOf(Hopper.class);
        assertThat(event.getItem().getItemStack().getAmount()).isEqualTo(2);
        assertThat(event.getItem().getMetadata("GP_ITEMOWNER"))
                .extracting(org.bukkit.metadata.MetadataValue::asString)
                .containsExactly("owner");
    }

    /** A minecart that counts how often its identity is asked: building its inventory does. */
    private static final class CountedCart extends FakeWorlds.FakeEntity {
        final AtomicInteger asked = new AtomicInteger();
        volatile int entityId;

        CountedCart(FakeBridge game, String type, java.util.UUID uuid, int entityId) {
            super(type, uuid, new LocationRecord(WORLD, 1, 70, 1, 0, 0));
            this.game = game;
            this.entityId = entityId;
        }

        @Override
        public java.util.UUID uuid() {
            asked.incrementAndGet();
            return super.uuid();
        }

        @Override
        public int entityId() {
            return entityId;
        }
    }

    private CountedCart cart(String type) {
        return new CountedCart(bridge, type, java.util.UUID.randomUUID(), 100);
    }

    @Test
    void aMinecartGivesNoInventoryOfAReplacedOrGoneEntity() {
        for (String type : new String[] {"minecraft:hopper_minecart", "minecraft:chest_minecart"}) {
            CountedCart cart = cart(type);
            Box before = new Box(bridge, 5);
            before.set(0, ItemSnapshot.of("minecraft:diamond", 1));
            var end = new ItemEndpoint.Entity(cart, Optional.of(before));
            InventoryHolder holder = fire(end, end).getSource().getHolder(false);
            assertThat(holder.getInventory().getItem(0)).isNotNull();

            // A chunk reload or a dimension change: the same UUID, another game entity.
            cart.entityId = 101;
            assertThatThrownBy(holder::getInventory)
                    .isInstanceOf(UnsupportedOperationException.class);

            Box after = new Box(bridge, 7);
            var again = new ItemEndpoint.Entity(cart, Optional.of(after));
            assertThat(fire(again, again).getSource().getHolder(false)).isSameAs(holder);
            assertThat(holder.getInventory().getSize()).isEqualTo(7);

            // Unloaded and not back: the bridge still answers the last id.
            cart.alive = false;
            assertThatThrownBy(holder::getInventory)
                    .isInstanceOf(UnsupportedOperationException.class);
        }
    }

    @Test
    void aLateReadOfAnOldTransferDoesNotBringTheOldContainerBack() {
        for (String type : new String[] {"minecraft:hopper_minecart", "minecraft:chest_minecart"}) {
            CountedCart cart = cart(type);
            var old = new ItemEndpoint.Entity(cart, Optional.of(new Box(bridge, 5)));
            // Kept by a plugin; one holder never read, the other read once before the reload.
            InventoryMoveItemEvent unread = fire(old, old);
            InventoryMoveItemEvent read = fire(old, old);
            var inventory = read.getSource();
            InventoryHolder holder = inventory.getHolder(false);

            cart.entityId = 101;
            assertThat(unread.getSource().getHolder(false)).isSameAs(holder);
            assertThatThrownBy(holder::getInventory)
                    .isInstanceOf(UnsupportedOperationException.class);
            assertThat(inventory.getHolder(false)).isSameAs(holder);
            assertThatThrownBy(holder::getInventory)
                    .isInstanceOf(UnsupportedOperationException.class);

            var now = new ItemEndpoint.Entity(cart, Optional.of(new Box(bridge, 7)));
            assertThat(fire(now, now).getSource().getHolder(false)).isSameAs(holder);
            unread.getDestination().getHolder(false);
            inventory.getHolder(false);
            assertThat(holder.getInventory().getSize()).isEqualTo(7);
        }
    }

    @Test
    void theInventoriesAreBuiltOnceAndTheInitiatorIsOneOfThem() {
        Box hopper = place(30, "minecraft:hopper[facing=down,enabled=true]", 5);
        Box chest = place(32, "minecraft:chest[facing=north,type=single,waterlogged=false]", 27);
        for (boolean push : new boolean[] {true, false}) {
            List<InventoryMoveItemEvent> seen = record(InventoryMoveItemEvent.class);
            bridge.inventoryHooks.move.fire(
                    new InventoryMove(
                            end(30, hopper),
                            end(32, chest),
                            push,
                            () -> ItemSnapshot.of("minecraft:diamond", 1)));
            InventoryMoveItemEvent event = seen.get(0);

            var initiator = event.getInitiator(); // asked before the two ends
            assertThat(event.getSource()).isSameAs(event.getSource());
            assertThat(event.getDestination()).isSameAs(event.getDestination());
            assertThat(initiator).isSameAs(push ? event.getSource() : event.getDestination());
            assertThat(event.getSource().getLocation().getBlockX()).isEqualTo(30);
            assertThat(event.getDestination().getLocation().getBlockX()).isEqualTo(32);
            generation++; // the next round records on its own
        }
    }

    @Test
    void anEmptyListenerBuildsNoInventoryAndALateReadStillWorks() {
        CountedCart from = cart("minecraft:chest_minecart");
        CountedCart to = cart("minecraft:hopper_minecart");
        List<InventoryMoveItemEvent> kept = record(InventoryMoveItemEvent.class);

        // No container: building an inventory asks the entity who it is.
        bridge.inventoryHooks.move.fire(
                move(
                        new ItemEndpoint.Entity(from, Optional.empty()),
                        new ItemEndpoint.Entity(to, Optional.empty()),
                        new AtomicInteger()));

        assertThat(from.asked).hasValue(0);
        assertThat(to.asked).hasValue(0);
        InventoryMoveItemEvent event = kept.get(0);
        assertThat(event.getSource().getType()).isEqualTo(InventoryType.CHEST);
        assertThat(event.getDestination().getType()).isEqualTo(InventoryType.HOPPER);
        assertThat(event.getInitiator()).isSameAs(event.getSource());
        assertThat(event.getItem().getType()).isEqualTo(Material.DIAMOND);
        assertThat(from.asked).hasValueGreaterThan(0);
    }

    @Test
    void anotherListenerReadsFirstAfterAReplacedItemAndACancel() {
        Box hopper = place(34, "minecraft:hopper[facing=down,enabled=true]", 5);
        on(
                InventoryMoveItemEvent.class,
                e -> {
                    e.setItem(new ItemStack(Material.DIAMOND, 3));
                    e.setCancelled(true);
                });
        List<Object> read = new ArrayList<>();
        on(
                InventoryMoveItemEvent.class,
                e -> {
                    read.add(e.getInitiator().getType());
                    read.add(e.getSource().getHolder(false) instanceof Hopper);
                    read.add(e.getDestination().getType());
                    read.add(e.getItem().getAmount());
                });
        InventoryMove move = move(end(34, hopper), end(34, hopper), new AtomicInteger());

        bridge.inventoryHooks.move.fire(move);

        assertThat(read).containsExactly(InventoryType.HOPPER, true, InventoryType.HOPPER, 3);
        assertThat(move.cancelled()).isTrue();
    }

    @Test
    void theBlocksPaperTypesKeepTheirType() {
        String[] blocks = {"jukebox", "decorated_pot", "chiseled_bookshelf", "lectern"};
        for (int i = 0; i < blocks.length; i++) {
            Box box = place(40 + 2 * i, "minecraft:" + blocks[i], 1);
            assertThat(fire(end(40 + 2 * i, box), end(40 + 2 * i, box)).getSource().getType())
                    .isEqualTo(InventoryType.valueOf(blocks[i].toUpperCase(java.util.Locale.ROOT)));
        }
    }
}
