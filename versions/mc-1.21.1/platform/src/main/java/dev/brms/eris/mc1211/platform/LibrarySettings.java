// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlParser;
import dev.brms.eris.plugin.loader.LibraryConfig;
import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.slf4j.Logger;

/**
 * How plugin libraries are resolved (ADR-026), read from {@code config/eris/libraries.toml} when
 * the plugins start. The file is never created, so a server without plugins touches nothing, and an
 * absent file means the defaults, which follow Paper (Maven Central, plain HTTP allowed) with a
 * three-minute request timeout instead of the resolver's thirty:
 *
 * <pre>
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

    /** The file below {@code config/eris}. */
    static final String FILE = "libraries.toml";

    private LibrarySettings() {}

    /**
     * @param file {@code config/eris/libraries.toml}, which may not exist
     * @param directory the local repository, {@code <server>/.eris/plugin-libraries}
     */
    static LibraryConfig load(Path file, Path directory, Logger logger) {
        LibraryConfig defaults = LibraryConfig.defaults(directory);
        if (!Files.isRegularFile(file)) {
            return defaults;
        }
        Config config;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            config = new TomlParser().parse(reader);
        } catch (IOException | RuntimeException | LinkageError e) {
            logger.warn("Eris could not read {}; using the default library settings", file, e);
            return defaults;
        }
        return new LibraryConfig(
                directory,
                mirror(config, file, logger),
                seconds(
                        config,
                        "connect-timeout-seconds",
                        defaults.connectTimeoutSeconds(),
                        file,
                        logger),
                seconds(
                        config,
                        "request-timeout-seconds",
                        defaults.requestTimeoutSeconds(),
                        file,
                        logger),
                flag(config, "offline", defaults.offline(), file, logger),
                flag(config, "allow-insecure", defaults.allowInsecure(), file, logger));
    }

    private static String mirror(Config config, Path file, Logger logger) {
        Object value = config.get("mirror");
        if (value == null) {
            return "";
        }
        if (value instanceof String text) {
            String trimmed = text.trim();
            if (trimmed.isEmpty()) {
                return "";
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
                "{}: mirror must be an http:// or https:// URL, not {}; using Maven Central",
                file,
                value);
        return "";
    }

    private static int seconds(Config config, String key, int fallback, Path file, Logger logger) {
        Object value = config.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number number
                && !(value instanceof Double)
                && number.longValue() >= 1
                && number.longValue() <= 86_400) {
            return number.intValue();
        }
        logger.warn(
                "{}: {} must be a whole number of seconds from 1 to 86400, not {}; using {}",
                file,
                key,
                value,
                fallback);
        return fallback;
    }

    private static boolean flag(
            Config config, String key, boolean fallback, Path file, Logger logger) {
        Object value = config.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Boolean flag) {
            return flag;
        }
        logger.warn("{}: {} must be true or false, not {}; using {}", file, key, value, fallback);
        return fallback;
    }
}
