// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.reflect;

import java.lang.invoke.CallSite;
import java.lang.invoke.ConstantBootstraps;
import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Properties;

/**
 * The {@code MethodHandles.Lookup} family, the bootstrap methods called directly and {@code
 * MethodType.fromMethodDescriptorString} (ADR-017 Amendment C, phase 2). Every probe uses a public
 * member of a public game class whose Spigot name differs from its Mojang name, so a probe only
 * succeeds when the name is mapped, and the unmapped outcome (an exception) differs from the mapped
 * one. No {@code privateLookupIn} and no {@code setAccessible}: access is not what is under test.
 *
 * <p>This is its own class so that a failure to process it on either server cannot hide the probes
 * of {@link ReflectPlugin}.
 */
final class LookupProbes {

    private final ReflectPlugin plugin;
    private final Properties names;
    private final ClassLoader loader;
    private final Object world;

    LookupProbes(ReflectPlugin plugin, Properties names, ClassLoader loader, Object world) {
        this.plugin = plugin;
        this.names = names;
        this.loader = loader;
        this.world = world;
    }

    private static String type(MethodHandle handle) {
        return handle.type().toString();
    }

    private static String varType(VarHandle handle) {
        return handle.varType().getSimpleName();
    }

    /** What an interface method call on {@code instance} returns, unwrapping the reflection. */
    private static String call(Object instance, Method method) throws Exception {
        try {
            return String.valueOf(method.invoke(instance));
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            return cause.getClass().getSimpleName();
        }
    }

    private static Object factory(CallSite site) throws Exception {
        try {
            return site.getTarget().invoke();
        } catch (Exception | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    static String hello() {
        return "hello";
    }

    void run() throws Exception {
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        Class<?> level = Class.forName(names.getProperty("class.level"));
        Class<?> random = Class.forName(names.getProperty("class.randomsource"));
        Class<?> key = Class.forName(names.getProperty("class.resourcekey"));
        Class<?> mth = Class.forName(names.getProperty("class.mth"));
        Class<?> serializable = Class.forName(names.getProperty("class.stringrep"));
        String gameTime = names.getProperty("method.inherited");
        String randomField = names.getProperty("field.inherited");
        String staticField = names.getProperty("field.static");

        plugin.probe(
                "P20",
                () -> type(lookup.findVirtual(level, gameTime, MethodType.methodType(long.class))));
        plugin.probe(
                "P21",
                () ->
                        type(
                                lookup.findStatic(
                                        mth,
                                        names.getProperty("method.static"),
                                        MethodType.methodType(int.class, float.class))));
        // The mapped method exists, so the JDK reaches the special-caller check and refuses it;
        // the unmapped name is a NoSuchMethodException.
        plugin.probe(
                "P22",
                () ->
                        type(
                                lookup.findSpecial(
                                        level,
                                        gameTime,
                                        MethodType.methodType(long.class),
                                        LookupProbes.class)));
        plugin.probe("P23", () -> type(lookup.findGetter(level, randomField, random)));
        plugin.probe("P24", () -> type(lookup.findSetter(level, randomField, random)));
        plugin.probe("P25", () -> type(lookup.findStaticGetter(level, staticField, key)));
        plugin.probe("P26", () -> type(lookup.findStaticSetter(level, staticField, key)));
        plugin.probe("P27", () -> varType(lookup.findVarHandle(level, randomField, random)));
        plugin.probe("P28", () -> varType(lookup.findStaticVarHandle(level, staticField, key)));
        plugin.probe(
                "P29", () -> type(lookup.bind(world, gameTime, MethodType.methodType(long.class))));
        plugin.probe(
                "P30", () -> lookup.findClass(names.getProperty("class.level")).getSimpleName());
        plugin.probe(
                "P31",
                () ->
                        lookup.findClass(
                                        "org.bukkit.craftbukkit."
                                                + names.getProperty("cb.token")
                                                + ".CraftServer")
                                .getSimpleName());
        // findConstructor has no name to map and Paper has no rule for it.
        plugin.probe(
                "P32",
                () ->
                        type(
                                lookup.findConstructor(
                                        String.class, MethodType.methodType(void.class))));
        plugin.probe(
                "P33",
                () ->
                        MethodType.fromMethodDescriptorString(
                                        "(L"
                                                + names.getProperty("class.level").replace('.', '/')
                                                + ";)V",
                                        loader)
                                .toString());
        plugin.probe(
                "P34",
                () ->
                        MethodType.fromMethodDescriptorString(
                                        "([L"
                                                + names.getProperty("class.level").replace('.', '/')
                                                + ";I)Ljava/lang/String;",
                                        loader)
                                .toString());

        String serializedName = names.getProperty("method.sam");
        Method named = serializable.getMethod(serializedName);
        MethodHandle impl =
                lookup.findStatic(LookupProbes.class, "hello", MethodType.methodType(String.class));
        // The interface method is named by its Spigot name: only a mapped name implements it.
        plugin.probe(
                "P35",
                () -> {
                    CallSite site =
                            LambdaMetafactory.metafactory(
                                    lookup,
                                    serializedName,
                                    MethodType.methodType(serializable),
                                    MethodType.methodType(String.class),
                                    impl,
                                    MethodType.methodType(String.class));
                    return call(factory(site), named);
                });
        plugin.probe(
                "P36",
                () -> {
                    CallSite site =
                            LambdaMetafactory.altMetafactory(
                                    lookup,
                                    serializedName,
                                    MethodType.methodType(serializable),
                                    MethodType.methodType(String.class),
                                    impl,
                                    MethodType.methodType(String.class),
                                    0);
                    return call(factory(site), named);
                });
        plugin.probe(
                "P37",
                () ->
                        String.valueOf(
                                ConstantBootstraps.getStaticFinal(
                                        lookup, staticField, key, level)));
        plugin.probe(
                "P38",
                () ->
                        varType(
                                ConstantBootstraps.fieldVarHandle(
                                        lookup, randomField, VarHandle.class, level, random)));
        plugin.probe(
                "P39",
                () ->
                        varType(
                                ConstantBootstraps.staticFieldVarHandle(
                                        lookup, staticField, VarHandle.class, level, key)));
    }
}
