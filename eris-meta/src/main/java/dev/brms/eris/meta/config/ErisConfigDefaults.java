// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta.config;

import java.util.List;

/**
 * The default of every key of {@code eris.toml} (ADR-032). The file Eris writes on first start is
 * generated from these values, and every reader uses them as its fallback, so a default is typed in
 * one place only. A key missing from the file means its default.
 */
public final class ErisConfigDefaults {

    private ErisConfigDefaults() {}

    // ---- Tables --------------------------------------------------------------------------

    public static final String SPARK = "spark";
    public static final String PLUGINS = "plugins";
    public static final String PLUGINS_VETO = "plugins.veto";
    public static final String COMMANDS = "commands";
    public static final String LIBRARIES = "libraries";
    public static final String BUKKIT = "bukkit";

    // ---- [spark] -------------------------------------------------------------------------

    public static final boolean SPARK_ENABLED = true;

    // ---- [plugins] -----------------------------------------------------------------------

    public static final boolean REMAP_SPIGOT = true;
    public static final String REMAP_SPIGOT_PAPER_JAR = "";
    public static final boolean REFLECTION_REMAP = true;
    public static final boolean LEGACY_API_REWRITE = true;
    public static final List<String> NMS_PLUGINS = List.of();

    // ---- [plugins.veto] ------------------------------------------------------------------
    // Not written to eris.toml yet: ADR-031 has no reader. The keys join the template when it does.

    public static final boolean VETO_BLOCKS = true;
    public static final boolean VETO_INTERACT = true;
    public static final boolean VETO_ENTITIES = true;
    public static final boolean VETO_INVENTORY = true;
    public static final boolean VETO_CHAT = true;
    public static final boolean VETO_WORLD = true;

    // ---- [commands] ----------------------------------------------------------------------

    public static final boolean PLUGIN_OVERRIDES_VANILLA = true;
    public static final boolean PLUGIN_OVERRIDES_MOD = false;

    // ---- [libraries] ---------------------------------------------------------------------

    public static final boolean LIBRARIES_OFFLINE = false;
    public static final boolean LIBRARIES_ALLOW_INSECURE = true;
    public static final String LIBRARIES_MIRROR = "";
    public static final int LIBRARIES_CONNECT_TIMEOUT_SECONDS = 10;
    public static final int LIBRARIES_REQUEST_TIMEOUT_SECONDS = 180;

    /** Lowest and highest accepted value of the two {@code [libraries]} timeouts, in seconds. */
    public static final int LIBRARIES_TIMEOUT_MIN_SECONDS = 1;

    public static final int LIBRARIES_TIMEOUT_MAX_SECONDS = 86_400;

    // ---- [bukkit] ------------------------------------------------------------------------
    // spawn-radius has no default: absent means "never set by a plugin".

    /** Whether Eris writes or documents the table. */
    static boolean isKnownTable(String table) {
        return ErisConfigTemplate.KEYS.stream().anyMatch(k -> k.table().equals(table))
                || ErisConfigTemplate.isOpen(table);
    }

    /** Whether the key is one of the keys Eris defines (commented-out keys included). */
    static boolean isKnownKey(String table, String key) {
        return ErisConfigTemplate.isOpen(table)
                || ErisConfigTemplate.KEYS.stream()
                        .anyMatch(k -> k.table().equals(table) && k.key().equals(key));
    }
}
