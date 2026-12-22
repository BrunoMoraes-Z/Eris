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
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Each fluid hook (ADR-039) is subscribed only while a plugin listens to an event it feeds. */
class FluidSubscriptionTest {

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

            // Spread has its own handler list: it must not switch on either fluid hook.
            listen(BlockSpreadEvent.class);
            assertThat(blocks.flowHook.hasSubscribers()).isFalse();
            assertThat(blocks.formHook.hasSubscribers()).isFalse();
            assertThat(bridge.bucket.hasSubscribers()).isFalse();

            listen(BlockFromToEvent.class);
            assertThat(blocks.flowHook.hasSubscribers()).isTrue();
            assertThat(blocks.formHook.hasSubscribers()).isFalse();
            assertThat(bridge.bucket.hasSubscribers()).isFalse();

            listen(BlockFormEvent.class);
            assertThat(blocks.formHook.hasSubscribers()).isTrue();

            // One hook feeds both bucket events: either listener switches it on.
            listen(PlayerBucketFillEvent.class);
            assertThat(bridge.bucket.hasSubscribers()).isTrue();

            Bukkit.getPluginManager().disablePlugin(Bukkit.getPluginManager().getPlugin("Hello"));
            assertThat(blocks.flowHook.hasSubscribers()).isFalse();
            assertThat(blocks.formHook.hasSubscribers()).isFalse();
            assertThat(bridge.bucket.hasSubscribers()).isFalse();
        }
    }
}
