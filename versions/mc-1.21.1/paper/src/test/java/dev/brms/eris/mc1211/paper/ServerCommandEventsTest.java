// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.SenderKind;
import dev.brms.eris.bridge.ServerCommand;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.command.RemoteConsoleCommandSender;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.RemoteServerCommandEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;

/**
 * The console and RCON command events of ADR-067 over a fake bridge. Listeners cannot be removed,
 * so the cases run in order: the first ones register nothing for RCON.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ServerCommandEventsTest {

    private final FakeBridge bridge = new FakeBridge();
    private final Listener marker = new Listener() {};
    private final List<String> seen = new ArrayList<>();
    private PaperBinding binding;
    private Plugin plugin;

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        plugin = Bukkit.getPluginManager().getPlugin("Hello");
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private static final class Rcon extends FakeBridge.FakeSender {
        Rcon() {
            super("Rcon");
        }

        @Override
        public SenderKind kind() {
            return SenderKind.RCON;
        }
    }

    private <E extends Event> void on(Class<E> type, java.util.function.Consumer<E> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        marker,
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (type.isInstance(event)) {
                                handler.accept(type.cast(event));
                            }
                        },
                        plugin);
    }

    @Test
    @Order(1)
    void theHookIsSubscribedOnlyWhileAPluginListens() {
        assertThat(bridge.serverCommandHook.hasSubscribers()).isFalse();
        on(
                ServerCommandEvent.class,
                event -> {
                    seen.add(event.getEventName() + " " + event.getCommand());
                    if (event.getCommand().equals("stop")) {
                        event.setCancelled(true);
                    } else if (event.getCommand().startsWith("edit ")) {
                        event.setCommand("say " + event.getCommand().substring(5));
                    }
                });
        assertThat(bridge.serverCommandHook.hasSubscribers()).isTrue();
    }

    @Test
    @Order(2)
    void cancelAndEditTravelBack() {
        ServerCommand cancelled = new ServerCommand(bridge.console(), "stop");
        bridge.serverCommandHook.fire(cancelled);
        ServerCommand edited = new ServerCommand(bridge.console(), "edit hi");
        bridge.serverCommandHook.fire(edited);

        assertThat(cancelled.cancelled()).isTrue();
        assertThat(edited.cancelled()).isFalse();
        assertThat(edited.command()).isEqualTo("say hi");
        assertThat(seen).containsExactly("ServerCommandEvent stop", "ServerCommandEvent edit hi");
    }

    @Test
    @Order(3)
    void aServerCommandListenerNeverSeesRcon() {
        seen.clear();
        ServerCommand command = new ServerCommand(new Rcon(), "stop");
        bridge.serverCommandHook.fire(command);

        assertThat(seen).isEmpty();
        assertThat(command.cancelled()).isFalse();
    }

    @Test
    @Order(5)
    void rconRepliesKeepTheirColourCodesAndEndALine() {
        Rcon rcon = new Rcon();
        List<org.bukkit.command.CommandSender> senders = new ArrayList<>();
        on(RemoteServerCommandEvent.class, event -> senders.add(event.getSender()));
        bridge.serverCommandHook.fire(new ServerCommand(rcon, "list"));

        senders.get(0).sendMessage("\u00a7cred");

        assertThat(rcon.messages)
                .singleElement()
                .asString()
                .startsWith("json:")
                .contains("\u00a7cred\\n");

        // A translation is left to the game: flattened here it would read as its key.
        rcon.messages.clear();
        senders.get(0)
                .sendMessage(net.kyori.adventure.text.Component.translatable("commands.op.failed"));
        assertThat(rcon.messages).singleElement().asString().contains("\"translate\"");
    }

    @Test
    @Order(4)
    void rconFiresTheRemoteEventWithTheRemoteSender() {
        on(
                RemoteServerCommandEvent.class,
                event -> {
                    seen.add(
                            event.getEventName()
                                    + " "
                                    + (event.getSender() instanceof RemoteConsoleCommandSender)
                                    + " "
                                    + event.getCommand());
                    event.setCancelled(true);
                });
        seen.clear();
        ServerCommand command = new ServerCommand(new Rcon(), "list");
        bridge.serverCommandHook.fire(command);

        assertThat(seen).containsExactly("RemoteServerCommandEvent true list");
        assertThat(command.cancelled()).isTrue();
    }
}
