// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.CommandCompletionRequest;
import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.MachineIdentity;
import dev.brms.eris.bridge.Tri;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.ProxiedCommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-040 section 6, item 4: the sender of a machine's plugin command and the gate in front of it,
 * over the three ways a command reaches the game (plugin.yml, the command map, an alias) and the
 * three ways a plugin dispatches a line, against a fake bridge.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MachineSenderTest {

    private static final List<String> LABELS = List.of("hello", "erismapped", "hi");

    private final FakeBridge bridge = new FakeBridge();
    private final List<CommandSender> ran = new ArrayList<>();
    private final List<CommandSender> completed = new ArrayList<>();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        bridge.serverInfo.pluginsFolder = plugins;
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();

        // A plugin.yml command.
        var declared = Bukkit.getPluginCommand("hello");
        declared.setExecutor((sender, command, label, args) -> ran.add(sender));
        declared.setTabCompleter((sender, command, label, args) -> {
            completed.add(sender);
            return new ArrayList<>(List.of("one"));
        });
        // A command registered in the map at run time, as command frameworks do.
        ErisServer server = (ErisServer) Bukkit.getServer();
        server.simpleCommandMap().register("hello", new Mapped());
        bridge.tick(1);
        // An alias of [commands.aliases] in eris.toml.
        Files.writeString(server.settings().file(), "[commands.aliases]\nhi = [\"hello\"]\n");
        server.aliases().register();
        bridge.tick(1);
    }

    private final class Mapped extends Command {
        Mapped() {
            super("erismapped");
        }

        @Override
        public boolean execute(CommandSender sender, String label, String[] args) {
            ran.add(sender);
            return true;
        }

        @Override
        public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
            completed.add(sender);
            return new ArrayList<>(List.of("one"));
        }
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @BeforeEach
    void forget() {
        ran.clear();
        completed.clear();
    }

    private static ErisObjects objects() {
        return ((ErisServer) Bukkit.getServer()).objects();
    }

    private FakeMachine machine(boolean operator) {
        UUID id = UUID.randomUUID();
        bridge.permissions.setOp(id, operator);
        return new FakeMachine(bridge, MachineIdentity.owned("create", id, "Steve"));
    }

    private CommandHandler handler(String label) {
        CommandHandler handler = bridge.commands.get(label);
        assertThat(handler).as(label).isNotNull();
        return handler;
    }

    private static CommandCompletionRequest request(String label) {
        return new CommandCompletionRequest(
                label,
                "",
                "/" + label + " ",
                new LocationRecord("minecraft:overworld", 0, 0, 0, 0, 0));
    }

    private void assertRefused(FakeMachine machine) {
        for (String label : LABELS) {
            CommandHandler handler = handler(label);
            assertThat(handler.testPermissionSilent(machine.bridge)).as(label).isFalse();
            assertThat(handler.execute(machine.bridge, label, new String[0])).as(label).isFalse();
            assertThat(handler.complete(machine.bridge, request(label))).as(label).isEmpty();
        }
        assertThat(ran).isEmpty();
        assertThat(completed).isEmpty();
    }

    @Test
    void theSenderIsNoPlayerNoEntityNoConsoleAndNoCommandBlock() {
        FakeMachine machine = machine(true);

        CommandSender sender = objects().sender(machine.bridge);

        assertThat(sender)
                .isNotInstanceOfAny(
                        Player.class,
                        Entity.class,
                        ConsoleCommandSender.class,
                        BlockCommandSender.class);
        assertThat(sender.getName()).isEqualTo("#Steve").doesNotMatch("[A-Za-z0-9_]{1,16}");
        assertThat(Bukkit.getPlayer(sender.getName())).isNull();
        assertThat(sender).isNotEqualTo(objects().sender(machine.bridge));
        assertThatThrownBy(() -> sender.setOp(true))
                .isInstanceOf(UnsupportedOperationException.class);
        FakeMachine shared =
                new FakeMachine(
                        bridge,
                        MachineIdentity.shared("industrialforegoing", UUID.randomUUID(), "[IF]"));
        assertThat(objects().sender(shared.bridge).getName()).isEqualTo("#IF");
    }

    @Test
    void anOperatorsMachineRunsACommandWithoutADeclaredPermission() {
        FakeMachine machine = machine(true);

        for (String label : LABELS) {
            assertThat(handler(label).testPermissionSilent(machine.bridge)).as(label).isTrue();
            assertThat(handler(label).execute(machine.bridge, label, new String[0])).isTrue();
        }

        assertThat(ran).hasSize(3).allMatch(sender -> sender instanceof ErisMachineCommandSender);
        assertThat(handler("hello").complete(machine.bridge, request("hello")))
                .containsExactly("one");
    }

    @Test
    void aNonOperatorsMachineRunsNoneThoughItsSourceHasTheLevel() {
        // The command sign case: level 2 for anybody's machine.
        assertRefused(machine(false));
    }

    @Test
    void anOperatorsMachineBelowTheLevelRunsNone() {
        FakeMachine machine = machine(true);
        machine.operatorLevel = false;

        assertRefused(machine);
    }

    @Test
    void aSharedMachineRunsNone() {
        assertRefused(
                new FakeMachine(
                        bridge,
                        MachineIdentity.shared("industrialforegoing", UUID.randomUUID(), "[IF]")));
    }

    @Test
    void aGateThatFailsRefuses() {
        FakeMachine machine = machine(true);
        machine.levelFails = true;

        assertRefused(machine);
    }

    @Test
    void aProvidersGrantOpensNothing() {
        FakeMachine machine = machine(false);
        bridge.permissions.mod.put("eris.test.anything", Tri.TRUE);
        try {
            assertThat(objects().sender(machine.bridge).hasPermission("eris.test.anything"))
                    .isFalse();
            assertRefused(machine);
        } finally {
            bridge.permissions.mod.remove("eris.test.anything");
        }
    }

    @Test
    void theMachineThatEventsHandOutDispatchesNothingByAnyPath() {
        FakeMachine machine = machine(true);
        bridge.gameCommands.put("erisgamecommand", dev.brms.eris.bridge.CommandOwner.VANILLA);
        Player actor = objects().player(machine.bridge);

        assertNothingDispatched(actor);
        assertNothingDispatched(proxy(Bukkit.getConsoleSender(), actor));
        assertNothingDispatched(proxy(actor, Bukkit.getConsoleSender()));
    }

    @Test
    void aKeptSenderDispatchesNothingAfterDeop() {
        FakeMachine machine = machine(true);
        bridge.gameCommands.put("erisgamecommand", dev.brms.eris.bridge.CommandOwner.VANILLA);
        handler("erismapped").execute(machine.bridge, "erismapped", new String[0]);
        CommandSender kept = ran.get(0);
        ran.clear();
        int before = bridge.dispatched.size();

        assertThat(Bukkit.dispatchCommand(kept, "erisgamecommand now")).isTrue();
        assertThat(Bukkit.getCommandMap().dispatch(kept, "erismapped")).isTrue();
        assertThat(bridge.dispatched).hasSize(before + 1);
        assertThat(ran).containsExactly(kept);
        ran.clear();

        bridge.permissions.setOp(machine.bridge.uuid(), false);

        assertNothingDispatched(kept);
    }

    private void assertNothingDispatched(CommandSender sender) {
        ErisServer server = (ErisServer) Bukkit.getServer();
        int before = bridge.dispatched.size();
        assertThat(Bukkit.dispatchCommand(sender, "erismapped")).isFalse();
        assertThat(Bukkit.dispatchCommand(sender, "hello")).isFalse();
        assertThat(Bukkit.dispatchCommand(sender, "erisgamecommand now")).isFalse();
        assertThat(server.dispatchToGame(sender, "erisgamecommand now")).isFalse();
        assertThat(Bukkit.getCommandMap().dispatch(sender, "erismapped")).isFalse();
        assertThat(Bukkit.getCommandMap().dispatch(sender, "hello")).isFalse();
        assertThat(ran).isEmpty();
        assertThat(bridge.dispatched).hasSize(before);
    }

    private static CommandSender proxy(CommandSender caller, CommandSender callee) {
        return (CommandSender)
                java.lang.reflect.Proxy.newProxyInstance(
                        MachineSenderTest.class.getClassLoader(),
                        new Class<?>[] {ProxiedCommandSender.class},
                        (self, method, args) ->
                                switch (method.getName()) {
                                    case "getCaller" -> caller;
                                    case "getCallee" -> callee;
                                    case "getName" -> "proxied";
                                    default -> null;
                                });
    }

    @Test
    void anActingPlayerRunsAsHimselfAndAnAbsentOneNotAtAll() {
        var connected = bridge.connect("Caster");
        FakeMachine present =
                new FakeMachine(
                        bridge, MachineIdentity.acting("ars_nouveau", connected.uuid(), "Caster"));
        FakeMachine absent =
                new FakeMachine(
                        bridge, MachineIdentity.acting("ars_nouveau", UUID.randomUUID(), "Gone"));

        handler("erismapped").execute(present.bridge, "erismapped", new String[0]);

        assertThat(ran).containsExactly(Bukkit.getPlayer(connected.uuid()));
        ran.clear();
        assertRefused(absent);
    }
}
