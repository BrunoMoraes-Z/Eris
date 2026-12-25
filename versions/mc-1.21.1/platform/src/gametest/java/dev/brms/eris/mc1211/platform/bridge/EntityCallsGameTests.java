// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityOrigin;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.EntityOriginData;
import dev.brms.eris.mc1211.platform.EntityPluginDataCarrier;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModEntities;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.vehicle.ChestBoat;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** ADR-051: the entity calls of the bridge that need no CraftBukkit facade. */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EntityCallsGameTests {

    private static final String BATCH = "entity_calls";
    private static final String TABLE = "minecraft:chests/simple_dungeon";
    private static final String OTHER_TABLE = "minecraft:chests/igloo_chest";
    private static final String ORIGIN = "Paper.Origin";
    private static final String ORIGIN_WORLD = "Paper.OriginWorld";

    private EntityCallsGameTests() {}

    @GameTest(template = "empty", batch = BATCH)
    public static void nearbyEntitiesByBoundingBox(GameTestHelper helper) {
        WorldBridge world = world(helper, Level.OVERWORLD);
        Vec3 at = spot(helper);
        Entity ghast = add(helper, EntityType.GHAST, at);
        ServerPlayer player = mockPlayer(helper);
        player.moveTo(at.x, at.y, at.z);
        Entity dragon = add(helper, EntityType.ENDER_DRAGON, at.add(0, 6, 0));
        try {
            // Only the edge of the 4 wide ghast: its position is outside the box.
            List<UUID> edge =
                    ids(world, at.x + 1.9, at.y, at.z - 0.5, at.x + 3, at.y + 1, at.z + 0.5);
            require(helper, edge.contains(ghast.getUUID()), "the edge of a large entity");
            require(helper, !edge.contains(player.getUUID()), "a player outside the box");

            double max = Double.MAX_VALUE;
            List<UUID> huge = ids(world, -max, -max, -max, at.x + 2, max, max);
            require(helper, huge.contains(ghast.getUUID()), "a box past every limit");
            require(helper, huge.contains(player.getUUID()), "players are included");
            require(helper, ids(world, 3e9, 0, 0, 4e9, 1, 1).isEmpty(), "a box past the X limit");

            require(helper, ((EnderDragon) dragon).getSubEntities().length > 0, "no parts");
            List<EntityBridge> around =
                    world.entitiesIntersecting(
                            new Vec3d(at.x - 12, at.y, at.z - 12),
                            new Vec3d(at.x + 12, at.y + 14, at.z + 12));
            require(
                    helper,
                    around.stream().anyMatch(e -> e.uuid().equals(dragon.getUUID())),
                    "the dragon");
            require(
                    helper,
                    around.stream().noneMatch(e -> e.nativeHandle() instanceof PartEntity<?>),
                    "dragon parts");
        } finally {
            dragon.discard();
            ghast.discard();
            remove(player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void ridingRespectsWorldsAndMods(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Entity pig = add(helper, EntityType.PIG, spot(helper));
        Entity boat = add(helper, EntityType.BOAT, spot(helper));
        EntityBridge rider = bridge.entity(pig);
        EntityBridge vehicle = bridge.entity(boat);

        EntityBridge elsewhere =
                world(helper, Level.NETHER)
                        .createEntity(at(Level.NETHER, spot(helper)), "minecraft:boat", false)
                        .orElseThrow();
        require(helper, !rider.startRiding(elsewhere, true), "rode into another world");

        Consumer<EntityMountEvent> veto =
                event -> {
                    if (event.getEntityMounting() == pig && event.isMounting()) {
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EntityMountEvent.class, veto);
        try {
            require(helper, !rider.startRiding(vehicle, true), "a mod's refusal with force");
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }

        require(helper, rider.startRiding(vehicle, false), "mount refused");
        require(helper, !rider.startRiding(vehicle, true), "mounted twice");
        rider.stopRiding();
        require(helper, pig.getVehicle() == null, "still riding");
        rider.stopRiding();

        ServerPlayer player = mockPlayer(helper);
        EntityBridge playerBridge = bridge.entity(player);
        require(helper, playerBridge.startRiding(vehicle, true), "a player as rider");
        require(helper, player.getVehicle() == boat, "the player does not ride");
        playerBridge.stopRiding();
        require(helper, player.getVehicle() == null, "the player still rides");
        remove(player);

        boat.discard();
        require(helper, !rider.startRiding(vehicle, true), "rode a removed entity");
        require(helper, !vehicle.isInWorld(), "a removed entity is in the world");
        require(helper, rider.isInWorld(), "the pig is not in the world");
        Entity raft = add(helper, EntityType.BOAT, spot(helper));
        pig.discard();
        require(helper, !rider.startRiding(bridge.entity(raft), true), "a removed rider");
        raft.discard();

        // The path of an entity loaded from disk.
        Entity stored = EntityType.PIG.create(helper.getLevel());
        stored.moveTo(spot(helper));
        helper.getLevel().addLegacyChunkEntities(java.util.stream.Stream.of(stored));
        require(helper, bridge.entity(stored).isInWorld(), "a loaded entity");
        stored.discard();
        ServerPlayer loggedIn = mockPlayer(helper);
        require(helper, bridge.entity(loggedIn).isInWorld(), "a player");
        remove(loggedIn);
        Entity dying = add(helper, EntityType.COW, spot(helper));
        ((net.minecraft.world.entity.LivingEntity) dying).setHealth(0);
        require(helper, bridge.entity(dying).isInWorld(), "dead but not removed");
        dying.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void agesOfAnimalsAndMonsters(GameTestHelper helper) {
        for (EntityType<?> type : List.of(EntityType.COW, TestModEntities.HOUND)) {
            Entity animal = add(helper, type, spot(helper));
            LivingEntityBridge bridge = (LivingEntityBridge) bridge(helper).entity(animal);
            bridge.setAge(-24000);
            require(helper, bridge.age() == -24000 && ((Mob) animal).isBaby(), "baby " + type);
            bridge.setAge(6000);
            require(helper, bridge.age() == 6000 && !((Mob) animal).isBaby(), "adult " + type);
            animal.discard();
        }
        for (EntityType<?> type :
                List.of(EntityType.ZOMBIE, EntityType.PIGLIN, EntityType.ZOGLIN)) {
            Entity monster = add(helper, type, spot(helper));
            LivingEntityBridge bridge = (LivingEntityBridge) bridge(helper).entity(monster);
            bridge.setAge(-5);
            require(helper, bridge.age() == -1 && ((Mob) monster).isBaby(), "baby " + type);
            bridge.setAge(5);
            require(helper, bridge.age() == 0 && !((Mob) monster).isBaby(), "adult " + type);
            monster.discard();
        }
        Entity stand = add(helper, EntityType.ARMOR_STAND, spot(helper));
        LivingEntityBridge bridge = (LivingEntityBridge) bridge(helper).entity(stand);
        bridge.setAge(-1);
        require(helper, bridge.age() == 0, "an armour stand has an age");
        stand.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lootTablesOfMobs(GameTestHelper helper) {
        Sheep sheep = EntityType.SHEEP.create(helper.getLevel());
        sheep.setColor(DyeColor.WHITE);
        EntityBridge bridge = bridge(helper).entity(sheep);
        String white = bridge.loot().orElseThrow().table();

        bridge.setLootSeed(7);
        require(helper, bridge.loot().orElseThrow().seed() == 7, "seed");
        sheep.setColor(DyeColor.RED);
        require(helper, !white.equals(bridge.loot().orElseThrow().table()), "the table was fixed");

        require(helper, bridge.setLootTable(TABLE), "refused");
        require(helper, TABLE.equals(bridge.loot().orElseThrow().table()), "table");
        require(helper, bridge.loot().orElseThrow().seed() == 7, "the table took the seed along");
        require(helper, bridge.setLootTable(null), "null refused");
        require(
                helper,
                sheep.getLootTable().location().toString().endsWith("sheep/red"),
                "null did not restore the type's table");
        require(
                helper,
                !sheep.saveWithoutId(new CompoundTag()).contains("DeathLootTable"),
                "saved");
        refused(helper, () -> bridge.setLootTable("Not A Key"));

        EntityBridge stand =
                bridge(helper).entity(EntityType.ARMOR_STAND.create(helper.getLevel()));
        require(helper, stand.loot().isEmpty() && !stand.setLootTable(TABLE), "an armour stand");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lootTablesOfContainerEntities(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecartChest cart = EntityType.CHEST_MINECART.create(level);
        ChestBoat boat = EntityType.CHEST_BOAT.create(level);
        MinecartChest modded = new MinecartChest(EntityType.CHEST_MINECART, level) {};
        for (Entity entity : List.of(cart, boat, modded)) {
            ContainerEntity container = (ContainerEntity) entity;
            EntityBridge bridge = bridge(helper).entity(entity);
            container.setItem(3, new ItemStack(Items.DIAMOND, 5));
            require(helper, !bridge.setLootTable(TABLE), "items would be lost: " + entity);
            require(helper, container.getLootTable() == null, "table set on a refusal");
            require(helper, container.getItemStacks().get(3).getCount() == 5, "items changed");
            require(helper, bridge.loot().isPresent(), "no loot after a refusal");
            require(helper, bridge.setLootTable(null), "null refused on a container with items");
            require(helper, container.getItemStacks().get(3).getCount() == 5, "items changed");

            container.getItemStacks().clear();
            require(helper, bridge.setLootTable(TABLE), "refused on an empty container");
            bridge.setLootSeed(11);
            require(helper, bridge.setLootTable(OTHER_TABLE), "a pending table");
            BlockLoot loot = bridge.loot().orElseThrow();
            require(helper, loot.equals(new BlockLoot(OTHER_TABLE, 11)), "loot " + loot);
            require(
                    helper,
                    container.getItemStacks().stream().allMatch(ItemStack::isEmpty),
                    "the loot was rolled");
            require(helper, bridge.setLootTable(null), "null refused");
            require(helper, bridge.loot().orElseThrow().table() == null, "still pending");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lootTablesOfBlocks(GameTestHelper helper) {
        WorldBridge world = world(helper, Level.OVERWORLD);
        BlockPos relative = new BlockPos(1, 2, 1);
        helper.setBlock(relative, Blocks.CHEST);
        BlockPos pos = helper.absolutePos(relative);
        ChestBlockEntity chest = (ChestBlockEntity) helper.getLevel().getBlockEntity(pos);
        chest.setItem(0, new ItemStack(Items.DIAMOND, 3));

        require(helper, !set(world, pos, new BlockLoot(TABLE, 1)), "items would be lost");
        require(helper, chest.getLootTable() == null, "table set on a refusal");
        require(helper, chest.getItem(0).getCount() == 3, "items changed");
        require(
                helper,
                world.blockLoot(pos.getX(), pos.getY(), pos.getZ()).isPresent(),
                "no loot after a refusal");

        chest.clearContent();
        var written = helper.getLevel().getChunkAt(pos);
        written.setUnsaved(false);
        require(helper, set(world, pos, new BlockLoot(TABLE, 1)), "refused when empty");
        require(helper, written.isUnsaved(), "the chunk is not marked for saving");
        require(helper, set(world, pos, new BlockLoot(OTHER_TABLE, 2)), "a pending table");
        BlockLoot loot = world.blockLoot(pos.getX(), pos.getY(), pos.getZ()).orElseThrow();
        require(helper, loot.equals(new BlockLoot(OTHER_TABLE, 2)), "loot " + loot);
        require(helper, set(world, pos, new BlockLoot(null, 0)), "clearing refused");
        require(helper, chest.getLootTable() == null, "still pending");
        require(helper, chest.isEmpty(), "the loot was rolled");

        refused(helper, () -> set(world, pos, new BlockLoot("Not A Key", 0)));
        helper.setBlock(relative, Blocks.STONE);
        require(helper, !set(world, pos, new BlockLoot(TABLE, 0)), "loot on stone");
        helper.setBlock(relative, Blocks.AIR);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anEntityIsCreatedAndAddedLater(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        WorldBridge world = world(helper, Level.OVERWORLD);
        LocationRecord at = at(Level.OVERWORLD, spot(helper));

        WeakReference<Object> control = dropped(world, at);
        EntityBridge skeleton = world.createEntity(at, "minecraft:skeleton", false).orElseThrow();
        WeakReference<Object> held = new WeakReference<>(skeleton.nativeHandle());
        for (int i = 0; i < 50 && control.get() != null; i++) {
            System.gc();
        }
        require(helper, control.get() == null, "the control entity was not collected");
        require(helper, held.get() != null, "the created entity was collected");
        require(helper, !skeleton.isInWorld() && skeleton.origin().isEmpty(), "in the world");
        require(
                helper,
                ((Mob) skeleton.nativeHandle()).getMainHandItem().isEmpty(),
                "finalized without finalizeSpawn");

        EntityBridge spider = world.createEntity(at, "minecraft:spider", false).orElseThrow();
        require(helper, skeleton.startRiding(spider, true), "a jockey");
        Entity rider = add(helper, EntityType.PIG, spot(helper));
        require(helper, bridge.entity(rider).startRiding(spider, true), "a rider in the world");

        List<UUID> joined = new ArrayList<>();
        Consumer<EntityJoinLevelEvent> count = event -> joined.add(event.getEntity().getUUID());
        NeoForge.EVENT_BUS.addListener(
                EventPriority.HIGHEST, false, EntityJoinLevelEvent.class, count);
        try {
            require(helper, world.addEntity(spider), "not added");
        } finally {
            NeoForge.EVENT_BUS.unregister(count);
        }
        require(helper, joined.equals(List.of(spider.uuid(), skeleton.uuid())), "" + joined);
        require(helper, spider.isInWorld() && skeleton.isInWorld(), "not in the world");
        refused(helper, () -> world.addEntity(spider));
        EntityBridge foreign = world.createEntity(at, "minecraft:pig", false).orElseThrow();
        refused(helper, () -> world(helper, Level.NETHER).addEntity(foreign));

        EntityBridge vetoed = world.createEntity(at, "minecraft:pig", true).orElseThrow();
        EntityBridge keptOut = world.createEntity(at, "minecraft:pig", false).orElseThrow();
        require(helper, keptOut.startRiding(vetoed, true), "a rider of the refused one");
        Consumer<EntityJoinLevelEvent> veto =
                event -> {
                    if (event.getEntity().getUUID().equals(vetoed.uuid())) {
                        event.setCanceled(true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, EntityJoinLevelEvent.class, veto);
        try {
            require(helper, !world.addEntity(vetoed), "a refused entity was added");
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        require(helper, !vetoed.isInWorld(), "refused but in the world");
        require(helper, vetoed.nativeHandle() != null, "a refused entity was dropped");
        require(helper, !keptOut.isInWorld(), "the rider of a refused entity was added");

        EntityBridge removed = world.createEntity(at, "minecraft:pig", false).orElseThrow();
        Entity removedRider = EntityType.PIG.create(helper.getLevel());
        require(helper, removedRider.startRiding((Entity) removed.nativeHandle(), true), "ride");
        ((Entity) removed.nativeHandle()).discard();
        require(helper, !world.addEntity(removed), "a removed entity was added");
        require(helper, !removedRider.isAddedToLevel(), "the rider of a removed one was added");

        EntityBridge mounted = world.createEntity(at, "minecraft:pig", false).orElseThrow();
        Entity late = EntityType.PIG.create(helper.getLevel());
        late.moveTo(spot(helper));
        Consumer<EntityJoinLevelEvent> mount =
                event -> {
                    if (event.getEntity().getUUID().equals(mounted.uuid())) {
                        late.startRiding(event.getEntity(), true);
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                EventPriority.NORMAL, false, EntityJoinLevelEvent.class, mount);
        try {
            require(helper, world.addEntity(mounted), "not added");
        } finally {
            NeoForge.EVENT_BUS.unregister(mount);
        }
        require(helper, late.isAddedToLevel(), "a rider mounted during the join was left out");
        late.discard();
        ((Entity) mounted.nativeHandle()).discard();

        require(
                helper,
                world.createEntity(at, "minecraft:player", true).isEmpty()
                        && world.createEntity(at, "erismod:nothing", true).isEmpty(),
                "created what cannot be summoned");
        rider.discard();
        ((Entity) skeleton.nativeHandle()).discard();
        ((Entity) spider.nativeHandle()).discard();
        helper.succeed();
    }

    /** Creates an entity and keeps nothing but a weak reference, so that it can be collected. */
    private static WeakReference<Object> dropped(WorldBridge world, LocationRecord at) {
        return new WeakReference<>(
                world.createEntity(at, "minecraft:skeleton", false).orElseThrow().nativeHandle());
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void theOriginIsKeptAndSavedAsOnPaper(GameTestHelper helper) {
        require(helper, PluginService.active(), "the GameTest server runs fixture plugins");
        require(
                helper,
                MixinAudit.isApplied("EntityTrackingOriginMixin"),
                "EntityTrackingOriginMixin was not applied");
        ErisGameBridge bridge = bridge(helper);
        UUID overworld = world(helper, Level.OVERWORLD).uuid();
        Vec3 start = spot(helper);

        Entity pig = EntityType.PIG.create(helper.getLevel());
        pig.moveTo(start);
        EntityBridge wrapper = bridge.entity(pig);
        require(helper, wrapper.origin().isEmpty(), "an origin before the add");
        helper.getLevel().addFreshEntity(pig);
        EntityOrigin expected = new EntityOrigin(new Vec3d(start.x, start.y, start.z), overworld);
        require(helper, expected.equals(wrapper.origin().orElse(null)), "" + wrapper.origin());
        pig.moveTo(start.add(0, 1, 0));

        CompoundTag saved = pig.saveWithoutId(new CompoundTag());
        require(helper, saved.getList(ORIGIN, Tag.TAG_DOUBLE).size() == 3, "" + saved);
        require(helper, saved.getUUID(ORIGIN_WORLD).equals(overworld), "" + saved);
        pig.discard();

        // Paper's saved form, without a world: the entity's, once it is tracked.
        CompoundTag paper = saved.copy();
        paper.remove(ORIGIN_WORLD);
        paper.put(ORIGIN, doubles(1, 2, 3));
        require(
                helper,
                new EntityOrigin(new Vec3d(1, 2, 3), overworld).equals(loaded(helper, paper)),
                "Paper's form was not read");
        CompoundTag bad = saved.copy();
        for (ListTag position : List.of(doubles(1, 2), doubles(1, Double.NaN, 3))) {
            bad.put(ORIGIN, position);
            EntityOrigin origin = loaded(helper, bad);
            require(helper, origin.position().y() != 2, "a bad origin was read: " + origin);
        }

        ServerPlayer player = mockPlayer(helper);
        require(helper, bridge.entity(player).origin().isPresent(), "a player has no origin");
        // NeoForge builds a new player on respawn, Paper keeps the object and so the origin.
        ((EntityPluginDataCarrier) player).eris$origin(new EntityOriginData(1, 2, 3, overworld));
        EntityBridge wrapped = bridge.entity(player);
        EntityOrigin first = new EntityOrigin(new Vec3d(1, 2, 3), overworld);
        var players = player.server.getPlayerList();
        ServerPlayer reborn = players.respawn(player, false, Entity.RemovalReason.KILLED);
        require(helper, first.equals(wrapped.origin().orElse(null)), "lost by a death");
        ServerPlayer back = players.respawn(reborn, true, Entity.RemovalReason.CHANGED_DIMENSION);
        require(helper, first.equals(wrapped.origin().orElse(null)), "lost by the End return");
        remove(back);
        helper.succeed();
    }

    /** The origin of a pig loaded from {@code tag} and added at the spot. */
    private static EntityOrigin loaded(GameTestHelper helper, CompoundTag tag) {
        Entity pig = EntityType.PIG.create(helper.getLevel());
        CompoundTag copy = tag.copy();
        copy.remove("UUID");
        pig.load(copy);
        pig.moveTo(spot(helper));
        helper.getLevel().addFreshEntity(pig);
        EntityOrigin origin = bridge(helper).entity(pig).origin().orElse(null);
        pig.discard();
        return origin;
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void theOriginSurvivesADimensionChange(GameTestHelper helper) {
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        Vec3 there = new Vec3(56.5, 100, 56.5);
        BlockPos centre = BlockPos.containing(there);
        ChunkPos chunk = new ChunkPos(centre);
        Entity pig = add(helper, EntityType.PIG, spot(helper));
        EntityBridge wrapper = bridge(helper).entity(pig);
        EntityOrigin origin = wrapper.origin().orElseThrow();
        nether.setChunkForced(chunk.x, chunk.z, true);
        nether.getChunk(chunk.x, chunk.z);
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
                    Entity moved =
                            pig.changeDimension(
                                    new DimensionTransition(
                                            nether,
                                            there,
                                            Vec3.ZERO,
                                            0,
                                            0,
                                            DimensionTransition.DO_NOTHING));
                    require(helper, moved != null && moved != pig, "no new object");
                    require(
                            helper,
                            origin.equals(wrapper.origin().orElse(null)),
                            "lost: " + wrapper.origin());
                    moved.discard();
                    nether.setChunkForced(chunk.x, chunk.z, false);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void offTheServerThreadOnlyTheRacyReadsAnswer(GameTestHelper helper) {
        WorldBridge world = world(helper, Level.OVERWORLD);
        Entity cow = add(helper, EntityType.COW, spot(helper));
        LivingEntityBridge bridge = (LivingEntityBridge) bridge(helper).entity(cow);
        List<Runnable> mainOnly =
                List.of(
                        () -> world.entitiesIntersecting(Vec3d.ZERO, Vec3d.ZERO),
                        () -> world.setBlockLoot(0, 0, 0, new BlockLoot(null, 0)),
                        () ->
                                world.createEntity(
                                        at(Level.OVERWORLD, cow.position()), "minecraft:pig", true),
                        () -> world.addEntity(bridge),
                        () -> bridge.startRiding(bridge, true),
                        bridge::stopRiding,
                        bridge::loot,
                        () -> bridge.setLootTable(TABLE),
                        () -> bridge.setLootSeed(1),
                        () -> bridge.setAge(1));
        String failure =
                CompletableFuture.supplyAsync(
                                () -> {
                                    for (int i = 0; i < mainOnly.size(); i++) {
                                        try {
                                            mainOnly.get(i).run();
                                            return "call " + i + " did not throw";
                                        } catch (IllegalStateException expected) {
                                            if (!expected.getMessage().startsWith("Asynchronous")) {
                                                return expected.getMessage();
                                            }
                                        }
                                    }
                                    boolean read =
                                            bridge.isInWorld()
                                                    && bridge.age() == 0
                                                    && bridge.origin().isPresent();
                                    return read ? "" : "a racy read";
                                })
                        .join();
        require(helper, failure.isEmpty(), failure);
        cow.discard();
        helper.succeed();
    }

    private static boolean set(WorldBridge world, BlockPos pos, BlockLoot loot) {
        return world.setBlockLoot(pos.getX(), pos.getY(), pos.getZ(), loot);
    }

    private static List<UUID> ids(
            WorldBridge world, double x1, double y1, double z1, double x2, double y2, double z2) {
        return world.entitiesIntersecting(new Vec3d(x1, y1, z1), new Vec3d(x2, y2, z2)).stream()
                .map(EntityBridge::uuid)
                .toList();
    }

    private static ListTag doubles(double... values) {
        ListTag list = new ListTag();
        for (double value : values) {
            list.add(DoubleTag.valueOf(value));
        }
        return list;
    }

    /** An entity without AI, added to the test's level. */
    private static Entity add(GameTestHelper helper, EntityType<?> type, Vec3 at) {
        Entity entity = type.create(helper.getLevel());
        entity.moveTo(at);
        if (entity instanceof Mob mob) {
            mob.setNoAi(true);
        }
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    private static Vec3 spot(GameTestHelper helper) {
        return Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
    }

    private static LocationRecord at(
            net.minecraft.resources.ResourceKey<Level> dimension, Vec3 at) {
        return new LocationRecord(dimension.location().toString(), at.x, at.y, at.z, 0, 0);
    }

    private static WorldBridge world(
            GameTestHelper helper, net.minecraft.resources.ResourceKey<Level> dimension) {
        return bridge(helper).worlds().byKey(dimension.location().toString()).orElseThrow();
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-c-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static void remove(ServerPlayer player) {
        player.server.getPlayerList().remove(player);
    }

    private static void refused(GameTestHelper helper, Runnable call) {
        try {
            call.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        helper.fail("No IllegalArgumentException");
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
