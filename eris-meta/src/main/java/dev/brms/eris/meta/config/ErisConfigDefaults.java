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
    public static final String PLUGINS_VETO_VALUES = "plugins.veto.values";
    public static final String COMMANDS = "commands";
    public static final String LIBRARIES = "libraries";
    public static final String BUKKIT = "bukkit";
    public static final String BUKKIT_SPAWN_LIMITS = "bukkit.spawn-limits";
    public static final String BUKKIT_TICKS_PER = "bukkit.ticks-per";
    public static final String PROXY = "proxy";
    public static final String PROXY_VELOCITY = "proxy.velocity";
    public static final String MESSAGES = "messages";
    public static final String SPIGOT = "spigot";
    public static final String SPIGOT_MESSAGES = "spigot.messages";
    public static final String SPIGOT_COMMANDS = "spigot.commands";
    public static final String SPIGOT_ATTRIBUTE = "spigot.attribute";
    public static final String COMMANDS_ALIASES = "commands.aliases";
    public static final String PERMISSIONS = "permissions";
    public static final String PERMISSIONS_NODES = "permissions.nodes";
    public static final String DIAGNOSTICS = "diagnostics";

    // ---- [spark] -------------------------------------------------------------------------

    public static final boolean SPARK_ENABLED = true;

    // ---- [diagnostics] -----------------------------------------------------------------

    public static final boolean DIAGNOSTICS_SKIN = false;

    // ---- [plugins] -----------------------------------------------------------------------

    public static final boolean REMAP_SPIGOT = true;
    // ADR-068: off until plugin worlds have passed their system tests.
    public static final boolean CREATE_WORLDS = false;
    public static final String REMAP_SPIGOT_PAPER_JAR = "";
    public static final boolean REFLECTION_REMAP = true;
    public static final boolean LEGACY_API_REWRITE = true;
    public static final boolean ESSENTIALS_NBT_CREATEKIT = true;
    public static final List<String> NMS_PLUGINS = List.of();
    public static final List<String> PAPER_IDENTITY = List.of();

    // ADR-036: automatic NMS grant and Paper identity, with their deny lists.
    public static final boolean NMS_AUTO = true;
    public static final List<String> NMS_DENY = List.of();
    public static final boolean PAPER_IDENTITY_AUTO = true;
    public static final List<String> PAPER_IDENTITY_DENY = List.of();

    // ---- [plugins.veto] ------------------------------------------------------------------
    // Read by the platform's VetoSettings (ADR-031); there is deliberately no movement key.

    public static final boolean VETO_BLOCKS = true;
    public static final boolean VETO_INTERACT = true;
    public static final boolean VETO_ENTITIES = true;
    public static final boolean VETO_INVENTORY = true;
    public static final boolean VETO_CHAT = true;
    public static final boolean VETO_WORLD = true;

    // ---- [plugins.veto.values] -----------------------------------------------------------
    // Read by the platform's VetoSettings (ADR-031 Amendment A): whether a value a plugin edited
    // (damage amount, chat text, drops, explosion blocks, ...) is final against a later mod.

    public static final boolean VETO_VALUES_BLOCKS = true;
    public static final boolean VETO_VALUES_INTERACT = true;
    public static final boolean VETO_VALUES_ENTITIES = true;
    public static final boolean VETO_VALUES_DAMAGE = true;
    public static final boolean VETO_VALUES_CHAT = true;
    public static final boolean VETO_VALUES_WORLD = true;

    // ---- [commands] ----------------------------------------------------------------------

    public static final boolean PLUGIN_OVERRIDES_VANILLA = true;
    public static final boolean PLUGIN_OVERRIDES_MOD = false;

    /** The one alias Paper's commands.yml ships with. */
    public static final String DEFAULT_ALIAS = "icanhasbukkit";

    public static final List<String> DEFAULT_ALIAS_TARGETS = List.of("version $1-");
    public static final boolean IGNORE_VANILLA_PERMISSIONS = false;
    public static final List<String> COMMAND_BLOCK_OVERRIDES = List.of();

    // ---- [permissions] -------------------------------------------------------------------

    /** Paper's {@code misc.load-permissions-yml-before-plugins}: nodes load before the plugins. */
    public static final boolean PERMISSIONS_LOAD_BEFORE_PLUGINS = true;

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
    // The values below are Paper 1.21.1's generated defaults (ADR-032 Amendment A.3); they are only
    // served to plugins and never change the game.

    public static final boolean BUKKIT_ALLOW_END = true;
    public static final int BUKKIT_CONNECTION_THROTTLE = 4000;
    public static final String BUKKIT_SHUTDOWN_MESSAGE = "Server closed";
    public static final String BUKKIT_DEPRECATED_VERBOSE = "default";
    public static final String BUKKIT_UPDATE_FOLDER = "update";
    public static final String BUKKIT_MINIMUM_API = "none";

    // ---- [bukkit.spawn-limits] and [bukkit.ticks-per] ------------------------------------

    public static final int SPAWN_LIMIT_MONSTERS = 70;
    public static final int SPAWN_LIMIT_ANIMALS = 10;
    public static final int SPAWN_LIMIT_WATER_ANIMALS = 5;
    public static final int SPAWN_LIMIT_WATER_AMBIENT = 20;
    public static final int SPAWN_LIMIT_WATER_UNDERGROUND_CREATURE = 5;
    public static final int SPAWN_LIMIT_AXOLOTLS = 5;
    public static final int SPAWN_LIMIT_AMBIENT = 15;

    public static final int TICKS_PER_ANIMAL_SPAWNS = 400;
    public static final int TICKS_PER_MONSTER_SPAWNS = 1;
    public static final int TICKS_PER_WATER_SPAWNS = 1;
    public static final int TICKS_PER_WATER_AMBIENT_SPAWNS = 1;
    public static final int TICKS_PER_WATER_UNDERGROUND_CREATURE_SPAWNS = 1;
    public static final int TICKS_PER_AXOLOTL_SPAWNS = 1;
    public static final int TICKS_PER_AMBIENT_SPAWNS = 1;
    public static final int TICKS_PER_AUTOSAVE = 6000;

    // ---- [proxy] and [proxy.velocity] ----------------------------------------------------
    // Flags served to plugins; Eris performs no proxy forwarding (ARCHITECTURE 3).

    public static final boolean PROXY_BUNGEECORD = false;
    public static final boolean PROXY_VELOCITY_ENABLED = false;
    public static final boolean PROXY_VELOCITY_ONLINE_MODE = true;
    public static final String PROXY_VELOCITY_SECRET = "";

    // ---- [messages] ----------------------------------------------------------------------

    /** Paper's generated {@code messages.no-permission} (MiniMessage). */
    public static final String MESSAGES_NO_PERMISSION =
            "<red>I'm sorry, but you do not have permission to perform this command. "
                    + "Please contact the server administrators if you believe that this is in error.";

    // ---- [spigot], [spigot.messages], [spigot.commands], [spigot.attribute] ---------------

    public static final String SPIGOT_RESTART_SCRIPT = "./start.sh";
    public static final String SPIGOT_MESSAGE_UNKNOWN_COMMAND =
            "Unknown command. Type \"/help\" for help.";
    public static final String SPIGOT_MESSAGE_WHITELIST = "You are not whitelisted on this server!";
    public static final String SPIGOT_MESSAGE_SERVER_FULL = "The server is full!";
    public static final String SPIGOT_MESSAGE_OUTDATED_CLIENT = "Outdated client! Please use {0}";
    public static final String SPIGOT_MESSAGE_OUTDATED_SERVER = "Outdated server! I'm still on {0}";
    public static final String SPIGOT_MESSAGE_RESTART = "Server is restarting";
    public static final boolean SPIGOT_SEND_NAMESPACED = true;
    public static final List<String> SPIGOT_REPLACE_COMMANDS =
            List.of("setblock", "summon", "testforblock", "tellraw");

    /** Whole numbers: the file format has no decimal numbers; views read them as 2048.0. */
    public static final int SPIGOT_ATTRIBUTE_MAX = 2048;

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
