// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.util;

import dev.brms.eris.mc1211.paper.PluginSpawn;
import dev.brms.eris.mc1211.paper.SpigotReflection;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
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
        BlockState replaced;
        level.capturedBlockSnapshots = nested;
        level.captureBlockSnapshots = true;
        try {
            replaced = chunk.setBlockState(pos, state, moved);
        } finally {
            level.captureBlockSnapshots = false;
            level.capturedBlockSnapshots = previous;
        }
        for (BlockSnapshot snapshot : nested) {
            BlockPos at = snapshot.getPos();
            BlockState old = snapshot.getState();
            BlockState now = level.getBlockState(at);
            now.onPlace(level, at, old, false);
            level.markAndNotifyBlock(at, level.getChunkAt(at), old, now, snapshot.getFlags(), 512);
        }
        return replaced;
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
     * reason, which {@code CreatureSpawnEvent} reports; a cancelled add discards the entity, its
     * vehicle and its passengers ({@code CraftEventFactory#doEntityAddEventCalling}), so no rider
     * joins without its refused vehicle.
     */
    public static void addFreshEntityWithPassengers(
            ServerLevel level, Entity entity, SpawnReason reason) {
        PluginSpawn.during(reason, () -> addWithPassengers(level, entity));
    }

    private static void addWithPassengers(ServerLevel level, Entity root) {
        for (Entity each : root.getSelfAndPassengers().toList()) {
            if (each.isRemoved()) {
                continue;
            }
            // A second entity of one UUID is refused by the game itself and nothing is discarded.
            boolean duplicate = level.getEntity(each.getUUID()) != null;
            // Read before the add: the spawn hook of a plugin's veto takes the links apart.
            Entity vehicle = each.getVehicle();
            List<Entity> riders = new ArrayList<>();
            each.getIndirectPassengers().forEach(riders::add);
            if (!level.addFreshEntity(each) && !duplicate) {
                if (vehicle != null) {
                    vehicle.discard();
                }
                riders.forEach(Entity::discard);
                each.discard();
            }
        }
    }

    /**
     * {@code Entity#getBukkitEntity()}: the one wrapper of an entity the level can look up. Paper
     * 1.21.1 build 133 ({@code javap -c}) creates a wrapper for any entity; here the answer is null
     * for an entity that is not in its level, such as one whose spawn a mod or a plugin refused
     * (ADR-059). It is also null for an added entity whose section is not accessible yet ({@code
     * Level#getEntity} does not see it) and for one whose wrapper is not a {@code CraftEntity}
     * (lightning).
     */
    public static CraftEntity getBukkitEntity(Entity entity) {
        CraftWorld world = LevelMembers.worldOf(entity.level());
        if (world == null) {
            return null;
        }
        return world.getEntity(entity.getUUID()) instanceof CraftEntity wrapper
                        && wrapper.getHandle() == entity
                ? wrapper
                : null;
    }

    /**
     * {@code Level#getWorld()} on a {@code ServerLevel}. Paper 1.21.1 build 133 ({@code javap -c})
     * returns the level's {@code world} field; here null for a level that is not a loaded world.
     */
    public static CraftWorld getWorld(ServerLevel level) {
        return LevelMembers.worldOf(level);
    }

    /**
     * {@code Level#getCraftServer()} on a {@code ServerLevel}. Paper 1.21.1 build 133 ({@code javap
     * -c}): {@code (CraftServer) Bukkit.getServer()}.
     */
    public static CraftServer getCraftServer(ServerLevel level) {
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
