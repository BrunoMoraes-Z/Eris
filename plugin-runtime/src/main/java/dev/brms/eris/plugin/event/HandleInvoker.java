// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.event;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;

/**
 * The template of the invoker of one listener method. It is never used as it is: {@link
 * ListenerInvokers} defines a hidden copy of it per method, with the method's handle as class data.
 * A handle in a {@code static final} field is a constant to the compiler, so the listener is called
 * as directly as by a lambda, and unlike a lambda this works for a class of any loader: {@code
 * LambdaMetafactory} needs a lookup with full privilege on the listener's class, which Eris does
 * not get across class loaders.
 */
final class HandleInvoker implements EventInvoker {

    private static final MethodHandle METHOD = method();

    private static MethodHandle method() {
        try {
            return MethodHandles.classData(
                    MethodHandles.lookup(),
                    java.lang.constant.ConstantDescs.DEFAULT_NAME,
                    MethodHandle.class);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void invoke(Object event) throws Throwable {
        METHOD.invokeExact(event);
    }
}
