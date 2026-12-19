// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.event;

import java.lang.invoke.CallSite;
import java.lang.invoke.LambdaConversionException;
import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;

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
        try {
            CallSite site =
                    LambdaMetafactory.metafactory(
                            lookup,
                            "invoke",
                            MethodType.methodType(EventInvoker.class, owner),
                            MethodType.methodType(void.class, Object.class),
                            implementation,
                            MethodType.methodType(void.class, eventType));
            return (EventInvoker) site.getTarget().invoke(listener);
        } catch (LambdaConversionException | LinkageError e) {
            return viaMethodHandle(listener, implementation);
        } catch (Throwable t) {
            throw new IllegalStateException("Cannot bind listener " + method, t);
        }
    }

    private static EventInvoker viaMethodHandle(Object listener, MethodHandle implementation) {
        MethodHandle bound =
                implementation
                        .bindTo(listener)
                        .asType(MethodType.methodType(void.class, Object.class));
        return event -> {
            bound.invokeExact(event);
        };
    }
}
