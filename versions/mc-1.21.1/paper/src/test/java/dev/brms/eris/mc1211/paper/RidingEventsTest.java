// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.EntityDismount;
import dev.brms.eris.bridge.EntityKind;
import dev.brms.eris.bridge.EntityMount;
import dev.brms.eris.bridge.LocationRecord;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The mount and dismount events of ADR-062 over a fake bridge. */
class RidingEventsTest {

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
    void ridingFiresTheVehicleEventFirstAndStopsAtItsCancel(@TempDir Path tmp) throws Exception {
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
            assertThat(bridge.entityMount.hasSubscribers()).isFalse();
            assertThat(bridge.entityDismount.hasSubscribers()).isFalse();

            List<String> order = new ArrayList<>();
            boolean[] refuse = {false};
            listen(
                    VehicleEnterEvent.class,
                    e -> {
                        order.add("enter");
                        e.setCancelled(refuse[0]);
                    });
            assertThat(bridge.entityMount.hasSubscribers()).isTrue();
            listen(EntityMountEvent.class, e -> order.add("mount"));
            listen(
                    VehicleExitEvent.class,
                    e -> {
                        order.add("exit " + e.isCancellable());
                        e.setCancelled(refuse[0]);
                    });
            assertThat(bridge.entityDismount.hasSubscribers()).isTrue();
            listen(EntityDismountEvent.class, e -> order.add("dismount " + e.isCancellable()));

            var at = new LocationRecord("minecraft:overworld", 1, 64, 1, 0, 0);
            var boat = new FakeWorlds.FakeEntity(bridge, "somemod:skiff", at);
            boat.kind = EntityKind.BOAT;
            var seat = new FakeWorlds.FakeEntity(bridge, "create:seat", at);
            var rider = new FakeWorlds.FakeLiving(bridge, "minecraft:pig", at);

            bridge.entityMount.fire(new EntityMount(rider, boat));
            bridge.entityDismount.fire(new EntityDismount(rider, boat, true));
            assertThat(order).containsExactly("enter", "mount", "exit true", "dismount true");

            order.clear();
            refuse[0] = true;
            EntityMount mount = new EntityMount(rider, boat);
            bridge.entityMount.fire(mount);
            EntityDismount dismount = new EntityDismount(rider, boat, true);
            bridge.entityDismount.fire(dismount);
            assertThat(order).containsExactly("enter", "exit true");
            assertThat(mount.cancelled()).isTrue();
            assertThat(dismount.cancelled()).isTrue();

            // A forced exit ignores the cancel, and both events run.
            order.clear();
            EntityDismount forced = new EntityDismount(rider, boat, false);
            bridge.entityDismount.fire(forced);
            assertThat(order).containsExactly("exit false", "dismount false");
            assertThat(forced.cancelled()).isFalse();

            // Not a Bukkit vehicle: only the entity events.
            order.clear();
            refuse[0] = false;
            bridge.entityMount.fire(new EntityMount(rider, seat));
            bridge.entityDismount.fire(new EntityDismount(rider, seat, true));
            assertThat(order).containsExactly("mount", "dismount true");
        }
    }
}
