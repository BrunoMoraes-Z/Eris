// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import java.nio.file.Path;

/**
 * How plugin libraries are resolved (ADR-026), read from {@code config/eris/libraries.toml} by the
 * platform and handed to the binding.
 *
 * @param directory the local repository (Maven layout), outside every lock root: {@code
 *     <server>/.eris/plugin-libraries}
 * @param mirror a URL that replaces Maven Central for {@code libraries:} and for any repository a
 *     plugin names that is Central, or empty for none
 * @param connectTimeoutSeconds connection timeout of the resolver's transport
 * @param requestTimeoutSeconds request (socket and connection-request) timeout; a stalled server
 *     fails the plugin after this long
 * @param offline use only the local repository; a missing artifact fails the plugin
 * @param allowInsecure allow plain {@code http://} repositories that are not local (loopback is
 *     always allowed)
 */
public record LibraryConfig(
        Path directory,
        String mirror,
        int connectTimeoutSeconds,
        int requestTimeoutSeconds,
        boolean offline,
        boolean allowInsecure) {

    /** The resolver's own connect timeout, kept (Maven Resolver 1.9.18: 10 000 ms). */
    public static final int DEFAULT_CONNECT_TIMEOUT_SECONDS = 10;

    /** Three minutes; the resolver's own default is 30 minutes (ADR-026, owner's decision). */
    public static final int DEFAULT_REQUEST_TIMEOUT_SECONDS = 180;

    public LibraryConfig {
        mirror = mirror == null ? "" : mirror;
    }

    /** The defaults: Central, 10 s and 180 s, online, plain HTTP allowed (as Paper). */
    public static LibraryConfig defaults(Path directory) {
        return new LibraryConfig(
                directory,
                "",
                DEFAULT_CONNECT_TIMEOUT_SECONDS,
                DEFAULT_REQUEST_TIMEOUT_SECONDS,
                false,
                true);
    }
}
