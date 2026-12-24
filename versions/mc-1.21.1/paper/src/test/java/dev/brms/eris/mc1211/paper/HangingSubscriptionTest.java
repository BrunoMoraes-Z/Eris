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
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The ADR-039 hanging and object hooks are subscribed only while a plugin listens. */
class HangingSubscriptionTest {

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
            assertThat(bridge.hangingPlace.hasSubscribers()).isFalse();
            assertThat(bridge.hangingBreak.hasSubscribers()).isFalse();
            assertThat(bridge.objectDamage.hasSubscribers()).isFalse();

            listen(HangingPlaceEvent.class);
            assertThat(bridge.hangingPlace.hasSubscribers()).isTrue();
            assertThat(bridge.hangingBreak.hasSubscribers()).isFalse();

            // Shares HangingBreakEvent's handler list.
            listen(HangingBreakByEntityEvent.class);
            assertThat(bridge.hangingBreak.hasSubscribers()).isTrue();
            assertThat(bridge.objectDamage.hasSubscribers()).isFalse();

            // One damage listener opens both the living hook and the object hook.
            listen(EntityDamageByEntityEvent.class);
            assertThat(bridge.objectDamage.hasSubscribers()).isTrue();
            assertThat(bridge.blocks.damageHook.hasSubscribers()).isTrue();

            Bukkit.getPluginManager().disablePlugin(Bukkit.getPluginManager().getPlugin("Hello"));
            assertThat(bridge.hangingPlace.hasSubscribers()).isFalse();
            assertThat(bridge.hangingBreak.hasSubscribers()).isFalse();
            assertThat(bridge.objectDamage.hasSubscribers()).isFalse();
            assertThat(bridge.blocks.damageHook.hasSubscribers()).isFalse();
        }
    }
}
