// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Supplies the Mojang-to-Spigot mapping file the plugin remapper reads (ADR-017). The bootstrap
 * owns the download, so the Paper binding and the plugin runtime never open a socket.
 *
 * <p>Nothing is downloaded or written until {@link #reobfTiny()} is called, and the caller does so
 * only when a Spigot-mapped plugin that holds an NMS grant needs remapping.
 */
public interface MappingsProvider {

    /**
     * The verified {@code reobf.tiny} on local disk. Blocking: the first call may download about 50
     * MB. The result is remembered, so later calls return at once.
     *
     * @return the file, or empty when it is unavailable (remapping switched off, download or
     *     verification failed; the reason has already been logged)
     */
    @AnyThread
    Optional<Path> reobfTiny();
}
