// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import dev.brms.eris.plugin.loader.LibraryConfig;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Locale;
import org.slf4j.Logger;

/**
 * How plugin libraries are resolved (ADR-026), read from the {@code [libraries]} table of {@code
 * eris.toml} (ADR-032) when the plugins start. The file is never created here, so a server without
 * plugins touches nothing, and an absent file or key means the defaults, which follow Paper (Maven
 * Central, plain HTTP allowed) with a three-minute request timeout instead of the resolver's
 * thirty:
 *
 * <pre>
 * [libraries]
 * # Replaces Maven Central for plugin libraries (an http:// or https:// URL).
 * mirror = ""
 * connect-timeout-seconds = 10
 * request-timeout-seconds = 180
 * # Use only .eris/plugin-libraries; a missing library fails its plugin.
 * offline = false
 * # Allow plain http:// repositories that are not on this machine (Paper does).
 * allow-insecure = true
 * </pre>
 *
 * A value of the wrong type or out of range is reported once and replaced by its default.
 */
final class LibrarySettings {

    /** The table of {@code eris.toml}. */
    static final String TABLE = ErisConfigDefaults.LIBRARIES;

    private LibrarySettings() {}

    /**
     * @param file {@code eris.toml} in the server root, which may not exist
     * @param directory the local repository, {@code <server>/.eris/plugin-libraries}
     */
    static LibraryConfig load(Path file, Path directory, Logger logger) {
        LibraryConfig defaults = LibraryConfig.defaults(directory);
        ErisConfigFile config;
        try {
            config = ErisConfigFile.read(file);
        } catch (IOException | RuntimeException e) {
            logger.warn("Eris could not read {}; using the default library settings", file, e);
            return defaults;
        }
        return new LibraryConfig(
                directory,
                mirror(config, file, logger),
                seconds(
                        config,
                        "connect-timeout-seconds",
                        ErisConfigDefaults.LIBRARIES_CONNECT_TIMEOUT_SECONDS,
                        file,
                        logger),
                seconds(
                        config,
                        "request-timeout-seconds",
                        ErisConfigDefaults.LIBRARIES_REQUEST_TIMEOUT_SECONDS,
                        file,
                        logger),
                flag(config, "offline", ErisConfigDefaults.LIBRARIES_OFFLINE, file, logger),
                flag(
                        config,
                        "allow-insecure",
                        ErisConfigDefaults.LIBRARIES_ALLOW_INSECURE,
                        file,
                        logger));
    }

    private static String mirror(ErisConfigFile config, Path file, Logger logger) {
        if (!config.contains(TABLE, "mirror")) {
            return ErisConfigDefaults.LIBRARIES_MIRROR;
        }
        String text = config.getString(TABLE, "mirror", null);
        if (text != null) {
            String trimmed = text.trim();
            if (trimmed.isEmpty()) {
                return ErisConfigDefaults.LIBRARIES_MIRROR;
            }
            String lower = trimmed.toLowerCase(Locale.ROOT);
            try {
                if ((lower.startsWith("http://") || lower.startsWith("https://"))
                        && URI.create(trimmed).getHost() != null) {
                    return trimmed.endsWith("/")
                            ? trimmed.substring(0, trimmed.length() - 1)
                            : trimmed;
                }
            } catch (IllegalArgumentException e) {
                // Falls through to the warning.
            }
        }
        logger.warn(
                "{}: [{}] mirror must be an http:// or https:// URL, not {}; using Maven Central",
                file,
                TABLE,
                config.raw(TABLE, "mirror").orElse(""));
        return ErisConfigDefaults.LIBRARIES_MIRROR;
    }

    private static int seconds(
            ErisConfigFile config, String key, int fallback, Path file, Logger logger) {
        if (!config.contains(TABLE, key)) {
            return fallback;
        }
        try {
            long value = config.getInteger(TABLE, key).orElse((long) fallback);
            if (value >= ErisConfigDefaults.LIBRARIES_TIMEOUT_MIN_SECONDS
                    && value <= ErisConfigDefaults.LIBRARIES_TIMEOUT_MAX_SECONDS) {
                return (int) value;
            }
        } catch (ErisConfigFile.TypeMismatch e) {
            // Falls through to the warning.
        }
        logger.warn(
                "{}: [{}] {} must be a whole number of seconds from 1 to 86400, not {}; using {}",
                file,
                TABLE,
                key,
                config.raw(TABLE, key).orElse(""),
                fallback);
        return fallback;
    }

    private static boolean flag(
            ErisConfigFile config, String key, boolean fallback, Path file, Logger logger) {
        try {
            return config.getBoolean(TABLE, key).orElse(fallback);
        } catch (ErisConfigFile.TypeMismatch e) {
            logger.warn(
                    "{}: [{}] {} must be true or false, not {}; using {}",
                    file,
                    TABLE,
                    key,
                    e.found(),
                    fallback);
            return fallback;
        }
    }
}
