// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta.config;

import dev.brms.eris.meta.config.ErisConfigFile.Value;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The commented default {@code eris.toml} (ADR-032, owner decision 2).
 *
 * <p>Every table and every key has a comment directly above it that says what it does, its type,
 * what it accepts, its default and, where it helps, an example. The text is generated from {@link
 * ErisConfigDefaults}, so the file on disk and the defaults in code cannot drift apart. A key added
 * later must be added to {@link #KEYS} with its comment; a test fails otherwise.
 */
public final class ErisConfigTemplate {

    /** A documented key. A key with no default is written commented out. */
    record KeyDoc(
            String table,
            String key,
            Value defaultValue,
            String commentedExample,
            List<String> comment) {

        boolean commentedOut() {
            return defaultValue == null;
        }
    }

    private static final List<String> HEADER =
            List.of(
                    "# Eris configuration",
                    "#",
                    "# Every Eris setting lives in this one file, next to server.properties.",
                    "# Changes are read when the server starts: restart to apply them.",
                    "# Lines that start with # are comments. A key you delete uses its default.",
                    "# Unknown keys are ignored (Eris prints a warning for each one at start).",
                    "# Eris edits this file in place when a plugin or a command needs to store a",
                    "# value, and it keeps your comments and the order of the keys.");

    private static final Map<String, List<String>> TABLE_COMMENTS =
            Map.of(
                    ErisConfigDefaults.SPARK,
                    List.of(
                            "# [spark] The spark profiler (https://spark.lucko.me) that Eris bundles",
                            "# inside its own jar."),
                    ErisConfigDefaults.PLUGINS,
                    List.of(
                            "# [plugins] How Eris loads Paper and Bukkit plugins from the plugins/ folder.",
                            "# None of these settings does anything while plugins/ has no plugin jar."),
                    ErisConfigDefaults.PLUGINS_VETO,
                    List.of(
                            "# [plugins.veto] Whether a plugin's cancel is final, so that a mod listening",
                            "# after the plugin cannot undo it. This is what makes protection plugins",
                            "# (claims, regions) hold against mods. Each key covers one group of events.",
                            "# A cancel made by a mod is never undone by a plugin, whatever these say.",
                            "# Player movement and teleports are always final and have no key here."),
                    ErisConfigDefaults.COMMANDS,
                    List.of(
                            "# [commands] What happens when a plugin command has the same name as a command",
                            "# the server already has."),
                    ErisConfigDefaults.LIBRARIES,
                    List.of(
                            "# [libraries] How the libraries a plugin declares (the libraries: list in its",
                            "# plugin.yml) are downloaded. They are stored in .eris/plugin-libraries."),
                    ErisConfigDefaults.BUKKIT,
                    List.of(
                            "# [bukkit] Values behind Bukkit server methods that Paper keeps in bukkit.yml.",
                            "# Eris does not create or read bukkit.yml; these values live here instead."));

    /** The tables in the order they are written. */
    private static final List<String> TABLES =
            List.of(
                    ErisConfigDefaults.SPARK,
                    ErisConfigDefaults.PLUGINS,
                    ErisConfigDefaults.PLUGINS_VETO,
                    ErisConfigDefaults.COMMANDS,
                    ErisConfigDefaults.LIBRARIES,
                    ErisConfigDefaults.BUKKIT);

    /** Every key of the file, in the order it is written. */
    static final List<KeyDoc> KEYS = keys();

    private ErisConfigTemplate() {}

    private static List<KeyDoc> keys() {
        List<KeyDoc> keys = new ArrayList<>();
        String spark = ErisConfigDefaults.SPARK;
        String plugins = ErisConfigDefaults.PLUGINS;
        String commands = ErisConfigDefaults.COMMANDS;
        String libraries = ErisConfigDefaults.LIBRARIES;

        keys.add(
                bool(
                        spark,
                        "enabled",
                        ErisConfigDefaults.SPARK_ENABLED,
                        "enabled = false",
                        "Offers the bundled spark profiler to the server, so the /spark command works",
                        "without installing a spark mod. If a spark mod is already in the mods/ folder,",
                        "that one is used and the bundled copy is skipped. Set it to false and the server",
                        "runs exactly like official NeoForge, with no spark added."));

        keys.add(
                bool(
                        plugins,
                        "remap-spigot",
                        ErisConfigDefaults.REMAP_SPIGOT,
                        "remap-spigot = false",
                        "Translates plugins built against Spigot's internal class names (the ones that",
                        "contain v1_21_R1) to the names this server uses, as Paper does. This needs",
                        "Paper's mapping data, which Eris downloads once and keeps. Set it to false and",
                        "Eris never downloads that data and never translates such plugins."));
        keys.add(
                string(
                        plugins,
                        "remap-spigot-paper-jar",
                        ErisConfigDefaults.REMAP_SPIGOT_PAPER_JAR,
                        "A path to a Paper 1.21.1 server jar",
                        "remap-spigot-paper-jar = \"paper/paper-1.21.1.jar\"",
                        "Read the Paper mapping data from this Paper server jar on this machine",
                        "instead of downloading it. A relative path starts at the server folder. Empty",
                        "means download it. Useful on servers with no internet access."));
        keys.add(
                bool(
                        plugins,
                        "reflection-remap",
                        ErisConfigDefaults.REFLECTION_REMAP,
                        "reflection-remap = false",
                        "Makes plugins that look up internal classes and methods by name (reflection)",
                        "find the names this server uses. Leave it true unless a plugin breaks because",
                        "of it. Paper's -Dpaper.disablePluginRemapping=true also switches it off."));
        keys.add(
                bool(
                        plugins,
                        "legacy-api-rewrite",
                        ErisConfigDefaults.LEGACY_API_REWRITE,
                        "legacy-api-rewrite = false",
                        "Rewrites plugins built for older Bukkit API versions when a class they call",
                        "changed shape (for example InventoryView became an interface), so they keep",
                        "working. Leave it true unless a plugin breaks because of it."));
        keys.add(
                new KeyDoc(
                        plugins,
                        "nms-plugins",
                        Value.ofStringList(ErisConfigDefaults.NMS_PLUGINS),
                        null,
                        doc(
                                "The plugins allowed to use Minecraft's internal classes (NMS and",
                                "CraftBukkit internals). Only add plugins you trust: such a plugin can do",
                                "anything the server can. Names are the plugin names from plugin.yml and",
                                "are compared ignoring case. Empty means no plugin gets this access.",
                                "Type: array of strings",
                                "Allowed: any plugin names, for example [\"WorldEdit\", \"Citizens\"]",
                                "Default: [] (empty list)",
                                "Example: nms-plugins = [\"Citizens\"]")));

        String veto = ErisConfigDefaults.PLUGINS_VETO;
        keys.add(
                bool(
                        veto,
                        "blocks",
                        ErisConfigDefaults.VETO_BLOCKS,
                        "blocks = false",
                        "Block events: breaking a block, the items it drops, placing a block and",
                        "pistons moving. true: when a plugin cancels one of these, a mod that listens",
                        "later cannot undo it. false: such a mod can undo the plugin's cancel."));
        keys.add(
                bool(
                        veto,
                        "interact",
                        ErisConfigDefaults.VETO_INTERACT,
                        "interact = false",
                        "Right and left clicks on blocks, clicks with an item and clicks on entities",
                        "(opening a chest, pressing a button, using a bucket). true: when a plugin",
                        "denies one of these, a mod that listens later cannot undo it. false: it can."));
        keys.add(
                bool(
                        veto,
                        "entities",
                        ErisConfigDefaults.VETO_ENTITIES,
                        "entities = false",
                        "Entity events: an entity spawning, a mob or other non-player entity",
                        "teleporting and damage to an entity. true: when a plugin cancels one of",
                        "these, a mod that listens later cannot undo it. false: it can. Player",
                        "movement is not covered here and is always final."));
        keys.add(
                bool(
                        veto,
                        "inventory",
                        ErisConfigDefaults.VETO_INVENTORY,
                        "inventory = false",
                        "A player dropping an item (toss) and picking one up. true: when a plugin",
                        "cancels one of these, a mod that listens later cannot undo it. false: it",
                        "can. A drop a plugin cancelled always gives the item back to the player,",
                        "even when this key is false."));
        keys.add(
                bool(
                        veto,
                        "chat",
                        ErisConfigDefaults.VETO_CHAT,
                        "chat = false",
                        "Chat messages. true: a message a plugin cancelled stays cancelled even if a",
                        "mod that listens later would let it through. false: that mod can undo it.",
                        "Only the cancel is final; a plugin's edit of the text is not."));
        keys.add(
                bool(
                        veto,
                        "world",
                        ErisConfigDefaults.VETO_WORLD,
                        "world = false",
                        "Explosions. true: when a plugin removes blocks from the list an explosion",
                        "destroys, a mod that listens later cannot add them back. false: it can."));

        keys.add(
                bool(
                        commands,
                        "plugin-overrides-vanilla",
                        ErisConfigDefaults.PLUGIN_OVERRIDES_VANILLA,
                        "plugin-overrides-vanilla = false",
                        "When a plugin command has the name of a vanilla Minecraft command (for example",
                        "/gamemode), true makes the plugin's command win, as on Paper. The vanilla one",
                        "stays available as /minecraft:gamemode. false keeps the vanilla command."));
        keys.add(
                bool(
                        commands,
                        "plugin-overrides-mod",
                        ErisConfigDefaults.PLUGIN_OVERRIDES_MOD,
                        "plugin-overrides-mod = true",
                        "When a plugin command has the name of a command added by a mod, true makes the",
                        "plugin's command win. false (the default) keeps the mod's command and the",
                        "plugin's stays reachable as /pluginname:command."));

        keys.add(
                bool(
                        libraries,
                        "offline",
                        ErisConfigDefaults.LIBRARIES_OFFLINE,
                        "offline = true",
                        "true: never download plugin libraries and use only what is already in",
                        ".eris/plugin-libraries. A plugin whose library is missing then fails to load.",
                        "false: download what is missing."));
        keys.add(
                bool(
                        libraries,
                        "allow-insecure",
                        ErisConfigDefaults.LIBRARIES_ALLOW_INSECURE,
                        "allow-insecure = false",
                        "Allows plugin libraries to be downloaded from repositories that use plain",
                        "http:// instead of https://, as Paper does. false refuses them (a repository on",
                        "this machine is always allowed)."));
        keys.add(
                string(
                        libraries,
                        "mirror",
                        ErisConfigDefaults.LIBRARIES_MIRROR,
                        "An http:// or https:// URL of a Maven repository",
                        "mirror = \"https://repo.example.com/maven-central\"",
                        "Replaces Maven Central as the place plugin libraries are downloaded from, for",
                        "example a company mirror. Empty means Maven Central. Anything that is not an",
                        "http:// or https:// URL is ignored with a warning."));
        keys.add(
                integer(
                        libraries,
                        "connect-timeout-seconds",
                        ErisConfigDefaults.LIBRARIES_CONNECT_TIMEOUT_SECONDS,
                        "1 to 86400 (seconds)",
                        "connect-timeout-seconds = 5",
                        "How long to wait for a repository to answer a connection before giving up.",
                        "A value out of range is ignored with a warning."));
        keys.add(
                integer(
                        libraries,
                        "request-timeout-seconds",
                        ErisConfigDefaults.LIBRARIES_REQUEST_TIMEOUT_SECONDS,
                        "1 to 86400 (seconds)",
                        "request-timeout-seconds = 60",
                        "How long a single download may take before it is given up.",
                        "A value out of range is ignored with a warning."));

        keys.add(
                new KeyDoc(
                        ErisConfigDefaults.BUKKIT,
                        "spawn-radius",
                        null,
                        "spawn-radius = 16",
                        doc(
                                "The last value a plugin passed to Server#setSpawnRadius. Eris writes the key",
                                "when that happens; you normally never set it. It does not change the game:",
                                "the spawn protection radius stays the spawn-protection key of",
                                "server.properties, and Server#getSpawnRadius reports that one.",
                                "Type: integer",
                                "Allowed: a whole number, 0 or more",
                                "Default: none (the key is absent until a plugin sets it)",
                                "Example: spawn-radius = 16")));
        return List.copyOf(keys);
    }

    private static KeyDoc bool(
            String table, String key, boolean fallback, String example, String... description) {
        return new KeyDoc(
                table,
                key,
                Value.ofBoolean(fallback),
                null,
                doc(
                        description,
                        "Type: boolean",
                        "Allowed: true, false",
                        "Default: " + fallback,
                        "Example: " + example));
    }

    private static KeyDoc string(
            String table,
            String key,
            String fallback,
            String allowed,
            String example,
            String... description) {
        return new KeyDoc(
                table,
                key,
                Value.ofString(fallback),
                null,
                doc(
                        description,
                        "Type: string",
                        "Allowed: " + allowed,
                        "Default: "
                                + (fallback.isEmpty() ? "\"\" (empty)" : "\"" + fallback + "\""),
                        "Example: " + example));
    }

    private static KeyDoc integer(
            String table,
            String key,
            int fallback,
            String allowed,
            String example,
            String... description) {
        return new KeyDoc(
                table,
                key,
                Value.ofInteger(fallback),
                null,
                doc(
                        description,
                        "Type: integer",
                        "Allowed: " + allowed,
                        "Default: " + fallback,
                        "Example: " + example));
    }

    private static List<String> doc(String... lines) {
        List<String> out = new ArrayList<>();
        for (String line : lines) {
            out.add("# " + line);
        }
        return List.copyOf(out);
    }

    private static List<String> doc(String[] description, String... facts) {
        List<String> all = new ArrayList<>(List.of(description));
        all.addAll(List.of(facts));
        return doc(all.toArray(String[]::new));
    }

    /** The comment lines for a key, empty for a key Eris does not define. */
    static List<String> keyComment(String table, String key) {
        return KEYS.stream()
                .filter(k -> k.table().equals(table) && k.key().equals(key))
                .findFirst()
                .map(KeyDoc::comment)
                .orElse(List.of());
    }

    /** The comment lines for a table, empty for a table Eris does not define. */
    static List<String> tableComment(String table) {
        return TABLE_COMMENTS.getOrDefault(table, List.of());
    }

    /** The text of the default {@code eris.toml}, with {@code \n} line ends. */
    public static String defaultText() {
        StringBuilder out = new StringBuilder();
        HEADER.forEach(line -> out.append(line).append('\n'));
        for (String table : TABLES) {
            out.append('\n');
            tableComment(table).forEach(line -> out.append(line).append('\n'));
            out.append('[').append(table).append("]\n");
            boolean first = true;
            for (KeyDoc key : KEYS) {
                if (!key.table().equals(table)) {
                    continue;
                }
                if (!first) {
                    out.append('\n');
                }
                first = false;
                key.comment().forEach(line -> out.append(line).append('\n'));
                if (key.commentedOut()) {
                    out.append("# ").append(key.commentedExample()).append('\n');
                } else {
                    out.append(key.key())
                            .append(" = ")
                            .append(key.defaultValue().toml())
                            .append('\n');
                }
            }
        }
        return out.toString();
    }

    /**
     * Creates {@code file} with {@link #defaultText()} when it does not exist; an existing file is
     * never touched.
     *
     * @return {@code true} when the file was created
     * @throws IOException if it could not be written
     */
    public static boolean writeIfAbsent(Path file) throws IOException {
        if (Files.exists(file)) {
            return false;
        }
        Path temp =
                Files.createTempFile(
                        file.toAbsolutePath().getParent(), file.getFileName() + ".", ".tmp");
        try {
            Files.writeString(temp, defaultText(), StandardCharsets.UTF_8);
            Files.move(temp, file);
            return true;
        } catch (FileAlreadyExistsException someoneElseWasFaster) {
            return false;
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
