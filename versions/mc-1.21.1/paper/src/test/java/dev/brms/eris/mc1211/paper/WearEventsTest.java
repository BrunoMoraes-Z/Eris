// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.ItemCooldown;
import dev.brms.eris.bridge.ItemDamage;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.Resurrect;
import dev.brms.eris.bridge.ShieldDisable;
import io.papermc.paper.event.entity.EntityDamageItemEvent;
import io.papermc.paper.event.player.PlayerItemCooldownEvent;
import io.papermc.paper.event.player.PlayerShieldDisableEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The wear and totem events write a plugin's answer back into their hooks (ADR-071 I2). */
class WearEventsTest {

    private static <E extends Event> void listen(
            Plugin plugin, Class<E> type, java.util.function.Consumer<E> handler) {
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

    @Test
    void answersReachTheHooks(@TempDir Path tmp) throws Exception {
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
            Plugin plugin = Bukkit.getPluginManager().getPlugin("Hello");
            List<Object> seen = new ArrayList<>();
            listen(
                    plugin,
                    PlayerItemDamageEvent.class,
                    event -> {
                        seen.add(event.getOriginalDamage());
                        event.setDamage(5);
                    });
            listen(plugin, EntityDamageItemEvent.class, event -> event.setCancelled(true));
            listen(
                    plugin,
                    PlayerItemCooldownEvent.class,
                    event -> {
                        seen.add(event.getType());
                        event.setCooldown(7);
                    });
            listen(plugin, PlayerShieldDisableEvent.class, event -> event.setCancelled(true));
            listen(
                    plugin,
                    EntityResurrectEvent.class,
                    event -> {
                        seen.add(event.getHand());
                        seen.add(event.isCancelled());
                        event.setCancelled(!event.isCancelled());
                    });
            binding.reconcileHooks();

            var at =
                    new LocationRecord(
                            bridge.worlds.world("minecraft:overworld").key(), 1, 65, 1, 0, 0);
            var player = new FakeBridge.FakePlayer("Probe");
            bridge.online.add(player);
            var zombie = new FakeWorlds.FakeLiving(bridge, "minecraft:zombie", at);
            var stack =
                    new FakeLiveStack(
                            bridge,
                            null,
                            0,
                            new FakeStack(ItemSnapshot.of("minecraft:iron_pickaxe", 1)));
            var fakes = bridge.blocks.adr071;

            var damaged = new ItemDamage(player, stack, 1, 3);
            fakes.itemsItemDamage.fire(damaged);
            assertThat(damaged.damage()).isEqualTo(5);
            assertThat(damaged.cancelled()).isFalse();

            var mobDamaged = new ItemDamage(zombie, stack, 1, 1);
            fakes.itemsItemDamage.fire(mobDamaged);
            assertThat(mobDamaged.cancelled()).isTrue();

            var cooldown = new ItemCooldown(player, "minecraft:ender_pearl", 20);
            fakes.itemsCooldown.fire(cooldown);
            assertThat(cooldown.ticks()).isEqualTo(7);

            var shield = new ShieldDisable(player, zombie, 100);
            fakes.itemsShieldDisable.fire(shield);
            assertThat(shield.cancelled()).isTrue();

            var totem = new Resurrect(zombie, Optional.of(true), false);
            fakes.combatResurrect.fire(totem);
            assertThat(totem.cancelled()).isTrue();

            var without = new Resurrect(zombie, Optional.empty(), true);
            fakes.combatResurrect.fire(without);
            assertThat(without.cancelled()).isFalse();

            assertThat(seen)
                    .containsExactly(
                            3, Material.ENDER_PEARL, EquipmentSlot.OFF_HAND, false, null, true);
        }
    }
}
