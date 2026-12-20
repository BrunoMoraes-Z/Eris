// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import org.bukkit.NamespacedKey;

/**
 * A value of an API interface that is known only by its key (see {@link ErisRegistryAccess}).
 * {@code getKey}, {@code key}, {@code equals}, {@code hashCode} and {@code toString} work; every
 * other abstract member throws an error naming the member.
 */
final class KeyedValue implements InvocationHandler {

    private final Class<?> type;
    private final NamespacedKey key;

    private KeyedValue(Class<?> type, NamespacedKey key) {
        this.type = type;
        this.key = key;
    }

    static Object of(Class<?> type, String key) {
        return Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[] {type},
                new KeyedValue(type, NamespacedKey.fromString(key)));
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        return switch (method.getName()) {
            case "getKey", "key" -> key;
            case "equals" ->
                    args[0] != null
                            && Proxy.isProxyClass(args[0].getClass())
                            && Proxy.getInvocationHandler(args[0]) instanceof KeyedValue other
                            && other.type == type
                            && other.key.equals(key);
            case "hashCode" -> key.hashCode();
            case "toString" -> type.getSimpleName() + "{" + key + "}";
            default -> {
                if (method.isDefault()) {
                    yield InvocationHandler.invokeDefault(proxy, method, args);
                }
                throw Unsupported.method(type.getSimpleName() + "#" + method.getName() + "(...)");
            }
        };
    }
}
