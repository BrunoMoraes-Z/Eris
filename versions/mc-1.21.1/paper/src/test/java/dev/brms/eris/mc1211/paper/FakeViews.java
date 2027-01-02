// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The views of one fake entity (ADR-072 Amendment A). Each keeps what it is told: {@code
 * setDamage(3)} makes {@code damage()} answer 3, and a member with a key, as {@code flag(SMALL)},
 * is kept per key. A value a test did not give fails the test, so that no neutral answer passes for
 * the game's.
 */
final class FakeViews {

    private final Map<Class<?>, Object> views = new ConcurrentHashMap<>();
    private final Map<String, Object> values = new ConcurrentHashMap<>();

    /** The calls that are neither a read nor a setter, in order. */
    final List<String> calls = new CopyOnWriteArrayList<>();

    /** Gives the entity the view. */
    <T> T add(Class<T> type) {
        Object view =
                Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "equals" -> proxy == args[0];
                                    case "toString" -> type.getSimpleName();
                                    default -> answer(type, proxy, method, args);
                                });
        views.put(type, view);
        return type.cast(view);
    }

    /** What the member answers from now on; {@code name} as in {@code "flag SMALL"} with a key. */
    FakeViews put(Class<?> type, String name, Object value) {
        values.put(type.getSimpleName() + "#" + name, value);
        return this;
    }

    Object value(Class<?> type, String name) {
        return values.get(type.getSimpleName() + "#" + name);
    }

    <T> Optional<T> view(Class<T> type) {
        return Optional.ofNullable(type.cast(views.get(type)));
    }

    private Object answer(Class<?> type, Object proxy, Method method, Object[] args)
            throws Throwable {
        if (method.isDefault()) {
            return InvocationHandler.invokeDefault(proxy, method, args);
        }
        String name = method.getName();
        int count = args == null ? 0 : args.length;
        if (name.startsWith("set") && count > 0) {
            String read = Character.toLowerCase(name.charAt(3)) + name.substring(4);
            put(type, count == 2 ? read + " " + args[0] : read, args[count - 1]);
            return null;
        }
        if (method.getReturnType() == void.class) {
            calls.add(name + (args == null ? "" : " " + Arrays.toString(args)));
            return null;
        }
        Object value = value(type, count == 1 ? name + " " + args[0] : name);
        if (value == null) {
            throw new AssertionError(
                    "The test gave no value for " + type.getSimpleName() + "#" + name);
        }
        return value;
    }
}
