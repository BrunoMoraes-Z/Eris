// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.library;

import dev.brms.eris.plugin.loader.LibraryConfig;

/**
 * What the Eris {@code MavenLibraryResolver} (a plugin's {@code paper-plugin.yml} loader builds one
 * with {@code new}) needs from the server: the operator's {@link LibraryConfig} and a log sink. The
 * binding installs them before it loads plugins and removes them when it closes. The resolver
 * itself is created on first use, so a server whose plugins declare no libraries never loads the
 * Maven Resolver classes (ADR-026).
 */
public final class LibrarySupport {

    private static final Object LOCK = new Object();
    private static LibraryConfig config;
    private static System.Logger logger;
    private static MavenResolver resolver;

    private LibrarySupport() {}

    /** Installs the settings of this server. */
    public static void install(LibraryConfig installed, System.Logger log) {
        synchronized (LOCK) {
            config = installed;
            logger = log;
            resolver = null;
        }
    }

    /** Removes the settings (binding close). */
    public static void uninstall() {
        synchronized (LOCK) {
            config = null;
            logger = null;
            resolver = null;
        }
    }

    /**
     * The resolver of this server, created on first use. Without an installed configuration (a
     * plugin layer used outside a server) the defaults apply, with the cache in {@code
     * .eris/plugin-libraries} of the working directory.
     */
    public static MavenResolver resolver() {
        synchronized (LOCK) {
            if (resolver == null) {
                LibraryConfig effective =
                        config != null
                                ? config
                                : LibraryConfig.defaults(
                                        java.nio.file.Path.of(".eris", "plugin-libraries")
                                                .toAbsolutePath());
                System.Logger log = logger != null ? logger : System.getLogger("eris");
                resolver = new MavenResolver(effective, log);
            }
            return resolver;
        }
    }
}
