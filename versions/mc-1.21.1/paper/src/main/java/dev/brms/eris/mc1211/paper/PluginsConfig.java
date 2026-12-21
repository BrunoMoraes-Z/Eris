// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import java.nio.file.Path;

/**
 * The binding's read side of {@code eris.toml} (ADR-032): the {@code [plugins]} switches, read
 * through {@link ErisConfigFile} with {@link ErisConfigDefaults} as the fallback. Nothing here
 * reaches plugin code. A missing file, a missing key, a wrong type or an unreadable file all mean
 * the default, so a bad value never stops the server.
 */
final class PluginsConfig {

    private PluginsConfig() {}

    /** {@code eris.toml} beside the plugins directory, or {@code null} without a parent. */
    static Path file(Path pluginsDirectory) {
        Path root = pluginsDirectory.toAbsolutePath().getParent();
        return root == null ? null : root.resolve(ErisConfigFile.FILE_NAME);
    }

    /** The file as it is now (re-read on every call; no cached text). */
    static ErisConfigFile read(Path pluginsDirectory) {
        Path file = file(pluginsDirectory);
        if (file == null) {
            return ErisConfigFile.empty();
        }
        try {
            return ErisConfigFile.read(file);
        } catch (java.io.IOException | RuntimeException unreadable) {
            return ErisConfigFile.empty();
        }
    }

    /** A boolean key of {@code [plugins]}. */
    static boolean flag(Path pluginsDirectory, String key, boolean fallback) {
        return read(pluginsDirectory).getBoolean(ErisConfigDefaults.PLUGINS, key, fallback);
    }
}
