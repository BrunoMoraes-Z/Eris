// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.CommandCompletionRequest;
import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandOwner;
import dev.brms.eris.bridge.CommandSenderBridge;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.TabCompleteEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;

/** ADR-041: the completion of plugin commands, at all three command handlers. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CommandCompletionTest {

    private static final String SECRET = "hunter2secret";

    private final FakeBridge bridge = new FakeBridge();
    private final List<String> logged = new ArrayList<>();
    private final List<TabCompleteEvent> events = new ArrayList<>();
    private Consumer<TabCompleteEvent> listener = event -> {};
    private PaperBinding binding;
    private ErisServer server;
    private Plugin hello;
    private PluginCommand command;
    private FakeBridge.FakePlayer alice;
    private FakeBridge.FakePlayer bob;

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        bridge.serverInfo.pluginsFolder = plugins; // eris.toml goes next to it
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        server = (ErisServer) Bukkit.getServer();
        hello = Bukkit.getPluginManager().getPlugin("Hello");
        command = Bukkit.getPluginCommand("hello");
        alice = bridge.connect("Alice");
        bob = bridge.connect("Bob");
        server.getLogger()
                .addHandler(
                        new Handler() {
                            @Override
                            public void publish(LogRecord record) {
                                StringWriter text = new StringWriter();
                                text.append(record.getMessage());
                                if (record.getThrown() != null) {
                                    record.getThrown().printStackTrace(new PrintWriter(text));
                                }
                                logged.add(text.toString());
                            }

                            @Override
                            public void flush() {}

                            @Override
                            public void close() {}
                        });
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @BeforeEach
    void reset() {
        events.clear();
        logged.clear();
        listener = event -> {};
        alice.messages.clear();
    }

    private List<String> complete(String label, CommandSenderBridge sender, String arguments) {
        CommandHandler handler = bridge.commands.get(label);
        return handler.complete(
                sender,
                new CommandCompletionRequest(
                        label, arguments, "/" + label + " " + arguments, alice.location()));
    }

    @Test
    @Order(1)
    void aCommandOfPluginYmlAsksItsCompleterThenTheExecutorThenTheOnlinePlayers() {
        // No completer: the names of the players the sender can see that start with the word.
        assertThat(complete("hello", alice, "")).containsExactly("Alice", "Bob");
        assertThat(complete("hello", alice, "x bo")).containsExactly("Bob");
        Player seeing = Bukkit.getPlayerExact("Alice");
        seeing.hidePlayer(hello, Bukkit.getPlayerExact("Bob"));
        assertThat(complete("hello", alice, "")).containsExactly("Alice");
        seeing.showPlayer(hello, Bukkit.getPlayerExact("Bob"));

        server.spigot()
                .getPaperConfig()
                .set("commands.suggest-player-names-when-null-tab-completions", false);
        assertThat(complete("hello", alice, "")).isEmpty();
        server.spigot()
                .getPaperConfig()
                .set("commands.suggest-player-names-when-null-tab-completions", true);

        command.setExecutor(
                new TabExecutor() {
                    @Override
                    public boolean onCommand(
                            CommandSender sender, Command cmd, String label, String[] args) {
                        return true;
                    }

                    @Override
                    public List<String> onTabComplete(
                            CommandSender sender, Command cmd, String label, String[] args) {
                        return List.of("from-executor");
                    }
                });
        assertThat(complete("hello", alice, "")).containsExactly("from-executor");

        List<String> seen = new ArrayList<>();
        command.setTabCompleter((sender, cmd, label, args) -> {
            seen.add(sender.getName() + " " + label + " " + List.of(args));
            return List.of("one", "two");
        });
        assertThat(complete("hello", alice, "a  b")).containsExactly("one", "two");
        assertThat(seen).containsExactly("Alice hello [a, , b]");

        command.setTabCompleter((sender, cmd, label, args) -> List.of());
        assertThat(complete("hello", alice, "")).isEmpty();

        command.setExecutor(null);
        command.setTabCompleter((sender, cmd, label, args) -> null);
        assertThat(complete("hello", alice, "")).containsExactly("Alice", "Bob");
        command.setTabCompleter(null);
    }

    /** A command registered at run time that overrides the four-argument method. */
    private final class Runtime extends Command implements PluginIdentifiableCommand {

        Location at;

        Runtime() {
            super("runtime");
        }

        @Override
        public boolean execute(CommandSender sender, String label, String[] args) {
            return true;
        }

        @Override
        public List<String> tabComplete(
                CommandSender sender, String alias, String[] args, Location location) {
            at = location;
            return List.of("at-runtime");
        }

        @Override
        public Plugin getPlugin() {
            return hello;
        }
    }

    @Test
    @Order(2)
    void aRunTimeCommandGetsThePositionAndAnAliasTheOnlinePlayers() throws Exception {
        Runtime runtime = new Runtime();
        server.simpleCommandMap().register("hello", runtime);
        bridge.tick(1);
        assertThat(complete("runtime", alice, "")).containsExactly("at-runtime");
        assertThat(runtime.at.getX()).isEqualTo(alice.location().x());
        assertThat(runtime.at.getY()).isEqualTo(alice.location().y());
        assertThat(runtime.at.getZ()).isEqualTo(alice.location().z());

        Files.writeString(server.settings().file(), "[commands.aliases]\nhi = [\"hello\"]\n");
        server.aliases().register();
        assertThat(complete("hi", alice, "al")).containsExactly("Alice");
    }

    private void listen() {
        Bukkit.getPluginManager()
                .registerEvent(
                        TabCompleteEvent.class,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (ignored, event) -> {
                            events.add((TabCompleteEvent) event);
                            listener.accept((TabCompleteEvent) event);
                        },
                        hello);
    }

    @Test
    @Order(3)
    void tabCompleteEventFollowsTheCompleterForPlayersOnly() {
        listen();
        command.setTabCompleter((sender, cmd, label, args) -> new ArrayList<>(List.of("one")));

        assertThat(complete("hello", alice, "x o")).containsExactly("one");
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getBuffer()).isEqualTo("/hello x o");
        assertThat(events.get(0).isCommand()).isTrue();
        assertThat(events.get(0).getSender().getName()).isEqualTo("Alice");
        assertThat(events.get(0).getLocation()).isNotNull();

        listener = event -> event.getCompletions().add("added");
        assertThat(complete("hello", alice, "")).containsExactly("one", "added");
        listener = event -> event.setCompletions(List.of("replaced"));
        assertThat(complete("hello", alice, "")).containsExactly("replaced");
        listener = event -> event.setCancelled(true);
        assertThat(complete("hello", alice, "")).isEmpty();

        events.clear();
        listener = event -> {};
        assertThat(complete("hello", bridge.console, "")).containsExactly("one");
        assertThat(events).isEmpty();
        command.setTabCompleter(null);
    }

    @Test
    @Order(4)
    void aFailingCompleterSaysSoAndNeverCountsAgainstThePlugin() {
        TabCompleter failing =
                (sender, cmd, label, args) -> {
                    throw new IllegalStateException("completer broke");
                };
        command.setTabCompleter(failing);
        for (int i = 0; i < 20; i++) {
            assertThat(complete("hello", alice, "login " + SECRET)).isEmpty();
        }

        assertThat(hello.isEnabled()).isTrue();
        assertThat(server.pluginBoundary(hello).tripped()).isFalse();
        assertThat(alice.messages)
                .hasSize(20)
                .allMatch(m -> m.contains(CommandCompletion.ERROR_MESSAGE));
        assertThat(logged)
                .hasSize(20)
                .allMatch(line -> line.contains("completer broke") && line.contains("/hello"))
                .noneMatch(line -> line.contains(SECRET));
        // The event still follows, with nothing in its list.
        assertThat(events).hasSize(20);
        assertThat(events.get(0).getCompletions()).isEmpty();
        command.setTabCompleter(null);
    }

    @Test
    @Order(4)
    void aCompleterThatOverflowsTheStackIsHandledLikeAnyOtherFailure() {
        command.setTabCompleter((sender, cmd, label, args) -> {
            throw new StackOverflowError("recursive completer");
        });
        for (int i = 0; i < 20; i++) {
            assertThat(complete("hello", alice, "x")).isEmpty();
        }

        assertThat(hello.isEnabled()).isTrue();
        assertThat(server.pluginBoundary(hello).tripped()).isFalse();
        assertThat(alice.messages).hasSize(20);
        assertThat(events).hasSize(20);
        command.setTabCompleter(null);
    }

    @Test
    @Order(5)
    void theWrapperOfAGameCommandCompletesNothing() {
        bridge.gameCommands.put("gamemode", CommandOwner.VANILLA);
        Command wrapper = server.simpleCommandMap().getCommand("gamemode");

        assertThat(wrapper).isInstanceOf(ErisBrigadierCommand.class);
        assertThat(
                        wrapper.tabComplete(
                                Bukkit.getPlayerExact("Alice"),
                                "gamemode",
                                new String[] {""},
                                Bukkit.getPlayerExact("Alice").getLocation()))
                .isEmpty();
    }

    @Test
    @Order(6)
    void aTrippedPluginAnswersNothing() {
        List<String> called = new ArrayList<>();
        command.setTabCompleter((sender, cmd, label, args) -> {
            called.add(label);
            return List.of("one");
        });
        CommandHandler handler = bridge.commands.get("hello");
        var boundary = server.pluginBoundary(hello);
        for (int i = 0; i < 100 && !boundary.tripped(); i++) {
            boundary.run(() -> {
                throw new IllegalStateException("trip");
            });
        }
        assertThat(boundary.tripped()).isTrue();
        events.clear();

        assertThat(
                        handler.complete(
                                alice,
                                new CommandCompletionRequest(
                                        "hello", "", "/hello ", alice.location())))
                .isEmpty();
        assertThat(called).isEmpty();
        assertThat(events).isEmpty();
    }
}
