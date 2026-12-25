// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;

/**
 * Carrier of the two members CraftBukkit adds to {@code net.minecraft.world.level.Level} that
 * ProtocolLib finds by reflection (ADR-012, amendment on reflective members): {@code private final
 * CraftWorld world} and {@code public CraftWorld getWorld()}, with Paper's names, types and
 * modifiers. It is never instantiated: the reflective rows of the Paper binding add these members
 * to what {@code Level} reports, and turn lookups on them into handles that call {@link #worldOf}.
 * The game class itself is not changed. Every other member of this class is static.
 */
public final class LevelMembers {

    private final CraftWorld world;

    private LevelMembers() {
        this.world = null;
    }

    /** Never called on a real object: the handle of {@code getWorld} is {@link #worldOf}. */
    public CraftWorld getWorld() {
        return world;
    }

    /** {@code (Level)CraftWorld}: the handle behind the field getter and {@code getWorld}. */
    public static MethodHandle getter() {
        return Handles.GETTER;
    }

    /**
     * {@code (Level,CraftWorld)void}: the handle of the field setter, which throws when invoked.
     */
    public static MethodHandle setter() {
        return Handles.SETTER;
    }

    /** Apart from the carrier, which declares no field but {@code world}. */
    private static final class Handles {

        static final MethodHandle GETTER = find("worldOf", CraftWorld.class, Level.class);
        static final MethodHandle SETTER =
                find("rejectWrite", void.class, Level.class, CraftWorld.class);

        private static MethodHandle find(String name, Class<?> result, Class<?>... parameters) {
            try {
                return MethodHandles.lookup()
                        .findStatic(
                                LevelMembers.class,
                                name,
                                MethodType.methodType(result, parameters));
            } catch (NoSuchMethodException | IllegalAccessException e) {
                throw new ExceptionInInitializerError(e);
            }
        }
    }

    /**
     * The world whose live handle is {@code level}, or null. Never throws, has no main-thread check
     * and loads nothing, so a Netty thread may call it. Also behind the {@code getWorld} shim.
     */
    public static CraftWorld worldOf(Level level) {
        if (!(level instanceof ServerLevel server)) {
            return null;
        }
        World found =
                Bukkit.getWorld(NamespacedKey.fromString(server.dimension().location().toString()));
        return found instanceof CraftWorld world && world.liveHandle() == level ? world : null;
    }

    /** The cell write of {@code World#setBiome} (ADR-055) for the {@code setBiome} shim. */
    public static void setBiomeCell(CraftWorld world, int x, int y, int z, String biomeKey) {
        world.setBiomeCell(x, y, z, biomeKey);
    }

    private static void rejectWrite(Level level, CraftWorld world) {
        throw new UnsupportedOperationException("Level#world cannot be written on Eris");
    }
}
