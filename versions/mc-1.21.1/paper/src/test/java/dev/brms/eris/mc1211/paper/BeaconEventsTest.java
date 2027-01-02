// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.event.block.BeaconEffectEvent;
import dev.brms.eris.bridge.BeaconEffect;
import dev.brms.eris.bridge.BeaconToggle;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.LockCheck;
import dev.brms.eris.bridge.LockSound;
import dev.brms.eris.bridge.Tri;
import io.papermc.paper.event.block.BeaconActivatedEvent;
import io.papermc.paper.event.block.BeaconDeactivatedEvent;
import io.papermc.paper.event.block.BlockLockCheckEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The beacon and lock events of ADR-071 track E6 over a fake bridge. */
class BeaconEventsTest {

    private static final BlockRef AT =
            new BlockRef("minecraft:overworld", new BlockCoord(3, 70, 4));

    @Test
    void theEventsReachAPluginAndItsAnswersGoBack(@TempDir Path tmp) throws Exception {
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
            var hooks = bridge.blocks.adr071;
            assertThat(hooks.blockBeacon.hasSubscribers()).isFalse();
            assertThat(hooks.blockBeaconEffect.hasSubscribers()).isFalse();
            assertThat(hooks.blockLockCheck.hasSubscribers()).isFalse();
            List<Event> seen = new ArrayList<>();
            listen(BeaconActivatedEvent.class, seen::add);
            listen(BeaconDeactivatedEvent.class, seen::add);
            listen(
                    BeaconEffectEvent.class,
                    event -> {
                        BeaconEffectEvent effect = (BeaconEffectEvent) event;
                        seen.add(effect);
                        if (effect.isPrimary()) {
                            effect.setCancelled(true);
                        } else {
                            effect.setEffect(new PotionEffect(PotionEffectType.SPEED, 60, 2));
                        }
                    });
            listen(
                    BlockLockCheckEvent.class,
                    event -> {
                        BlockLockCheckEvent check = (BlockLockCheckEvent) event;
                        seen.add(check);
                        check.setResult(Event.Result.DENY);
                        check.setLockedMessage(Component.text("no"));
                        check.setLockedSound(null);
                    });

            hooks.blockBeacon.fire(new BeaconToggle(AT, BeaconToggle.Kind.ON));
            hooks.blockBeacon.fire(new BeaconToggle(AT, BeaconToggle.Kind.OFF));
            assertThat(seen)
                    .extracting(Object::getClass)
                    .containsExactly(
                            (Class) BeaconActivatedEvent.class, BeaconDeactivatedEvent.class);

            var player = new FakeBridge.FakePlayer("Probe");
            var info = new EffectInfo("minecraft:regeneration", 340, 0, true, true, true);
            var primary = new BeaconEffect(AT, player, info, true);
            hooks.blockBeaconEffect.fire(primary);
            assertThat(primary.cancelled()).isTrue();
            var secondary = new BeaconEffect(AT, player, info, false);
            hooks.blockBeaconEffect.fire(secondary);
            assertThat(secondary.cancelled()).isFalse();
            assertThat(secondary.effect().key()).isEqualTo("minecraft:speed");
            assertThat(secondary.effect().amplifier()).isEqualTo(2);

            var check =
                    new LockCheck(
                            AT,
                            player,
                            Optional.empty(),
                            Tri.UNDEFINED,
                            Optional.of("{\"text\":\"locked\"}"),
                            Optional.of(
                                    new LockSound(
                                            "minecraft:block.chest.locked", "BLOCKS", 1, 1)));
            hooks.blockLockCheck.fire(check);
            assertThat(check.result()).isEqualTo(Tri.FALSE);
            assertThat(check.keyItem()).isEmpty();
            assertThat(check.messageJson().orElseThrow()).contains("no");
            assertThat(check.sound()).isEmpty();
        }
    }

    private static void listen(
            Class<? extends Event> type, java.util.function.Consumer<Event> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> handler.accept(event),
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }
}
