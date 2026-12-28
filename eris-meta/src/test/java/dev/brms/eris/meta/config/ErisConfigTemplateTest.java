// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ErisConfigTemplateTest {

    /**
     * The keys and tables of {@code text} that do not have a comment line directly above them. A
     * blank line between the comment and the key does not count.
     */
    static List<String> withoutComment(String text) {
        return withoutComment(text, false);
    }

    /** With {@code skipOpenTables}, a key under an open table is covered by the table comment. */
    static List<String> withoutComment(String text, boolean skipOpenTables) {
        ErisConfigFile config = ErisConfigFile.parse(text);
        List<String> lines = List.of(text.split("\n", -1));
        List<String> missing = new ArrayList<>();
        for (ErisConfigFile.Entry entry : config.entries()) {
            if (skipOpenTables && ErisConfigTemplate.isOpen(entry.table())) {
                continue;
            }
            if (entry.line() < 2 || !lines.get(entry.line() - 2).startsWith("#")) {
                missing.add(entry.table() + "." + entry.key());
            }
        }
        config.tableLines()
                .forEach((table, line) -> {
                    if (line < 2 || !lines.get(line - 2).startsWith("#")) {
                        missing.add("[" + table + "]");
                    }
                });
        return missing;
    }

    @Test
    void everyKeyAndEveryTableOfTheDefaultFileHasACommentDirectlyAbove() {
        String text = ErisConfigTemplate.defaultText();
        ErisConfigFile config = ErisConfigFile.parse(text);

        assertThat(withoutComment(text, true)).isEmpty();
        // Not vacuous: the file has every documented key that is not commented out, and the tables.
        assertThat(config.entries())
                .hasSize(
                        (int)
                                        ErisConfigTemplate.KEYS.stream()
                                                .filter(k -> !k.commentedOut())
                                                .count()
                                + 1); // the icanhasbukkit alias of the open table
        assertThat(config.tableLines().keySet())
                .containsExactly(
                        "spark",
                        "plugins",
                        "plugins.veto",
                        "plugins.veto.values",
                        "commands",
                        "libraries",
                        "bukkit",
                        "bukkit.spawn-limits",
                        "bukkit.ticks-per",
                        "proxy",
                        "proxy.velocity",
                        "messages",
                        "spigot",
                        "spigot.messages",
                        "spigot.commands",
                        "spigot.attribute",
                        "permissions",
                        "diagnostics",
                        "commands.aliases",
                        "permissions.nodes");
    }

    @Test
    void theRegistryHoldsExactlyTheKeysOfTheAdr() {
        // Pinned by name: removing or renaming a key of ADR-032 fails here.
        assertThat(ErisConfigTemplate.KEYS.stream().map(k -> k.table() + "." + k.key()).toList())
                .containsExactlyInAnyOrder(
                        "spark.enabled",
                        "plugins.remap-spigot",
                        "plugins.remap-spigot-paper-jar",
                        "plugins.reflection-remap",
                        "plugins.legacy-api-rewrite",
                        "plugins.essentials-nbt-createkit",
                        "plugins.create-worlds",
                        "plugins.nms-plugins",
                        "plugins.paper-identity",
                        "plugins.nms-auto",
                        "plugins.nms-deny",
                        "plugins.paper-identity-auto",
                        "plugins.paper-identity-deny",
                        "plugins.veto.blocks",
                        "plugins.veto.interact",
                        "plugins.veto.entities",
                        "plugins.veto.inventory",
                        "plugins.veto.chat",
                        "plugins.veto.world",
                        "plugins.veto.values.blocks",
                        "plugins.veto.values.interact",
                        "plugins.veto.values.entities",
                        "plugins.veto.values.damage",
                        "plugins.veto.values.chat",
                        "plugins.veto.values.world",
                        "commands.plugin-overrides-vanilla",
                        "commands.plugin-overrides-mod",
                        "commands.ignore-vanilla-permissions",
                        "commands.command-block-overrides",
                        "libraries.offline",
                        "libraries.allow-insecure",
                        "libraries.mirror",
                        "libraries.connect-timeout-seconds",
                        "libraries.request-timeout-seconds",
                        "bukkit.allow-end",
                        "bukkit.connection-throttle",
                        "bukkit.shutdown-message",
                        "bukkit.deprecated-verbose",
                        "bukkit.update-folder",
                        "bukkit.minimum-api",
                        "bukkit.spawn-limits.monsters",
                        "bukkit.spawn-limits.animals",
                        "bukkit.spawn-limits.water-animals",
                        "bukkit.spawn-limits.water-ambient",
                        "bukkit.spawn-limits.water-underground-creature",
                        "bukkit.spawn-limits.axolotls",
                        "bukkit.spawn-limits.ambient",
                        "bukkit.ticks-per.animal-spawns",
                        "bukkit.ticks-per.monster-spawns",
                        "bukkit.ticks-per.water-spawns",
                        "bukkit.ticks-per.water-ambient-spawns",
                        "bukkit.ticks-per.water-underground-creature-spawns",
                        "bukkit.ticks-per.axolotl-spawns",
                        "bukkit.ticks-per.ambient-spawns",
                        "bukkit.ticks-per.autosave",
                        "proxy.bungeecord",
                        "proxy.velocity.enabled",
                        "proxy.velocity.online-mode",
                        "proxy.velocity.secret",
                        "messages.no-permission",
                        "spigot.restart-script",
                        "spigot.messages.unknown-command",
                        "spigot.messages.whitelist",
                        "spigot.messages.server-full",
                        "spigot.messages.outdated-client",
                        "spigot.messages.outdated-server",
                        "spigot.messages.restart",
                        "spigot.commands.send-namespaced",
                        "spigot.commands.replace-commands",
                        "permissions.load-before-plugins",
                        "spigot.attribute.max-absorption",
                        "spigot.attribute.max-health",
                        "spigot.attribute.movement-speed",
                        "spigot.attribute.attack-damage",
                        "bukkit.spawn-radius",
                        "diagnostics.skin");
        assertThat(ErisConfigTemplate.KEYS).hasSize(76);
    }

    @Test
    void theCommentCheckFailsOnAKeyOrATableWithoutOne() {
        assertThat(withoutComment("# t\n[a]\n# k\nk = 1\nj = 2\n")).containsExactly("a.j");
        assertThat(withoutComment("[a]\n# k\nk = 1\n")).containsExactly("[a]");
        assertThat(withoutComment("# t\n[a]\n# k\n\nk = 1\n")).containsExactly("a.k");
    }

    @Test
    void everyKeyCommentSaysTypeAllowedValuesDefaultAndAnExample() {
        for (ErisConfigTemplate.KeyDoc key : ErisConfigTemplate.KEYS) {
            String comment = String.join("\n", key.comment());
            assertThat(comment).as(key.table() + "." + key.key()).contains("Type: ");
            assertThat(comment).as(key.table() + "." + key.key()).contains("Allowed: ");
            assertThat(comment).as(key.table() + "." + key.key()).contains("Default: ");
            assertThat(comment).as(key.table() + "." + key.key()).contains("Example: ");
        }
    }

    @Test
    void theDefaultFileIsCleanAndFitsTheLineLength() {
        String text = ErisConfigTemplate.defaultText();
        ErisConfigFile config = ErisConfigFile.parse(text);

        assertThat(config.problems()).isEmpty();
        assertThat(config.unknownKeys()).isEmpty();
        assertThat(text.lines())
                .allSatisfy(line -> assertThat(line.length()).isLessThanOrEqualTo(100));
        assertThat(text).endsWith("\n").doesNotContain("\r");
    }

    @Test
    void theSpawnRadiusKeyIsCommentedOutAndIsNotAKey() {
        String text = ErisConfigTemplate.defaultText();
        ErisConfigFile config = ErisConfigFile.parse(text);

        assertThat(config.contains("bukkit", "spawn-radius")).isFalse();
        assertThat(text).contains("\n# spawn-radius = 16\n");
    }

    @Test
    void theDefaultsOnDiskAreTheDefaultsInCode() {
        ErisConfigFile c = ErisConfigFile.parse(ErisConfigTemplate.defaultText());

        assertThat(c.getBoolean("spark", "enabled")).contains(ErisConfigDefaults.SPARK_ENABLED);
        assertThat(c.getBoolean("plugins", "remap-spigot"))
                .contains(ErisConfigDefaults.REMAP_SPIGOT);
        assertThat(c.getString("plugins", "remap-spigot-paper-jar"))
                .contains(ErisConfigDefaults.REMAP_SPIGOT_PAPER_JAR);
        assertThat(c.getBoolean("plugins", "reflection-remap"))
                .contains(ErisConfigDefaults.REFLECTION_REMAP);
        assertThat(c.getBoolean("plugins", "legacy-api-rewrite"))
                .contains(ErisConfigDefaults.LEGACY_API_REWRITE);
        assertThat(c.getStringList("plugins", "nms-plugins"))
                .contains(ErisConfigDefaults.NMS_PLUGINS);
        assertThat(c.getStringList("plugins", "paper-identity"))
                .contains(ErisConfigDefaults.PAPER_IDENTITY);
        assertThat(c.getBoolean("plugins", "nms-auto")).contains(true);
        assertThat(c.getStringList("plugins", "nms-deny")).contains(List.of());
        assertThat(c.getBoolean("plugins", "paper-identity-auto")).contains(true);
        assertThat(c.getStringList("plugins", "paper-identity-deny")).contains(List.of());
        assertThat(c.getBoolean("commands", "plugin-overrides-vanilla"))
                .contains(ErisConfigDefaults.PLUGIN_OVERRIDES_VANILLA);
        assertThat(c.getBoolean("commands", "plugin-overrides-mod"))
                .contains(ErisConfigDefaults.PLUGIN_OVERRIDES_MOD);
        assertThat(c.getBoolean("libraries", "offline"))
                .contains(ErisConfigDefaults.LIBRARIES_OFFLINE);
        assertThat(c.getBoolean("libraries", "allow-insecure"))
                .contains(ErisConfigDefaults.LIBRARIES_ALLOW_INSECURE);
        assertThat(c.getString("libraries", "mirror"))
                .contains(ErisConfigDefaults.LIBRARIES_MIRROR);
        assertThat(c.getInt("libraries", "connect-timeout-seconds", -1))
                .isEqualTo(ErisConfigDefaults.LIBRARIES_CONNECT_TIMEOUT_SECONDS);
        assertThat(c.getInt("libraries", "request-timeout-seconds", -1))
                .isEqualTo(ErisConfigDefaults.LIBRARIES_REQUEST_TIMEOUT_SECONDS);
        String veto = ErisConfigDefaults.PLUGINS_VETO;
        assertThat(c.getBoolean(veto, "blocks")).contains(ErisConfigDefaults.VETO_BLOCKS);
        assertThat(c.getBoolean(veto, "interact")).contains(ErisConfigDefaults.VETO_INTERACT);
        assertThat(c.getBoolean(veto, "entities")).contains(ErisConfigDefaults.VETO_ENTITIES);
        assertThat(c.getBoolean(veto, "inventory")).contains(ErisConfigDefaults.VETO_INVENTORY);
        assertThat(c.getBoolean(veto, "chat")).contains(ErisConfigDefaults.VETO_CHAT);
        assertThat(c.getBoolean(veto, "world")).contains(ErisConfigDefaults.VETO_WORLD);
        String values = ErisConfigDefaults.PLUGINS_VETO_VALUES;
        assertThat(c.getBoolean(values, "blocks")).contains(ErisConfigDefaults.VETO_VALUES_BLOCKS);
        assertThat(c.getBoolean(values, "interact"))
                .contains(ErisConfigDefaults.VETO_VALUES_INTERACT);
        assertThat(c.getBoolean(values, "entities"))
                .contains(ErisConfigDefaults.VETO_VALUES_ENTITIES);
        assertThat(c.getBoolean(values, "damage")).contains(ErisConfigDefaults.VETO_VALUES_DAMAGE);
        assertThat(c.getBoolean(values, "chat")).contains(ErisConfigDefaults.VETO_VALUES_CHAT);
        assertThat(c.getBoolean(values, "world")).contains(ErisConfigDefaults.VETO_VALUES_WORLD);
    }

    @Test
    void everyWrittenKeyReadsBackAsItsRegistryDefault() {
        ErisConfigFile c = ErisConfigFile.parse(ErisConfigTemplate.defaultText());

        for (ErisConfigTemplate.KeyDoc key : ErisConfigTemplate.KEYS) {
            if (key.commentedOut()) {
                assertThat(c.contains(key.table(), key.key())).isFalse();
            } else {
                assertThat(c.raw(key.table(), key.key()))
                        .as(key.table() + "." + key.key())
                        .contains(key.defaultValue().toml());
            }
        }
    }

    @Test
    void theAdrDefaultsAreWhatTheAdrSays() {
        assertThat(ErisConfigDefaults.LIBRARIES_ALLOW_INSECURE).isTrue();
        assertThat(ErisConfigDefaults.LIBRARIES_CONNECT_TIMEOUT_SECONDS).isEqualTo(10);
        assertThat(ErisConfigDefaults.LIBRARIES_REQUEST_TIMEOUT_SECONDS).isEqualTo(180);
        assertThat(ErisConfigDefaults.PLUGIN_OVERRIDES_VANILLA).isTrue();
        assertThat(ErisConfigDefaults.PLUGIN_OVERRIDES_MOD).isFalse();
        assertThat(ErisConfigDefaults.VETO_BLOCKS).isTrue();
        assertThat(ErisConfigDefaults.VETO_INTERACT).isTrue();
        assertThat(ErisConfigDefaults.VETO_ENTITIES).isTrue();
        assertThat(ErisConfigDefaults.VETO_INVENTORY).isTrue();
        assertThat(ErisConfigDefaults.VETO_CHAT).isTrue();
        assertThat(ErisConfigDefaults.VETO_WORLD).isTrue();
        // ADR-031 question 1: movement has no switch.
        assertThat(ErisConfigTemplate.defaultText()).doesNotContainPattern("(?m)^movement\\s*=");
    }

    @Test
    void writeIfAbsentCreatesTheFileOnceAndNeverOverwrites(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("eris.toml");

        assertThat(ErisConfigTemplate.writeIfAbsent(file)).isTrue();
        assertThat(Files.readString(file)).isEqualTo(ErisConfigTemplate.defaultText());
        Files.writeString(file, "[spark]\nenabled = false\n");

        assertThat(ErisConfigTemplate.writeIfAbsent(file)).isFalse();
        assertThat(Files.readString(file)).isEqualTo("[spark]\nenabled = false\n");
        try (var files = Files.list(dir)) {
            assertThat(files.count()).isEqualTo(1);
        }
    }

    // ---- Open tables ---------------------------------------------------------------------

    private static final ErisConfigTemplate.OpenTable TEST_TABLE =
            new ErisConfigTemplate.OpenTable(
                    "test.aliases",
                    List.of("# [test.aliases] Name = list of commands (a test spec)."),
                    List.of(),
                    "icanhasbukkit",
                    ErisConfigFile.Value.ofStringList(List.of("version $1-")));

    private static <T> T withTestTable(java.util.function.Supplier<T> body) {
        List<ErisConfigTemplate.OpenTable> before = ErisConfigTemplate.openTables;
        ErisConfigTemplate.openTables = List.of(TEST_TABLE);
        try {
            return body.get();
        } finally {
            ErisConfigTemplate.openTables = before;
        }
    }

    @Test
    void anOpenTableIsWrittenWithItsCommentAndDefaultEntryAndIsCoveredByTheTableComment() {
        String text = withTestTable(ErisConfigTemplate::defaultText);
        ErisConfigFile config = ErisConfigFile.parse(text);

        assertThat(text)
                .contains(
                        "# [test.aliases] Name = list of commands (a test spec).\n[test.aliases]\n"
                                + "icanhasbukkit = [\"version $1-\"]\n");
        assertThat(config.problems()).isEmpty();
        // The default entry has no comment of its own: the table comment covers it.
        assertThat(withTestTable(() -> String.join(",", withoutComment(text, true)))).isEmpty();
        // Not vacuous: the same text is reported once the table is not open.
        assertThat(withoutComment(text)).containsExactly("test.aliases.icanhasbukkit");
    }

    @Test
    void keysAndSubTablesUnderAnOpenTableAreNeverUnknown() {
        ErisConfigFile config =
                ErisConfigFile.parse(
                        "[test.aliases]\nmine = [\"a\"]\n[test.aliases.\"x.y\"]\nz = 1\n"
                                + "[spark]\nfast = true\n");

        List<String> unknown = withTestTable(config::unknownKeys);

        assertThat(unknown).containsExactly("spark.fast");
        assertThat(config.unknownKeys()).contains("spark.fast");
    }

    @Test
    void aTestOpenTableIsNotPartOfTheDefaultFile() {
        assertThat(ErisConfigTemplate.defaultText()).doesNotContain("test.aliases");
        assertThat(ErisConfigTemplate.openTables)
                .extracting(ErisConfigTemplate.OpenTable::prefix)
                .containsExactly("commands.aliases", "permissions.nodes");
    }

    @Test
    void theAutomaticGrantKeysSitDirectlyAfterPaperIdentityAndExplainThePrecedence() {
        String text = ErisConfigTemplate.defaultText();
        int identity = text.indexOf("\npaper-identity = ");
        int auto = text.indexOf("\nnms-auto = true");
        int veto = text.indexOf("[plugins.veto]");

        assertThat(identity).isPositive();
        assertThat(auto).isGreaterThan(identity);
        assertThat(veto).isGreaterThan(text.indexOf("\npaper-identity-deny = []"));
        assertThat(text.indexOf("\nnms-deny = []")).isBetween(auto, veto);
        assertThat(text.indexOf("\npaper-identity-auto = true")).isBetween(auto, veto);
        assertThat(text)
                .contains("1. nms-deny (never), 2. nms-plugins (always)")
                .contains("1. paper-identity-deny (never), 2. paper-identity (always)")
                .contains("Example: nms-auto = false")
                .contains("Example: paper-identity-deny = [\"SkinsRestorer\"]")
                .contains("INFO line per plugin");
    }
}
