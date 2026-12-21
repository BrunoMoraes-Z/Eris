// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.bukkit.Bukkit;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The hook of {@code BlockDropItemEvent} follows its listeners on its own: a plugin whose only
 * listener is a {@code BlockDropItemEvent} handler (or whose handler is registered after every
 * other one, the order {@code getMethods()} may give) still gets the event. A hook that was only
 * refreshed by the registration of some other event worked or failed with the method order.
 */
class BlockDropItemSubscriptionTest {

    @Test
    void aLoneBlockDropItemListenerSubscribesTheHook(@TempDir Path tmp) throws IOException {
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
            assertThat(bridge.blocks.dropItemsHook.hasSubscribers()).isFalse();
            Bukkit.getPluginManager()
                    .registerEvent(
                            BlockDropItemEvent.class,
                            new Listener() {},
                            EventPriority.NORMAL,
                            (listener, event) -> {},
                            Bukkit.getPluginManager().getPlugin("Hello"));
            assertThat(bridge.blocks.dropItemsHook.hasSubscribers())
                    .as("the only registration of the session is a BlockDropItemEvent handler")
                    .isTrue();
        }
    }
}
