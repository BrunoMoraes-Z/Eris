// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The {@code structure} and {@code fertilize} hooks (ADR-064) are subscribed only by the listeners
 * of their own events: a subscriber changes what the platform fires for bone meal, so an eager one
 * would silence {@code BlockPlaceEvent} with nobody listening.
 */
class GrowthSubscriptionTest {

    private static Listener listen(Class<? extends Event> type) {
        Listener marker = new Listener() {};
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        marker,
                        EventPriority.NORMAL,
                        (listener, event) -> {},
                        Bukkit.getPluginManager().getPlugin("Hello"));
        return marker;
    }

    @Test
    void eachGrowthHookFollowsItsOwnEvent(@TempDir Path tmp) throws Exception {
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

            listen(BlockPlaceEvent.class);
            assertThat(blocks.structureHook.hasSubscribers()).isFalse();
            assertThat(blocks.fertilizeHook.hasSubscribers()).isFalse();

            Listener tree = listen(StructureGrowEvent.class);
            assertThat(blocks.structureHook.hasSubscribers()).isTrue();
            assertThat(blocks.fertilizeHook.hasSubscribers()).isFalse();
            assertThat(blocks.growHook.hasSubscribers()).isFalse();
            assertThat(blocks.fadeHook.hasSubscribers()).isFalse();
            assertThat(blocks.decayHook.hasSubscribers()).isFalse();
            assertThat(bridge.projectileHit.hasSubscribers()).isFalse();
            assertThat(bridge.shootBow.hasSubscribers()).isFalse();
            assertThat(bridge.potionSplash.hasSubscribers()).isFalse();
            assertThat(bridge.lingeringSplash.hasSubscribers()).isFalse();
            assertThat(bridge.portalTravel.hasSubscribers()).isFalse();
            assertThat(bridge.portalCreate.hasSubscribers()).isFalse();

            HandlerList.unregisterAll(tree);
            binding.reconcileHooks();
            assertThat(blocks.structureHook.hasSubscribers()).isFalse();

            listen(BlockFertilizeEvent.class);
            assertThat(blocks.fertilizeHook.hasSubscribers()).isTrue();
            assertThat(blocks.structureHook.hasSubscribers()).isFalse();

            Bukkit.getPluginManager().disablePlugin(Bukkit.getPluginManager().getPlugin("Hello"));
            assertThat(blocks.fertilizeHook.hasSubscribers()).isFalse();
        }
    }
}
