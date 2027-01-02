// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.event;

import java.lang.invoke.CallSite;
import java.lang.invoke.LambdaConversionException;
import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.function.Consumer;

/** Builds {@link EventInvoker}s for listener methods. */
public final class ListenerInvokers {

    private ListenerInvokers() {}

    /**
     * Binds {@code method} on {@code listener}. The method takes one parameter (the event type) and
     * may have any visibility. Uses {@code LambdaMetafactory}; if the event or listener type is not
     * accessible to a generated class it falls back to a bound {@link MethodHandle}, which is still
     * not reflection.
     */
    public static EventInvoker create(Object listener, Method method)
            throws IllegalAccessException {
        Class<?> owner = method.getDeclaringClass();
        MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(owner, MethodHandles.lookup());
        MethodHandle implementation = lookup.unreflect(method);
        Class<?> eventType = method.getParameterTypes()[0];
        // Bukkit calls a static handler method with the listener ignored, so it is bound with no
        // receiver (some plugins register static handlers).
        boolean isStatic = java.lang.reflect.Modifier.isStatic(method.getModifiers());
        try {
            // A java.util.function.Consumer, not an EventInvoker: the generated class is defined
            // beside the listener, whose loader sees the JDK and the event types but not Eris's
            // own classes. With an EventInvoker every plugin listener fell back to a method
            // handle the compiler cannot inline.
            CallSite site =
                    LambdaMetafactory.metafactory(
                            lookup,
                            "accept",
                            isStatic
                                    ? MethodType.methodType(Consumer.class)
                                    : MethodType.methodType(Consumer.class, owner),
                            MethodType.methodType(void.class, Object.class),
                            implementation,
                            MethodType.methodType(void.class, eventType));
            @SuppressWarnings("unchecked")
            Consumer<Object> call =
                    (Consumer<Object>)
                            (isStatic
                                    ? site.getTarget().invoke()
                                    : site.getTarget().invoke(listener));
            return call::accept;
        } catch (LambdaConversionException | LinkageError e) {
            return viaMethodHandle(isStatic ? null : listener, implementation);
        } catch (Throwable t) {
            throw new IllegalStateException("Cannot bind listener " + method, t);
        }
    }

    private static EventInvoker viaMethodHandle(Object listener, MethodHandle implementation) {
        MethodHandle bound =
                (listener == null ? implementation : implementation.bindTo(listener))
                        .asType(MethodType.methodType(void.class, Object.class));
        return event -> {
            bound.invokeExact(event);
        };
    }
}
