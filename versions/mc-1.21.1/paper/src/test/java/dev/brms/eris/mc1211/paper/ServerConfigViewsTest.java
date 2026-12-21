// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.meta.config.ErisConfigFile;
import dev.brms.eris.meta.config.ErisConfigTemplate;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import org.bukkit.Warning;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.SpawnCategory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-032 Amendment A: the getters that used to throw, the in-memory views and their write-back,
 * against the fake bridge. Expected defaults are the values of the files Paper 1.21.1 generates.
 */
class ServerConfigViewsTest {

    @TempDir Path root;

    private Path toml;
    private ErisServer server;
    private FakeBridge bridge;

    @BeforeEach
    void start() throws IOException {
        Path plugins = Files.createDirectories(root.resolve("plugins"));
        toml = root.resolve("eris.toml");
        bridge = new FakeBridge();
        bridge.serverInfo.pluginsFolder = plugins;
        server = new ErisServer(bridge);
    }

    private void write(String text) throws IOException {
        Files.writeString(toml, text);
    }

    // ---- Getters -------------------------------------------------------------------------

    @Test
    void everyGetterAnswersPapersDefaultWithNoFile() {
        assertThat(server.getAllowEnd()).isTrue();
        assertThat(server.getAllowNether()).isTrue();
        assertThat(server.getConnectionThrottle()).isEqualTo(4000L);
        assertThat(server.getShutdownMessage()).isEqualTo("Server closed");
        assertThat(server.getUpdateFolder()).isEqualTo("update");
        assertThat(server.getWarningState()).isEqualTo(Warning.WarningState.DEFAULT);
        assertThat(server.getIdleTimeout()).isZero();
        assertThat(server.getMonsterSpawnLimit()).isEqualTo(70);
        assertThat(server.getAnimalSpawnLimit()).isEqualTo(10);
        assertThat(server.getWaterAnimalSpawnLimit()).isEqualTo(5);
        assertThat(server.getWaterAmbientSpawnLimit()).isEqualTo(20);
        assertThat(server.getWaterUndergroundCreatureSpawnLimit()).isEqualTo(5);
        assertThat(server.getAmbientSpawnLimit()).isEqualTo(15);
        assertThat(server.getSpawnLimit(SpawnCategory.AXOLOTL)).isEqualTo(5);
        assertThat(server.getTicksPerAnimalSpawns()).isEqualTo(400);
        assertThat(server.getTicksPerMonsterSpawns()).isEqualTo(1);
        assertThat(server.getTicksPerWaterSpawns()).isEqualTo(1);
        assertThat(server.getTicksPerWaterAmbientSpawns()).isEqualTo(1);
        assertThat(server.getTicksPerWaterUndergroundCreatureSpawns()).isEqualTo(1);
        assertThat(server.getTicksPerAmbientSpawns()).isEqualTo(1);
        assertThat(server.getTicksPerSpawns(SpawnCategory.AXOLOTL)).isEqualTo(1);
        assertThat(server.getPermissionMessage())
                .isEqualTo(
                        "&cI'm sorry, but you do not have permission to perform this command."
                                + " Please contact the server administrators if you believe that"
                                + " this is in error.");
    }

    @Test
    void theNetherAndTheIdleTimeoutAreReadLiveFromTheGame() throws Exception {
        assertThat(server.getAllowNether()).isTrue();
        assertThat(server.getIdleTimeout()).isZero();

        bridge.serverInfo.allowNether = false;
        bridge.serverInfo.idleTimeout = 10;
        assertThat(server.getAllowNether()).isFalse();
        assertThat(server.getIdleTimeout()).isEqualTo(10);

        // On the main thread the setter reaches the game at once, unvalidated, and writes no file.
        server.setIdleTimeout(-5);
        assertThat(bridge.serverInfo.idleTimeout).isEqualTo(-5);
        assertThat(server.getIdleTimeout()).isEqualTo(-5);
        assertThat(toml).doesNotExist();

        // Off the main thread it is queued, with one WARN, and runs on the next main-thread pass.
        List<String> warnings = new ArrayList<>();
        java.util.logging.Handler handler =
                new java.util.logging.Handler() {
                    @Override
                    public void publish(java.util.logging.LogRecord record) {
                        if (record.getLevel() == java.util.logging.Level.WARNING) {
                            warnings.add(record.getMessage());
                        }
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        server.getLogger().addHandler(handler);
        try {
            Thread thread = new Thread(() -> server.setIdleTimeout(30));
            thread.start();
            thread.join();
            assertThat(warnings).singleElement().asString().contains("setIdleTimeout");
            server.mainQueue().drain();
            assertThat(bridge.serverInfo.idleTimeout).isEqualTo(30);
        } finally {
            server.getLogger().removeHandler(handler);
        }
        assertThat(toml).doesNotExist();
    }

    @Test
    void theDefaultFileGivesTheSameAnswersAsNoFile() throws IOException {
        write(ErisConfigTemplate.defaultText());

        assertThat(server.getConnectionThrottle()).isEqualTo(4000L);
        assertThat(server.getSpawnLimit(SpawnCategory.MONSTER)).isEqualTo(70);
        assertThat(server.getWarningState()).isEqualTo(Warning.WarningState.DEFAULT);
        assertThat(server.getPermissionMessage()).startsWith("&cI'm sorry");
    }

    @Test
    void everyGetterFollowsItsEntryInErisToml() throws IOException {
        write(
                """
                [bukkit]
                allow-end = false
                connection-throttle = 100
                shutdown-message = "Bye"
                deprecated-verbose = "true"
                update-folder = "upd"
                [bukkit.spawn-limits]
                monsters = 1
                animals = 2
                water-animals = 3
                water-ambient = 4
                water-underground-creature = 5
                ambient = 6
                axolotls = 7
                [bukkit.ticks-per]
                animal-spawns = 11
                monster-spawns = 12
                water-spawns = 13
                water-ambient-spawns = 14
                water-underground-creature-spawns = 15
                ambient-spawns = 16
                axolotl-spawns = 17
                [messages]
                no-permission = "<green>Nope"
                """);

        assertThat(server.getAllowEnd()).isFalse();
        assertThat(server.getConnectionThrottle()).isEqualTo(100L);
        assertThat(server.getShutdownMessage()).isEqualTo("Bye");
        assertThat(server.getWarningState()).isEqualTo(Warning.WarningState.ON);
        assertThat(server.getUpdateFolder()).isEqualTo("upd");
        assertThat(server.getUpdateFolderFile().getName()).isEqualTo("upd");
        assertThat(server.getMonsterSpawnLimit()).isEqualTo(1);
        assertThat(server.getAnimalSpawnLimit()).isEqualTo(2);
        assertThat(server.getWaterAnimalSpawnLimit()).isEqualTo(3);
        assertThat(server.getWaterAmbientSpawnLimit()).isEqualTo(4);
        assertThat(server.getWaterUndergroundCreatureSpawnLimit()).isEqualTo(5);
        assertThat(server.getAmbientSpawnLimit()).isEqualTo(6);
        assertThat(server.getSpawnLimit(SpawnCategory.AXOLOTL)).isEqualTo(7);
        assertThat(server.getTicksPerAnimalSpawns()).isEqualTo(11);
        assertThat(server.getTicksPerMonsterSpawns()).isEqualTo(12);
        assertThat(server.getTicksPerWaterSpawns()).isEqualTo(13);
        assertThat(server.getTicksPerWaterAmbientSpawns()).isEqualTo(14);
        assertThat(server.getTicksPerWaterUndergroundCreatureSpawns()).isEqualTo(15);
        assertThat(server.getTicksPerAmbientSpawns()).isEqualTo(16);
        assertThat(server.getTicksPerSpawns(SpawnCategory.AXOLOTL)).isEqualTo(17);
        assertThat(server.getPermissionMessage()).isEqualTo("&aNope");
    }

    @Test
    void aWrongTypeOrAFileChangedWhileRunningIsHandled() throws IOException {
        write("[bukkit]\nallow-end = \"yes\"\nconnection-throttle = 5\n");
        assertThat(server.getAllowEnd()).isTrue();
        assertThat(server.getConnectionThrottle()).isEqualTo(5L);

        write("[bukkit]\nconnection-throttle = 123456\n");
        assertThat(server.getConnectionThrottle()).isEqualTo(123456L);
        assertThat(server.getWarningState()).isEqualTo(Warning.WarningState.DEFAULT);
    }

    @Test
    void theConnectionThrottleIsMinusOneBehindAProxyFlag() throws IOException {
        write("[proxy]\nbungeecord = true\n");
        assertThat(server.getConnectionThrottle()).isEqualTo(-1L);
        write("[proxy.velocity]\nenabled = true\n");
        assertThat(server.getConnectionThrottle()).isEqualTo(-1L);
    }

    @Test
    void spawnCategoriesAreCheckedAsPaperDoes() {
        assertThatThrownBy(() -> server.getSpawnLimit(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("SpawnCategory cannot be null");
        assertThatThrownBy(() -> server.getSpawnLimit(SpawnCategory.MISC))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("SpawnCategory.MISC does not have a spawn limit.");
        assertThatThrownBy(() -> server.getTicksPerSpawns(SpawnCategory.MISC))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("SpawnCategory.MISC are not supported");
    }

    // ---- Views ---------------------------------------------------------------------------

    @Test
    void getConfigAndGetSpigotConfigAreTheSameInstance() {
        assertThat(server.spigot().getConfig()).isSameAs(server.spigot().getSpigotConfig());
        assertThat(server.spigot().getBukkitConfig()).isSameAs(server.spigot().getBukkitConfig());
        assertThat(server.spigot().getPaperConfig()).isSameAs(server.spigot().getPaperConfig());
        assertThat(server.spigot().getBukkitConfig()).isNotSameAs(server.spigot().getConfig());
    }

    @Test
    void theViewsAnswerTheKeysPluginsReadWithoutAGuard() {
        YamlConfiguration spigot = server.spigot().getSpigotConfig();
        YamlConfiguration bukkit = server.spigot().getBukkitConfig();
        YamlConfiguration paper = server.spigot().getPaperConfig();

        // LibreLogin and the other proxy checks.
        assertThat(spigot.getBoolean("settings.bungeecord")).isFalse();
        assertThat(spigot.getBoolean("settings.velocity-support.enabled")).isFalse();
        assertThat(spigot.getBoolean("settings.velocity-support.online-mode")).isTrue();
        assertThat(spigot.getString("settings.velocity-support.secret")).isEmpty();
        assertThat(paper.getBoolean("proxies.velocity.enabled")).isFalse();
        assertThat(paper.getBoolean("proxies.velocity.online-mode")).isTrue();
        assertThat(paper.getString("proxies.velocity.secret")).isEmpty();
        // OldCombatMechanics and InteractionVisualizer.
        assertThat(spigot.getDouble("world-settings.default.hunger.regen-exhaustion"))
                .isEqualTo(6.0);
        assertThat(spigot.getInt("world-settings.default.entity-tracking-range.players"))
                .isEqualTo(128);
        // EliteMobs.
        assertThat(spigot.getDouble("settings.attribute.maxHealth.max")).isEqualTo(2048.0);
        assertThat(spigot.getDouble("settings.attribute.attackDamage.max")).isEqualTo(2048.0);
        // Messages and commands.
        assertThat(spigot.getString("messages.unknown-command"))
                .isEqualTo("Unknown command. Type \"/help\" for help.");
        assertThat(spigot.getBoolean("commands.send-namespaced")).isTrue();
        assertThat(spigot.getStringList("commands.replace-commands"))
                .containsExactly("setblock", "summon", "testforblock", "tellraw");
        assertThat(spigot.getString("settings.restart-script")).isEqualTo("./start.sh");
        // The bukkit view.
        assertThat(bukkit.getInt("settings.connection-throttle")).isEqualTo(4000);
        assertThat(bukkit.getString("settings.deprecated-verbose")).isEqualTo("default");
        assertThat(bukkit.getInt("spawn-limits.monsters")).isEqualTo(70);
        assertThat(bukkit.getInt("ticks-per.autosave")).isEqualTo(6000);
        // No silent nulls: every mapped path exists in its view.
        assertThat(spigot.contains("settings.player-shuffle")).isTrue();
        assertThat(bukkit.getString("settings.minimum-api")).isEqualTo("none");
        assertThat(paper.getString("messages.no-permission")).startsWith("<red>I'm sorry");
        assertThat(paper.getBoolean("collisions.enable-player-collisions")).isTrue();
    }

    @Test
    void thePaperViewMirrorsCreateLegacyObject() {
        // javap on PaperConfigurations.createLegacyObject: the root is paper-global.yml, then
        // __________WORLDS__________ holds __defaults__ (paper-world-defaults.yml) and one section
        // per world (that world's own paper-world.yml, which holds only _version on a fresh
        // server).
        YamlConfiguration paper = server.spigot().getPaperConfig();

        ConfigurationSection worlds = paper.getConfigurationSection("__________WORLDS__________");
        assertThat(worlds).isNotNull();
        assertThat(worlds.contains("__defaults__")).isTrue();
        assertThat(
                        paper.getDouble(
                                "__________WORLDS__________.__defaults__.hunger.regen-exhaustion"))
                .isNotNull();
        assertThat(
                        paper.getBoolean(
                                "__________WORLDS__________.__defaults__.ignore-vanilla-permissions"))
                .isFalse();
        assertThat(
                        paper.getStringList(
                                "__________WORLDS__________.__defaults__.command-block-overrides"))
                .isEmpty();
        assertThat(paper.getBoolean("misc.load-permissions-yml-before-plugins")).isTrue();
        for (org.bukkit.World world : server.getWorlds()) {
            assertThat(worlds.getConfigurationSection(world.getName())).isNotNull();
        }
    }

    @Test
    void anOverrideInTheFileReachesTheViews() throws IOException {
        write(
                "[bukkit]\nconnection-throttle = 9\n"
                        + "[spigot.attribute]\nmax-health = 4096\n"
                        + "[messages]\nno-permission = \"<red>No\"\n");

        assertThat(server.spigot().getBukkitConfig().getInt("settings.connection-throttle"))
                .isEqualTo(9);
        assertThat(server.spigot().getConfig().getDouble("settings.attribute.maxHealth.max"))
                .isEqualTo(4096.0);
        assertThat(server.spigot().getPaperConfig().getString("messages.no-permission"))
                .isEqualTo("<red>No");
    }

    @Test
    void noViewIsBuiltUntilAPluginAsksForOne() {
        // Reading a getter does not build a view.
        server.getAllowEnd();
        server.getSpawnLimit(SpawnCategory.MONSTER);
        assertThat(server.views().anyBuilt()).isFalse();
        server.spigot().getBukkitConfig();
        assertThat(server.views().anyBuilt()).isTrue();
    }

    // ---- Write-back ----------------------------------------------------------------------

    @Test
    void saveWritesOnlyChangedMappedKeysKeepsCommentsAndWritesNoYaml() throws IOException {
        write(ErisConfigTemplate.defaultText());
        String before = Files.readString(toml);
        YamlConfiguration spigot = server.spigot().getConfig();

        spigot.set("settings.attribute.maxHealth.max", 4096.0);
        spigot.set("messages.restart", "Back soon");
        spigot.set("commands.send-namespaced", false);
        spigot.set("something.unmapped", 5);
        spigot.save(new File(root.toFile(), "spigot.yml"));
        spigot.save("spigot.yml");

        String after = Files.readString(toml);
        ErisConfigFile config = ErisConfigFile.parse(after);
        assertThat(config.getInt("spigot.attribute", "max-health", -1)).isEqualTo(4096);
        assertThat(config.getString("spigot.messages", "restart", "")).isEqualTo("Back soon");
        assertThat(config.getBoolean("spigot.commands", "send-namespaced", true)).isFalse();
        assertThat(config.problems()).isEmpty();
        assertThat(after).contains("# [spigot.attribute]").contains("# [proxy]");
        assertThat(after.lines().filter(l -> l.startsWith("#")).count())
                .isEqualTo(before.lines().filter(l -> l.startsWith("#")).count());
        assertThat(after).doesNotContain("unmapped");
        assertThat(Files.exists(root.resolve("spigot.yml"))).isFalse();
        assertThat(new File("spigot.yml")).doesNotExist();
        // The served value follows at once.
        assertThat(server.spigot().getConfig().getDouble("settings.attribute.maxHealth.max"))
                .isEqualTo(4096.0);
    }

    @Test
    void aStaleViewNeverOverwritesTheOwnersEditsButThePluginsOwnChangeIsSaved() throws IOException {
        write(ErisConfigTemplate.defaultText());
        YamlConfiguration bukkit = server.spigot().getBukkitConfig();
        assertThat(bukkit.getInt("settings.connection-throttle")).isEqualTo(4000);

        // The owner edits eris.toml while the server runs.
        write(
                Files.readString(toml)
                        .replace("connection-throttle = 4000", "connection-throttle = 9")
                        .replace("allow-end = true", "allow-end = false"));
        // The plugin changes a different key and saves the stale view.
        bukkit.set("spawn-limits.monsters", 12);
        bukkit.save("bukkit.yml");

        ErisConfigFile config = ErisConfigFile.parse(Files.readString(toml));
        assertThat(config.getInt("bukkit", "connection-throttle", -1)).isEqualTo(9);
        assertThat(config.getBoolean("bukkit", "allow-end", true)).isFalse();
        assertThat(config.getInt("bukkit.spawn-limits", "monsters", -1)).isEqualTo(12);
        // The view caught up with the owner's values and kept the plugin's.
        assertThat(bukkit.getInt("settings.connection-throttle")).isEqualTo(9);
        assertThat(server.spigot().getBukkitConfig().getBoolean("settings.allow-end")).isFalse();
        assertThat(bukkit.getInt("spawn-limits.monsters")).isEqualTo(12);
    }

    @Test
    void anUnsavedPluginEditSurvivesAnExternalChangeAndIsWrittenOnTheNextSave() throws IOException {
        write(ErisConfigTemplate.defaultText());
        YamlConfiguration bukkit = server.spigot().getBukkitConfig();
        bukkit.set("settings.shutdown-message", "Mine");

        write(
                Files.readString(toml)
                        .replace("update-folder = \"update\"", "update-folder = \"u2\""));

        assertThat(server.spigot().getBukkitConfig().getString("settings.update-folder"))
                .isEqualTo("u2");
        assertThat(bukkit.getString("settings.shutdown-message")).isEqualTo("Mine");
        bukkit.save("bukkit.yml");
        assertThat(server.getShutdownMessage()).isEqualTo("Mine");
        assertThat(server.getUpdateFolder()).isEqualTo("u2");
    }

    @Test
    void aWorldLoadedAfterTheFirstBuildGetsItsSections() {
        YamlConfiguration spigot = server.spigot().getSpigotConfig();
        YamlConfiguration paper = server.spigot().getPaperConfig();
        assertThat(spigot.contains("world-settings.late_world")).isFalse();

        bridge.worlds.add("test:late", "late_world", dev.brms.eris.bridge.WorldEnvironment.NORMAL);

        assertThat(
                        server.spigot()
                                .getSpigotConfig()
                                .isConfigurationSection("world-settings.late_world"))
                .isTrue();
        assertThat(spigot.getDouble("world-settings.late_world.hunger.regen-exhaustion"))
                .isEqualTo(6.0);
        assertThat(
                        server.spigot()
                                .getPaperConfig()
                                .isConfigurationSection("__________WORLDS__________.late_world"))
                .isTrue();
        assertThat(paper.getInt("__________WORLDS__________.late_world._version")).isEqualTo(31);
    }

    @Test
    void theBukkitAndPaperViewsPersistTheirMappedKeysToo() throws IOException {
        write(ErisConfigTemplate.defaultText());

        server.spigot().getBukkitConfig().set("settings.allow-end", false);
        server.spigot().getBukkitConfig().set("spawn-limits.monsters", 12);
        server.spigot().getBukkitConfig().save(new File("bukkit.yml"));
        server.spigot().getPaperConfig().set("messages.no-permission", "<red>X");
        server.spigot().getPaperConfig().save(new File("paper.yml"));

        assertThat(server.getAllowEnd()).isFalse();
        assertThat(server.getMonsterSpawnLimit()).isEqualTo(12);
        assertThat(server.getPermissionMessage()).isEqualTo("&cX");
    }

    @Test
    void proxyKeysAndSecretsAreNeverWrittenBack() throws IOException {
        write(ErisConfigTemplate.defaultText());
        String before = Files.readString(toml);
        YamlConfiguration spigot = server.spigot().getSpigotConfig();
        YamlConfiguration paper = server.spigot().getPaperConfig();

        spigot.set("settings.bungeecord", true);
        spigot.set("settings.velocity-support.enabled", true);
        paper.set("proxies.velocity.enabled", true);
        paper.set("proxies.velocity.secret", "leaked");
        spigot.save("spigot.yml");
        paper.save("paper.yml");

        assertThat(Files.readString(toml)).isEqualTo(before);
        assertThat(server.getConnectionThrottle()).isEqualTo(4000L);
        // In memory it stays visible to every plugin until restart.
        assertThat(server.spigot().getSpigotConfig().getBoolean("settings.bungeecord")).isTrue();
    }

    @Test
    void aWrongTypeIsSkippedAndNeverThrows() throws IOException {
        write(ErisConfigTemplate.defaultText());
        String before = Files.readString(toml);
        YamlConfiguration bukkit = server.spigot().getBukkitConfig();

        bukkit.set("settings.allow-end", "maybe");
        bukkit.set("spawn-limits.animals", 2.5);
        bukkit.save("bukkit.yml");

        assertThat(Files.readString(toml)).isEqualTo(before);
    }

    @Test
    void saveWithNoWritableFileDoesNotThrow() throws IOException {
        // eris.toml is a directory: the write fails, the value stays in memory.
        Files.createDirectories(toml);
        YamlConfiguration bukkit = server.spigot().getBukkitConfig();

        bukkit.set("settings.allow-end", false);
        bukkit.save("bukkit.yml");

        assertThat(bukkit.getBoolean("settings.allow-end")).isFalse();
    }

    @Test
    void concurrentSavesLoseNothing() throws Exception {
        write(ErisConfigTemplate.defaultText());
        YamlConfiguration bukkit = server.spigot().getBukkitConfig();
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            int n = i;
            Thread thread =
                    new Thread(() -> {
                        for (int j = 0; j < 20; j++) {
                            bukkit.set("spawn-limits.monsters", 100 + n);
                            try {
                                bukkit.save("bukkit.yml");
                            } catch (IOException impossible) {
                                throw new AssertionError(impossible);
                            }
                        }
                    });
            threads.add(thread);
            thread.start();
        }
        for (Thread thread : threads) {
            thread.join();
        }

        assertThat(ErisConfigFile.parse(Files.readString(toml)).problems()).isEmpty();
        assertThat(server.getMonsterSpawnLimit()).isBetween(100, 103);
    }

    // ---- Proxy warning -------------------------------------------------------------------

    private static final class Recorder implements System.Logger {
        final List<String> warnings = new ArrayList<>();

        @Override
        public String getName() {
            return "recorder";
        }

        @Override
        public boolean isLoggable(Level level) {
            return true;
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String msg, Throwable thrown) {
            if (level == Level.WARNING) {
                warnings.add(msg);
            }
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            if (level == Level.WARNING) {
                warnings.add(format);
            }
        }
    }

    @Test
    void aProxyFlagLogsExactlyOneWarning() {
        Recorder none = new Recorder();
        ServerConfigViews.warnIfProxyFlags(ErisConfigFile.parse(""), none);
        assertThat(none.warnings).isEmpty();

        Recorder bungee = new Recorder();
        ServerConfigViews.warnIfProxyFlags(
                ErisConfigFile.parse("[proxy]\nbungeecord = true\n"), bungee);
        assertThat(bungee.warnings).singleElement().asString().contains("proxy flag enabled");

        Recorder both = new Recorder();
        ServerConfigViews.warnIfProxyFlags(
                ErisConfigFile.parse(
                        "[proxy]\nbungeecord = true\n[proxy.velocity]\nenabled = true\n"),
                both);
        assertThat(both.warnings).hasSize(1);
    }

    @Test
    void restartIsANormalStopWithOneWarning() {
        List<String> warnings = new ArrayList<>();
        java.util.logging.Handler handler =
                new java.util.logging.Handler() {
                    @Override
                    public void publish(java.util.logging.LogRecord record) {
                        if (record.getLevel() == java.util.logging.Level.WARNING) {
                            warnings.add(record.getMessage());
                        }
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        server.getLogger().addHandler(handler);
        try {
            server.spigot().restart();
        } finally {
            server.getLogger().removeHandler(handler);
        }

        assertThat(warnings).filteredOn(m -> m.contains("restart")).hasSize(1);
    }
}
