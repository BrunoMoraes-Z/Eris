// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.destroystokyo.paper.event.profile.ProfileWhitelistVerifyEvent;
import com.destroystokyo.paper.event.server.ServerExceptionEvent;
import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import com.destroystokyo.paper.event.server.ServerTickStartEvent;
import com.destroystokyo.paper.exception.ServerCommandException;
import com.destroystokyo.paper.exception.ServerEventException;
import com.destroystokyo.paper.exception.ServerException;
import com.destroystokyo.paper.exception.ServerPluginEnableDisableException;
import com.destroystokyo.paper.exception.ServerSchedulerException;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.TickEnd;
import dev.brms.eris.bridge.TickStart;
import dev.brms.eris.bridge.WhitelistCheck;
import dev.brms.eris.bridge.WhitelistEntry;
import io.papermc.paper.event.server.WhitelistStateUpdateEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.server.BroadcastMessageEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The server and whitelist binding of ADR-070 against the fake bridge. */
@SuppressWarnings("deprecation") // broadcastMessage: the path under test
class ServerEventsTest {

    private static final ProfileData PROFILE =
            new ProfileData(
                    UUID.fromString("00000000-0000-0000-0000-000000000001"), "Ann", List.of());

    private FakeBridge bridge;
    private Plugin plugin;

    /** One test: a JVM publishes one server, so the class boots one binding. */
    @Test
    void theEventsFollowTheHooks(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        for (String fixture : List.of("hello", "failing")) {
            Files.copy(
                    PaperBindingEndToEndTest.fixtureJar(fixture),
                    plugins.resolve(fixture + ".jar"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            plugin = Bukkit.getPluginManager().getPlugin("Hello");
            theTicksCarryTheGamesNumbers();
            HandlerList.unregisterAll();
            theWhitelistAnswersAreTakenBack();
            HandlerList.unregisterAll();
            aBroadcastCanBeEditedAndCancelled();
            HandlerList.unregisterAll();
            failuresAreReportedAndItsOwnListenerIsOnlyLogged();
            HandlerList.unregisterAll();
            enableDisableAndDispatchedCommandsAreReportedOnce();
        }
    }

    private <E extends Event> void on(Class<E> type, java.util.function.Consumer<E> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (type.isInstance(event)) {
                                handler.accept(type.cast(event));
                            }
                        },
                        plugin);
    }

    private void theTicksCarryTheGamesNumbers() {
        List<String> seen = new ArrayList<>();
        on(ServerTickStartEvent.class, e -> seen.add("start " + e.getTickNumber()));
        List<Long> left = new ArrayList<>();
        on(
                ServerTickEndEvent.class,
                e -> {
                    seen.add("end " + e.getTickNumber() + " " + e.getTickDuration());
                    left.add(e.getTimeRemaining());
                });
        bridge.serverHooks.tickStart.fire(new TickStart(7));
        bridge.serverHooks.tickEnd.fire(new TickEnd(7, 12.5, 37_500_000L));
        assertThat(seen).containsExactly("start 7", "end 7 12.5");
        // Paper's getter counts down from the moment the event was built.
        assertThat(left.get(0)).isBetween(0L, 37_500_000L);
    }

    private void theWhitelistAnswersAreTakenBack() {
        String game = "{\"translate\":\"multiplayer.disconnect.not_whitelisted\"}";
        on(
                ProfileWhitelistVerifyEvent.class,
                e -> {
                    assertThat(e.isWhitelistEnabled()).isTrue();
                    assertThat(e.isOp()).isFalse();
                    assertThat(e.getPlayerProfile().getName()).isEqualTo("Ann");
                    e.setWhitelisted(true);
                });
        WhitelistCheck let = new WhitelistCheck(PROFILE, true, false, false, game);
        bridge.serverHooks.whitelistCheck.fire(let);
        assertThat(let.allowed()).isTrue();
        assertThat(let.messageJson()).as("untouched").isEqualTo(game);
        HandlerList.unregisterAll();

        on(
                ProfileWhitelistVerifyEvent.class,
                e -> {
                    e.setWhitelisted(false);
                    e.kickMessage(Component.text("ask the owner"));
                });
        WhitelistCheck refused = new WhitelistCheck(PROFILE, true, false, true, game);
        bridge.serverHooks.whitelistCheck.fire(refused);
        assertThat(refused.allowed()).isFalse();
        assertThat(refused.messageJson()).contains("ask the owner");

        on(
                WhitelistStateUpdateEvent.class,
                e -> {
                    assertThat(e.getStatus())
                            .isEqualTo(WhitelistStateUpdateEvent.WhitelistStatus.REMOVED);
                    e.setCancelled(true);
                });
        WhitelistEntry entry = new WhitelistEntry(PROFILE, false);
        bridge.serverHooks.whitelistEntry.fire(entry);
        assertThat(entry.cancelled()).isTrue();
    }

    private void aBroadcastCanBeEditedAndCancelled() {
        FakeBridge.FakePlayer player = new FakeBridge.FakePlayer("Hearer");
        bridge.online.add(player);
        List<Integer> recipients = new ArrayList<>();
        on(
                BroadcastMessageEvent.class,
                e -> {
                    recipients.add(e.getRecipients().size());
                    String text = PlainTextComponentSerializer.plainText().serialize(e.message());
                    if (text.equals("quiet")) {
                        e.setCancelled(true);
                    } else {
                        e.message(Component.text("edited"));
                    }
                });
        int before = bridge.serverInfo.broadcasts.size();
        assertThat(Bukkit.broadcastMessage("loud")).isEqualTo(2);
        assertThat(Bukkit.broadcastMessage("quiet")).isZero();
        assertThat(recipients).containsExactly(2, 2);
        assertThat(player.messages)
                .anyMatch(m -> m.contains("edited"))
                .noneMatch(m -> m.contains("quiet"));
        assertThat(bridge.console.messages).anyMatch(m -> m.contains("edited"));
        assertThat(bridge.serverInfo.broadcasts).as("sent by the binding").hasSize(before);
    }

    private void enableDisableAndDispatchedCommandsAreReportedOnce() {
        List<ServerException> reported = new ArrayList<>();
        on(ServerExceptionEvent.class, e -> reported.add(e.getException()));
        JavaPlugin failing = (JavaPlugin) Bukkit.getPluginManager().getPlugin("Failing");
        PaperPluginInstance instance =
                new PaperPluginInstance((ErisServer) Bukkit.getServer(), null, failing);
        failing.setEnabled(false);
        reported.clear();
        assertThatThrownBy(instance::enable).hasMessageContaining("refuses to enable");
        assertThat(reported)
                .singleElement()
                .isInstanceOfSatisfying(
                        ServerPluginEnableDisableException.class,
                        e -> assertThat(e.getResponsiblePlugin()).isSameAs(failing));

        reported.clear();
        System.setProperty("eris.fixture.failing.disable", "true");
        try {
            assertThatThrownBy(instance::disable).hasMessageContaining("refuses to disable");
        } finally {
            System.clearProperty("eris.fixture.failing.disable");
        }
        assertThat(reported).singleElement().isInstanceOf(ServerPluginEnableDisableException.class);

        reported.clear();
        Bukkit.getServer()
                .getCommandMap()
                .register(
                        "test",
                        new org.bukkit.command.Command("srvboom") {
                            @Override
                            public boolean execute(
                                    org.bukkit.command.CommandSender sender,
                                    String label,
                                    String[] args) {
                                throw new IllegalStateException("dispatched");
                            }
                        });
        assertThatThrownBy(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "srvboom a"))
                .isInstanceOf(org.bukkit.command.CommandException.class);
        assertThat(reported).singleElement().isInstanceOf(ServerCommandException.class);
    }

    private void failuresAreReportedAndItsOwnListenerIsOnlyLogged() {
        List<ServerException> reported = new ArrayList<>();
        on(
                ServerExceptionEvent.class,
                e -> {
                    reported.add(e.getException());
                    throw new IllegalStateException("the reporter fails too");
                });
        on(
                ServerTickStartEvent.class,
                e -> {
                    throw new IllegalStateException("handler");
                });
        bridge.serverHooks.tickStart.fire(new TickStart(1));
        assertThat(reported).hasSize(1);
        assertThat(reported.get(0)).isInstanceOf(ServerEventException.class);
        ServerEventException event = (ServerEventException) reported.get(0);
        assertThat(event.getResponsiblePlugin()).isSameAs(plugin);
        assertThat(event.getEvent()).isInstanceOf(ServerTickStartEvent.class);
        assertThat(event.getCause()).hasMessage("handler");

        reported.clear();
        Bukkit.getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            throw new IllegalStateException("task");
                        });
        bridge.tick(1);
        assertThat(reported).hasSize(1);
        assertThat(reported.get(0)).isInstanceOf(ServerSchedulerException.class);
        assertThat(reported.get(0).getCause()).hasMessage("task");
    }
}
