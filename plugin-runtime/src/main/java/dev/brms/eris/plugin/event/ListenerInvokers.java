// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.event;

import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;

/** Builds {@link EventInvoker}s for listener methods. */
public final class ListenerInvokers {

    private static final byte[] TEMPLATE = template();

    private ListenerInvokers() {}

    /**
     * Binds {@code method} on {@code listener}. The method takes one parameter (the event type) and
     * may have any visibility. The invoker is a hidden class of its own around a method handle (see
     * {@link HandleInvoker}); it keeps the listener alive and is collected with it. Not reflection.
     */
    public static EventInvoker create(Object listener, Method method)
            throws IllegalAccessException {
        Class<?> owner = method.getDeclaringClass();
        MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(owner, MethodHandles.lookup());
        MethodHandle implementation = lookup.unreflect(method);
        // Bukkit calls a static handler method with the listener ignored, so it is bound with no
        // receiver (some plugins register static handlers).
        if (!java.lang.reflect.Modifier.isStatic(method.getModifiers())) {
            implementation = implementation.bindTo(listener);
        }
        MethodHandle call = implementation.asType(MethodType.methodType(void.class, Object.class));
        try {
            MethodHandles.Lookup own =
                    MethodHandles.lookup().defineHiddenClassWithClassData(TEMPLATE, call, true);
            return (EventInvoker)
                    own.findConstructor(own.lookupClass(), MethodType.methodType(void.class))
                            .invoke();
        } catch (Throwable t) {
            throw new IllegalStateException("Cannot bind listener " + method, t);
        }
    }

    private static byte[] template() {
        try (InputStream in = HandleInvoker.class.getResourceAsStream("HandleInvoker.class")) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}
