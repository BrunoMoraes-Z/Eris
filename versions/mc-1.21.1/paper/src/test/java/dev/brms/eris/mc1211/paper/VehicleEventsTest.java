// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.EntityKind;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.VehicleDamage;
import dev.brms.eris.bridge.VehicleDestroy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.entity.Boat;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The vehicle damage and destroy events of ADR-062 over a fake bridge. */
class VehicleEventsTest {

    private final FakeBridge bridge = new FakeBridge();

    private static <E extends Event> List<E> listen(
            Class<E> type, java.util.function.Consumer<E> also) {
        List<E> seen = new ArrayList<>();
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            seen.add(type.cast(event));
                            also.accept(type.cast(event));
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
        return seen;
    }

    @Test
    void theHooksFollowTheListenersAndCarryTheAnswersBack(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            assertThat(bridge.vehicleDamage.hasSubscribers()).isFalse();
            assertThat(bridge.vehicleDestroy.hasSubscribers()).isFalse();

            List<VehicleDamageEvent> damaged =
                    listen(VehicleDamageEvent.class, e -> e.setDamage(e.getDamage() * 2));
            assertThat(bridge.vehicleDamage.hasSubscribers()).isTrue();
            assertThat(bridge.vehicleDestroy.hasSubscribers()).isFalse();
            List<VehicleDestroyEvent> destroyed =
                    listen(VehicleDestroyEvent.class, e -> e.setCancelled(true));
            assertThat(bridge.vehicleDestroy.hasSubscribers()).isTrue();

            var at = new LocationRecord("minecraft:overworld", 1, 64, 1, 0, 0);
            var boat = new FakeWorlds.FakeEntity(bridge, "somemod:skiff", at);
            boat.kind = EntityKind.BOAT;
            var shooter = new FakeWorlds.FakeEntity(bridge, "minecraft:pig", at);

            VehicleDamage damage = new VehicleDamage(boat, Optional.of(shooter), 3);
            bridge.vehicleDamage.fire(damage);
            assertThat(damaged).hasSize(1);
            assertThat(damaged.get(0).getVehicle()).isInstanceOf(Boat.class);
            assertThat(damaged.get(0).getAttacker().getUniqueId()).isEqualTo(shooter.uuid);
            assertThat(damage.damage()).isEqualTo(6);
            assertThat(damage.cancelled()).isFalse();

            VehicleDestroy destroy = new VehicleDestroy(boat, Optional.empty());
            bridge.vehicleDestroy.fire(destroy);
            assertThat(destroyed).hasSize(1);
            assertThat(destroyed.get(0).getAttacker()).isNull();
            assertThat(destroy.cancelled()).isTrue();

            Bukkit.getPluginManager().disablePlugin(Bukkit.getPluginManager().getPlugin("Hello"));
            assertThat(bridge.vehicleDamage.hasSubscribers()).isFalse();
            assertThat(bridge.vehicleDestroy.hasSubscribers()).isFalse();
        }
    }
}
