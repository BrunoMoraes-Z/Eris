// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.MappingsProvider;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Reads the lazy mappings supplier the bootstrap publishes in the JVM-wide system properties table
 * (ADR-017 Amendment A). Only JDK types cross the loader boundary: the value is a {@code
 * Supplier<Optional<Path>>}, checked with {@code instanceof} and never cast unchecked.
 *
 * <p>Nothing touches the property until {@link #reobfTiny()} is called, so a server without
 * plugins, or without a Spigot-mapped plugin that holds an NMS grant, never reads it, downloads
 * nothing and logs nothing. The supplier is called at most once; its outcome is remembered.
 */
public final class BootstrapMappings implements MappingsProvider {

    /** The system property the bootstrap publishes; equals {@code LaunchChannels.MAPPINGS_KEY}. */
    public static final String KEY = "eris.bridge.reobfTiny";

    private final System.Logger logger;
    private Optional<Path> result;

    public BootstrapMappings(System.Logger logger) {
        this.logger = logger;
    }

    @Override
    public synchronized Optional<Path> reobfTiny() {
        if (result == null) {
            result = resolve();
        }
        return result;
    }

    private Optional<Path> resolve() {
        Object published = System.getProperties().get(KEY);
        if (!(published instanceof Supplier<?> supplier)) {
            return Optional.empty();
        }
        try {
            if (supplier.get() instanceof Optional<?> optional
                    && optional.orElse(null) instanceof Path path) {
                return Optional.of(path);
            }
            return Optional.empty();
        } catch (RuntimeException e) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "The Spigot mappings supplier failed; remapping is unavailable: {0}",
                    e.toString());
            return Optional.empty();
        }
    }
}
