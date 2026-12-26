// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandOwner;
import dev.brms.eris.bridge.PermissionDefault;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.FormattedCommandAlias;
import org.bukkit.permissions.Permission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Who gets a label or a permission of a built-in command when something else wants it, on a server
 * with no binding.
 */
@SuppressWarnings("removal")
class BuiltInCommandDeclarationTest {

    @TempDir Path root;

    private final FakeBridge bridge = new FakeBridge();
    private final List<String> warnings = new ArrayList<>();
    private ErisServer server;
    private ErisCommandMap map;

    @BeforeEach
    void start() throws IOException {
        bridge.serverInfo.pluginsFolder = Files.createDirectories(root.resolve("plugins"));
        server = new ErisServer(bridge);
        server.install(new ErisPluginManager(server), null);
        map = server.simpleCommandMap();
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

    /** A framework command that records what ran it. */
    private static final class Plain extends Command {
        final List<String> ran = new ArrayList<>();

        Plain(String name) {
            super(name);
        }

        @Override
        public boolean execute(CommandSender sender, String label, String[] args) {
            ran.add(label);
            return true;
        }
    }

    private void run(String label) {
        bridge.commands.get(label).execute(bridge.console(), label, new String[0]);
    }

    private void aliases(String table) throws IOException {
        Files.writeString(root.resolve("eris.toml"), "[commands.aliases]\n" + table);
        server.reloadCommandAliases();
    }

    @Test
    void aPermissionThatIsDefinedAlreadyWinsAndIsStillAChild() {
        Permission own =
                new Permission(
                        "bukkit.command.version",
                        "mine",
                        org.bukkit.permissions.PermissionDefault.OP);
        server.getPluginManager().addPermission(own);

        BukkitCommandPermissions.register(server);

        assertThat(server.getPluginManager().getPermission("bukkit.command.version")).isSameAs(own);
        assertThat(
                        bridge.permissions()
                                .node("bukkit.command.version")
                                .orElseThrow()
                                .defaultValue())
                .isEqualTo(PermissionDefault.OP);
        assertThat(server.getPluginManager().getPermission("craftbukkit").getChildren())
                .containsEntry("bukkit.command", true);
        assertThat(server.getPluginManager().getPermission("bukkit.command").getChildren())
                .containsEntry("bukkit.command.version", true);
    }

    @Test
    void aCommandRegisteredAtRunTimeTakesAnAliasOfABuiltIn() {
        map.bridgeBuiltIns();

        for (String label : List.of("about", "ver", "pl")) {
            Plain own = new Plain(label);
            map.register(label, "x", own);

            run(label);
            assertThat(own.ran).as(label).containsExactly(label);
            assertThat(bridge.commands).containsKeys("x:" + label, "bukkit:" + label);
        }
        assertThat(bridge.commands).containsKeys("version", "plugins");
    }

    @Test
    void aCommandThatReplacesABuiltInThroughTheKnownCommandsIsReachable() {
        map.bridgeBuiltIns();

        map.getKnownCommands().remove("version");
        map.getKnownCommands().keySet().removeIf("plugins"::equals);
        assertThat(bridge.commands).doesNotContainKeys("version", "plugins");

        Plain own = new Plain("version");
        map.register("version", "x", own);
        run("version");
        assertThat(own.ran).containsExactly("version");
    }

    /** The path of {@code plugin.yml} commands, which bridges after the map has the command. */
    @Test
    void theLabelIsFreeBeforeAPluginYmlCommandIsBridged() {
        map.bridgeBuiltIns();
        CommandHandler own = (sender, label, args) -> true;

        map.withoutBridge(() -> map.register("pl", "x", new Plain("pl")));
        bridge.commands().register("pl", List.of("x:pl"), own);

        assertThat(bridge.commands.get("pl")).isSameAs(own);
    }

    @Test
    void anAliasTakesABuiltInLabelInTheMapAndTheDispatcher() throws IOException {
        map.bridgeBuiltIns();
        CommandHandler builtIn = bridge.commands.get("plugins");

        aliases("plugins = [\"version\"]\npl = [\"version\"]\nabout = []\n");

        for (String label : List.of("plugins", "pl")) {
            assertThat(map.getKnownCommands().get(label))
                    .isInstanceOf(FormattedCommandAlias.class);
            assertThat(bridge.commands.get(label)).isNotNull().isNotSameAs(builtIn);
        }
        assertThat(map.getKnownCommands()).doesNotContainKey("about");
        assertThat(bridge.commands).doesNotContainKey("about");
        assertThat(bridge.commands.get("bukkit:plugins")).isNotNull();
        assertThat(warnings).isEmpty();
    }

    @Test
    void anAliasStillNeverReplacesAPluginCommandThatTookTheLabel() throws IOException {
        map.bridgeBuiltIns();
        Plain own = new Plain("pl");
        map.register("pl", "x", own);

        aliases("pl = [\"version\"]\n");

        assertThat(map.getKnownCommands().get("pl")).isSameAs(own);
        run("pl");
        assertThat(own.ran).containsExactly("pl");
        assertThat(warnings).anyMatch(m -> m.contains("pl") && m.contains("already exists"));
    }

    /**
     * A registration that names a label next to its {@code x:label} twin is a plugin's to the
     * platform, which {@code plugin-overrides-mod} lets take a mod's name.
     */
    @Test
    void noRegistrationOfABuiltInCarriesAPluginNamespace() {
        map.bridgeBuiltIns();

        assertThat(bridge.commandRegistrations)
                .isNotEmpty()
                .allSatisfy(labels ->
                        assertThat(labels)
                                .noneMatch(label -> labels.contains("bukkit:" + label)));
    }

    @Test
    void aPluginThatDispatchesAModsNameReachesTheMod() {
        bridge.gameCommands.put("version", CommandOwner.MOD);
        map.bridgeBuiltIns();

        assertThat(server.dispatchCommand(server.getConsoleSender(), "version")).isTrue();

        assertThat(bridge.dispatched).extracting(line -> line[1]).containsExactly("version");
    }

    @Test
    void clearCommandsKeepsReloadAndTimingsOutOfTheDispatcher() {
        map.bridgeBuiltIns();

        map.clearCommands();

        assertThat(bridge.commands).containsKeys(BuiltInCommandsTest.LABELS);
        assertThat(bridge.commands)
                .doesNotContainKeys(
                        "reload", "rl", "bukkit:reload", "bukkit:rl", "timings", "bukkit:timings");
        assertThat(map.getKnownCommands().get("version")).isInstanceOf(ErisVersionCommand.class);
    }

    @Test
    void releasingThemTakesThemOutOfTheDispatcher() {
        map.bridgeBuiltIns();
        assertThat(bridge.commands).containsKeys(BuiltInCommandsTest.LABELS);

        map.releaseBuiltIns();

        assertThat(bridge.commands).doesNotContainKeys(BuiltInCommandsTest.LABELS);
    }
}
