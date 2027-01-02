// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.InventoryClose;
import io.papermc.paper.entity.TeleportFlag;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The close reasons and the window at a teleport (ADR-071 piece G4) over a fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"})
class CloseReasonBindingTest {

    private final FakeBridge game = new FakeBridge();
    private PaperBinding binding;
    private int players;
    private final List<String> seen = new ArrayList<>();
    private Consumer<Event> also = e -> {};

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                Files.createDirectories(tmp.resolve("plugins")).resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        game,
                        getClass().getClassLoader(),
                        tmp.resolve("plugins"),
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @BeforeEach
    void forgetListeners() {
        HandlerList.unregisterAll(Bukkit.getPluginManager().getPlugin("Hello"));
        seen.clear();
        also = e -> {};
    }

    private void listen(Class<? extends Event> type, Consumer<Event> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (type.isInstance(event)) {
                                handler.accept(event);
                            }
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    private void listenToCloses(FakeBridge.FakePlayer fake) {
        listen(
                InventoryCloseEvent.class,
                e -> {
                    InventoryCloseEvent event = (InventoryCloseEvent) e;
                    seen.add(event.getReason() + " after " + fake.teleports.size());
                });
    }

    private FakeBridge.FakePlayer buyer() {
        return game.connect("Closer" + players++);
    }

    private static Player player(FakeBridge.FakePlayer fake) {
        return ((ErisServer) Bukkit.getServer()).objects().player(fake);
    }

    private static Location elsewhere(Player player) {
        return player.getLocation().clone().add(5, 0, 0);
    }

    private static void open(Player player) {
        player.openInventory(Bukkit.createInventory(null, 9, "Loot"));
    }

    @Test
    void theEventCarriesTheReasonThePlatformGives() {
        FakeBridge.FakePlayer fake = buyer();
        Player player = player(fake);
        listenToCloses(fake);

        for (InventoryClose.Reason reason : InventoryClose.Reason.values()) {
            open(player);
            fake.closeInventory(reason);
            assertThat(seen).containsExactly(reason.name() + " after 0");
            seen.clear();
        }
    }

    @Test
    void aPluginsCloseGivesItsReason() {
        FakeBridge.FakePlayer fake = buyer();
        Player player = player(fake);
        listenToCloses(fake);

        open(player);
        player.closeInventory();
        open(player);
        player.closeInventory(InventoryCloseEvent.Reason.CANT_USE);

        assertThat(seen).containsExactly("PLUGIN after 0", "CANT_USE after 0");
    }

    @Test
    void aTeleportClosesTheWindowBeforeTheMove() {
        FakeBridge.FakePlayer fake = buyer();
        Player player = player(fake);
        listenToCloses(fake);
        open(player);

        assertThat(player.teleport(elsewhere(player))).isTrue();

        assertThat(seen).containsExactly("TELEPORT after 0");
        assertThat(fake.teleports).hasSize(1);
    }

    @Test
    void aTeleportClosesWithoutACloseListener() {
        FakeBridge.FakePlayer fake = buyer();
        Player player = player(fake);
        open(player);

        player.teleport(elsewhere(player));

        assertThat(player.getOpenInventory().getTopInventory().getSize()).isNotEqualTo(9);
    }

    @Test
    void theRetainFlagKeepsTheWindow() {
        FakeBridge.FakePlayer fake = buyer();
        Player player = player(fake);
        listenToCloses(fake);
        open(player);

        player.teleport(
                elsewhere(player),
                PlayerTeleportEvent.TeleportCause.PLUGIN,
                TeleportFlag.EntityState.RETAIN_OPEN_INVENTORY);

        assertThat(seen).isEmpty();
        assertThat(fake.teleports).hasSize(1);
    }

    @Test
    void nothingClosesWithoutAWindowOrForACancelledTeleport() {
        FakeBridge.FakePlayer fake = buyer();
        Player player = player(fake);
        listenToCloses(fake);

        player.teleport(elsewhere(player));
        assertThat(seen).as("the own screen").isEmpty();

        open(player);
        listen(PlayerTeleportEvent.class, e -> ((PlayerTeleportEvent) e).setCancelled(true));
        assertThat(player.teleport(elsewhere(player))).isFalse();
        assertThat(seen).as("cancelled").isEmpty();
    }

    @Test
    void theWindowIsLookedAtAfterTheTeleportEvent() {
        FakeBridge.FakePlayer fake = buyer();
        Player player = player(fake);
        listenToCloses(fake);
        listen(PlayerTeleportEvent.class, e -> open(player));

        player.teleport(elsewhere(player));

        assertThat(seen).containsExactly("TELEPORT after 0");
    }
}
