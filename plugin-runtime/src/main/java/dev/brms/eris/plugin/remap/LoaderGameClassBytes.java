// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * {@link GameClassBytes} over a class loader of the game layer, through the public {@link
 * ClassLoader#getResourceAsStream}. Nothing is loaded or initialised: only the bytes are read.
 */
public final class LoaderGameClassBytes implements GameClassBytes {

    private final ClassLoader loader;

    /**
     * @param loader the platform's class loader, the one that defines the Minecraft classes
     */
    public LoaderGameClassBytes(ClassLoader loader) {
        this.loader = Objects.requireNonNull(loader, "loader");
    }

    @Override
    public byte[] read(String internalName) {
        try (InputStream in = loader.getResourceAsStream(internalName + ".class")) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }
}
