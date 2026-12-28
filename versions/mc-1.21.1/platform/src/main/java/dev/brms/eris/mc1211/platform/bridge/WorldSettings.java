// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import java.io.IOException;
import java.nio.file.Path;
import org.slf4j.Logger;

/**
 * The {@code [plugins] create-worlds} switch of {@code eris.toml} (ADR-068 section 11), read once
 * when the plugins start. Off by default, and off when the file or the value cannot be read.
 */
public final class WorldSettings {

    static boolean createWorlds = ErisConfigDefaults.CREATE_WORLDS;

    private WorldSettings() {}

    /** Reads the switch from {@code file}, which may not exist. */
    public static void load(Path file, Logger logger) {
        createWorlds = ErisConfigDefaults.CREATE_WORLDS;
        try {
            createWorlds =
                    ErisConfigFile.read(file)
                            .getBoolean(
                                    ErisConfigDefaults.PLUGINS,
                                    "create-worlds",
                                    ErisConfigDefaults.CREATE_WORLDS);
        } catch (IOException | RuntimeException e) {
            logger.warn("Eris could not read create-worlds of {}; it stays off", file, e);
        }
    }
}
