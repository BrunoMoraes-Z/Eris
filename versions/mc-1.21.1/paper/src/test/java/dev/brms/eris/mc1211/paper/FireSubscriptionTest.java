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
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Each fire hook (ADR-039) is subscribed only while a plugin listens to its own event. */
class FireSubscriptionTest {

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
            var blocks = bridge.blocks;

            // BlockSpreadEvent has its own handler list, so this listener never hears of fire.
            listen(BlockFormEvent.class);
            assertThat(blocks.spreadHook.hasSubscribers()).isFalse();
            assertThat(blocks.igniteHook.hasSubscribers()).isFalse();
            assertThat(blocks.burnHook.hasSubscribers()).isFalse();

            listen(BlockIgniteEvent.class);
            assertThat(blocks.igniteHook.hasSubscribers()).isTrue();
            assertThat(blocks.burnHook.hasSubscribers()).isFalse();
            assertThat(blocks.spreadHook.hasSubscribers())
                    .as("an ignite-only listener does not pay for spread")
                    .isFalse();

            listen(BlockBurnEvent.class);
            assertThat(blocks.burnHook.hasSubscribers()).isTrue();
            assertThat(blocks.spreadHook.hasSubscribers()).isFalse();

            listen(BlockSpreadEvent.class);
            assertThat(blocks.spreadHook.hasSubscribers()).isTrue();

            Bukkit.getPluginManager().disablePlugin(Bukkit.getPluginManager().getPlugin("Hello"));
            assertThat(blocks.igniteHook.hasSubscribers()).isFalse();
            assertThat(blocks.burnHook.hasSubscribers()).isFalse();
            assertThat(blocks.spreadHook.hasSubscribers()).isFalse();
        }
    }
}
