// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityHooks;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.ItemDespawn;
import dev.brms.eris.bridge.ItemMerge;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModEntities;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.item.ItemExpireEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The item entity hooks of ADR-044 (sections 1 to 3): spawn, travel, merge and despawn. Hooks are
 * global, so every listener looks only at the entities of its own test.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class ItemHookGameTests {

    private static final String BATCH = "eris_items";

    private ItemHookGameTests() {}

    // --- fixture -----------------------------------------------------------------------------

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static EntityHooks hooks(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge.entityHooks();
    }

    private static Vec3 spot(GameTestHelper helper) {
        return Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 3, 2)));
    }

    /** An item entity that stays where it is, not yet in the world. */
    private static ItemEntity still(ServerLevel level, Vec3 at, ItemStack stack) {
        ItemEntity entity = new ItemEntity(level, at.x, at.y, at.z, stack, 0, 0, 0);
        entity.setNoGravity(true);
        return entity;
    }

    private static ItemEntity item(GameTestHelper helper, int count) {
        ItemEntity entity =
                still(helper.getLevel(), spot(helper), new ItemStack(Items.DIAMOND, count));
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    /**
     * A stack no other equals, so that nothing left in the reused GameTest world can absorb it on
     * arrival.
     */
    private static ItemEntity traveller(GameTestHelper helper) {
        ItemStack stack = new ItemStack(Items.DIAMOND, 3);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(UUID.randomUUID().toString()));
        ItemEntity entity = still(helper.getLevel(), spot(helper), stack);
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    /** The diamonds lying around the test's spot. */
    private static int diamonds(GameTestHelper helper) {
        return helper
                .getLevel()
                .getEntitiesOfClass(
                        ItemEntity.class, new AABB(spot(helper), spot(helper)).inflate(1))
                .stream()
                .filter(e -> e.getItem().is(Items.DIAMOND))
                .mapToInt(e -> e.getItem().getCount())
                .sum();
    }

    private static List<EntitySpawn> spawnsNear(GameTestHelper helper, List<EntitySpawn> seen) {
        Vec3 at = spot(helper);
        return seen.stream()
                .filter(e -> {
                    var where = e.entity().location();
                    return Math.abs(where.x() - at.x) < 2
                            && Math.abs(where.y() - at.y) < 2
                            && Math.abs(where.z() - at.z) < 2;
                })
                .toList();
    }

    private static void tryToMerge(ItemEntity from, ItemEntity other) {
        try {
            Method method = ItemEntity.class.getDeclaredMethod("tryToMerge", ItemEntity.class);
            method.setAccessible(true);
            method.invoke(from, other);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Field ageField() {
        try {
            Field field = ItemEntity.class.getDeclaredField("age");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void age(ItemEntity entity, int age) {
        try {
            ageField().setInt(entity, age);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int age(ItemEntity entity) {
        try {
            return ageField().getInt(entity);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A mod's own item entity type, as far as {@code instanceof} and the class check can tell. */
    private static final class ModItemEntity extends ItemEntity {
        ModItemEntity(Level level, Vec3 at, ItemStack stack) {
            super(level, at.x, at.y, at.z, stack, 0, 0, 0);
            setNoGravity(true);
        }
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void itemMixinsAreApplied(GameTestHelper helper) {
        require(helper, MixinAudit.isApplied("ItemEntityMixin"), "ItemEntityMixin");
        require(helper, MixinAudit.isApplied("ServerLevelTravelMixin"), "ServerLevelTravelMixin");
        helper.succeed();
    }

    // --- spawn -------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void itemAndModItemSpawnOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<EntitySpawn> seen = new ArrayList<>();
        try (var subscription = hooks(helper).spawn().subscribe(seen::add, () -> true)) {
            ItemEntity plain = still(level, spot(helper), new ItemStack(Items.DIAMOND));
            ItemEntity modded =
                    new ModItemEntity(level, spot(helper), new ItemStack(Items.EMERALD));
            level.addFreshEntity(plain);
            level.addFreshEntity(modded);
            List<EntitySpawn> mine = spawnsNear(helper, seen);
            require(helper, mine.size() == 2, "expected two events, got " + mine.size());
            for (EntitySpawn event : mine) {
                require(helper, event.item(), "item() was false");
                require(helper, !event.vetoed() && !event.cancelled(), "cancelled or vetoed");
                require(helper, !event.loadedFromDisk(), "loadedFromDisk");
            }
            require(helper, mine.get(0).entity().uuid().equals(plain.getUUID()), "plain uuid");
            require(helper, mine.get(1).entity().uuid().equals(modded.getUUID()), "modded uuid");
            plain.discard();
            modded.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void itemWithItsOwnEntitySpawnsOnceAsTheReplacement(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<EntitySpawn> seen = new ArrayList<>();
        // Wants cancelled events: the replaced object must not be delivered even then.
        Subscription subscription = hooks(helper).spawn().subscribe(seen::add, () -> true);
        ItemEntity original =
                still(level, spot(helper), new ItemStack(TestModEntities.OWN_ENTITY_ITEM));
        boolean added = level.addFreshEntity(original);
        require(helper, !added && original.isRemoved(), "NeoForge did not replace the item");
        helper.runAfterDelay(
                5,
                () -> {
                    subscription.close();
                    List<EntitySpawn> mine = spawnsNear(helper, seen);
                    require(helper, mine.size() == 1, "expected one event, got " + mine.size());
                    EntitySpawn event = mine.get(0);
                    require(
                            helper,
                            event.item() && !event.vetoed() && !event.cancelled(),
                            "wrong event");
                    Entity inWorld = level.getEntity(event.entity().uuid());
                    require(
                            helper,
                            inWorld instanceof TestModEntities.OwnItemEntity,
                            "the event's entity is not the replacement in the world: " + inWorld);
                    inWorld.discard();
                    helper.succeed();
                });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void loadedAndEmptyItemsGiveNoEvent(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<EntitySpawn> seen = new ArrayList<>();
        try (var subscription = hooks(helper).spawn().subscribe(seen::add, () -> true)) {
            ItemEntity loaded = still(level, spot(helper), new ItemStack(Items.DIAMOND));
            NeoForge.EVENT_BUS.post(new EntityJoinLevelEvent(loaded, level, true));
            Pig pig = EntityType.PIG.create(level);
            pig.setPos(spot(helper));
            NeoForge.EVENT_BUS.post(new EntityJoinLevelEvent(pig, level, true));
            ItemEntity empty = still(level, spot(helper), ItemStack.EMPTY);
            level.addFreshEntity(empty);
            require(helper, spawnsNear(helper, seen).isEmpty(), "got " + seen.size());
            empty.discard();
        }
        helper.succeed();
    }

    // --- travel ------------------------------------------------------------------------------

    /** Air around {@code there} with a floor below: raw nether terrain may hold lava. */
    private static void clearing(ServerLevel level, Vec3 there) {
        BlockPos centre = BlockPos.containing(there);
        for (BlockPos pos :
                BlockPos.betweenClosed(centre.offset(-2, -1, -2), centre.offset(2, 3, 2))) {
            level.setBlock(
                    pos,
                    pos.getY() < centre.getY()
                            ? Blocks.STONE.defaultBlockState()
                            : Blocks.AIR.defaultBlockState(),
                    2);
        }
    }

    /**
     * Runs {@code body} once {@code there} is loaded and ticking entities in {@code level}, with
     * air around it. An entity added before that cannot be looked up, and the time it takes is not
     * fixed.
     *
     * <p>The GameTest server sprints through its ticks, so a tick limit alone runs out in about a
     * second while a new world still generates the chunk. The chunk is generated here first, and
     * each tick that still has to wait then lasts a real tick: the limit of the test means at least
     * a minute of real time.
     */
    private static void whenLoaded(
            GameTestHelper helper, ServerLevel level, Vec3 there, Runnable body) {
        BlockPos centre = BlockPos.containing(there);
        ChunkPos chunk = new ChunkPos(centre);
        // Off first: a run that failed leaves the chunk forced in the saved world, and forcing a
        // forced chunk adds no ticket.
        level.setChunkForced(chunk.x, chunk.z, false);
        level.setChunkForced(chunk.x, chunk.z, true);
        level.getChunk(chunk.x, chunk.z); // blocks until generated
        helper.startSequence()
                .thenWaitUntil(() -> {
                    boolean loaded =
                            level.areEntitiesLoaded(chunk.toLong())
                                    && level.isPositionEntityTicking(centre);
                    if (!loaded) {
                        long next = System.nanoTime() + 50_000_000L;
                        // Runs the queued server and chunk tasks while it waits.
                        level.getServer().managedBlock(() -> System.nanoTime() >= next);
                    }
                    helper.assertTrue(loaded, "the destination is not loaded");
                })
                .thenExecute(() -> {
                    clearing(level, there);
                    body.run();
                });
    }

    /**
     * A pig and an item change dimension, through {@code changeDimension} (portals) and {@code
     * teleportTo} (commands), with a listener that cancels every spawn: no event, and all four
     * arrive.
     */
    @GameTest(template = "empty", batch = BATCH + "_travel", timeoutTicks = 1200)
    public static void travellersAreNoSpawnAndSurviveACancel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerLevel nether = level.getServer().getLevel(Level.NETHER);
        Vec3 there = new Vec3(8.5, 100, 8.5);
        ChunkPos chunk = new ChunkPos(BlockPos.containing(there));
        whenLoaded(
                helper,
                nether,
                there,
                () -> {
                    List<Entity> travellers = new ArrayList<>();
                    for (int i = 0; i < 2; i++) {
                        Pig pig = EntityType.PIG.create(level);
                        pig.setPos(spot(helper));
                        level.addFreshEntity(pig);
                        travellers.add(pig);
                        ItemEntity item = traveller(helper);
                        travellers.add(item);
                    }
                    List<UUID> ids = travellers.stream().map(Entity::getUUID).toList();
                    List<EntitySpawn> seen = new ArrayList<>();
                    Consumer<EntitySpawn> cancelAll =
                            event -> {
                                seen.add(event);
                                event.cancelled(true);
                            };
                    try (var subscription =
                            hooks(helper).spawn().subscribe(cancelAll, () -> true)) {
                        for (int i = 0; i < 2; i++) {
                            travellers
                                    .get(i)
                                    .changeDimension(
                                            new DimensionTransition(
                                                    nether,
                                                    there,
                                                    Vec3.ZERO,
                                                    0,
                                                    0,
                                                    DimensionTransition.DO_NOTHING));
                        }
                        for (int i = 2; i < 4; i++) {
                            travellers
                                    .get(i)
                                    .teleportTo(nether, there.x, there.y, there.z, Set.of(), 0, 0);
                        }
                    }
                    require(
                            helper,
                            seen.isEmpty(),
                            "a traveller gave " + seen.size() + " spawn events");
                    helper.runAfterDelay(
                            5,
                            () -> {
                                for (UUID id : ids) {
                                    Entity arrived = nether.getEntity(id);
                                    require(
                                            helper,
                                            arrived != null,
                                            "a traveller was destroyed: "
                                                    + travellers.get(ids.indexOf(id)));
                                    arrived.discard();
                                }
                                nether.setChunkForced(chunk.x, chunk.z, false);
                                helper.succeed();
                            });
                });
    }

    /** The note is used up: a mod that spawns something from its own join listener sees events. */
    @GameTest(template = "empty", batch = BATCH + "_travel_nested", timeoutTicks = 1200)
    public static void aSpawnDuringATravelJoinStillFires(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerLevel nether = level.getServer().getLevel(Level.NETHER);
        Vec3 there = new Vec3(40.5, 100, 8.5);
        ChunkPos chunk = new ChunkPos(BlockPos.containing(there));
        whenLoaded(
                helper,
                nether,
                there,
                () -> {
                    ItemEntity traveller = traveller(helper);
                    UUID id = traveller.getUUID();
                    ItemEntity extra = still(level, spot(helper), new ItemStack(Items.EMERALD));
                    Entity[] joined = new Entity[1];
                    Consumer<EntityJoinLevelEvent> mod =
                            event -> {
                                if (event.getEntity().getUUID().equals(id)
                                        && event.getLevel() == nether) {
                                    joined[0] = event.getEntity();
                                    level.addFreshEntity(extra);
                                }
                            };
                    List<UUID> seen = new ArrayList<>();
                    NeoForge.EVENT_BUS.addListener(
                            EventPriority.NORMAL, false, EntityJoinLevelEvent.class, mod);
                    try (var subscription =
                            hooks(helper).spawn().subscribe(e -> seen.add(e.entity().uuid()))) {
                        traveller.teleportTo(nether, there.x, there.y, there.z, Set.of(), 0, 0);
                    } finally {
                        NeoForge.EVENT_BUS.unregister(mod);
                    }
                    require(
                            helper,
                            seen.contains(extra.getUUID()),
                            "the spawned item gave no event");
                    require(helper, !seen.contains(id), "the traveller gave an event");
                    helper.runAfterDelay(
                            5,
                            () -> {
                                Entity arrived = nether.getEntity(id);
                                require(
                                        helper,
                                        arrived != null,
                                        "the traveller was lost: "
                                                + joined[0]
                                                + " loaded="
                                                + nether.areEntitiesLoaded(chunk.toLong())
                                                + " ticking="
                                                + nether.isPositionEntityTicking(
                                                        BlockPos.containing(there)));
                                arrived.discard();
                                extra.discard();
                                nether.setChunkForced(chunk.x, chunk.z, false);
                                helper.succeed();
                            });
                });
    }

    // --- merge -------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void refusedMergeKeepsBothAndNamesThem(GameTestHelper helper) {
        ItemEntity small = item(helper, 5);
        ItemEntity big = item(helper, 10);
        List<ItemMerge> seen = new ArrayList<>();
        Consumer<ItemMerge> refuse =
                event -> {
                    if (event.item().uuid().equals(small.getUUID())
                            || event.item().uuid().equals(big.getUUID())) {
                        seen.add(event);
                        event.cancelled(true);
                    }
                };
        try (var subscription = hooks(helper).itemMerge().subscribe(refuse)) {
            // Both call sites of the game: the other one is smaller, or not.
            tryToMerge(small, big);
            tryToMerge(big, small);
        }
        require(helper, seen.size() == 2, "expected two questions, got " + seen.size());
        for (ItemMerge event : seen) {
            require(helper, event.item().uuid().equals(small.getUUID()), "item() is not the small");
            require(helper, event.target().uuid().equals(big.getUUID()), "target() is not the big");
        }
        require(helper, small.isAlive() && big.isAlive(), "an item disappeared");
        require(helper, small.getItem().getCount() == 5, "small " + small.getItem().getCount());
        require(helper, big.getItem().getCount() == 10, "big " + big.getItem().getCount());
        small.discard();
        big.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void allowedMergeIsVanilla(GameTestHelper helper) {
        ItemEntity small = item(helper, 5);
        ItemEntity big = item(helper, 10);
        try (var subscription = hooks(helper).itemMerge().subscribe(e -> {})) {
            tryToMerge(small, big);
        }
        require(helper, small.isRemoved(), "the small item stayed");
        require(helper, big.getItem().getCount() == 15, "big " + big.getItem().getCount());
        big.discard();
        helper.succeed();
    }

    /**
     * A listener that removes one side, or changes either stack, loses no item: the diamonds after
     * the question are exactly those the listener itself left.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void meddlingMergeListenersLoseNothing(GameTestHelper helper) {
        record Meddle(
                String name,
                java.util.function.BiConsumer<ItemEntity, ItemEntity> act,
                int expected) {}
        List<Meddle> cases =
                List.of(
                        new Meddle("removes the target", (item, target) -> target.discard(), 5),
                        new Meddle("removes the item", (item, target) -> item.discard(), 10),
                        new Meddle(
                                "replaces the target stack",
                                (item, target) -> target.setItem(new ItemStack(Items.DIAMOND, 1)),
                                6),
                        new Meddle(
                                "replaces the item stack",
                                (item, target) -> item.setItem(new ItemStack(Items.DIAMOND, 2)),
                                12),
                        new Meddle(
                                "empties the target stack in place",
                                (item, target) -> target.getItem().setCount(0),
                                5),
                        new Meddle(
                                "grows the target stack in place",
                                (item, target) -> target.getItem().setCount(64),
                                69));
        for (Meddle meddle : cases) {
            ItemEntity small = item(helper, 5);
            ItemEntity big = item(helper, 10);
            Consumer<ItemMerge> listener =
                    event -> {
                        if (event.item().uuid().equals(small.getUUID())) {
                            meddle.act().accept(small, big);
                        }
                    };
            try (var subscription = hooks(helper).itemMerge().subscribe(listener)) {
                tryToMerge(small, big);
            }
            int left = diamonds(helper);
            require(
                    helper,
                    left == meddle.expected(),
                    meddle.name() + ": " + left + " diamonds, expected " + meddle.expected());
            small.discard();
            big.discard();
        }
        helper.succeed();
    }

    /** The game's own search, on its own ticks: a refused pair stays and is asked again. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    public static void refusedMergeIsAskedAgain(GameTestHelper helper) {
        ItemEntity first = item(helper, 1);
        ItemEntity second = item(helper, 1);
        List<ItemMerge> seen = new ArrayList<>();
        boolean[] refuse = {true};
        Subscription subscription =
                hooks(helper)
                        .itemMerge()
                        .subscribe(event -> {
                            UUID uuid = event.item().uuid();
                            if (uuid.equals(first.getUUID()) || uuid.equals(second.getUUID())) {
                                seen.add(event);
                                event.cancelled(refuse[0]);
                            }
                        });
        helper.runAfterDelay(
                90,
                () -> {
                    require(helper, seen.size() >= 2, "asked " + seen.size() + " times");
                    require(helper, first.isAlive() && second.isAlive(), "a refused pair merged");
                    refuse[0] = false;
                    helper.runAfterDelay(
                            90,
                            () -> {
                                subscription.close();
                                require(
                                        helper,
                                        first.isRemoved() != second.isRemoved(),
                                        "the pair did not merge");
                                require(
                                        helper,
                                        diamonds(helper) == 2,
                                        "diamonds " + diamonds(helper));
                                first.discard();
                                second.discard();
                                helper.succeed();
                            });
                });
    }

    // --- despawn -----------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH)
    public static void tenRefusedDespawnsInARowKeepTheItem(GameTestHelper helper) {
        ItemEntity entity = item(helper, 4);
        int lifespan = entity.lifespan;
        List<ItemDespawn> seen = new ArrayList<>();
        boolean[] refuse = {true};
        Consumer<ItemDespawn> listener =
                event -> {
                    if (event.item().uuid().equals(entity.getUUID())) {
                        seen.add(event);
                        event.cancelled(refuse[0]);
                    }
                };
        try (var subscription = hooks(helper).itemDespawn().subscribe(listener)) {
            for (int i = 1; i <= 10; i++) {
                age(entity, lifespan - 1);
                entity.tick();
                require(helper, seen.size() == i, "round " + i + ": " + seen.size() + " events");
                require(helper, entity.isAlive(), "round " + i + ": despawned");
                require(helper, age(entity) == 0, "round " + i + ": age " + age(entity));
                require(helper, entity.lifespan == lifespan, "lifespan " + entity.lifespan);
            }
            // A lifespan below 1: the restarted age must still be below it.
            entity.lifespan = 0;
            entity.tick();
            require(
                    helper,
                    entity.isAlive() && entity.lifespan == 1,
                    "lifespan " + entity.lifespan);
            refuse[0] = false;
            entity.lifespan = lifespan;
            age(entity, lifespan - 1);
            entity.tick();
            require(helper, entity.isRemoved(), "an allowed despawn did not happen");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void itemAModKeepsFiresNothing(GameTestHelper helper) {
        ItemEntity entity = item(helper, 1);
        int lifespan = entity.lifespan;
        List<ItemDespawn> seen = new ArrayList<>();
        Consumer<ItemExpireEvent> mod =
                event -> {
                    if (event.getEntity() == entity) {
                        event.addExtraLife(100);
                    }
                };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ItemExpireEvent.class, mod);
        try (var subscription =
                hooks(helper)
                        .itemDespawn()
                        .subscribe(e -> {
                            if (e.item().uuid().equals(entity.getUUID())) {
                                seen.add(e);
                            }
                        })) {
            age(entity, lifespan - 1);
            entity.tick();
        } finally {
            NeoForge.EVENT_BUS.unregister(mod);
        }
        require(helper, seen.isEmpty(), "got " + seen.size() + " events");
        require(helper, entity.isAlive(), "despawned");
        require(helper, entity.lifespan == lifespan + 100, "lifespan " + entity.lifespan);
        entity.discard();
        helper.succeed();
    }
}
