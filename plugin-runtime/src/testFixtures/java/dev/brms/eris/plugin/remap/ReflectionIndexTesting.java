// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

/**
 * The test-only seam to the {@link ReflectionIndexHolder}, which has no public mutator (ADR-017
 * Amendment D, ruling 6): every plugin class loader can see {@code dev.brms.eris.plugin.*}, so a
 * public {@code publish} or {@code clear} would let a plugin switch member remapping off for the
 * others. This class is in the {@code testFixtures} source set of {@code plugin-runtime} and never
 * reaches the runtime jar.
 */
public final class ReflectionIndexTesting {

    private ReflectionIndexTesting() {}

    public static void publish(ReflectionIndex index) {
        ReflectionIndexHolder.publish(index);
    }

    public static void clear() {
        ReflectionIndexHolder.clear();
    }
}
