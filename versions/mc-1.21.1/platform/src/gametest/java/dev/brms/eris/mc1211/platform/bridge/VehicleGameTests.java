// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BoatBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityKind;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModEntities;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.ChestBoat;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-062 track V1a: the kinds of boats and other vehicles, {@code BoatBridge}, the inventory of a
 * container entity (items are conserved across unload, dimension change and death) and {@code
 * ItemBridge#thrownItem}.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class VehicleGameTests {

    private static final String BATCH = "vehicle";

    private VehicleGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void kindsAndAccessorsFollowTheGameClass(GameTestHelper helper) {
        accessors(helper, EntityType.BOAT, EntityKind.BOAT, true, false);
        accessors(helper, EntityType.CHEST_BOAT, EntityKind.CHEST_BOAT, true, true);
        accessors(helper, TestModEntities.SKIFF, EntityKind.BOAT, true, false);
        accessors(helper, TestModEntities.BARGE, EntityKind.CHEST_BOAT, true, true);
        accessors(helper, TestModEntities.CARPET, EntityKind.VEHICLE, false, false);
        accessors(helper, EntityType.MINECART, EntityKind.MINECART, false, false);
        accessors(helper, EntityType.CHEST_MINECART, EntityKind.MINECART, false, true);
        accessors(helper, EntityType.HOPPER_MINECART, EntityKind.MINECART, false, true);
        accessors(helper, TestModEntities.WAGON, EntityKind.MINECART, false, false);
        accessors(helper, TestModEntities.FREIGHT_WAGON, EntityKind.MINECART, false, true);
        accessors(helper, EntityType.PIG, EntityKind.OTHER, false, false);
        helper.succeed();
    }

    private static void accessors(
            GameTestHelper helper,
            EntityType<?> type,
            EntityKind kind,
            boolean boat,
            boolean container) {
        Entity entity = add(helper, type);
        EntityBridge wrapped = wrap(helper, entity);
        String key = wrapped.typeKey();
        require(helper, wrapped.entityKind() == kind, key + " is " + wrapped.entityKind());
        require(helper, wrapped.boat().isPresent() == boat, key + " boat");
        require(helper, wrapped.containerInventory().isPresent() == container, key + " container");
        entity.discard();
        require(helper, wrapped.boat().isPresent() == boat, key + " boat once gone");
        require(helper, wrapped.containerInventory().isPresent() == container, key + " once gone");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theBoatMembersReadAndWriteTheLiveBoat(GameTestHelper helper) {
        Boat boat = (Boat) add(helper, EntityType.BOAT);
        BoatBridge bridge = wrap(helper, boat).boat().orElseThrow();
        for (Boat.Type type : Boat.Type.values()) {
            bridge.setVariant(type.getName());
            require(helper, boat.getVariant() == type, "not set " + type);
            require(helper, bridge.variant().equals(type.getName()), "read " + bridge.variant());
        }
        bridge.setVariant("bamboo");
        require(helper, bridge.itemKey().equals("minecraft:bamboo_raft"), bridge.itemKey());
        try {
            bridge.setVariant("ebony");
            helper.fail("an unknown wood was accepted");
        } catch (IllegalArgumentException expected) {
            require(helper, boat.getVariant() == Boat.Type.BAMBOO, "changed by a bad name");
        }
        // Not ticked yet: computed from the blocks around it, in the air here.
        require(helper, bridge.status() == BoatBridge.Status.IN_AIR, "status " + bridge.status());
        boat.discard();
        require(helper, bridge.status() == BoatBridge.Status.NOT_IN_WORLD, "gone status");
        require(helper, bridge.variant().equals("oak"), "gone variant " + bridge.variant());
        require(helper, bridge.itemKey().equals("minecraft:oak_boat"), "gone item");
        bridge.setVariant("birch");
        require(helper, boat.getVariant() == Boat.Type.BAMBOO, "a gone boat was written");

        Boat skiff = (Boat) add(helper, TestModEntities.SKIFF);
        String item = wrap(helper, skiff).boat().orElseThrow().itemKey();
        require(helper, item.equals("erismod:own_entity_item"), "a mod's item: " + item);
        skiff.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theViewOfAContainerEntityIsItsOwnInventory(GameTestHelper helper) {
        ChestBoat boat = (ChestBoat) add(helper, EntityType.CHEST_BOAT);
        EntityBridge wrapped = wrap(helper, boat);
        InventoryBridge view = wrapped.containerInventory().orElseThrow();
        require(helper, view.size() == 27, "size " + view.size());
        view.set(3, ItemSnapshot.of("minecraft:diamond", 5));
        require(helper, boat.getItem(3).getCount() == 5, "not written");
        boat.setItem(4, new ItemStack(Items.EMERALD, 2));
        require(helper, view.get(4).typeKey().equals("minecraft:emerald"), "not live");
        // A menu and a hopper reach the same view.
        InventoryBridge menu = McInventory.ofContainer(bridge(helper), boat, null);
        require(helper, menu.equals(view) && view.equals(menu), "a menu's view differs");
        require(helper, menu.holderEntity().orElseThrow().equals(wrapped), "holder");
        Entity cart = add(helper, EntityType.HOPPER_MINECART);
        InventoryBridge hopper = wrap(helper, cart).containerInventory().orElseThrow();
        require(helper, hopper.size() == 5, "hopper cart size " + hopper.size());
        require(helper, !hopper.equals(view), "two entities, one view");
        cart.discard();
        boat.clearContent();
        boat.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void pendingLootIsOnlyRolledByARealRead(GameTestHelper helper) {
        ChestBoat boat = (ChestBoat) add(helper, EntityType.CHEST_BOAT);
        boat.setLootTable(BuiltInLootTables.SIMPLE_DUNGEON);
        boat.setLootTableSeed(1);
        InventoryBridge view = wrap(helper, boat).containerInventory().orElseThrow();
        require(helper, view.size() == 27, "size " + view.size());
        view.peek(0);
        require(helper, boat.getLootTable() != null, "a peek rolled the table");
        view.get(0);
        require(helper, boat.getLootTable() == null, "a read did not roll the table");
        boat.clearContent();
        boat.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anUnloadedContainerEntityKeepsItsItems(GameTestHelper helper) {
        ChestBoat boat = (ChestBoat) add(helper, EntityType.CHEST_BOAT);
        InventoryBridge view = wrap(helper, boat).containerInventory().orElseThrow();
        view.set(0, ItemSnapshot.of("minecraft:diamond", 5));
        CompoundTag saved = boat.saveWithoutId(new CompoundTag());
        boat.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        require(helper, view.size() == 0 && view.get(0).isEmpty(), "reads while unloaded");
        refused(helper, view);
        view.clear();

        ChestBoat loaded = EntityType.CHEST_BOAT.create(helper.getLevel());
        loaded.load(saved);
        helper.getLevel().addFreshEntity(loaded);
        require(helper, view.get(0).count() == 5, "not the reloaded boat: " + view.get(0));
        view.set(1, ItemSnapshot.of("minecraft:diamond", 1));
        require(helper, loaded.getItem(1).getCount() == 1, "not written to the reloaded boat");
        require(helper, boat.getItem(1).isEmpty(), "written to the unloaded object");
        require(helper, dropped(helper, Items.DIAMOND) == 0, "an unload dropped items");
        loaded.clearContent();
        loaded.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aKilledChestBoatDropsItsContentsOnce(GameTestHelper helper) {
        ChestBoat boat = (ChestBoat) add(helper, EntityType.CHEST_BOAT);
        InventoryBridge view = wrap(helper, boat).containerInventory().orElseThrow();
        view.set(0, ItemSnapshot.of("minecraft:diamond", 5));
        boat.hurt(helper.getLevel().damageSources().generic(), 100);
        require(helper, boat.isRemoved(), "not destroyed");
        require(
                helper,
                dropped(helper, Items.DIAMOND) == 5,
                "drops: " + dropped(helper, Items.DIAMOND));
        require(helper, view.size() == 0 && view.get(0).isEmpty(), "a dead boat is readable");
        refused(helper, view);
        clear(helper);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aDimensionChangeKeepsOneSetOfItems(GameTestHelper helper) {
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        BlockPos centre = helper.absolutePos(new BlockPos(1, 2, 1)).atY(100);
        ChunkPos chunk = new ChunkPos(centre);
        nether.setChunkForced(chunk.x, chunk.z, true);
        nether.getChunk(chunk.x, chunk.z);
        ChestBoat boat = (ChestBoat) add(helper, EntityType.CHEST_BOAT);
        InventoryBridge view = wrap(helper, boat).containerInventory().orElseThrow();
        view.set(0, ItemSnapshot.of("minecraft:diamond", 5));
        helper.startSequence()
                .thenWaitUntil(() -> {
                    boolean ready =
                            nether.areEntitiesLoaded(chunk.toLong())
                                    && nether.isPositionEntityTicking(centre);
                    if (!ready) {
                        long next = System.nanoTime() + 50_000_000L;
                        nether.getServer().managedBlock(() -> System.nanoTime() >= next);
                    }
                    helper.assertTrue(ready, "the destination is not loaded");
                })
                .thenExecute(() -> {
                    ChestBoat moved =
                            (ChestBoat)
                                    boat.changeDimension(
                                            new DimensionTransition(
                                                    nether,
                                                    Vec3.atBottomCenterOf(centre),
                                                    Vec3.ZERO,
                                                    0,
                                                    0,
                                                    DimensionTransition.DO_NOTHING));
                    require(helper, moved != null && moved != boat, "no new object");
                    require(helper, view.get(0).count() == 5, "view: " + view.get(0));
                    view.set(0, ItemSnapshot.of("minecraft:diamond", 2));
                    require(helper, moved.getItem(0).getCount() == 2, "not the new boat");
                    require(helper, boat.getItem(0).getCount() == 5, "the old was written");
                    require(helper, dropped(helper, Items.DIAMOND) == 0, "dropped items");
                    moved.clearContent();
                    moved.discard();
                    nether.setChunkForced(chunk.x, chunk.z, false);
                })
                .thenSucceed();
    }

    /** A menu a plugin opened on the view must not outlive the game object. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aMenuOverAContainerEntityIsInvalidOnceItIsGone(GameTestHelper helper) {
        ChestBoat boat = (ChestBoat) add(helper, EntityType.CHEST_BOAT);
        Entity cart = add(helper, EntityType.HOPPER_MINECART);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.moveTo(boat.position());
        for (Entity entity : List.of(boat, cart)) {
            McInventory view =
                    (McInventory) wrap(helper, entity).containerInventory().orElseThrow();
            AbstractContainerMenu menu =
                    McMenus.provider(view.container(), null, Component.literal("t"))
                            .createMenu(1, player.getInventory(), player);
            require(helper, menu.stillValid(player), "not valid while there: " + entity);
            entity.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            require(helper, !menu.stillValid(player), "valid once gone: " + entity);
            // The close event comes after the removal: its view keeps the menu's slot count.
            Container gone = menu.getSlot(0).container;
            require(
                    helper,
                    McInventory.ofContainer(bridge(helper), gone, null).size()
                            == gone.getContainerSize(),
                    "the closing view lost its slots: " + entity);
        }
        helper.succeed();
    }

    /** The close of an unload comes after the entity was saved: its items must not be copied. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCloseAfterAnUnloadReadsNothingAndTakesNothing(GameTestHelper helper) {
        for (EntityType<?> type :
                List.of(
                        EntityType.CHEST_BOAT,
                        EntityType.CHEST_MINECART,
                        EntityType.HOPPER_MINECART)) {
            Entity entity = add(helper, type);
            ContainerEntity container = (ContainerEntity) entity;
            container.setItem(0, new ItemStack(Items.DIAMOND, 5));
            int size = container.getContainerSize();
            ServerPlayer player = join(helper, entity.position());
            List<String> problems = new ArrayList<>();
            int[] closes = new int[1];
            try (Subscription closing =
                    bridge(helper)
                            .inventoryHooks()
                            .close()
                            .subscribe(e -> {
                                closes[0]++;
                                probe(e.top().orElseThrow(), size, problems);
                            })) {
                player.openMenu((MenuProvider) entity);
                CompoundTag saved = entity.saveWithoutId(new CompoundTag());
                entity.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                require(helper, !player.containerMenu.stillValid(player), "still valid: " + type);
                player.closeContainer();
                require(helper, count(saved) == 5, type + " saved " + count(saved));
            } finally {
                leave(helper, player);
            }
            require(helper, closes[0] == 1, type + " closes " + closes[0]);
            require(helper, problems.isEmpty(), type + ": " + problems);
            require(helper, container.countItem(Items.DIAMOND) == 5, type + ": the object changed");
            require(helper, player.getInventory().isEmpty(), type + ": the player got items");
        }
        require(helper, dropped(helper, Items.DIAMOND) == 0, "an unload dropped items");
        helper.succeed();
    }

    /**
     * A logout saves the ridden vehicle with the player: the close comes first, so what its handler
     * takes is saved in neither place twice.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCloseAtALogoutWhileRidingComesBeforeTheSave(GameTestHelper helper) {
        ChestBoat boat = (ChestBoat) add(helper, EntityType.CHEST_BOAT);
        boat.setItem(0, new ItemStack(Items.DIAMOND, 5));
        ServerPlayer player = join(helper, boat.position());
        require(helper, player.startRiding(boat, true), "not riding");
        ItemSnapshot five = bridge(helper).itemCodec().snapshot(new ItemStack(Items.DIAMOND, 5));
        int[] closes = new int[1];
        boolean[] removed = new boolean[1];
        try (Subscription closing =
                bridge(helper)
                        .inventoryHooks()
                        .close()
                        .subscribe(e -> {
                            closes[0]++;
                            removed[0] = boat.isRemoved();
                            e.player().inventory().set(0, five);
                            e.top().orElseThrow().set(0, ItemSnapshot.of("minecraft:air", 0));
                        })) {
            player.openMenu(boat);
            player.disconnect();
            leave(helper, player);
        }
        require(helper, closes[0] == 1, "closes " + closes[0]);
        require(helper, !removed[0], "the boat was removed at the close");
        require(helper, boat.countItem(Items.DIAMOND) == 0, "still in the boat");
        CompoundTag data = helper.getLevel().getServer().getPlayerList().load(player).orElseThrow();
        CompoundTag saved = data.getCompound("RootVehicle").getCompound("Entity");
        require(helper, count(saved) == 0, "still saved with the boat: " + saved);
        int held = 0;
        for (Tag item : data.getList("Inventory", Tag.TAG_COMPOUND)) {
            held += ((CompoundTag) item).getInt("count");
        }
        require(helper, held == 5, "saved with the player: " + held);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theViewOfARemovedEntityDoesNotRollItsLoot(GameTestHelper helper) {
        ChestBoat boat = (ChestBoat) add(helper, EntityType.CHEST_BOAT);
        boat.setLootTable(BuiltInLootTables.SIMPLE_DUNGEON);
        boat.setLootTableSeed(1);
        boat.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        List<String> problems = new ArrayList<>();
        probe(McInventory.ofContainer(bridge(helper), boat, null), 27, problems);
        require(helper, problems.isEmpty(), problems.toString());
        require(helper, boat.getLootTable() != null, "a removed boat rolled its table");
        helper.succeed();
    }

    /** What a plugin can do with a view of a removed entity; records what went wrong. */
    static void probe(InventoryBridge view, int size, List<String> problems) {
        if (view.size() != size) {
            problems.add("size " + view.size());
        }
        for (int slot = 0; slot < view.size(); slot++) {
            if (!view.get(slot).isEmpty()
                    || !view.peek(slot).isEmpty()
                    || view.live(slot) != null
                    || view.peekLive(slot) != null) {
                problems.add("slot " + slot + " is readable");
            }
        }
        try {
            view.set(0, ItemSnapshot.of("minecraft:emerald", 1));
            problems.add("a write was accepted");
        } catch (IllegalStateException expected) {
            // A silently dropped write would lose the item.
        }
        view.set(0, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
        view.clear();
    }

    private static int count(CompoundTag entity) {
        int count = 0;
        for (Tag item : entity.getList("Items", Tag.TAG_COMPOUND)) {
            count += ((CompoundTag) item).getInt("count");
        }
        return count;
    }

    private static ServerPlayer join(GameTestHelper helper, Vec3 at) {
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
        player.getInventory().clearContent();
        player.moveTo(at);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void aThrownItemAnswersItsStack(GameTestHelper helper) {
        ThrowableItemProjectile egg = (ThrowableItemProjectile) add(helper, EntityType.EGG);
        EntityBridge wrapped = wrap(helper, egg);
        require(helper, thrown(helper, wrapped).equals("minecraft:egg"), "an egg");
        egg.setItem(new ItemStack(Items.DIAMOND));
        require(helper, thrown(helper, wrapped).equals("minecraft:diamond"), "its stack");
        egg.setItem(ItemStack.EMPTY);
        require(helper, thrown(helper, wrapped).equals("minecraft:egg"), "an empty one");
        Entity snowball = add(helper, EntityType.SNOWBALL);
        require(
                helper,
                thrown(helper, wrap(helper, snowball)).equals("minecraft:snowball"),
                "snowball");
        Entity pig = add(helper, EntityType.PIG);
        require(
                helper,
                thrown(helper, wrap(helper, pig)).equals("none"),
                "a pig stands for no item");
        egg.discard();
        require(helper, thrown(helper, wrapped).equals("none"), "a gone egg");
        snowball.discard();
        pig.discard();
        helper.succeed();
    }

    private static String thrown(GameTestHelper helper, EntityBridge entity) {
        return bridge(helper).items().thrownItem(entity).map(ItemSnapshot::typeKey).orElse("none");
    }

    private static void refused(GameTestHelper helper, InventoryBridge view) {
        try {
            view.set(0, ItemSnapshot.of("minecraft:diamond", 1));
            helper.fail("a write into a gone entity was accepted");
        } catch (IllegalStateException expected) {
            // A silently dropped write would lose the item.
        }
    }

    private static int dropped(GameTestHelper helper, Item item) {
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, around(helper)).stream()
                .filter(entity -> entity.getItem().is(item))
                .mapToInt(entity -> entity.getItem().getCount())
                .sum();
    }

    private static void clear(GameTestHelper helper) {
        helper.getLevel()
                .getEntitiesOfClass(ItemEntity.class, around(helper))
                .forEach(Entity::discard);
    }

    private static AABB around(GameTestHelper helper) {
        return new AABB(helper.absolutePos(new BlockPos(1, 2, 1))).inflate(4);
    }

    private static Entity add(GameTestHelper helper, EntityType<?> type) {
        Entity entity = type.create(helper.getLevel());
        entity.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 4, 1))));
        entity.setNoGravity(true);
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    private static EntityBridge wrap(GameTestHelper helper, Entity entity) {
        return bridge(helper).entity(entity);
    }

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
}
