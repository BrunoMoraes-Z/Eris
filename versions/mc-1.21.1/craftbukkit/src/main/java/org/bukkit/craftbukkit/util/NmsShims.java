// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.util;

import dev.brms.eris.mc1211.paper.SpigotReflection;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.Level;
import org.bukkit.Location;
import org.bukkit.craftbukkit.LevelMembers;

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
