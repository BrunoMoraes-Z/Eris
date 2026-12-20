// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

/**
 * Keys of the JVM-wide system properties table through which the bootstrap hands lazy services to
 * the platform (ADR-017 Amendment A). Only JDK types cross the loader boundary. The platform
 * declares its own copy of each key because it cannot see this module; a contract test pins them.
 */
public final class LaunchChannels {

    /** Holds a {@code Supplier<Optional<Path>>}: the lazy source of {@code reobf.tiny}. */
    public static final String MAPPINGS_KEY = "eris.bridge.reobfTiny";

    private LaunchChannels() {}
}
