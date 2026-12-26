// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.util;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.mc1211.paper.ErisServer;
import dev.brms.eris.mc1211.paper.PluginSpawn;
import dev.brms.eris.mc1211.paper.SpigotReflection;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.LevelMembers;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftHumanEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;

/**
 * Static stand-ins for members that CraftBukkit adds to Minecraft's own classes and that a
 * Spigot-mapped plugin calls directly. The Paper binding rewrites those call sites to these methods
 * (see {@code NmsShimRewriter}); the plugin never names this class.
 *
 * <p>The reflective stand-ins (ADR-012, amendment on reflective members) make {@code Level.class}
 * report the members of {@link LevelMembers}, and turn lookups on that carrier into handles that
 * work with a {@code Level}. For every other class they do what the replaced call did. {@code
 * Field.get} and {@code Method.invoke} are not replaced: they are caller sensitive.
 */
public final class NmsShims {

    /**
     * The bridge objects of the entities {@code addFreshEntityWithPassengers} added, by game
     * object. An entity in a section that is not accessible yet cannot be looked up, so this is the
     * only way to wrap it. Weak on the game object, which the bridge object does not hold strongly.
     */
    private static final Map<Object, EntityBridge> ADDED =
            Collections.synchronizedMap(new WeakHashMap<>());

    private NmsShims() {}

    /**
     * {@code ServerGamePacketListenerImpl#teleport(Location)}. Paper 1.21.1 build 133 ({@code javap
     * -c}): it reads the coordinates and the rotation of the location and calls {@code
     * internalTeleport(x, y, z, yaw, pitch, Set.of())}, which moves the player and sends the
     * position packet without firing {@code PlayerTeleportEvent}. The vanilla {@code
     * teleport(double, double, double, float, float)} does the same through the empty relative set.
     */
    public static void teleport(ServerGamePacketListenerImpl connection, Location location) {
        connection.teleport(
                location.getX(),
                location.getY(),
                location.getZ(),
                location.getYaw(),
                location.getPitch());
    }

    // ---- ADR-059: the members WorldEdit 7.3.9's v1_21 adapter calls ------------------------

    /**
     * {@code LevelChunk#setBlockState(BlockPos, BlockState, boolean moved, boolean doPlace)}. Paper
     * 1.21.1 build 133 ({@code javap -c}): the vanilla body with one difference, {@code
     * BlockState#onPlace} of the new state is skipped when {@code doPlace} is false. {@code
     * onRemove} of the old state still runs, and the blocks it changes are placed and announced as
     * usual.
     *
     * <p>NeoForge skips {@code onPlace} while the level captures block snapshots, but capturing
     * also holds back the neighbour updates and client packets of the blocks changed inside {@code
     * onRemove}. They are captured in a list of their own and replayed once the call is over, as
     * NeoForge does after an item use ({@code CommonHooks#onPlaceItemIntoWorld}), without a place
     * event. When something else is already capturing, the outer {@code onPlace} is skipped as it
     * is and the nested changes stay in that capture.
     */
    public static BlockState setBlockState(
            LevelChunk chunk, BlockPos pos, BlockState state, boolean moved, boolean doPlace) {
        Level level = chunk.getLevel();
        if (doPlace || level.isClientSide || level.captureBlockSnapshots) {
            return chunk.setBlockState(pos, state, moved);
        }
        ArrayList<BlockSnapshot> previous = level.capturedBlockSnapshots;
        ArrayList<BlockSnapshot> nested = new ArrayList<>();
        level.capturedBlockSnapshots = nested;
        level.captureBlockSnapshots = true;
        try {
            return chunk.setBlockState(pos, state, moved);
        } finally {
            level.captureBlockSnapshots = false;
            level.capturedBlockSnapshots = previous;
            // Also when a mod's onRemove threw: what was changed before it is in the world.
            announce(level, nested);
        }
    }

    private static void announce(Level level, List<BlockSnapshot> changed) {
        for (BlockSnapshot snapshot : changed) {
            BlockPos at = snapshot.getPos();
            BlockState old = snapshot.getState();
            BlockState now = level.getBlockState(at);
            now.onPlace(level, at, old, false);
            level.markAndNotifyBlock(at, level.getChunkAt(at), old, now, snapshot.getFlags(), 512);
        }
    }

    /**
     * {@code LevelChunk#setBiome(int, int, int, Holder)}, quart coordinates. Paper 1.21.1 build 133
     * ({@code javap -c}): it clamps Y to the build height and writes the cell {@code (x & 3, y & 3,
     * z & 3)} of that section of this chunk. The write is that of {@code World#setBiome} (ADR-055).
     *
     * @throws IllegalArgumentException for a biome that is not registered
     * @throws IllegalStateException when the chunk's level is not a loaded world
     */
    public static void setBiome(LevelChunk chunk, int x, int y, int z, Holder<Biome> biome) {
        CraftWorld world = LevelMembers.worldOf(chunk.getLevel());
        if (world == null) {
            throw new IllegalStateException("No world for the level of chunk " + chunk.getPos());
        }
        String key =
                biome.unwrapKey()
                        .orElseThrow(
                                () -> new IllegalArgumentException("Unregistered biome: " + biome))
                        .location()
                        .toString();
        int bottom = QuartPos.fromBlock(chunk.getMinBuildHeight());
        int top = bottom + QuartPos.fromBlock(chunk.getHeight()) - 1;
        LevelMembers.setBiomeCell(
                world,
                chunk.getPos().getMinBlockX() + QuartPos.toBlock(x & 3),
                QuartPos.toBlock(Mth.clamp(y, bottom, top)),
                chunk.getPos().getMinBlockZ() + QuartPos.toBlock(z & 3),
                key);
    }

    /**
     * {@code ServerLevelAccessor#addFreshEntityWithPassengers(Entity, SpawnReason)}. Paper 1.21.1
     * build 133 ({@code javap -c}): each of {@code getSelfAndPassengers()} is added with the
     * reason, which {@code CreatureSpawnEvent} reports. A spawn a plugin cancels discards the
     * entity, its vehicle and its passengers ({@code CraftEventFactory#doEntityAddEventCalling}),
     * which drops what a container holds, as on Paper. A refusal by a mod or by the game discards
     * nothing: as NeoForge's own {@code addFreshEntityWithPassengers}, the next entity is added. A
     * mod that refuses a join may keep the object and add it, or a copy, itself.
     */
    public static void addFreshEntityWithPassengers(
            ServerLevel level, Entity entity, SpawnReason reason) {
        Set<Object> refusedByPlugin = Collections.newSetFromMap(new IdentityHashMap<>());
        PluginSpawn.during(
                (ErisServer) Bukkit.getServer(),
                reason,
                joining -> note(joining, refusedByPlugin),
                () -> addWithPassengers(level, entity, refusedByPlugin));
    }

    private static void note(EntitySpawn joining, Set<Object> refusedByPlugin) {
        Object entity = joining.entity().nativeHandle();
        if (entity == null) {
            return;
        }
        if (!joining.cancelled()) {
            ADDED.put(entity, joining.entity());
        } else if (!joining.vetoed()) {
            refusedByPlugin.add(entity);
        }
    }

    private static void addWithPassengers(
            ServerLevel level, Entity root, Set<Object> refusedByPlugin) {
        for (Entity each : root.getSelfAndPassengers().toList()) {
            if (each.isRemoved()) {
                continue;
            }
            // Read before the add: the spawn hook of a plugin's veto takes the links apart.
            Entity vehicle = each.getVehicle();
            List<Entity> riders = new ArrayList<>();
            each.getIndirectPassengers().forEach(riders::add);
            if (!level.addFreshEntity(each) && refusedByPlugin.contains(each)) {
                if (vehicle != null) {
                    vehicle.discard();
                }
                riders.forEach(Entity::discard);
                each.discard();
            }
        }
    }

    /**
     * {@code Entity#getBukkitEntity()}: the one wrapper of an entity that joined its level and is
     * not removed. Paper 1.21.1 build 133 ({@code javap -c}) creates a wrapper for any entity; here
     * the answer is null for an entity that is not in its level, such as one whose spawn a mod or a
     * plugin refused (ADR-059), and for one whose wrapper is not a {@code CraftEntity} (lightning).
     * An entity in a section that is not accessible yet has a wrapper only when {@code
     * addFreshEntityWithPassengers} of this class added it: the level cannot look it up. The player
     * of an online player is answered in its level or not.
     */
    public static CraftEntity getBukkitEntity(Entity entity) {
        if (entity instanceof ServerPlayer player
                && Bukkit.getPlayer(player.getUUID()) instanceof CraftPlayer online
                && online.getHandle() == player) {
            return online;
        }
        if (!entity.isAddedToLevel() || entity.isRemoved()) {
            return null;
        }
        CraftWorld world = LevelMembers.worldOf(entity.level());
        if (world == null) {
            return null;
        }
        org.bukkit.entity.Entity found = world.getEntity(entity.getUUID());
        if (found == null) {
            EntityBridge added = ADDED.get(entity);
            if (added != null) {
                found = PluginSpawn.wrapper((ErisServer) Bukkit.getServer(), added);
            }
        }
        return found instanceof CraftEntity wrapper && wrapper.getHandle() == entity
                ? wrapper
                : null;
    }

    /**
     * {@code Player#getBukkitEntity()}, the covariant form of {@link #getBukkitEntity}: null also
     * when the wrapper of the player is not a {@code CraftHumanEntity}.
     */
    public static CraftHumanEntity getBukkitHumanEntity(Player player) {
        return getBukkitEntity(player) instanceof CraftHumanEntity wrapper ? wrapper : null;
    }

    /** {@code ServerPlayer#getBukkitEntity()}, as {@link #getBukkitHumanEntity}. */
    public static CraftPlayer getBukkitPlayer(ServerPlayer player) {
        return getBukkitEntity(player) instanceof CraftPlayer wrapper ? wrapper : null;
    }

    /**
     * {@code Level#getWorld()}. Paper 1.21.1 build 133 ({@code javap -c}) returns the level's
     * {@code world} field; here null for a level that is not a loaded world.
     */
    public static CraftWorld getWorld(Level level) {
        return LevelMembers.worldOf(level);
    }

    /**
     * {@code Level#getCraftServer()}. Paper 1.21.1 build 133 ({@code javap -c}): {@code
     * (CraftServer) Bukkit.getServer()}.
     */
    public static CraftServer getCraftServer(Level level) {
        return (CraftServer) Bukkit.getServer();
    }

    // ---- ADR-012, reflective members ---------------------------------------------------------

    /** {@code type.getDeclaredFields()}; {@code Level} gets the carrier's field, last. */
    public static Field[] getDeclaredFields(Class<?> type) {
        Field[] fields = type.getDeclaredFields();
        if (type != Level.class) {
            return fields;
        }
        Field[] all = Arrays.copyOf(fields, fields.length + 1);
        try {
            all[fields.length] = LevelMembers.class.getDeclaredField("world");
        } catch (NoSuchFieldException e) {
            throw new AssertionError(e);
        }
        return all;
    }

    /** {@code type.getDeclaredMethods()}; {@code Level} gets the carrier's method, last. */
    public static Method[] getDeclaredMethods(Class<?> type) {
        Method[] methods = type.getDeclaredMethods();
        if (type != Level.class) {
            return methods;
        }
        Method[] all = Arrays.copyOf(methods, methods.length + 1);
        try {
            all[methods.length] = LevelMembers.class.getDeclaredMethod("getWorld");
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
        return all;
    }

    /** {@code lookup.unreflect(method)}. */
    public static MethodHandle unreflect(MethodHandles.Lookup lookup, Method method)
            throws IllegalAccessException {
        MethodHandle real = lookup.unreflect(method);
        return method.getDeclaringClass() == LevelMembers.class ? LevelMembers.getter() : real;
    }

    /** {@code lookup.findGetter(refc, name, type)}. */
    public static MethodHandle findGetter(
            MethodHandles.Lookup lookup, Class<?> refc, String name, Class<?> type)
            throws NoSuchFieldException, IllegalAccessException {
        // The real lookup first, also for the carrier: the JDK decides existence, type and access.
        MethodHandle real = lookup.findGetter(refc, name, type);
        return refc == LevelMembers.class ? LevelMembers.getter() : real;
    }

    /** {@code lookup.findSetter(refc, name, type)}. */
    public static MethodHandle findSetter(
            MethodHandles.Lookup lookup, Class<?> refc, String name, Class<?> type)
            throws NoSuchFieldException, IllegalAccessException {
        MethodHandle real = lookup.findSetter(refc, name, type);
        return refc == LevelMembers.class ? LevelMembers.setter() : real;
    }

    /** {@link SpigotReflection#findGetter}, the form of a plugin with reflection remapping. */
    public static MethodHandle findGetterMapped(
            MethodHandles.Lookup lookup, Class<?> refc, String name, Class<?> type)
            throws NoSuchFieldException, IllegalAccessException {
        MethodHandle real = SpigotReflection.findGetter(lookup, refc, name, type);
        return refc == LevelMembers.class ? LevelMembers.getter() : real;
    }

    /** {@link SpigotReflection#findSetter}, the form of a plugin with reflection remapping. */
    public static MethodHandle findSetterMapped(
            MethodHandles.Lookup lookup, Class<?> refc, String name, Class<?> type)
            throws NoSuchFieldException, IllegalAccessException {
        MethodHandle real = SpigotReflection.findSetter(lookup, refc, name, type);
        return refc == LevelMembers.class ? LevelMembers.setter() : real;
    }
}
