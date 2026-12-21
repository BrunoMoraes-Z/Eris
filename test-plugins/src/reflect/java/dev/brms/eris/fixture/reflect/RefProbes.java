// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.reflect;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Properties;

/**
 * Method references and a lambda with a body, over the same reflective methods (ADR-017 Amendment D
 * ruling 5). A method reference compiles to an {@code invokedynamic} whose bootstrap arguments hold
 * a {@code MethodHandle} constant for the target, not a call instruction. The interfaces here
 * declare {@code throws Exception} and match the target's shape exactly, so javac emits the handle
 * of the target itself (a {@code lambda$} bridge would hide it).
 *
 * <p>The first probe is a control: a direct {@code Class.forName} in this class. If a server failed
 * to process the whole class, the control would show it.
 */
final class RefProbes {

    interface ForName {
        Class<?> apply(String name) throws Exception;
    }

    interface ForName3 {
        Class<?> apply(String name, boolean initialize, ClassLoader loader) throws Exception;
    }

    interface Load {
        Class<?> apply(ClassLoader loader, String name) throws Exception;
    }

    interface GetMethod {
        Method apply(Class<?> type, String name, Class<?>... parameters) throws Exception;
    }

    interface GetField {
        Field apply(Class<?> type, String name) throws Exception;
    }

    interface FindVirtual {
        MethodHandle apply(MethodHandles.Lookup lookup, Class<?> type, String name, MethodType t)
                throws Exception;
    }

    private final ReflectPlugin plugin;
    private final Properties names;
    private final ClassLoader loader;
    private final Class<?> receiver;

    RefProbes(ReflectPlugin plugin, Properties names, ClassLoader loader, Class<?> receiver) {
        this.plugin = plugin;
        this.names = names;
        this.loader = loader;
        this.receiver = receiver;
    }

    void run() throws Exception {
        String level = names.getProperty("class.level");
        plugin.probe("P50", () -> Class.forName(level).getSimpleName());

        ForName forName = Class::forName;
        plugin.probe("P51", () -> forName.apply(level).getSimpleName());

        Class<?> levelClass = Class.forName(level);
        GetMethod getMethod = Class::getMethod;
        plugin.probe(
                "P52",
                () ->
                        ReflectPlugin.member(
                                getMethod.apply(receiver, names.getProperty("method.inherited"))));

        GetField getDeclaredField = Class::getDeclaredField;
        plugin.probe(
                "P53",
                () ->
                        ReflectPlugin.member(
                                getDeclaredField.apply(
                                        receiver, names.getProperty("field.declared"))));

        FindVirtual findVirtual = MethodHandles.Lookup::findVirtual;
        plugin.probe(
                "P54",
                () ->
                        findVirtual
                                .apply(
                                        MethodHandles.lookup(),
                                        levelClass,
                                        names.getProperty("method.inherited"),
                                        MethodType.methodType(long.class))
                                .type()
                                .toString());

        // Neither of these is rewritten by Paper (the 3-argument forName and loadClass are the
        // labelled supersets of the direct calls only), so they print what an unmapped call does.
        ForName3 forName3 = Class::forName;
        plugin.probe("P55", () -> forName3.apply(level, true, loader).getSimpleName());
        Load load = ClassLoader::loadClass;
        plugin.probe("P56", () -> load.apply(loader, level).getSimpleName());

        // A lambda with a body: an ordinary invokestatic inside a synthetic method.
        ForName body = n -> Class.forName(n);
        plugin.probe("P57", () -> body.apply(level).getSimpleName());
    }
}
