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
 * is deliberately no movement switch (ADR-030). The {@code [plugins.veto.values]} switches do the
 * same for a value a plugin edited (ADR-031 Amendment A) and are independent of the cancel keys.
 *
 * <p>Plain static fields: written once before any plugin event can run, so the JIT sees a stable
 * value. A malformed value is reported once and replaced by its default.
 */
public final class VetoSettings {

    /** Block break, drops, place and piston. */
    public static boolean blocks = ErisConfigDefaults.VETO_BLOCKS;

    /** Interactions with blocks, items and entities. */
    public static boolean interact = ErisConfigDefaults.VETO_INTERACT;

    /** Entity spawn, lightning, non-player teleport and damage. */
    public static boolean entities = ErisConfigDefaults.VETO_ENTITIES;

    /** Item toss and pickup. */
    public static boolean inventory = ErisConfigDefaults.VETO_INVENTORY;

    /** Chat messages. */
    public static boolean chat = ErisConfigDefaults.VETO_CHAT;

    /** Explosions. */
    public static boolean world = ErisConfigDefaults.VETO_WORLD;

    // ---- [plugins.veto.values] (ADR-031 Amendment A): is a value a plugin edited final? ----

    /** Drop contents and the experience of a block break. */
    public static boolean valueBlocks = ErisConfigDefaults.VETO_VALUES_BLOCKS;

    /** A plugin allow of an interaction (only against a default reset). */
    public static boolean valueInteract = ErisConfigDefaults.VETO_VALUES_INTERACT;

    /** The destination of a non-player teleport. */
    public static boolean valueEntities = ErisConfigDefaults.VETO_VALUES_ENTITIES;

    /** The damage amount. */
    public static boolean valueDamage = ErisConfigDefaults.VETO_VALUES_DAMAGE;

    /** The chat text. */
    public static boolean valueChat = ErisConfigDefaults.VETO_VALUES_CHAT;

    /** The block list of an explosion. */
    public static boolean valueWorld = ErisConfigDefaults.VETO_VALUES_WORLD;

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
        blocks =
                flag(
                        config,
                        ErisConfigDefaults.PLUGINS_VETO,
                        "blocks",
                        ErisConfigDefaults.VETO_BLOCKS,
                        file,
                        logger);
        interact =
                flag(
                        config,
                        ErisConfigDefaults.PLUGINS_VETO,
                        "interact",
                        ErisConfigDefaults.VETO_INTERACT,
                        file,
                        logger);
        entities =
                flag(
                        config,
                        ErisConfigDefaults.PLUGINS_VETO,
                        "entities",
                        ErisConfigDefaults.VETO_ENTITIES,
                        file,
                        logger);
        inventory =
                flag(
                        config,
                        ErisConfigDefaults.PLUGINS_VETO,
                        "inventory",
                        ErisConfigDefaults.VETO_INVENTORY,
                        file,
                        logger);
        chat =
                flag(
                        config,
                        ErisConfigDefaults.PLUGINS_VETO,
                        "chat",
                        ErisConfigDefaults.VETO_CHAT,
                        file,
                        logger);
        world =
                flag(
                        config,
                        ErisConfigDefaults.PLUGINS_VETO,
                        "world",
                        ErisConfigDefaults.VETO_WORLD,
                        file,
                        logger);
        String values = ErisConfigDefaults.PLUGINS_VETO_VALUES;
        valueBlocks =
                flag(config, values, "blocks", ErisConfigDefaults.VETO_VALUES_BLOCKS, file, logger);
        valueInteract =
                flag(
                        config,
                        values,
                        "interact",
                        ErisConfigDefaults.VETO_VALUES_INTERACT,
                        file,
                        logger);
        valueEntities =
                flag(
                        config,
                        values,
                        "entities",
                        ErisConfigDefaults.VETO_VALUES_ENTITIES,
                        file,
                        logger);
        valueDamage =
                flag(config, values, "damage", ErisConfigDefaults.VETO_VALUES_DAMAGE, file, logger);
        valueChat = flag(config, values, "chat", ErisConfigDefaults.VETO_VALUES_CHAT, file, logger);
        valueWorld =
                flag(config, values, "world", ErisConfigDefaults.VETO_VALUES_WORLD, file, logger);
    }

    /** Back to the defaults. */
    public static void reset() {
        blocks = ErisConfigDefaults.VETO_BLOCKS;
        interact = ErisConfigDefaults.VETO_INTERACT;
        entities = ErisConfigDefaults.VETO_ENTITIES;
        inventory = ErisConfigDefaults.VETO_INVENTORY;
        chat = ErisConfigDefaults.VETO_CHAT;
        world = ErisConfigDefaults.VETO_WORLD;
        valueBlocks = ErisConfigDefaults.VETO_VALUES_BLOCKS;
        valueInteract = ErisConfigDefaults.VETO_VALUES_INTERACT;
        valueEntities = ErisConfigDefaults.VETO_VALUES_ENTITIES;
        valueDamage = ErisConfigDefaults.VETO_VALUES_DAMAGE;
        valueChat = ErisConfigDefaults.VETO_VALUES_CHAT;
        valueWorld = ErisConfigDefaults.VETO_VALUES_WORLD;
    }

    private static boolean flag(
            ErisConfigFile config,
            String table,
            String key,
            boolean fallback,
            Path file,
            Logger logger) {
        try {
            return config.getBoolean(table, key).orElse(fallback);
        } catch (ErisConfigFile.TypeMismatch e) {
            logger.warn(
                    "{}: [{}] {} must be true or false, not {}; using {}",
                    file,
                    table,
                    key,
                    e.found(),
                    fallback);
            return fallback;
        }
    }
}
