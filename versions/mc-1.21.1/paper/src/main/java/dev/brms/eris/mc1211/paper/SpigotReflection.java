// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.remap.ReflectionIndex;
import dev.brms.eris.plugin.remap.ReflectionIndexHolder;

/**
 * The run-time proxy that the call sites of plugin classes are redirected to (ADR-017 Amendment C,
 * written from Paper's observable behaviour in build 133; no Paper code is used). {@link
 * ReflectionRedirects} rewrites a plugin's {@code Class.forName}, {@code ClassLoader.loadClass},
 * {@code getField}, {@code getDeclaredField}, {@code getMethod} and {@code getDeclaredMethod} calls
 * into calls of the methods here, which map a Spigot name to the Mojang one at the moment of the
 * call and then make the original call. So a name that is built at run time, read from a file, or
 * asked of a receiver whose class is only known at run time, is mapped too.
 *
 * <p>Class names: a name that starts with neither {@code net.minecraft.} nor {@code
 * org.bukkit.craftbukkit.} is returned as it is (arrays are unwrapped first). Otherwise an entry of
 * the index wins; with none, a name that starts with {@code org.bukkit.craftbukkit.v1_21_R1.} loses
 * the version segment (Paper does that only when it has no mappings loaded; Eris always, so the
 * answer does not depend on whether a Spigot-mapped plugin happened to load the file); anything
 * else is unchanged. Without an index only the version strip applies.
 *
 * <p>Members: needs the index. {@code getDeclared*} asks the exact class; {@code get*} follows
 * Paper's order (the class, the superclass chain, then the interfaces). A name no table knows is
 * unchanged, so a mod's own member is never renamed. The proxy never throws what the original call
 * would not throw, never reads the mapping file and never downloads anything: it reads the {@link
 * ReflectionIndexHolder} once per call. No lock, no cache but the index's {@code ClassValue}, no
 * allocation for a name that passes through.
 *
 * <p>Public because every plugin class loader reaches it through its parent; plugins are not meant
 * to call it.
 */
public final class SpigotReflection {

    /** The CraftBukkit version segment of 1.21.1 (Paper's {@code LEGACY_CB_VERSION}). */
    static final String CRAFTBUKKIT_VERSION = "v1_21_R1";

    private static final String MINECRAFT = "net.minecraft.";
    private static final String CRAFTBUKKIT = "org.bukkit.craftbukkit.";
    private static final String CRAFTBUKKIT_VERSIONED = CRAFTBUKKIT + CRAFTBUKKIT_VERSION + ".";

    private SpigotReflection() {}

    // ---- classes ---------------------------------------------------------------------------

    /**
     * {@code Class.forName(name)} of a plugin class: loads with the class loader of {@code caller},
     * which is the loader the original call would have used (the rewriter passes the class literal
     * of the class that holds the call, so no stack walk is needed).
     */
    public static Class<?> forName(String name, Class<?> caller) throws ClassNotFoundException {
        return Class.forName(mapClassName(name), true, caller.getClassLoader());
    }

    /** {@code Class.forName(name, initialize, loader)}. */
    public static Class<?> forName(String name, boolean initialize, ClassLoader loader)
            throws ClassNotFoundException {
        return Class.forName(mapClassName(name), initialize, loader);
    }

    /** {@code loader.loadClass(name)}, a virtual call on the loader as in the original. */
    public static Class<?> loadClass(ClassLoader loader, String name)
            throws ClassNotFoundException {
        return loader.loadClass(mapClassName(name));
    }

    /**
     * The name to load for a class name a plugin asked for. Returns the argument itself when
     * nothing changes (and null for null, which the original call then rejects).
     */
    static String mapClassName(String name) {
        if (name == null) {
            return null;
        }
        int offset = 0;
        int length = name.length();
        while (offset < length && name.charAt(offset) == '[') {
            offset++;
        }
        boolean array = offset > 0;
        int start = offset;
        if (array) {
            // "[Lpkg.Name;": only the object form can name a game class.
            if (offset + 1 >= length
                    || name.charAt(offset) != 'L'
                    || name.charAt(length - 1) != ';') {
                return name;
            }
            start = offset + 1;
        }
        if (!name.startsWith(MINECRAFT, start) && !name.startsWith(CRAFTBUKKIT, start)) {
            return name;
        }
        String bare = array ? name.substring(start, length - 1) : name;
        String mapped = mapBareClassName(bare);
        if (mapped == bare) {
            return name;
        }
        return array ? name.substring(0, start) + mapped + ';' : mapped;
    }

    private static String mapBareClassName(String name) {
        ReflectionIndex index = ReflectionIndexHolder.current();
        if (index != null) {
            String hit = index.mojangClassName(name);
            if (hit != null) {
                return hit;
            }
        }
        if (name.startsWith(CRAFTBUKKIT_VERSIONED)) {
            return CRAFTBUKKIT + name.substring(CRAFTBUKKIT_VERSIONED.length());
        }
        return name;
    }

    // ---- members ---------------------------------------------------------------------------

    /** {@code type.getDeclaredField(name)}. */
    public static java.lang.reflect.Field getDeclaredField(Class<?> type, String name)
            throws NoSuchFieldException {
        return type.getDeclaredField(declaredFieldName(type, name));
    }

    /** {@code type.getField(name)}. */
    public static java.lang.reflect.Field getField(Class<?> type, String name)
            throws NoSuchFieldException {
        return type.getField(fieldName(type, name));
    }

    /** {@code type.getDeclaredMethod(name, parameters)}. */
    public static java.lang.reflect.Method getDeclaredMethod(
            Class<?> type, String name, Class<?>... parameters) throws NoSuchMethodException {
        return type.getDeclaredMethod(declaredMethodName(type, name, parameters), parameters);
    }

    /** {@code type.getMethod(name, parameters)}. */
    public static java.lang.reflect.Method getMethod(
            Class<?> type, String name, Class<?>... parameters) throws NoSuchMethodException {
        return type.getMethod(methodName(type, name, parameters), parameters);
    }

    // The name steps are package-private so that a test can measure them without the copy that
    // Class#getMethod makes of its result.

    static String declaredFieldName(Class<?> type, String name) {
        ReflectionIndex index = ReflectionIndexHolder.current();
        return index == null || name == null || type == null
                ? name
                : index.view(type).declaredField(name);
    }

    static String fieldName(Class<?> type, String name) {
        ReflectionIndex index = ReflectionIndexHolder.current();
        return index == null || name == null || type == null ? name : index.view(type).field(name);
    }

    static String declaredMethodName(Class<?> type, String name, Class<?>[] parameters) {
        ReflectionIndex index = ReflectionIndexHolder.current();
        return index == null || name == null || type == null
                ? name
                : index.view(type).declaredMethod(name, parameters);
    }

    static String methodName(Class<?> type, String name, Class<?>[] parameters) {
        ReflectionIndex index = ReflectionIndexHolder.current();
        return index == null || name == null || type == null
                ? name
                : index.view(type).method(name, parameters);
    }
}
