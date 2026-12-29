// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.lang.ref.WeakReference;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-059 decision 8: the game entity holds its plugin wrapper, so a forced collection between two
 * lookups keeps it. The server has the CraftBukkit facade (see {@link NmsGameTests}); the plain
 * binding is covered by the paper unit tests. Everything here reaches entities and wrappers through
 * weak references only, so that the tests themselves keep nothing alive.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EntityWrapperGameTests {

    private static final String BATCH = "entity_wrapper";

    private EntityWrapperGameTests() {}

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    public static void theEntityKeepsItsWrapperAcrossACollection(GameTestHelper helper) {
        helper.assertTrue(
                MixinAudit.isApplied("EntityPluginDataMixin"),
                "EntityPluginDataMixin was not applied");
        UUID id = spawn(helper);
        WeakReference<Object> first = lookUp(id);
        helper.assertTrue(
                first.get().getClass().getName().startsWith("org.bukkit.craftbukkit."),
                "not a facade wrapper: " + first.get().getClass());
        helper.startSequence()
                .thenExecuteAfter(
                        2,
                        () -> {
                            collect(helper);
                            helper.assertTrue(first.get() != null, "the wrapper was collected");
                            helper.assertTrue(first.get() == lookUp(id).get(), "a second wrapper");
                            helper.getLevel().getEntity(id).discard();
                        })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    public static void wrapperAndEntityAreCollectedOnceTheEntityIsGone(GameTestHelper helper) {
        UUID id = spawn(helper);
        WeakReference<Object> wrapper = lookUp(id);
        WeakReference<Entity> entity = new WeakReference<>(helper.getLevel().getEntity(id));
        helper.getLevel().getEntity(id).discard();
        helper.startSequence()
                .thenIdle(5)
                .thenWaitUntil(() -> {
                    collect(helper);
                    helper.assertTrue(entity.get() == null, "the entity is still reachable");
                    helper.assertTrue(wrapper.get() == null, "the wrapper is still reachable");
                })
                .thenSucceed();
    }

    /** A reload: a new object with the UUID, while a plugin still holds the wrapper. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    public static void aHeldWrapperLetsAReplacedEntityGo(GameTestHelper helper) {
        UUID id = spawn(helper);
        Object held = lookUp(id).get();
        WeakReference<Entity> before = new WeakReference<>(helper.getLevel().getEntity(id));
        helper.getLevel().getEntity(id).discard();
        add(helper, EntityType.CHEST_MINECART, id);
        helper.assertTrue(lookUp(id).get() == held, "a second wrapper");
        helper.startSequence()
                .thenIdle(5)
                .thenWaitUntil(() -> {
                    collect(helper);
                    helper.assertTrue(before.get() == null, "the old entity is still reachable");
                })
                .thenExecute(() -> {
                    helper.assertTrue(
                            handleOf(held) == helper.getLevel().getEntity(id), "another handle");
                    helper.getLevel().getEntity(id).discard();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anotherTypeUnderTheSameUuidGetsItsOwnWrapper(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        add(helper, EntityType.ZOMBIE, id);
        Object zombie = lookUp(id).get();
        helper.getLevel().getEntity(id).discard();
        add(helper, EntityType.PIG, id);
        Object pig = lookUp(id).get();
        helper.assertTrue(pig != zombie, "the zombie's wrapper for a pig");
        helper.assertTrue(
                pig.getClass().getName().equals("org.bukkit.craftbukkit.entity.CraftPig"),
                "not a pig: " + pig.getClass().getName());
        helper.getLevel().getEntity(id).discard();
        helper.succeed();
    }

    /** A mod's raider behind the facade is a {@code CraftRaider} (ADR-070 Amendment A). */
    @GameTest(template = "empty", batch = BATCH)
    public static void aModsRaiderIsARaiderBehindTheFacade(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        add(helper, TestModEntities.MARAUDER, id);
        Object wrapper = lookUp(id).get();
        helper.assertTrue(
                wrapper.getClass().getName().equals("org.bukkit.craftbukkit.entity.CraftRaider"),
                "not a raider: " + wrapper.getClass().getName());
        net.minecraft.world.entity.raid.Raider marauder =
                (net.minecraft.world.entity.raid.Raider) helper.getLevel().getEntity(id);
        try {
            wrapper.getClass().getMethod("setWave", int.class).invoke(wrapper, 4);
            Class<?> bukkit = Class.forName("org.bukkit.Bukkit", true, PluginService.layerLoader());
            Object world = ((java.util.List<?>) bukkit.getMethod("getWorlds").invoke(null)).get(0);
            Class<?> api = Class.forName("org.bukkit.World", true, PluginService.layerLoader());
            helper.assertTrue(
                    ((java.util.List<?>) api.getMethod("getEntities").invoke(world))
                            .stream().anyMatch(entity -> entity == wrapper),
                    "another wrapper from getEntities");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        helper.assertTrue(marauder.getWave() == 4, "wave " + marauder.getWave());
        marauder.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = BATCH + "_travel", timeoutTicks = 1200)
    public static void theWrapperFollowsAPortal(GameTestHelper helper) {
        followsADimensionChange(helper, new Vec3(72.5, 100, 72.5), true);
    }

    @GameTest(template = "empty", batch = BATCH + "_travel", timeoutTicks = 1200)
    public static void theWrapperFollowsACrossDimensionTeleport(GameTestHelper helper) {
        followsADimensionChange(helper, new Vec3(104.5, 100, 104.5), false);
    }

    private static void followsADimensionChange(GameTestHelper helper, Vec3 there, boolean portal) {
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        BlockPos centre = BlockPos.containing(there);
        ChunkPos chunk = new ChunkPos(centre);
        UUID id = spawn(helper);
        WeakReference<Object> wrapper = lookUp(id);
        WeakReference<Entity> before = new WeakReference<>(helper.getLevel().getEntity(id));
        nether.setChunkForced(chunk.x, chunk.z, true);
        nether.getChunk(chunk.x, chunk.z);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    boolean loaded =
                            nether.areEntitiesLoaded(chunk.toLong())
                                    && nether.isPositionEntityTicking(centre);
                    if (!loaded) {
                        long next = System.nanoTime() + 50_000_000L;
                        nether.getServer().managedBlock(() -> System.nanoTime() >= next);
                    }
                    helper.assertTrue(loaded, "the destination is not loaded");
                })
                .thenExecute(() -> travel(helper, id, nether, there, portal))
                .thenIdle(5)
                // No lookup and no getHandle since the change: the new object's slot holds the
                // wrapper, and the wrapper lets the old object (and its level) go by itself.
                .thenWaitUntil(() -> {
                    collect(helper);
                    helper.assertTrue(before.get() == null, "the old entity is still reachable");
                })
                .thenExecute(() -> {
                    Entity moved = nether.getEntity(id);
                    helper.assertTrue(moved != null, "no new object");
                    helper.assertTrue(wrapper.get() != null, "the wrapper was collected");
                    Object slot = ((EntityPluginDataCarrier) moved).eris$wrapper();
                    helper.assertTrue(slot == wrapper.get(), "the slot did not follow: " + slot);
                    helper.assertTrue(wrapper.get() == lookUp(id).get(), "a second wrapper");
                    helper.assertTrue(
                            handleOf(wrapper.get()) == moved, "the handle is the old entity");
                })
                .thenExecute(() -> {
                    nether.getEntity(id).discard();
                    nether.setChunkForced(chunk.x, chunk.z, false);
                })
                .thenIdle(5)
                .thenWaitUntil(() -> {
                    collect(helper);
                    helper.assertTrue(wrapper.get() == null, "the wrapper is still reachable");
                })
                .thenSucceed();
    }

    private static void travel(
            GameTestHelper helper, UUID id, ServerLevel nether, Vec3 there, boolean portal) {
        Entity entity = helper.getLevel().getEntity(id);
        if (portal) {
            entity.changeDimension(
                    new DimensionTransition(
                            nether, there, Vec3.ZERO, 0, 0, DimensionTransition.DO_NOTHING));
        } else {
            entity.teleportTo(nether, there.x, there.y, there.z, Set.of(), 0, 0);
        }
    }

    /** A filled chest minecart, the case of ADR-059, known to the caller by UUID only. */
    private static UUID spawn(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        add(helper, EntityType.CHEST_MINECART, id);
        return id;
    }

    private static void add(GameTestHelper helper, EntityType<?> type, UUID id) {
        Entity entity = type.create(helper.getLevel());
        entity.setUUID(id);
        entity.moveTo(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1))));
        helper.assertTrue(helper.getLevel().addFreshEntity(entity), "not added: " + type);
    }

    /** {@code Bukkit.getEntity}, which is how a plugin gets the wrapper. */
    private static WeakReference<Object> lookUp(UUID id) {
        try {
            Class<?> bukkit = Class.forName("org.bukkit.Bukkit", true, PluginService.layerLoader());
            return new WeakReference<>(bukkit.getMethod("getEntity", UUID.class).invoke(null, id));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object handleOf(Object wrapper) {
        try {
            return wrapper.getClass().getMethod("getHandle").invoke(wrapper);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A full collection, proven by a control object that nothing holds. */
    private static void collect(GameTestHelper helper) {
        WeakReference<Object> control = new WeakReference<>(new Object());
        for (int i = 0; i < 20 && control.get() != null; i++) {
            System.gc();
        }
        helper.assertTrue(control.get() == null, "no collection happened");
    }
}
