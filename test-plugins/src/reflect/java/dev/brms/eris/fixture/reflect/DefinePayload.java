// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.reflect;

/**
 * The class that {@link DefineProbes} defines through {@code defineClass}. Nothing refers to it by
 * name: it is read as raw bytes from the jar, so the plugin class loader's own transformer never
 * sees it. Its one call is a plain {@code Class.forName}.
 */
public final class DefinePayload {

    private DefinePayload() {}

    public static Class<?> run(String name) throws ClassNotFoundException {
        return Class.forName(name);
    }
}
