// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-042: a plugin's {@code HandlerList} calls are invisible to Eris, so the hooks are reconciled
 * against the lists, on request and once a second.
 */
class HookReconcileTest {

    private static void listen(Class<? extends Event> type, Plugin plugin) {
        Bukkit.getPluginManager()
                .registerEvent(type, new Listener() {}, EventPriority.NORMAL, (l, e) -> {}, plugin);
    }

    @Test
    void hooksFollowWhatTheHandlerListsHold(@TempDir Path tmp) throws Exception {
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
            Plugin hello = Bukkit.getPluginManager().getPlugin("Hello");
            // respawn is a lazy hook, the others the move, login and inventory ones.
            List<FakeBridge.FakeHook<?>> hooks =
                    List.of(
                            bridge.respawn,
                            bridge.move,
                            bridge.preLogin,
                            bridge.login,
                            bridge.kick,
                            bridge.blocks.dropItemsHook,
                            bridge.gameModeChange,
                            bridge.foodChange,
                            bridge.regainHealth,
                            bridge.consume,
                            bridge.bedEnter,
                            bridge.bedLeave,
                            bridge.shear,
                            bridge.fish);
            List<Class<? extends Event>> events =
                    List.of(
                            PlayerRespawnEvent.class,
                            PlayerMoveEvent.class,
                            AsyncPlayerPreLoginEvent.class,
                            PlayerLoginEvent.class,
                            PlayerKickEvent.class,
                            BlockDropItemEvent.class,
                            org.bukkit.event.player.PlayerGameModeChangeEvent.class,
                            org.bukkit.event.entity.FoodLevelChangeEvent.class,
                            org.bukkit.event.entity.EntityRegainHealthEvent.class,
                            org.bukkit.event.player.PlayerItemConsumeEvent.class,
                            org.bukkit.event.player.PlayerBedEnterEvent.class,
                            org.bukkit.event.player.PlayerBedLeaveEvent.class,
                            org.bukkit.event.player.PlayerShearEntityEvent.class,
                            org.bukkit.event.player.PlayerFishEvent.class);
            assertThat(hooks).noneMatch(FakeBridge.FakeHook::hasSubscribers);

            events.forEach(type -> listen(type, hello));
            assertThat(hooks).allMatch(FakeBridge.FakeHook::hasSubscribers);

            HandlerList.unregisterAll(hello);
            assertThat(hooks).allMatch(FakeBridge.FakeHook::hasSubscribers);
            binding.reconcileHooks();
            assertThat(hooks).noneMatch(FakeBridge.FakeHook::hasSubscribers);

            events.forEach(type -> listen(type, hello));
            assertThat(hooks).allMatch(FakeBridge.FakeHook::hasSubscribers);

            HandlerList.unregisterAll(hello);
            bridge.tick(20);
            assertThat(hooks).noneMatch(FakeBridge.FakeHook::hasSubscribers);

            // A registration made by hand is picked up by the same pass.
            PlayerRespawnEvent.getHandlerList()
                    .register(
                            new RegisteredListener(
                                    new Listener() {},
                                    (l, e) -> {},
                                    EventPriority.NORMAL,
                                    hello,
                                    false));
            assertThat(bridge.respawn.hasSubscribers()).isFalse();
            bridge.tick(20);
            assertThat(bridge.respawn.hasSubscribers()).isTrue();

            // disablePlugin switches every hook off at once, the lazy ones included.
            events.forEach(type -> listen(type, hello));
            assertThat(hooks).allMatch(FakeBridge.FakeHook::hasSubscribers);
            Bukkit.getPluginManager().disablePlugin(hello);
            assertThat(hooks).noneMatch(FakeBridge.FakeHook::hasSubscribers);
        } finally {
            HandlerList.unregisterAll();
        }
    }
}
