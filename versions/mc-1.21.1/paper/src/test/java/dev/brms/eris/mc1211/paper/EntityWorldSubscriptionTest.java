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
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.entity.EntityBreakDoorEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The ADR-045 hooks are subscribed only while a plugin listens. */
class EntityWorldSubscriptionTest {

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
    void eachEventSubscribesItsHookAndDropsItWithThePlugin(@TempDir Path tmp) throws Exception {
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
            assertThat(bridge.changeBlock.hasSubscribers()).isFalse();
            assertThat(bridge.useBlock.hasSubscribers()).isFalse();
            assertThat(bridge.formBlock.hasSubscribers()).isFalse();

            // A plugin that only listens to clicks hears PHYSICAL too.
            listen(PlayerInteractEvent.class);
            assertThat(bridge.useBlock.hasSubscribers()).isTrue();
            assertThat(bridge.changeBlock.hasSubscribers()).isFalse();
            assertThat(bridge.formBlock.hasSubscribers()).isFalse();

            // Shares EntityChangeBlockEvent's handler list.
            listen(EntityBreakDoorEvent.class);
            assertThat(bridge.changeBlock.hasSubscribers()).isTrue();
            assertThat(bridge.formBlock.hasSubscribers()).isFalse();

            listen(EntityBlockFormEvent.class);
            assertThat(bridge.formBlock.hasSubscribers()).isTrue();

            Bukkit.getPluginManager().disablePlugin(Bukkit.getPluginManager().getPlugin("Hello"));
            assertThat(bridge.changeBlock.hasSubscribers()).isFalse();
            assertThat(bridge.useBlock.hasSubscribers()).isFalse();
            assertThat(bridge.formBlock.hasSubscribers()).isFalse();
        }
    }
}
