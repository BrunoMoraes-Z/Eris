// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

/**
 * The seam between a plugin jar and {@code defineClass}: a place for a bytecode transformer such as
 * the optional Spigot-mapping remapper (roadmap L1, ADR-017) without touching class loading again.
 *
 * <p>{@link #IDENTITY} is the default. A loader holding it takes the unmodified {@code
 * URLClassLoader} path, so the seam costs one reference comparison per class load and nothing on
 * any other path.
 */
@FunctionalInterface
public interface PluginClassTransformer {

    /** Leaves every class unchanged. */
    PluginClassTransformer IDENTITY = (className, bytes) -> bytes;

    /**
     * @param className binary name of the class being defined
     * @param classBytes the class file as read from the plugin jar; must not be modified in place
     * @return the class file to define; the same array when nothing changes. Never null: a null
     *     result, or a {@link RuntimeException}, makes the loader throw a {@link ClassFormatError}
     *     that names the plugin and the class, so only the plugin that needs the class fails
     */
    byte[] transform(String className, byte[] classBytes);
}
