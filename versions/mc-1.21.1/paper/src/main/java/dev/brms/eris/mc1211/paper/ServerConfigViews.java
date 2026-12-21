// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import dev.brms.eris.meta.config.ErisConfigFile.Edit;
import dev.brms.eris.meta.config.ErisConfigFile.Value;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * The in-memory {@code bukkit}, {@code spigot} and {@code paper} configuration views that {@code
 * Server.Spigot} hands to plugins (ADR-032 Amendment A.4 and A.5).
 *
 * <p>Each view is one process-wide {@link YamlConfiguration}, built lazily on first use, so a
 * server with no plugin builds nothing. It starts from a fixed values-only defaults tree embedded
 * in the binding ({@code served-defaults/}), taken from the files Paper 1.21.1 generates, and the
 * mapped keys of {@code eris.toml} are laid over it. {@code getConfig} and {@code getSpigotConfig}
 * are the same instance, as on Paper.
 *
 * <p>{@code save} never writes YAML and never throws: it persists the mapped keys whose value now
 * differs from {@code eris.toml} through {@link ErisConfigFile#apply}, and nothing else. Keys of
 * {@code [proxy]} are never written back.
 */
final class ServerConfigViews {

    /** The root key under which Paper's merged object keeps the world sections. */
    static final String WORLDS = "__________WORLDS__________";

    private static final String DEFAULTS = "__defaults__";
    private static final String RESOURCES = "/served-defaults/";

    /** How a key is typed in {@code eris.toml} and in the view. */
    enum Kind {
        BOOL,
        INT,
        /** Whole number in the file, double in the view (the file has no decimals). */
        NUMBER,
        STRING,
        STRING_LIST
    }

    /**
     * One {@code eris.toml} key and where it appears in each view; a {@code null} path means the
     * view does not carry it.
     */
    record Mapping(
            String table,
            String key,
            Kind kind,
            Object fallback,
            boolean writeBack,
            String bukkitPath,
            String spigotPath,
            String paperPath) {}

    private static final List<Mapping> MAPPINGS = mappings();

    private final ServerSettings settings;
    private final Supplier<List<String>> worldNames;
    private final Logger logger;
    private final Object lock = new Object();
    private final Set<String> informed = new HashSet<>();
    private ConfigView bukkit;
    private ConfigView spigot;
    private ConfigView paper;

    ServerConfigViews(ServerSettings settings, Supplier<List<String>> worldNames, Logger logger) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.worldNames = Objects.requireNonNull(worldNames, "worldNames");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    YamlConfiguration bukkit() {
        synchronized (lock) {
            if (bukkit == null) {
                bukkit = build(View.BUKKIT);
            } else {
                refresh(bukkit);
            }
            return bukkit;
        }
    }

    /** Shared by {@code getConfig} and {@code getSpigotConfig}. */
    YamlConfiguration spigot() {
        synchronized (lock) {
            if (spigot == null) {
                spigot = build(View.SPIGOT);
            } else {
                refresh(spigot);
            }
            return spigot;
        }
    }

    YamlConfiguration paper() {
        synchronized (lock) {
            if (paper == null) {
                paper = build(View.PAPER);
            } else {
                refresh(paper);
            }
            return paper;
        }
    }

    /** Whether any view was built; a server with no plugin never builds one. */
    boolean anyBuilt() {
        synchronized (lock) {
            return bukkit != null || spigot != null || paper != null;
        }
    }

    // ---- Building ------------------------------------------------------------------------

    private enum View {
        BUKKIT,
        SPIGOT,
        PAPER
    }

    private String path(Mapping mapping, View view) {
        return switch (view) {
            case BUKKIT -> mapping.bukkitPath();
            case SPIGOT -> mapping.spigotPath();
            case PAPER -> mapping.paperPath();
        };
    }

    private ConfigView build(View view) {
        ConfigView yaml = new ConfigView(view);
        switch (view) {
            case BUKKIT -> load(yaml, "bukkit.yml");
            case SPIGOT -> {
                load(yaml, "spigot.yml");
            }
            case PAPER -> {
                load(yaml, "paper-global.yml");
                ConfigurationSection worlds = yaml.createSection(WORLDS);
                YamlConfiguration worldDefaults = new YamlConfiguration();
                load(worldDefaults, "paper-world-defaults.yml");
                worlds.set(DEFAULTS, worldDefaults);
            }
        }
        ErisConfigFile config = settings.config();
        for (Mapping mapping : MAPPINGS) {
            String path = path(mapping, view);
            if (path != null) {
                Object value = viewValue(mapping, tomlValue(config, mapping));
                yaml.set(path, value);
                yaml.baseline.put(path, normalise(mapping, value));
            }
        }
        yaml.synced = config;
        addWorlds(yaml);
        return yaml;
    }

    /**
     * Adds a section for every world that is loaded now and has none yet. Paper loads each world's
     * own paper-world.yml under {@code __________WORLDS__________}; on a fresh server that file
     * holds the version only (javap on createLegacyObject). The spigot view copies its {@code
     * world-settings.default}.
     */
    private void addWorlds(ConfigView yaml) {
        for (String world : worldNames.get()) {
            if (!yaml.worlds.add(world)) {
                continue;
            }
            if (yaml.view == View.SPIGOT) {
                ConfigurationSection defaults =
                        yaml.getConfigurationSection("world-settings.default");
                if (defaults != null && !yaml.contains("world-settings." + world)) {
                    copy(defaults, yaml.createSection("world-settings." + world));
                }
            } else if (yaml.view == View.PAPER) {
                ConfigurationSection worlds = yaml.getConfigurationSection(WORLDS);
                if (worlds != null && !worlds.contains(world)) {
                    ConfigurationSection section = worlds.createSection(world);
                    Object version = yaml.get(WORLDS + "." + DEFAULTS + "._version");
                    section.set("_version", version);
                }
            }
        }
    }

    /**
     * Brings the view up to date after an external edit of {@code eris.toml} or a world load: the
     * keys the plugin has not changed since the baseline take the file's value, the plugin's own
     * unsaved edits stay.
     */
    private void refresh(ConfigView yaml) {
        ErisConfigFile config = settings.config();
        if (config != yaml.synced) {
            for (Mapping mapping : MAPPINGS) {
                String path = path(mapping, yaml.view);
                if (path == null || !yaml.contains(path)) {
                    continue;
                }
                Object current = normalise(mapping, yaml.get(path));
                if (current != null && current.equals(yaml.baseline.get(path))) {
                    Object fresh = viewValue(mapping, tomlValue(config, mapping));
                    yaml.set(path, fresh);
                    yaml.baseline.put(path, normalise(mapping, fresh));
                }
            }
            yaml.synced = config;
        }
        addWorlds(yaml);
    }

    private static void copy(ConfigurationSection from, ConfigurationSection to) {
        for (String key : from.getKeys(false)) {
            Object value = from.get(key);
            if (value instanceof ConfigurationSection child) {
                copy(child, to.createSection(key));
            } else {
                to.set(key, value);
            }
        }
    }

    private void load(YamlConfiguration into, String name) {
        try (InputStream in = ServerConfigViews.class.getResourceAsStream(RESOURCES + name)) {
            if (in == null) {
                logger.log(Level.WARNING, "[Eris] Missing embedded defaults: " + name);
                return;
            }
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                into.load(reader);
            }
        } catch (Exception broken) {
            logger.log(Level.WARNING, "[Eris] Cannot read embedded defaults " + name, broken);
        }
    }

    // ---- Values --------------------------------------------------------------------------

    private static Object tomlValue(ErisConfigFile config, Mapping mapping) {
        String table = mapping.table();
        String key = mapping.key();
        Object fallback = mapping.fallback();
        return switch (mapping.kind()) {
            case BOOL -> config.getBoolean(table, key, (Boolean) fallback);
            case INT, NUMBER -> config.getInt(table, key, (Integer) fallback);
            case STRING -> config.getString(table, key, (String) fallback);
            case STRING_LIST ->
                    new ArrayList<>(config.getStringList(table, key, castList(fallback)));
        };
    }

    @SuppressWarnings("unchecked")
    private static List<String> castList(Object value) {
        return (List<String>) value;
    }

    private static Object viewValue(Mapping mapping, Object tomlValue) {
        return mapping.kind() == Kind.NUMBER
                ? Double.valueOf(((Integer) tomlValue).doubleValue())
                : tomlValue;
    }

    // ---- Writing back --------------------------------------------------------------------

    /** The view class: a plain YAML tree whose {@code save} persists the mapped keys. */
    private final class ConfigView extends YamlConfiguration {

        private final View view;

        /** The mapped values as loaded or last saved, in {@link #normalise} form, by view path. */
        final java.util.Map<String, Object> baseline = new java.util.HashMap<>();

        /** The parsed file the view was last brought in line with. */
        ErisConfigFile synced;

        final Set<String> worlds = new HashSet<>();

        ConfigView(View view) {
            this.view = view;
        }

        @Override
        public void set(String path, Object value) {
            synchronized (lock) {
                super.set(path, value);
            }
        }

        @Override
        public void save(File file) {
            persist(this);
        }

        @Override
        public void save(String file) {
            persist(this);
        }
    }

    /**
     * Persists the mapped keys the plugin changed since the baseline (the values loaded or last
     * saved), never the ones it did not touch, so a stale view cannot overwrite an edit the owner
     * made to {@code eris.toml}. Never throws.
     */
    private void persist(ConfigView yaml) {
        try {
            synchronized (lock) {
                // Untouched keys first take the owner's current values; only real edits remain.
                refresh(yaml);
                List<Edit> edits = new ArrayList<>();
                List<String> paths = new ArrayList<>();
                List<Object> values = new ArrayList<>();
                for (Mapping mapping : MAPPINGS) {
                    String path = path(mapping, yaml.view);
                    if (path == null || !yaml.contains(path)) {
                        continue;
                    }
                    Object now = yaml.get(path);
                    Object normalised = normalise(mapping, now);
                    if (normalised == null) {
                        warnOnce(
                                "type:" + path,
                                Level.WARNING,
                                "[Eris] Not saved: "
                                        + path
                                        + " must be a "
                                        + describe(mapping.kind())
                                        + ", got "
                                        + (now == null
                                                ? "nothing"
                                                : now.getClass().getSimpleName()));
                        continue;
                    }
                    if (normalised.equals(yaml.baseline.get(path))) {
                        continue;
                    }
                    if (!mapping.writeBack()) {
                        warnOnce(
                                "memory:" + path,
                                Level.INFO,
                                "[Eris] "
                                        + path
                                        + " is kept in memory only; it is never written to eris.toml");
                        continue;
                    }
                    edits.add(
                            new Edit(mapping.table(), mapping.key(), toValue(mapping, normalised)));
                    paths.add(path);
                    values.add(normalised);
                }
                if (!edits.isEmpty()) {
                    if (settings.file() != null && ErisConfigFile.apply(settings.file(), edits)) {
                        for (int i = 0; i < paths.size(); i++) {
                            yaml.baseline.put(paths.get(i), values.get(i));
                        }
                    } else {
                        logger.log(
                                Level.WARNING,
                                "[Eris] Could not write eris.toml; the changes stay in memory");
                    }
                    settings.invalidate();
                }
            }
        } catch (RuntimeException unexpected) {
            logger.log(Level.WARNING, "[Eris] Saving the server configuration failed", unexpected);
        }
    }

    private void warnOnce(String id, Level level, String message) {
        if (informed.add(id + "|" + message)) {
            logger.log(level, message);
        }
    }

    private static String describe(Kind kind) {
        return switch (kind) {
            case BOOL -> "boolean";
            case INT, NUMBER -> "whole number";
            case STRING -> "string";
            case STRING_LIST -> "list of strings";
        };
    }

    /**
     * The value in the same shape as {@link #viewValue}, or {@code null} when the type is wrong.
     */
    private static Object normalise(Mapping mapping, Object value) {
        switch (mapping.kind()) {
            case BOOL:
                return value instanceof Boolean ? value : null;
            case INT, NUMBER:
                if (!(value instanceof Number number)) {
                    return null;
                }
                double d = number.doubleValue();
                if (d != Math.rint(d) || Math.abs(d) > Integer.MAX_VALUE) {
                    return null;
                }
                return mapping.kind() == Kind.NUMBER ? (Object) d : (Object) (int) d;
            case STRING:
                return value instanceof String ? value : null;
            case STRING_LIST:
                if (!(value instanceof List<?> list)) {
                    return null;
                }
                List<String> out = new ArrayList<>(list.size());
                for (Object element : list) {
                    if (!(element instanceof String text)) {
                        return null;
                    }
                    out.add(text);
                }
                return out;
            default:
                return null;
        }
    }

    private static Value toValue(Mapping mapping, Object normalised) {
        return switch (mapping.kind()) {
            case BOOL -> Value.ofBoolean((Boolean) normalised);
            case INT -> Value.ofInteger((Integer) normalised);
            case NUMBER -> Value.ofInteger(((Double) normalised).longValue());
            case STRING -> Value.ofString((String) normalised);
            case STRING_LIST -> Value.ofStringList(castList(normalised));
        };
    }

    // ---- The mapping table ---------------------------------------------------------------

    private static List<Mapping> mappings() {
        List<Mapping> out = new ArrayList<>();
        String b = ErisConfigDefaults.BUKKIT;
        out.add(
                bukkit(
                        b,
                        "allow-end",
                        Kind.BOOL,
                        ErisConfigDefaults.BUKKIT_ALLOW_END,
                        "settings.allow-end"));
        out.add(
                bukkit(
                        b,
                        "connection-throttle",
                        Kind.INT,
                        ErisConfigDefaults.BUKKIT_CONNECTION_THROTTLE,
                        "settings.connection-throttle"));
        out.add(
                bukkit(
                        b,
                        "shutdown-message",
                        Kind.STRING,
                        ErisConfigDefaults.BUKKIT_SHUTDOWN_MESSAGE,
                        "settings.shutdown-message"));
        out.add(
                bukkit(
                        b,
                        "deprecated-verbose",
                        Kind.STRING,
                        ErisConfigDefaults.BUKKIT_DEPRECATED_VERBOSE,
                        "settings.deprecated-verbose"));
        out.add(
                bukkit(
                        b,
                        "update-folder",
                        Kind.STRING,
                        ErisConfigDefaults.BUKKIT_UPDATE_FOLDER,
                        "settings.update-folder"));
        out.add(
                bukkit(
                        b,
                        "minimum-api",
                        Kind.STRING,
                        ErisConfigDefaults.BUKKIT_MINIMUM_API,
                        "settings.minimum-api"));

        String sl = ErisConfigDefaults.BUKKIT_SPAWN_LIMITS;
        limit(out, sl, "monsters", ErisConfigDefaults.SPAWN_LIMIT_MONSTERS);
        limit(out, sl, "animals", ErisConfigDefaults.SPAWN_LIMIT_ANIMALS);
        limit(out, sl, "water-animals", ErisConfigDefaults.SPAWN_LIMIT_WATER_ANIMALS);
        limit(out, sl, "water-ambient", ErisConfigDefaults.SPAWN_LIMIT_WATER_AMBIENT);
        limit(
                out,
                sl,
                "water-underground-creature",
                ErisConfigDefaults.SPAWN_LIMIT_WATER_UNDERGROUND_CREATURE);
        limit(out, sl, "axolotls", ErisConfigDefaults.SPAWN_LIMIT_AXOLOTLS);
        limit(out, sl, "ambient", ErisConfigDefaults.SPAWN_LIMIT_AMBIENT);

        String tp = ErisConfigDefaults.BUKKIT_TICKS_PER;
        ticks(out, tp, "animal-spawns", ErisConfigDefaults.TICKS_PER_ANIMAL_SPAWNS);
        ticks(out, tp, "monster-spawns", ErisConfigDefaults.TICKS_PER_MONSTER_SPAWNS);
        ticks(out, tp, "water-spawns", ErisConfigDefaults.TICKS_PER_WATER_SPAWNS);
        ticks(out, tp, "water-ambient-spawns", ErisConfigDefaults.TICKS_PER_WATER_AMBIENT_SPAWNS);
        ticks(
                out,
                tp,
                "water-underground-creature-spawns",
                ErisConfigDefaults.TICKS_PER_WATER_UNDERGROUND_CREATURE_SPAWNS);
        ticks(out, tp, "axolotl-spawns", ErisConfigDefaults.TICKS_PER_AXOLOTL_SPAWNS);
        ticks(out, tp, "ambient-spawns", ErisConfigDefaults.TICKS_PER_AMBIENT_SPAWNS);
        ticks(out, tp, "autosave", ErisConfigDefaults.TICKS_PER_AUTOSAVE);

        // Proxy flags are served and never written back (A.4 item 3).
        out.add(
                new Mapping(
                        ErisConfigDefaults.PROXY,
                        "bungeecord",
                        Kind.BOOL,
                        ErisConfigDefaults.PROXY_BUNGEECORD,
                        false,
                        null,
                        "settings.bungeecord",
                        null));
        String pv = ErisConfigDefaults.PROXY_VELOCITY;
        out.add(
                new Mapping(
                        pv,
                        "enabled",
                        Kind.BOOL,
                        ErisConfigDefaults.PROXY_VELOCITY_ENABLED,
                        false,
                        null,
                        "settings.velocity-support.enabled",
                        "proxies.velocity.enabled"));
        out.add(
                new Mapping(
                        pv,
                        "online-mode",
                        Kind.BOOL,
                        ErisConfigDefaults.PROXY_VELOCITY_ONLINE_MODE,
                        false,
                        null,
                        "settings.velocity-support.online-mode",
                        "proxies.velocity.online-mode"));
        out.add(
                new Mapping(
                        pv,
                        "secret",
                        Kind.STRING,
                        ErisConfigDefaults.PROXY_VELOCITY_SECRET,
                        false,
                        null,
                        "settings.velocity-support.secret",
                        "proxies.velocity.secret"));

        out.add(
                new Mapping(
                        ErisConfigDefaults.MESSAGES,
                        "no-permission",
                        Kind.STRING,
                        ErisConfigDefaults.MESSAGES_NO_PERMISSION,
                        true,
                        null,
                        null,
                        "messages.no-permission"));

        String sp = ErisConfigDefaults.SPIGOT;
        out.add(
                spigot(
                        sp,
                        "restart-script",
                        Kind.STRING,
                        ErisConfigDefaults.SPIGOT_RESTART_SCRIPT,
                        "settings.restart-script"));
        String sm = ErisConfigDefaults.SPIGOT_MESSAGES;
        message(out, sm, "unknown-command", ErisConfigDefaults.SPIGOT_MESSAGE_UNKNOWN_COMMAND);
        message(out, sm, "whitelist", ErisConfigDefaults.SPIGOT_MESSAGE_WHITELIST);
        message(out, sm, "server-full", ErisConfigDefaults.SPIGOT_MESSAGE_SERVER_FULL);
        message(out, sm, "outdated-client", ErisConfigDefaults.SPIGOT_MESSAGE_OUTDATED_CLIENT);
        message(out, sm, "outdated-server", ErisConfigDefaults.SPIGOT_MESSAGE_OUTDATED_SERVER);
        message(out, sm, "restart", ErisConfigDefaults.SPIGOT_MESSAGE_RESTART);
        String sc = ErisConfigDefaults.SPIGOT_COMMANDS;
        out.add(
                spigot(
                        sc,
                        "send-namespaced",
                        Kind.BOOL,
                        ErisConfigDefaults.SPIGOT_SEND_NAMESPACED,
                        "commands.send-namespaced"));
        out.add(
                spigot(
                        sc,
                        "replace-commands",
                        Kind.STRING_LIST,
                        ErisConfigDefaults.SPIGOT_REPLACE_COMMANDS,
                        "commands.replace-commands"));
        String sa = ErisConfigDefaults.SPIGOT_ATTRIBUTE;
        attribute(out, sa, "max-absorption", "maxAbsorption");
        attribute(out, sa, "max-health", "maxHealth");
        attribute(out, sa, "movement-speed", "movementSpeed");
        attribute(out, sa, "attack-damage", "attackDamage");

        String c = ErisConfigDefaults.COMMANDS;
        out.add(
                new Mapping(
                        c,
                        "ignore-vanilla-permissions",
                        Kind.BOOL,
                        ErisConfigDefaults.IGNORE_VANILLA_PERMISSIONS,
                        true,
                        null,
                        null,
                        WORLDS + "." + DEFAULTS + ".ignore-vanilla-permissions"));
        out.add(
                new Mapping(
                        c,
                        "command-block-overrides",
                        Kind.STRING_LIST,
                        ErisConfigDefaults.COMMAND_BLOCK_OVERRIDES,
                        true,
                        null,
                        null,
                        WORLDS + "." + DEFAULTS + ".command-block-overrides"));
        return List.copyOf(out);
    }

    private static Mapping bukkit(
            String table, String key, Kind kind, Object fallback, String path) {
        return new Mapping(table, key, kind, fallback, true, path, null, null);
    }

    private static Mapping spigot(
            String table, String key, Kind kind, Object fallback, String path) {
        return new Mapping(table, key, kind, fallback, true, null, path, null);
    }

    private static void limit(List<Mapping> out, String table, String key, int fallback) {
        out.add(bukkit(table, key, Kind.INT, fallback, "spawn-limits." + key));
    }

    private static void ticks(List<Mapping> out, String table, String key, int fallback) {
        out.add(bukkit(table, key, Kind.INT, fallback, "ticks-per." + key));
    }

    private static void message(List<Mapping> out, String table, String key, String fallback) {
        out.add(spigot(table, key, Kind.STRING, fallback, "messages." + key));
    }

    private static void attribute(List<Mapping> out, String table, String key, String spigotName) {
        out.add(
                spigot(
                        table,
                        key,
                        Kind.NUMBER,
                        ErisConfigDefaults.SPIGOT_ATTRIBUTE_MAX,
                        "settings.attribute." + spigotName + ".max"));
    }

    // ---- Start-up checks -----------------------------------------------------------------

    /**
     * Logs one warning when either proxy flag is on: Eris performs no proxy forwarding, so plugins
     * would believe in a proxy that is not there (ADR-032 Amendment A.2 item 4).
     *
     * @return whether the warning was logged
     */
    static boolean warnIfProxyFlags(ErisConfigFile config, System.Logger logger) {
        boolean bungee =
                config.getBoolean(
                        ErisConfigDefaults.PROXY,
                        "bungeecord",
                        ErisConfigDefaults.PROXY_BUNGEECORD);
        boolean velocity =
                config.getBoolean(
                        ErisConfigDefaults.PROXY_VELOCITY,
                        "enabled",
                        ErisConfigDefaults.PROXY_VELOCITY_ENABLED);
        if (!bungee && !velocity) {
            return false;
        }
        logger.log(
                System.Logger.Level.WARNING,
                "[Eris] proxy flag enabled but Eris performs no proxy forwarding; plugins will"
                        + " believe it does");
        return true;
    }

    private static final List<String> STRAY_NAMES =
            List.of("bukkit.yml", "spigot.yml", "commands.yml", "permissions.yml", "help.yml");

    /**
     * The Bukkit, Spigot and Paper YAML files that exist in the server root (and Paper's {@code
     * config/} folder) and that Eris never reads (ADR-032 Amendment A.8).
     */
    static List<String> strayFiles(java.nio.file.Path root) {
        List<String> found = new ArrayList<>();
        for (String name : STRAY_NAMES) {
            if (java.nio.file.Files.isRegularFile(root.resolve(name))) {
                found.add(name);
            }
        }
        for (String folder : new String[] {"", "config"}) {
            java.nio.file.Path directory = folder.isEmpty() ? root : root.resolve(folder);
            try (var files = java.nio.file.Files.newDirectoryStream(directory, "paper-*.yml")) {
                for (java.nio.file.Path file : files) {
                    if (java.nio.file.Files.isRegularFile(file)) {
                        found.add(
                                folder.isEmpty()
                                        ? file.getFileName().toString()
                                        : folder + "/" + file.getFileName());
                    }
                }
            } catch (java.io.IOException | RuntimeException absent) {
                // No such folder: nothing to report.
            }
        }
        java.util.Collections.sort(found);
        return found;
    }

    /**
     * Logs one INFO naming the stray files. TODO(ADR-033): the {@code worlds} section of {@code
     * bukkit.yml} will be read and written once custom world generators exist; until then that file
     * is ignored like the others.
     *
     * @return whether the line was logged
     */
    static boolean reportStrayFiles(java.nio.file.Path root, System.Logger logger) {
        List<String> found = strayFiles(root);
        if (found.isEmpty()) {
            return false;
        }
        logger.log(
                System.Logger.Level.INFO,
                "[Eris] Ignored: "
                        + String.join(", ", found)
                        + "; Eris settings live in eris.toml, see ADR-032 Amendment A");
        return true;
    }
}
