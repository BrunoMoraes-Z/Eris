// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta.config;

import dev.brms.eris.meta.config.ErisConfigFile.Value;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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

    /**
     * A table whose keys and sub-tables the user chooses, such as {@code commands.aliases}: Eris
     * knows the prefix, documents it once and never reports anything under it as unknown.
     *
     * @param prefix the canonical table name, for example {@code permissions.nodes}; the table
     *     itself and every table below it ({@code permissions.nodes."a.b"}) are known
     * @param comment the comment lines ({@code "# ..."}) written directly above the header
     * @param example optional comment lines written under the header, such as a commented example
     *     entry; may be empty
     * @param defaultKey optional entry written under the header, for example {@code icanhasbukkit};
     *     null for none
     * @param defaultValue the value of {@code defaultKey}; null when there is no entry
     */
    record OpenTable(
            String prefix,
            List<String> comment,
            List<String> example,
            String defaultKey,
            Value defaultValue) {

        OpenTable {
            comment = List.copyOf(comment);
            example = List.copyOf(example);
        }

        boolean covers(String table) {
            return table.equals(prefix) || table.startsWith(prefix + ".");
        }
    }

    /**
     * The open tables of the file, in the order they are written. Adding a table is adding a spec
     * to {@link #builtInOpenTables()}. This field is a test seam; production code never assigns it.
     */
    static volatile List<OpenTable> openTables = builtInOpenTables();

    private static List<OpenTable> builtInOpenTables() {
        return List.of(
                new OpenTable(
                        ErisConfigDefaults.COMMANDS_ALIASES,
                        List.of(
                                "# [commands.aliases] Command aliases, as in Paper's commands.yml. Each line is",
                                "# alias = [\"command $1-\", ...]: typing the alias runs every command of the",
                                "# list, and $1- stands for what the player typed after the alias. An alias",
                                "# never replaces another plugin's command, and it yields to a vanilla or mod",
                                "# command under the [commands] plugin-overrides-* rules. Add your own lines.",
                                "# Type: array of strings   Default: the icanhasbukkit line below"),
                        List.of(),
                        ErisConfigDefaults.DEFAULT_ALIAS,
                        Value.ofStringList(ErisConfigDefaults.DEFAULT_ALIAS_TARGETS)),
                new OpenTable(
                        ErisConfigDefaults.PERMISSIONS_NODES,
                        List.of(
                                "# [permissions.nodes.\"some.node\"] Declares a permission node, as Paper's",
                                "# permissions.yml does. Write one table per node: description is a string, default",
                                "# is \"true\", \"false\", \"op\" or \"not op\", and [permissions.nodes.\"some.node\".children]",
                                "# lists child nodes as \"child.node\" = true or false. A node that a plugin or a",
                                "# mod already declares keeps its owner and this entry is skipped with a warning.",
                                "# None is declared by default. Example, as three lines in this file:",
                                "#   [permissions.nodes.\"myserver.vip\"]",
                                "#   description = \"Members of the VIP rank\"",
                                "#   default = \"op\""),
                        List.of(),
                        null,
                        null));
    }

    /** Whether {@code table} is an open table or lies below one. */
    static boolean isOpen(String table) {
        return openTables.stream().anyMatch(open -> open.covers(table));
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

    private static final Map<String, List<String>> TABLE_COMMENTS = tableComments();

    private static Map<String, List<String>> tableComments() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        out.put(
                ErisConfigDefaults.SPARK,
                List.of(
                        "# [spark] The spark profiler (https://spark.lucko.me) that Eris bundles",
                        "# inside its own jar."));
        out.put(
                ErisConfigDefaults.PLUGINS,
                List.of(
                        "# [plugins] How Eris loads Paper and Bukkit plugins from the plugins/ folder.",
                        "# None of these settings does anything while plugins/ has no plugin jar."));
        out.put(
                ErisConfigDefaults.PLUGINS_VETO,
                List.of(
                        "# [plugins.veto] Whether a plugin's cancel is final, so that a mod listening",
                        "# after the plugin cannot undo it. This is what makes protection plugins",
                        "# (claims, regions) hold against mods. Each key covers one group of events.",
                        "# A cancel made by a mod is never undone by a plugin, whatever these say.",
                        "# Player movement and teleports are always final and have no key here."));
        out.put(
                ErisConfigDefaults.PLUGINS_VETO_VALUES,
                List.of(
                        "# [plugins.veto.values] Whether a value a plugin edited is final, so that a mod",
                        "# listening after the plugin cannot change it back. This is the value twin of",
                        "# [plugins.veto]: it covers edits (a damage amount, a chat text, the drops of a",
                        "# block, the blocks of an explosion), not cancels. Each key covers one group of",
                        "# events and is independent of the key of the same name in [plugins.veto].",
                        "# Only a value the plugin really changed is kept; a plugin that left it alone",
                        "# never overrides a mod. A mod's own veto (cancelled event, damage set to 0, an",
                        "# explicit deny) is never overridden by a plugin edit, whatever these say."));
        out.put(
                ErisConfigDefaults.COMMANDS,
                List.of(
                        "# [commands] What happens when a plugin command has the same name as a command",
                        "# the server already has, plus the command settings Paper keeps in bukkit.yml."));
        out.put(
                ErisConfigDefaults.LIBRARIES,
                List.of(
                        "# [libraries] How the libraries a plugin declares (the libraries: list in its",
                        "# plugin.yml) are downloaded. They are stored in .eris/plugin-libraries."));
        out.put(
                ErisConfigDefaults.BUKKIT,
                List.of(
                        "# [bukkit] Values behind Bukkit server methods that Paper keeps in bukkit.yml.",
                        "# Eris does not create or read bukkit.yml; these values live here instead.",
                        "# They are only reported to plugins: none of them changes the game."));
        out.put(
                ErisConfigDefaults.BUKKIT_SPAWN_LIMITS,
                List.of(
                        "# [bukkit.spawn-limits] What Server#getSpawnLimit reports to plugins. The game's",
                        "# own mob caps are not changed."));
        out.put(
                ErisConfigDefaults.BUKKIT_TICKS_PER,
                List.of(
                        "# [bukkit.ticks-per] What Server#getTicksPerSpawns and the other ticks-per",
                        "# methods report to plugins. The game's own spawn timing is not changed."));
        out.put(
                ErisConfigDefaults.PROXY,
                List.of(
                        "# [proxy] Proxy flags that plugins can read. Eris has NO proxy forwarding: a",
                        "# plugin that sees a flag set to true behaves as if there were one. Leave them",
                        "# false unless you know why you need them. Plugins can never change these."));
        out.put(
                ErisConfigDefaults.PROXY_VELOCITY,
                List.of(
                        "# [proxy.velocity] The Velocity flags that plugins can read. Eris does not",
                        "# forward anything; see [proxy]."));
        out.put(
                ErisConfigDefaults.MESSAGES,
                List.of("# [messages] Texts that plugins can read from the Paper configuration."));
        out.put(
                ErisConfigDefaults.SPIGOT,
                List.of("# [spigot] Values behind the spigot.yml settings that plugins read."));
        out.put(
                ErisConfigDefaults.SPIGOT_MESSAGES,
                List.of(
                        "# [spigot.messages] The spigot.yml message texts, reported to plugins only: the",
                        "# game keeps showing its own texts."));
        out.put(
                ErisConfigDefaults.SPIGOT_COMMANDS,
                List.of("# [spigot.commands] The spigot.yml command settings that plugins read."));
        out.put(
                ErisConfigDefaults.PERMISSIONS,
                List.of(
                        "# [permissions] Permission nodes that Eris registers for plugins, the way Paper",
                        "# reads permissions.yml. Eris never reads or writes a permissions.yml file."));
        out.put(
                ErisConfigDefaults.DIAGNOSTICS,
                List.of(
                        "# [diagnostics] Extra log output to find the cause of a problem. Everything here",
                        "# is off by default and changes nothing in the game."));
        out.put(
                ErisConfigDefaults.SPIGOT_ATTRIBUTE,
                List.of(
                        "# [spigot.attribute] The attribute maximums of spigot.yml. Reported to plugins",
                        "# only: the game still clamps attributes as it always does."));
        return out;
    }

    /** The tables in the order they are written. */
    private static final List<String> TABLES =
            List.of(
                    ErisConfigDefaults.SPARK,
                    ErisConfigDefaults.PLUGINS,
                    ErisConfigDefaults.PLUGINS_VETO,
                    ErisConfigDefaults.PLUGINS_VETO_VALUES,
                    ErisConfigDefaults.COMMANDS,
                    ErisConfigDefaults.LIBRARIES,
                    ErisConfigDefaults.BUKKIT,
                    ErisConfigDefaults.BUKKIT_SPAWN_LIMITS,
                    ErisConfigDefaults.BUKKIT_TICKS_PER,
                    ErisConfigDefaults.PROXY,
                    ErisConfigDefaults.PROXY_VELOCITY,
                    ErisConfigDefaults.MESSAGES,
                    ErisConfigDefaults.SPIGOT,
                    ErisConfigDefaults.SPIGOT_MESSAGES,
                    ErisConfigDefaults.SPIGOT_COMMANDS,
                    ErisConfigDefaults.SPIGOT_ATTRIBUTE,
                    ErisConfigDefaults.PERMISSIONS,
                    ErisConfigDefaults.DIAGNOSTICS);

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
                bool(
                        plugins,
                        "essentials-nbt-createkit",
                        ErisConfigDefaults.ESSENTIALS_NBT_CREATEKIT,
                        "essentials-nbt-createkit = false",
                        "When EssentialsX is installed, /createkit stores every item as NBT data (a",
                        "line starting with @ in kits.yml), so that names, enchantments and the data",
                        "of mod items survive. Set it to false to let EssentialsX write its own",
                        "readable format, which loses data. /give and /worth are not affected, and",
                        "kits that already exist are not changed."));
        keys.add(
                bool(
                        plugins,
                        "create-worlds",
                        ErisConfigDefaults.CREATE_WORLDS,
                        "create-worlds = true",
                        "Whether plugins such as Multiverse-Core may create, load and unload worlds.",
                        "This is not available yet: the key is reserved and has no effect."));
        keys.add(
                new KeyDoc(
                        plugins,
                        "nms-plugins",
                        Value.ofStringList(ErisConfigDefaults.NMS_PLUGINS),
                        null,
                        doc(
                                "Force-on list: the plugins that always get access to Minecraft's internal",
                                "classes (NMS and CraftBukkit internals), whatever the automatic decision",
                                "says (see nms-auto). Only add plugins you trust: such a plugin can do",
                                "anything the server can. Names are the plugin names from plugin.yml and",
                                "are compared ignoring case. A name in nms-deny still wins over this list.",
                                "Type: array of strings",
                                "Allowed: any plugin names, for example [\"WorldEdit\", \"Citizens\"]",
                                "Default: [] (empty list)",
                                "Example: nms-plugins = [\"Citizens\"]")));
        keys.add(
                new KeyDoc(
                        plugins,
                        "paper-identity",
                        Value.ofStringList(ErisConfigDefaults.PAPER_IDENTITY),
                        null,
                        doc(
                                "Force-on list: the plugins Eris always tells that the server is Paper,",
                                "whatever the automatic decision says (see paper-identity-auto). Some",
                                "plugins check for Paper by looking for one of its classes and then use code",
                                "that only works on Paper's own internals. Warning: a listed plugin takes",
                                "those Paper-only code paths, which Eris may not provide, so list a plugin",
                                "only after it was tested that way. Leave it empty if you are unsure. A",
                                "plugin that needs Minecraft's internals needs its own nms entry as well.",
                                "Names are the plugin names from plugin.yml and are compared ignoring case.",
                                "A name in paper-identity-deny still wins over this list.",
                                "Type: array of strings",
                                "Allowed: any plugin names, for example [\"SkinsRestorer\"]",
                                "Default: [] (empty list)",
                                "Example: paper-identity = [\"SkinsRestorer\"]")));
        keys.add(
                bool(
                        plugins,
                        "nms-auto",
                        ErisConfigDefaults.NMS_AUTO,
                        "nms-auto = false",
                        "Lets Eris decide by itself which plugins get access to Minecraft's internal",
                        "classes, so you do not have to know. Per plugin, the first rule that applies",
                        "wins: 1. nms-deny (never), 2. nms-plugins (always), 3. Eris's curated list of",
                        "tested plugins (the tested jar, or a later version of the same plugin), 4. a",
                        "conservative scan of the jar for clear signs that it needs the access, 5.",
                        "otherwise no access. The scan applies to NMS only, and never grants a plugin",
                        "the list says needs no access, whatever its version. Eris logs one INFO line",
                        "per plugin showing the decision and what it was based on. If nms-deny,",
                        "paper-identity-deny or one of the two -auto switches cannot be read, both",
                        "automatic modes are off for that start.",
                        "false: only nms-plugins grants access, as before automatic mode existed."));
        keys.add(
                new KeyDoc(
                        plugins,
                        "nms-deny",
                        Value.ofStringList(ErisConfigDefaults.NMS_DENY),
                        null,
                        doc(
                                "Plugins that never get access to Minecraft's internal classes. It wins over",
                                "everything else: nms-plugins, the curated list and the scan (see nms-auto",
                                "for the order). Use it when an automatic decision breaks something. Names",
                                "are the plugin names from plugin.yml and are compared ignoring case. The",
                                "INFO log line of the plugin shows when this list decided.",
                                "Type: array of strings",
                                "Allowed: any plugin names, for example [\"ProtocolLib\"]",
                                "Default: [] (empty list)",
                                "Example: nms-deny = [\"ProtocolLib\"]")));
        keys.add(
                bool(
                        plugins,
                        "paper-identity-auto",
                        ErisConfigDefaults.PAPER_IDENTITY_AUTO,
                        "paper-identity-auto = false",
                        "Lets Eris tell the plugins that were tested as Paper-aware that the server is",
                        "Paper, so you do not have to know. Per plugin, the first rule that applies",
                        "wins: 1. paper-identity-deny (never), 2. paper-identity (always), 3. Eris's",
                        "curated list of tested plugin jars (that exact jar only), 4. otherwise no.",
                        "Unlike nms-auto there is no scan: the Paper identity is never guessed from a",
                        "jar. Eris logs one INFO line per plugin showing the decision and what it was",
                        "based on.",
                        "false: only paper-identity decides, as before automatic mode existed."));
        keys.add(
                new KeyDoc(
                        plugins,
                        "paper-identity-deny",
                        Value.ofStringList(ErisConfigDefaults.PAPER_IDENTITY_DENY),
                        null,
                        doc(
                                "Plugins that are never told the server is Paper. It wins over everything",
                                "else: paper-identity and the curated list (see paper-identity-auto for the",
                                "order). Use it when a plugin misbehaves on its Paper-only code paths.",
                                "Names are the plugin names from plugin.yml and are compared ignoring case.",
                                "The INFO log line of the plugin shows when this list decided.",
                                "Type: array of strings",
                                "Allowed: any plugin names, for example [\"SkinsRestorer\"]",
                                "Default: [] (empty list)",
                                "Example: paper-identity-deny = [\"SkinsRestorer\"]")));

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
                        "Only the cancel is covered here; a plugin's edit of the text is the chat key",
                        "of [plugins.veto.values]."));
        keys.add(
                bool(
                        veto,
                        "world",
                        ErisConfigDefaults.VETO_WORLD,
                        "world = false",
                        "Explosions. true: when a plugin removes blocks from the list an explosion",
                        "destroys, a mod that listens later cannot add them back. false: it can."));

        String values = ErisConfigDefaults.PLUGINS_VETO_VALUES;
        keys.add(
                bool(
                        values,
                        "blocks",
                        ErisConfigDefaults.VETO_VALUES_BLOCKS,
                        "blocks = false",
                        "The experience a block break gives and the items it drops. true: when a plugin",
                        "changes the experience, or removes, replaces or adds a dropped item, a mod that",
                        "listens later cannot change it back; a mod can still add drops of its own.",
                        "false: the mod's result stands."));
        keys.add(
                bool(
                        values,
                        "interact",
                        ErisConfigDefaults.VETO_VALUES_INTERACT,
                        "interact = false",
                        "A plugin that allows a click on a block or with an item. This key has no effect:",
                        "the game treats an allow and the default alike, so a mod that resets the answer",
                        "to default cannot undo an allow, and a mod's explicit deny always wins over a",
                        "plugin allow. It is kept so the key stays valid in existing files."));
        keys.add(
                bool(
                        values,
                        "entities",
                        ErisConfigDefaults.VETO_VALUES_ENTITIES,
                        "entities = false",
                        "Where a mob or other non-player entity teleports to. true: a destination a",
                        "plugin changed cannot be changed back by a mod that listens later. false:",
                        "the mod's destination stands."));
        keys.add(
                bool(
                        values,
                        "damage",
                        ErisConfigDefaults.VETO_VALUES_DAMAGE,
                        "damage = false",
                        "The damage amount a plugin set. true: a mod that listens later at the lowest",
                        "priority and rescales or caps the damage (difficulty, boss-cap or damage",
                        "scaling mods) loses to the plugin's amount, but only when the plugin changed",
                        "it. A mod that sets the damage to 0 keeps its veto, and armour, enchantment",
                        "and LivingDamageEvent.Pre mods still apply on top. false: the mod's amount",
                        "stands. Turn it off if such a mod must have the last word on damage."));
        keys.add(
                bool(
                        values,
                        "chat",
                        ErisConfigDefaults.VETO_VALUES_CHAT,
                        "chat = false",
                        "The text of a chat message a plugin changed. true: a mod that listens later",
                        "(a chat format, translation or moderation mod at the lowest priority)",
                        "cannot change it back. A moderation mod that must censor should run before",
                        "the plugins: they then see the censored text and a plugin edit starts from",
                        "it. Set this key to false if a mod must have the last word on the text."));
        keys.add(
                bool(
                        values,
                        "world",
                        ErisConfigDefaults.VETO_VALUES_WORLD,
                        "world = false",
                        "The list of blocks an explosion destroys. true: blocks a plugin removed from",
                        "the list (a protection plugin) cannot be added back by a mod that listens",
                        "later. false: a mod can add them back."));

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
                        commands,
                        "ignore-vanilla-permissions",
                        ErisConfigDefaults.IGNORE_VANILLA_PERMISSIONS,
                        "ignore-vanilla-permissions = true",
                        "What Paper's bukkit.yml key commands.ignore-vanilla-permissions reports to",
                        "plugins. It is only reported: Eris does not change which players may run",
                        "which vanilla commands."));
        keys.add(
                stringList(
                        commands,
                        "command-block-overrides",
                        ErisConfigDefaults.COMMAND_BLOCK_OVERRIDES,
                        "command names without the slash, for example [\"tp\", \"give\"]",
                        "command-block-overrides = [\"tp\"]",
                        "The command names Paper's bukkit.yml (command-block-overrides) would route to",
                        "plugins when a command block runs them. Only reported to plugins; command",
                        "blocks behave as in official NeoForge."));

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

        String bk = ErisConfigDefaults.BUKKIT;
        keys.add(
                bool(
                        bk,
                        "allow-end",
                        ErisConfigDefaults.BUKKIT_ALLOW_END,
                        "allow-end = false",
                        "What Server#getAllowEnd reports to plugins. It does not turn the End off:",
                        "dimensions stay as the game has them."));
        keys.add(
                integer(
                        bk,
                        "connection-throttle",
                        ErisConfigDefaults.BUKKIT_CONNECTION_THROTTLE,
                        "a whole number of milliseconds, -1 or more",
                        "connection-throttle = 4000",
                        "What Server#getConnectionThrottle reports to plugins. It is reported as -1",
                        "while a proxy flag is true. Eris does not throttle connections."));
        keys.add(
                string(
                        bk,
                        "shutdown-message",
                        ErisConfigDefaults.BUKKIT_SHUTDOWN_MESSAGE,
                        "any text",
                        "shutdown-message = \"See you soon\"",
                        "What Server#getShutdownMessage reports to plugins. The game's own stop",
                        "behaviour is not changed."));
        keys.add(
                string(
                        bk,
                        "deprecated-verbose",
                        ErisConfigDefaults.BUKKIT_DEPRECATED_VERBOSE,
                        "\"default\", \"true\" or \"false\"",
                        "deprecated-verbose = \"false\"",
                        "Decides what Server#getWarningState returns: whether plugin events marked",
                        "with @Warning print a warning when a plugin listens to them. \"default\" is",
                        "Bukkit's own default, \"true\" always warns, \"false\" never warns."));
        keys.add(
                string(
                        bk,
                        "update-folder",
                        ErisConfigDefaults.BUKKIT_UPDATE_FOLDER,
                        "a folder name inside plugins/",
                        "update-folder = \"update\"",
                        "What Server#getUpdateFolder reports to plugins. Eris does not apply updates",
                        "from that folder itself."));
        keys.add(
                string(
                        bk,
                        "minimum-api",
                        ErisConfigDefaults.BUKKIT_MINIMUM_API,
                        "\"none\" or an API version such as \"1.13\"",
                        "minimum-api = \"1.13\"",
                        "The oldest plugin API version that plugins may declare, as in Paper's",
                        "bukkit.yml settings.minimum-api. Only reported to plugins."));

        String sl = ErisConfigDefaults.BUKKIT_SPAWN_LIMITS;
        spawn(keys, sl, "monsters", ErisConfigDefaults.SPAWN_LIMIT_MONSTERS, "monsters");
        spawn(keys, sl, "animals", ErisConfigDefaults.SPAWN_LIMIT_ANIMALS, "animals");
        spawn(
                keys,
                sl,
                "water-animals",
                ErisConfigDefaults.SPAWN_LIMIT_WATER_ANIMALS,
                "water animals");
        spawn(
                keys,
                sl,
                "water-ambient",
                ErisConfigDefaults.SPAWN_LIMIT_WATER_AMBIENT,
                "ambient water mobs");
        spawn(
                keys,
                sl,
                "water-underground-creature",
                ErisConfigDefaults.SPAWN_LIMIT_WATER_UNDERGROUND_CREATURE,
                "underground water creatures");
        spawn(keys, sl, "axolotls", ErisConfigDefaults.SPAWN_LIMIT_AXOLOTLS, "axolotls");
        spawn(keys, sl, "ambient", ErisConfigDefaults.SPAWN_LIMIT_AMBIENT, "ambient mobs (bats)");

        String tp = ErisConfigDefaults.BUKKIT_TICKS_PER;
        ticks(
                keys,
                tp,
                "animal-spawns",
                ErisConfigDefaults.TICKS_PER_ANIMAL_SPAWNS,
                "animals spawn");
        ticks(
                keys,
                tp,
                "monster-spawns",
                ErisConfigDefaults.TICKS_PER_MONSTER_SPAWNS,
                "monsters spawn");
        ticks(
                keys,
                tp,
                "water-spawns",
                ErisConfigDefaults.TICKS_PER_WATER_SPAWNS,
                "water animals spawn");
        ticks(
                keys,
                tp,
                "water-ambient-spawns",
                ErisConfigDefaults.TICKS_PER_WATER_AMBIENT_SPAWNS,
                "ambient water mobs spawn");
        ticks(
                keys,
                tp,
                "water-underground-creature-spawns",
                ErisConfigDefaults.TICKS_PER_WATER_UNDERGROUND_CREATURE_SPAWNS,
                "underground water creatures spawn");
        ticks(
                keys,
                tp,
                "axolotl-spawns",
                ErisConfigDefaults.TICKS_PER_AXOLOTL_SPAWNS,
                "axolotls spawn");
        ticks(
                keys,
                tp,
                "ambient-spawns",
                ErisConfigDefaults.TICKS_PER_AMBIENT_SPAWNS,
                "ambient mobs spawn");
        keys.add(
                integer(
                        tp,
                        "autosave",
                        ErisConfigDefaults.TICKS_PER_AUTOSAVE,
                        "a whole number of ticks, 0 or more",
                        "autosave = 6000",
                        "The autosave period that plugins read from Paper's bukkit.yml. Only reported:",
                        "the game saves on its own schedule."));

        keys.add(
                bool(
                        ErisConfigDefaults.PROXY,
                        "bungeecord",
                        ErisConfigDefaults.PROXY_BUNGEECORD,
                        "bungeecord = true",
                        "What plugins read as spigot.yml settings.bungeecord. Eris does NOT forward",
                        "connections: true only makes plugins believe a proxy is in front. Eris logs",
                        "one warning at start when this is true."));
        String pv = ErisConfigDefaults.PROXY_VELOCITY;
        keys.add(
                bool(
                        pv,
                        "enabled",
                        ErisConfigDefaults.PROXY_VELOCITY_ENABLED,
                        "enabled = true",
                        "What plugins read as Velocity support (Paper's proxies.velocity.enabled).",
                        "Eris does NOT forward connections: true only makes plugins believe a proxy is",
                        "in front. Eris logs one warning at start when this is true."));
        keys.add(
                bool(
                        pv,
                        "online-mode",
                        ErisConfigDefaults.PROXY_VELOCITY_ONLINE_MODE,
                        "online-mode = false",
                        "What plugins read as proxies.velocity.online-mode. Only reported."));
        keys.add(
                string(
                        pv,
                        "secret",
                        ErisConfigDefaults.PROXY_VELOCITY_SECRET,
                        "any text",
                        "secret = \"change-me\"",
                        "What plugins read as the Velocity forwarding secret. Only reported. Plugins",
                        "can never write it: a plugin's change stays in memory."));

        keys.add(
                new KeyDoc(
                        ErisConfigDefaults.MESSAGES,
                        "no-permission",
                        null,
                        "no-permission = \"<red>You may not use this command.\"",
                        doc(
                                "What Server#getPermissionMessage reports to plugins, as a MiniMessage",
                                "text. The server's own no-permission texts are not replaced.",
                                "Type: string (MiniMessage)",
                                "Allowed: any MiniMessage text",
                                "Default: Paper's text, \"<red>I'm sorry, but you do not have permission to",
                                "perform this command. Please contact the server administrators if you",
                                "believe that this is in error.\" (used while the key is absent)",
                                "Example: no-permission = \"<red>You may not use this command.\"")));

        keys.add(
                string(
                        ErisConfigDefaults.SPIGOT,
                        "restart-script",
                        ErisConfigDefaults.SPIGOT_RESTART_SCRIPT,
                        "any text",
                        "restart-script = \"./start.sh\"",
                        "What plugins read as spigot.yml settings.restart-script. Eris never runs it:",
                        "Spigot#restart is a normal stop."));
        String sm = ErisConfigDefaults.SPIGOT_MESSAGES;
        message(
                keys,
                sm,
                "unknown-command",
                ErisConfigDefaults.SPIGOT_MESSAGE_UNKNOWN_COMMAND,
                "unknown command");
        message(
                keys,
                sm,
                "whitelist",
                ErisConfigDefaults.SPIGOT_MESSAGE_WHITELIST,
                "player not on the whitelist");
        message(
                keys,
                sm,
                "server-full",
                ErisConfigDefaults.SPIGOT_MESSAGE_SERVER_FULL,
                "full server");
        message(
                keys,
                sm,
                "outdated-client",
                ErisConfigDefaults.SPIGOT_MESSAGE_OUTDATED_CLIENT,
                "client that is too old");
        message(
                keys,
                sm,
                "outdated-server",
                ErisConfigDefaults.SPIGOT_MESSAGE_OUTDATED_SERVER,
                "client that is too new");
        message(keys, sm, "restart", ErisConfigDefaults.SPIGOT_MESSAGE_RESTART, "server restart");

        String sc = ErisConfigDefaults.SPIGOT_COMMANDS;
        keys.add(
                bool(
                        sc,
                        "send-namespaced",
                        ErisConfigDefaults.SPIGOT_SEND_NAMESPACED,
                        "send-namespaced = false",
                        "What plugins read as spigot.yml commands.send-namespaced. Only reported:",
                        "which commands players see is decided by the server, not by this key."));
        keys.add(
                stringList(
                        sc,
                        "replace-commands",
                        ErisConfigDefaults.SPIGOT_REPLACE_COMMANDS,
                        "vanilla command names without the slash",
                        "replace-commands = [\"setblock\", \"summon\"]",
                        "What plugins read as spigot.yml commands.replace-commands. Only reported."));

        keys.add(
                bool(
                        ErisConfigDefaults.PERMISSIONS,
                        "load-before-plugins",
                        ErisConfigDefaults.PERMISSIONS_LOAD_BEFORE_PLUGINS,
                        "load-before-plugins = false",
                        "true registers the nodes of [permissions.nodes] before the plugins load, as",
                        "Paper does with permissions.yml (misc.load-permissions-yml-before-plugins).",
                        "false registers them after all plugins have loaded."));

        String sa = ErisConfigDefaults.SPIGOT_ATTRIBUTE;
        attribute(keys, sa, "max-absorption", "maxAbsorption");
        attribute(keys, sa, "max-health", "maxHealth");
        attribute(keys, sa, "movement-speed", "movementSpeed");
        attribute(keys, sa, "attack-damage", "attackDamage");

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
        keys.add(
                bool(
                        ErisConfigDefaults.DIAGNOSTICS,
                        "skin",
                        ErisConfigDefaults.DIAGNOSTICS_SKIN,
                        "skin = true",
                        "Logs what each connection is sent about player skins: the profile at login,",
                        "every player-list add and remove and every respawn. For each profile it says",
                        "whether it has textures and a signature, with a short hash of each; the values",
                        "themselves are never logged. Lines start with \"skin-diagnostic\". It works with",
                        "and without plugins. Restart the server after changing it."));

        return List.copyOf(keys);
    }

    private static void spawn(
            List<KeyDoc> keys, String table, String key, int fallback, String what) {
        keys.add(
                integer(
                        table,
                        key,
                        fallback,
                        "a whole number, 0 or more",
                        key + " = " + fallback,
                        "The mob cap that Server#getSpawnLimit reports to plugins for "
                                + what
                                + ".",
                        "Only reported: the game's mob caps are not changed."));
    }

    private static void ticks(
            List<KeyDoc> keys, String table, String key, int fallback, String what) {
        keys.add(
                integer(
                        table,
                        key,
                        fallback,
                        "a whole number of ticks, 0 or more",
                        key + " = " + fallback,
                        "The ticks that Server#getTicksPerSpawns reports between the moments",
                        what + ".",
                        "Only reported: the game's spawn timing is not changed."));
    }

    private static void message(
            List<KeyDoc> keys, String table, String key, String fallback, String what) {
        keys.add(
                string(
                        table,
                        key,
                        fallback,
                        "any text",
                        key + " = \"" + fallback.replace("\"", "\\\"") + "\"",
                        "The text plugins read for a "
                                + what
                                + " (spigot.yml messages."
                                + key
                                + ").",
                        "Only reported: the game shows its own text."));
    }

    private static void attribute(List<KeyDoc> keys, String table, String key, String spigotName) {
        keys.add(
                integer(
                        table,
                        key,
                        ErisConfigDefaults.SPIGOT_ATTRIBUTE_MAX,
                        "a whole number, 1 or more",
                        key + " = 4096",
                        "What plugins read as spigot.yml settings.attribute."
                                + spigotName
                                + ".max,",
                        "and what they write when they raise it. Only reported: the game still clamps",
                        "attributes as it always does."));
    }

    private static KeyDoc stringList(
            String table,
            String key,
            List<String> fallback,
            String allowed,
            String example,
            String... description) {
        return new KeyDoc(
                table,
                key,
                Value.ofStringList(fallback),
                null,
                doc(
                        description,
                        "Type: array of strings",
                        "Allowed: " + allowed,
                        "Default: " + Value.ofStringList(fallback).toml(),
                        "Example: " + example));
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
        for (OpenTable open : openTables) {
            if (open.prefix().equals(table)) {
                return open.comment();
            }
        }
        return TABLE_COMMENTS.getOrDefault(table, List.of());
    }

    /** The text of the default {@code eris.toml}, with {@code \n} line ends. */
    public static String defaultText() {
        return render(openTables);
    }

    /** The default text with the given open tables after the fixed ones. */
    static String render(List<OpenTable> open) {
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
        for (OpenTable table : open) {
            out.append('\n');
            table.comment().forEach(line -> out.append(line).append('\n'));
            out.append('[').append(table.prefix()).append("]\n");
            table.example().forEach(line -> out.append(line).append('\n'));
            if (table.defaultKey() != null) {
                out.append(ErisConfigFile.keyText(table.defaultKey()))
                        .append(" = ")
                        .append(table.defaultValue().toml())
                        .append('\n');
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
