// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Each hopper hook (ADR-039) is subscribed only while a plugin listens to its event. */
class HopperSubscriptionTest {

    private static void listen(Class<? extends Event> type) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> {},
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    @Test
    void eachEventSubscribesItsOwnHookAndDropsItWithThePlugin(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        FakeBridge bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            var hooks = bridge.inventoryHooks;
            assertThat(hooks.move.hasSubscribers()).isFalse();
            assertThat(hooks.pickupItem.hasSubscribers()).isFalse();

            listen(InventoryMoveItemEvent.class);
            assertThat(hooks.move.hasSubscribers()).isTrue();
            assertThat(hooks.pickupItem.hasSubscribers()).isFalse();

            listen(InventoryPickupItemEvent.class);
            assertThat(hooks.pickupItem.hasSubscribers()).isTrue();

            Bukkit.getPluginManager().disablePlugin(Bukkit.getPluginManager().getPlugin("Hello"));
            assertThat(hooks.move.hasSubscribers()).isFalse();
            assertThat(hooks.pickupItem.hasSubscribers()).isFalse();
        }
    }
}
