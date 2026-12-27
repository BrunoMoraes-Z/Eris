// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.remap.ReflectionIndex;
import dev.brms.eris.plugin.remap.ReflectionIndexHolder;
import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantBootstraps;
import java.lang.invoke.LambdaConversionException;
import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;

/**
 * The run-time proxy that the call sites of plugin classes are redirected to (ADR-017 Amendment C,
 * written from Paper's observable behaviour in build 133; no Paper code is used). {@link
 * ReflectionRedirects} rewrites a plugin's {@code Class.forName}, {@code ClassLoader.loadClass},
 * {@code getField}, {@code getDeclaredField}, {@code getMethod} and {@code getDeclaredMethod} calls
 * into calls of the methods here, which map a Spigot name to the Mojang one at the moment of the
 * call and then make the original call. So a name that is built at run time, read from a file, or
 * asked of a receiver whose class is only known at run time, is mapped too. Phase 2 adds the {@code
 * MethodHandles.Lookup} family, {@code LambdaMetafactory}, {@code ConstantBootstraps}, {@code
 * MethodType.fromMethodDescriptorString} and the class bytes handed to {@code defineClass}, which
 * Paper's rule set covers (ADR-017 Amendment C, section 1).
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

    /**
     * {@code Class.forName(name, initialize, loader)}. Paper does not rewrite this call, so the
     * name is tried as written first: mapping only turns a {@code ClassNotFoundException} into a
     * success. Some Mojang names are also the Spigot name of another class ({@code
     * net.minecraft.core.particles.ParticleType} is one), and those must load as written.
     */
    public static Class<?> forName(String name, boolean initialize, ClassLoader loader)
            throws ClassNotFoundException {
        try {
            return Class.forName(name, initialize, loader);
        } catch (ClassNotFoundException asWritten) {
            String mapped = mapClassName(name);
            if (mapped == name) {
                throw asWritten;
            }
            return Class.forName(mapped, initialize, loader);
        }
    }

    /**
     * {@code loader.loadClass(name)}, a virtual call on the loader as in the original. As written
     * first, for the same reason as {@link #forName(String, boolean, ClassLoader)}.
     */
    public static Class<?> loadClass(ClassLoader loader, String name)
            throws ClassNotFoundException {
        try {
            return loader.loadClass(name);
        } catch (ClassNotFoundException asWritten) {
            String mapped = mapClassName(name);
            if (mapped == name) {
                throw asWritten;
            }
            return loader.loadClass(mapped);
        }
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

    // ---- MethodHandles.Lookup (Paper's walking variants, Amendment C section 1) ---------------

    /** {@code lookup.findStatic(refc, name, type)}. */
    public static MethodHandle findStatic(
            MethodHandles.Lookup lookup, Class<?> refc, String name, MethodType type)
            throws NoSuchMethodException, IllegalAccessException {
        return lookup.findStatic(refc, methodName(refc, name, type), type);
    }

    /** {@code lookup.findVirtual(refc, name, type)}. */
    public static MethodHandle findVirtual(
            MethodHandles.Lookup lookup, Class<?> refc, String name, MethodType type)
            throws NoSuchMethodException, IllegalAccessException {
        return lookup.findVirtual(refc, methodName(refc, name, type), type);
    }

    /** {@code lookup.findSpecial(refc, name, type, specialCaller)}. */
    public static MethodHandle findSpecial(
            MethodHandles.Lookup lookup,
            Class<?> refc,
            String name,
            MethodType type,
            Class<?> specialCaller)
            throws NoSuchMethodException, IllegalAccessException {
        return lookup.findSpecial(refc, methodName(refc, name, type), type, specialCaller);
    }

    /** {@code lookup.bind(receiver, name, type)}: the walk starts at the receiver's class. */
    public static MethodHandle bind(
            MethodHandles.Lookup lookup, Object receiver, String name, MethodType type)
            throws NoSuchMethodException, IllegalAccessException {
        return lookup.bind(
                receiver,
                receiver == null ? name : methodName(receiver.getClass(), name, type),
                type);
    }

    /** {@code lookup.findClass(name)}. */
    public static Class<?> findClass(MethodHandles.Lookup lookup, String name)
            throws ClassNotFoundException, IllegalAccessException {
        return lookup.findClass(mapClassName(name));
    }

    /** {@code lookup.findGetter(refc, name, type)}. */
    public static MethodHandle findGetter(
            MethodHandles.Lookup lookup, Class<?> refc, String name, Class<?> type)
            throws NoSuchFieldException, IllegalAccessException {
        return lookup.findGetter(refc, fieldName(refc, name), type);
    }

    /** {@code lookup.findSetter(refc, name, type)}. */
    public static MethodHandle findSetter(
            MethodHandles.Lookup lookup, Class<?> refc, String name, Class<?> type)
            throws NoSuchFieldException, IllegalAccessException {
        return lookup.findSetter(refc, fieldName(refc, name), type);
    }

    /** {@code lookup.findStaticGetter(refc, name, type)}. */
    public static MethodHandle findStaticGetter(
            MethodHandles.Lookup lookup, Class<?> refc, String name, Class<?> type)
            throws NoSuchFieldException, IllegalAccessException {
        return lookup.findStaticGetter(refc, fieldName(refc, name), type);
    }

    /** {@code lookup.findStaticSetter(refc, name, type)}. */
    public static MethodHandle findStaticSetter(
            MethodHandles.Lookup lookup, Class<?> refc, String name, Class<?> type)
            throws NoSuchFieldException, IllegalAccessException {
        return lookup.findStaticSetter(refc, fieldName(refc, name), type);
    }

    /** {@code lookup.findVarHandle(recv, name, type)}. */
    public static VarHandle findVarHandle(
            MethodHandles.Lookup lookup, Class<?> receiver, String name, Class<?> type)
            throws NoSuchFieldException, IllegalAccessException {
        return lookup.findVarHandle(receiver, fieldName(receiver, name), type);
    }

    /** {@code lookup.findStaticVarHandle(decl, name, type)}. */
    public static VarHandle findStaticVarHandle(
            MethodHandles.Lookup lookup, Class<?> declaring, String name, Class<?> type)
            throws NoSuchFieldException, IllegalAccessException {
        return lookup.findStaticVarHandle(declaring, fieldName(declaring, name), type);
    }

    // ---- LambdaMetafactory, ConstantBootstraps, MethodType ---------------------------------

    /**
     * {@code LambdaMetafactory.metafactory}, called directly: the interface method name is looked
     * up on the functional interface (the return type of the factory type) with the parameters of
     * the dynamic method type.
     */
    public static CallSite metafactory(
            MethodHandles.Lookup caller,
            String interfaceMethodName,
            MethodType factoryType,
            MethodType interfaceMethodType,
            MethodHandle implementation,
            MethodType dynamicMethodType)
            throws LambdaConversionException {
        String name =
                factoryType == null
                        ? interfaceMethodName
                        : methodName(
                                factoryType.returnType(), interfaceMethodName, dynamicMethodType);
        return LambdaMetafactory.metafactory(
                caller, name, factoryType, interfaceMethodType, implementation, dynamicMethodType);
    }

    /** {@code LambdaMetafactory.altMetafactory}, called directly; see {@link #metafactory}. */
    public static CallSite altMetafactory(
            MethodHandles.Lookup caller,
            String interfaceMethodName,
            MethodType factoryType,
            Object... arguments)
            throws LambdaConversionException {
        if (arguments.length < 3 || !(arguments[2] instanceof MethodType)) {
            throw new IllegalArgumentException("illegal or missing argument");
        }
        String name =
                factoryType == null
                        ? interfaceMethodName
                        : methodName(
                                factoryType.returnType(),
                                interfaceMethodName,
                                (MethodType) arguments[2]);
        return LambdaMetafactory.altMetafactory(caller, name, factoryType, arguments);
    }

    /** {@code ConstantBootstraps.getStaticFinal(lookup, name, type, declaring)}. */
    public static Object getStaticFinal(
            MethodHandles.Lookup lookup, String name, Class<?> type, Class<?> declaring) {
        return ConstantBootstraps.getStaticFinal(
                lookup, fieldName(declaring, name), type, declaring);
    }

    /**
     * {@code ConstantBootstraps.getStaticFinal(lookup, name, type)}: the type declares the field.
     */
    public static Object getStaticFinal(MethodHandles.Lookup lookup, String name, Class<?> type) {
        return ConstantBootstraps.getStaticFinal(lookup, fieldName(type, name), type);
    }

    /** {@code ConstantBootstraps.fieldVarHandle(lookup, name, type, declaring, fieldType)}. */
    public static VarHandle fieldVarHandle(
            MethodHandles.Lookup lookup,
            String name,
            Class<VarHandle> type,
            Class<?> declaring,
            Class<?> fieldType) {
        return ConstantBootstraps.fieldVarHandle(
                lookup, fieldName(declaring, name), type, declaring, fieldType);
    }

    /**
     * {@code ConstantBootstraps.staticFieldVarHandle(lookup, name, type, declaring, fieldType)}.
     */
    public static VarHandle staticFieldVarHandle(
            MethodHandles.Lookup lookup,
            String name,
            Class<VarHandle> type,
            Class<?> declaring,
            Class<?> fieldType) {
        return ConstantBootstraps.staticFieldVarHandle(
                lookup, fieldName(declaring, name), type, declaring, fieldType);
    }

    /**
     * {@code MethodType.fromMethodDescriptorString(descriptor, loader)}: every {@code L...;}
     * segment is mapped as a class name. The loader is the caller's own argument, unchanged.
     * Nothing is allocated for a descriptor with no segment that changes.
     */
    public static MethodType fromMethodDescriptorString(String descriptor, ClassLoader loader) {
        return MethodType.fromMethodDescriptorString(
                descriptor == null ? null : mapDescriptor(descriptor), loader);
    }

    /**
     * The descriptor with each {@code L...;} segment mapped as a class name, or the argument itself
     * when none changes. A segment is only looked at (a copy of its name made) when it starts with
     * a game package, so a descriptor of JDK types costs a scan and no allocation.
     */
    static String mapDescriptor(String descriptor) {
        StringBuilder mapped = null;
        int length = descriptor.length();
        int copied = 0;
        int i = 0;
        while (i < length) {
            char c = descriptor.charAt(i++);
            if (c != 'L') {
                continue;
            }
            int end = descriptor.indexOf(';', i);
            if (end < 0) {
                break; // malformed: the original call reports it
            }
            if (descriptor.startsWith("net/minecraft/", i)
                    || descriptor.startsWith("org/bukkit/craftbukkit/", i)) {
                String dotted = descriptor.substring(i, end).replace('/', '.');
                String target = mapClassName(dotted);
                if (!target.equals(dotted)) {
                    if (mapped == null) {
                        mapped = new StringBuilder(length + 16);
                    }
                    mapped.append(descriptor, copied, i).append(target.replace('.', '/'));
                    copied = end;
                }
            }
            i = end;
        }
        if (mapped == null) {
            return descriptor;
        }
        return mapped.append(descriptor, copied, length).toString();
    }

    // ---- class bytes handed to defineClass ---------------------------------------------------

    /**
     * The bytes a plugin class loader's {@code defineClass(..., bytes, offset, length, ...)} should
     * define: the range, copied, then redirected like a plugin class (Paper runs {@code
     * ReflectionRemapper.processClass} on them, the reflection rewrite only, not the legacy API
     * rewrite). A failure keeps the bytes and logs at WARN, as Paper does. Called by the bridge
     * methods that the rewriter adds to a class loader subclass. Redirect target, not API; no
     * compatibility promise.
     */
    public static byte[] definedBytes(byte[] bytes, int offset, int length) {
        byte[] slice = new byte[length];
        System.arraycopy(bytes, offset, slice, 0, length);
        return ReflectionRedirects.processDefined(slice);
    }

    /** Like {@link #definedBytes(byte[], int, int)} for the remaining bytes of a buffer. */
    public static byte[] definedBytes(ByteBuffer buffer) {
        byte[] slice = new byte[buffer.remaining()];
        if (buffer.hasArray()) {
            System.arraycopy(
                    buffer.array(),
                    buffer.position() + buffer.arrayOffset(),
                    slice,
                    0,
                    slice.length);
        } else {
            buffer.get(slice);
        }
        return ReflectionRedirects.processDefined(slice);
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

    static String methodName(Class<?> type, String name, MethodType parameters) {
        ReflectionIndex index = ReflectionIndexHolder.current();
        return index == null || name == null || type == null
                ? name
                : index.view(type).methodByType(name, parameters);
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
