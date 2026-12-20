// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

/**
 * Where the run-time reflection proxy finds the {@link ReflectionIndex} (ADR-017 Amendment C). The
 * remap stage publishes the index the first time it obtains the mapping file; the proxy only reads
 * it. Nothing here ever downloads, parses or touches the disk: with no index published, {@link
 * #current()} is null and member mapping is off.
 *
 * <p>One {@code volatile} field: a reader sees either no index or a complete, immutable one. The
 * class lives in {@code plugin-runtime} and is delegated to the plugin layer, so both layers share
 * this one instance.
 */
public final class ReflectionIndexHolder {

    private static volatile ReflectionIndex current;

    private ReflectionIndexHolder() {}

    /** The published index, or null when no Spigot-mapped plugin has made the stage load one. */
    public static ReflectionIndex current() {
        return current;
    }

    /** Publishes an index; it replaces any earlier one. Package-private: see Amendment D. */
    static void publish(ReflectionIndex index) {
        current = java.util.Objects.requireNonNull(index, "index");
    }

    /** Removes the published index. Package-private; tests use {@code ReflectionIndexTesting}. */
    static void clear() {
        current = null;
    }
}
