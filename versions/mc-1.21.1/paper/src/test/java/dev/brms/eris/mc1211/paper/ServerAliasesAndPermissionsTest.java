// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.meta.config.ErisConfigFile;
import dev.brms.eris.meta.config.ErisConfigTemplate;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.bukkit.command.Command;
import org.bukkit.command.FormattedCommandAlias;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-032 Amendment A.6 (aliases), A.7 (permissions) and A.8 (stray files) against the fake bridge.
 * Paper's behaviour, read with javap on paper-api 1.21.1: {@code registerServerAliases} puts a
 * {@code FormattedCommandAlias} into the known commands without checking the label, and {@code
 * addPermission} on a defined name throws {@code IllegalArgumentException}.
 */
class ServerAliasesAndPermissionsTest {

    @TempDir Path root;

    private Path toml;
    private FakeBridge bridge;
    private ErisServer server;
    private final List<String> warnings = new ArrayList<>();

    @BeforeEach
    void start() throws IOException {
        Path plugins = Files.createDirectories(root.resolve("plugins"));
        toml = root.resolve("eris.toml");
        bridge = new FakeBridge();
        bridge.serverInfo.pluginsFolder = plugins;
        server = new ErisServer(bridge);
        server.install(
                new ErisPluginManager(server, new dev.brms.eris.plugin.event.EventBus(e -> false)),
                null);
        server.getLogger()
                .addHandler(
                        new Handler() {
                            @Override
                            public void publish(LogRecord record) {
                                if (record.getLevel() == Level.WARNING) {
                                    warnings.add(record.getMessage());
                                }
                            }

                            @Override
                            public void flush() {}

                            @Override
                            public void close() {}
                        });
    }

    private void write(String text) throws IOException {
        Files.writeString(toml, text);
    }

    // ---- Aliases -------------------------------------------------------------------------

    @Test
    void withNoFileTheDefaultAliasIsPapers() {
        assertThat(server.getCommandAliases()).containsOnlyKeys("icanhasbukkit");
        assertThat(server.getCommandAliases().get("icanhasbukkit")).containsExactly("version $1-");

        server.aliases().register();

        assertThat(server.simpleCommandMap().getKnownCommands().get("icanhasbukkit"))
                .isInstanceOf(FormattedCommandAlias.class);
        assertThat(bridge.commands).containsKey("icanhasbukkit");
        assertThat(warnings).isEmpty();
    }

    @Test
    void theDefaultFileGivesTheDefaultAlias() throws IOException {
        write(ErisConfigTemplate.defaultText());

        assertThat(server.getCommandAliases()).containsOnlyKeys("icanhasbukkit");
    }

    @Test
    void anEmptyTableMeansNoAliasAndAScalarIsAcceptedAsOneTarget() throws IOException {
        write("[commands.aliases]\n");
        assertThat(server.getCommandAliases()).isEmpty();

        write("[commands.aliases]\nv = \"version\"\nvv = [\"version\", \"version $1\"]\n");
        assertThat(server.getCommandAliases().get("v")).containsExactly("version");
        assertThat(server.getCommandAliases().get("vv")).containsExactly("version", "version $1");
    }

    @Test
    void aliasesFollowPapersRulesAndTheAdr023MatrixForPluginLabels() throws IOException {
        // A plugin command that owns the label, as another plugin would have registered it.
        Command taken =
                new Command("taken") {
                    @Override
                    public boolean execute(
                            org.bukkit.command.CommandSender sender, String label, String[] args) {
                        return true;
                    }
                };
        // The plugin command is not bridged here: the test stands for a label the game owns.
        server.simpleCommandMap()
                .withoutBridge(() -> server.simpleCommandMap().register("other", taken));
        // A label the game (vanilla or a mod) registered first: the bridge keeps its first owner.
        var gameHandler =
                new dev.brms.eris.bridge.CommandHandler() {
                    @Override
                    public boolean execute(
                            dev.brms.eris.bridge.CommandSenderBridge sender,
                            String label,
                            String[] args) {
                        return true;
                    }

                    @Override
                    public boolean testPermissionSilent(
                            dev.brms.eris.bridge.CommandSenderBridge sender) {
                        return true;
                    }
                };
        bridge.commands.put("gamemode", gameHandler);
        write(
                "[commands.aliases]\n"
                        + "taken = [\"version\"]\n"
                        + "gamemode = [\"version\"]\n"
                        + "ghost = [\"nosuchcommand\"]\n"
                        + "\"two words\" = [\"version\"]\n"
                        + "fresh = [\"version $1-\"]\n");

        server.aliases().register();

        var known = server.simpleCommandMap().getKnownCommands();
        assertThat(known.get("taken")).isSameAs(taken);
        assertThat(known.get("fresh")).isInstanceOf(FormattedCommandAlias.class);
        assertThat(known).doesNotContainKey("ghost").doesNotContainKey("two words");
        assertThat(bridge.commands.get("gamemode")).isSameAs(gameHandler);
        assertThat(bridge.commands).containsKey("fresh").doesNotContainKey("taken");
        assertThat(warnings)
                .anyMatch(m -> m.contains("taken") && m.contains("already exists"))
                .anyMatch(m -> m.contains("ghost") && m.contains("do not exist"))
                .anyMatch(m -> m.contains("two words") && m.contains("illegal characters"));
    }

    @Test
    void anAliasWithNoTargetRemovesOnlyAnAliasNeverAPluginCommand() throws IOException {
        Command other =
                new Command("keep") {
                    @Override
                    public boolean execute(
                            org.bukkit.command.CommandSender sender, String label, String[] args) {
                        return true;
                    }
                };
        server.simpleCommandMap()
                .withoutBridge(() -> server.simpleCommandMap().register("other", other));
        write("[commands.aliases]\nkeep = []\nicanhasbukkit = []\n");
        server.simpleCommandMap()
                .getKnownCommands()
                .put(
                        "icanhasbukkit",
                        new FormattedCommandAlias("icanhasbukkit", new String[] {"version"}));

        server.aliases().register();

        var known = server.simpleCommandMap().getKnownCommands();
        assertThat(known.get("keep")).isSameAs(other);
        assertThat(known).doesNotContainKey("icanhasbukkit");
    }

    @Test
    void reloadReadsOnlyTheAliasesAndRegistersThemAgain() throws IOException {
        write("[commands.aliases]\none = [\"version\"]\n");
        server.aliases().register();
        assertThat(server.simpleCommandMap().getKnownCommands()).containsKey("one");

        write("[commands.aliases]\ntwo = [\"version\"]\n");
        assertThat(server.reloadCommandAliases()).isTrue();

        var known = server.simpleCommandMap().getKnownCommands();
        assertThat(known).doesNotContainKey("one").containsKey("two");
        assertThat(bridge.commands).doesNotContainKey("one").containsKey("two");
        assertThat(server.getCommandAliases()).containsOnlyKeys("two");
    }

    // ---- Permissions ---------------------------------------------------------------------

    private static final String NODES =
            """
            [permissions]
            load-before-plugins = true
            [permissions.nodes."essentials.fly"]
            description = "Fly"
            default = "true"
            [permissions.nodes."essentials.fly".children]
            "essentials.fly.safe" = true
            "essentials.fly.never" = false
            [permissions.nodes.vip]
            default = "not op"
            """;

    @Test
    void permissionNodesReachThePluginManagerAndTheBridgeAsPluginNodes() throws IOException {
        write(NODES);

        int added =
                ServerPermissions.register(server, ErisConfigFile.read(toml), server.getLogger());

        assertThat(added).isEqualTo(2);
        Permission fly = server.getPluginManager().getPermission("essentials.fly");
        assertThat(fly.getDescription()).isEqualTo("Fly");
        assertThat(fly.getDefault()).isEqualTo(PermissionDefault.TRUE);
        assertThat(fly.getChildren())
                .containsEntry("essentials.fly.safe", true)
                .containsEntry("essentials.fly.never", false);
        assertThat(server.getPluginManager().getPermission("vip").getDefault())
                .isEqualTo(PermissionDefault.NOT_OP);
        PermissionNodeSpec spec = bridge.permissions().node("essentials.fly").orElseThrow();
        assertThat(spec.owner()).isEqualTo(ProviderKind.PLUGIN);
        assertThat(warnings).isEmpty();
    }

    @Test
    void aNodeAPluginOrAModAlreadyOwnsIsSkippedWithAWarning() throws IOException {
        write(NODES);
        server.getPluginManager()
                .addPermission(
                        new Permission("essentials.fly", "by a plugin", PermissionDefault.OP));
        bridge.permissions()
                .registerNode(
                        new PermissionNodeSpec(
                                "vip",
                                "by a mod",
                                dev.brms.eris.bridge.PermissionDefault.OP,
                                ProviderKind.MOD));

        int added =
                ServerPermissions.register(server, ErisConfigFile.read(toml), server.getLogger());

        assertThat(added).isZero();
        assertThat(server.getPluginManager().getPermission("essentials.fly").getDescription())
                .isEqualTo("by a plugin");
        assertThat(bridge.permissions().node("vip").orElseThrow().owner())
                .isEqualTo(ProviderKind.MOD);
        assertThat(warnings).hasSize(2);
    }

    @Test
    void theLoadOrderFlagDefaultsToBeforeThePlugins() {
        assertThat(ServerPermissions.beforePlugins(ErisConfigFile.parse(""))).isTrue();
        assertThat(
                        ServerPermissions.beforePlugins(
                                ErisConfigFile.parse(
                                        "[permissions]\nload-before-plugins = false\n")))
                .isFalse();
    }

    // ---- Stray files ---------------------------------------------------------------------

    @Test
    void strayYamlFilesAreNamedInOneInfoLineAndNeverRead() throws IOException {
        assertThat(ServerConfigViews.strayFiles(root)).isEmpty();
        Files.writeString(root.resolve("bukkit.yml"), "settings:\n  allow-end: false\n");
        Files.writeString(root.resolve("help.yml"), "x: 1\n");
        Files.createDirectories(root.resolve("config"));
        Files.writeString(root.resolve("config").resolve("paper-global.yml"), "y: 2\n");
        Files.writeString(root.resolve("config").resolve("other.yml"), "z: 3\n");

        assertThat(ServerConfigViews.strayFiles(root))
                .containsExactly("bukkit.yml", "config/paper-global.yml", "help.yml");
        List<String> info = new ArrayList<>();
        System.Logger logger =
                new System.Logger() {
                    @Override
                    public String getName() {
                        return "t";
                    }

                    @Override
                    public boolean isLoggable(Level level) {
                        return true;
                    }

                    @Override
                    public void log(
                            System.Logger.Level level,
                            java.util.ResourceBundle bundle,
                            String msg,
                            Throwable thrown) {
                        if (level == System.Logger.Level.INFO) {
                            info.add(msg);
                        }
                    }

                    @Override
                    public void log(
                            System.Logger.Level level,
                            java.util.ResourceBundle bundle,
                            String format,
                            Object... params) {
                        if (level == System.Logger.Level.INFO) {
                            info.add(format);
                        }
                    }
                };

        assertThat(ServerConfigViews.reportStrayFiles(root, logger)).isTrue();

        assertThat(info).singleElement().asString().contains("bukkit.yml").contains("ADR-032");
        // The file's value never reaches the served answer.
        assertThat(server.getAllowEnd()).isTrue();
    }
}
