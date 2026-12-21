// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import java.io.IOException;
import java.nio.file.Path;
import org.slf4j.Logger;

/**
 * The {@code [plugins.veto]} switches of {@code eris.toml} (ADR-031 section 6), read once when the
 * plugins start. Each one says whether a plugin's cancel of that group of events is final against a
 * later mod listener. The bridge listeners consult them when they record a verdict, so a
 * switched-off group costs nothing at the wrapped hook: no verdict is ever recorded for it. There
 * is deliberately no movement switch (ADR-030).
 *
 * <p>Plain static fields: written once before any plugin event can run, so the JIT sees a stable
 * value. A malformed value is reported once and replaced by its default.
 */
public final class VetoSettings {

    /** Block break, drops, place and piston. */
    public static boolean blocks = ErisConfigDefaults.VETO_BLOCKS;

    /** Interactions with blocks, items and entities. */
    public static boolean interact = ErisConfigDefaults.VETO_INTERACT;

    /** Entity spawn, non-player teleport and damage. */
    public static boolean entities = ErisConfigDefaults.VETO_ENTITIES;

    /** Item toss and pickup. */
    public static boolean inventory = ErisConfigDefaults.VETO_INVENTORY;

    /** Chat messages. */
    public static boolean chat = ErisConfigDefaults.VETO_CHAT;

    /** Explosions. */
    public static boolean world = ErisConfigDefaults.VETO_WORLD;

    private VetoSettings() {}

    /**
     * Reads the table from {@code file}, which may not exist. An unreadable file means the
     * defaults.
     */
    public static void load(Path file, Logger logger) {
        reset();
        ErisConfigFile config;
        try {
            config = ErisConfigFile.read(file);
        } catch (IOException | RuntimeException e) {
            logger.warn(
                    "Eris could not read {}; using the default [plugins.veto] settings", file, e);
            return;
        }
        blocks = flag(config, "blocks", ErisConfigDefaults.VETO_BLOCKS, file, logger);
        interact = flag(config, "interact", ErisConfigDefaults.VETO_INTERACT, file, logger);
        entities = flag(config, "entities", ErisConfigDefaults.VETO_ENTITIES, file, logger);
        inventory = flag(config, "inventory", ErisConfigDefaults.VETO_INVENTORY, file, logger);
        chat = flag(config, "chat", ErisConfigDefaults.VETO_CHAT, file, logger);
        world = flag(config, "world", ErisConfigDefaults.VETO_WORLD, file, logger);
    }

    /** Back to the defaults. */
    public static void reset() {
        blocks = ErisConfigDefaults.VETO_BLOCKS;
        interact = ErisConfigDefaults.VETO_INTERACT;
        entities = ErisConfigDefaults.VETO_ENTITIES;
        inventory = ErisConfigDefaults.VETO_INVENTORY;
        chat = ErisConfigDefaults.VETO_CHAT;
        world = ErisConfigDefaults.VETO_WORLD;
    }

    private static boolean flag(
            ErisConfigFile config, String key, boolean fallback, Path file, Logger logger) {
        try {
            return config.getBoolean(ErisConfigDefaults.PLUGINS_VETO, key).orElse(fallback);
        } catch (ErisConfigFile.TypeMismatch e) {
            logger.warn(
                    "{}: [{}] {} must be true or false, not {}; using {}",
                    file,
                    ErisConfigDefaults.PLUGINS_VETO,
                    key,
                    e.found(),
                    fallback);
            return fallback;
        }
    }
}
