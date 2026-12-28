// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntityKind;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.bridge.VehicleHitBlock;
import dev.brms.eris.bridge.VehicleHitEntity;
import dev.brms.eris.bridge.VehicleTick;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.vehicle.VehicleBlockCollisionEvent;
import org.bukkit.event.vehicle.VehicleCreateEvent;
import org.bukkit.event.vehicle.VehicleEntityCollisionEvent;
import org.bukkit.event.vehicle.VehicleUpdateEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The creation, tick and collision events of ADR-070 over a fake bridge. */
class VehicleLifeEventsTest {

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
    void createTickAndCollisionsOfAVehicle(@TempDir Path tmp) throws Exception {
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
            assertThat(bridge.vehicleTick.hasSubscribers()).isFalse();
            assertThat(bridge.vehicleHitEntity.hasSubscribers()).isFalse();
            assertThat(bridge.vehicleHitBlock.hasSubscribers()).isFalse();
            assertThat(bridge.entitySpawn.hasSubscribers()).isFalse();

            // A plugin that listens to nothing else still sees, and refuses, a new vehicle.
            List<VehicleCreateEvent> created =
                    listen(VehicleCreateEvent.class, e -> e.setCancelled(true));
            assertThat(bridge.entitySpawn.hasSubscribers()).isTrue();

            var at = new LocationRecord("minecraft:overworld", 1, 64, 1, 0, 0);
            var cart = new FakeWorlds.FakeEntity(bridge, "somemod:wagon", at);
            cart.kind = EntityKind.MINECART;
            EntitySpawn spawn = new EntitySpawn(cart, false);
            bridge.entitySpawn.fire(spawn);
            assertThat(created).hasSize(1);
            assertThat(spawn.cancelled()).isTrue();

            // A vehicle is no EntitySpawnEvent, and a creature is no VehicleCreateEvent.
            List<EntitySpawnEvent> spawned = listen(EntitySpawnEvent.class, e -> {});
            bridge.entitySpawn.fire(new EntitySpawn(cart, false));
            assertThat(spawned).isEmpty();
            var pig = new FakeWorlds.FakeLiving(bridge, "minecraft:pig", at);
            bridge.entitySpawn.fire(new EntitySpawn(pig, false));
            assertThat(created).hasSize(2);
            assertThat(spawned).hasSize(1);

            List<VehicleUpdateEvent> updated = listen(VehicleUpdateEvent.class, e -> {});
            bridge.vehicleTick.fire(new VehicleTick(cart));
            assertThat(updated).hasSize(1);

            List<VehicleEntityCollisionEvent> hit =
                    listen(VehicleEntityCollisionEvent.class, e -> e.setCancelled(true));
            List<VehicleBlockCollisionEvent> wall =
                    listen(VehicleBlockCollisionEvent.class, e -> {});
            VehicleHitEntity contact = new VehicleHitEntity(cart, pig);
            bridge.vehicleHitEntity.fire(contact);
            assertThat(hit).hasSize(1);
            assertThat(hit.get(0).getEntity().getUniqueId()).isEqualTo(pig.uuid);
            assertThat(contact.cancelled()).isTrue();
            bridge.vehicleHitBlock.fire(
                    new VehicleHitBlock(
                            cart,
                            new BlockRef("minecraft:overworld", new BlockCoord(2, 64, 1)),
                            new Vec3d(0.4, 0, 0)));
            assertThat(wall).hasSize(1);
            assertThat(wall.get(0).getBlock().getX()).isEqualTo(2);
            assertThat(wall.get(0).getVelocity().getX()).isEqualTo(0.4);
            assertThat(hit).hasSize(1);

            Bukkit.getPluginManager().disablePlugin(Bukkit.getPluginManager().getPlugin("Hello"));
            assertThat(bridge.vehicleTick.hasSubscribers()).isFalse();
            assertThat(bridge.vehicleHitEntity.hasSubscribers()).isFalse();
            assertThat(bridge.vehicleHitBlock.hasSubscribers()).isFalse();
            assertThat(bridge.entitySpawn.hasSubscribers()).isFalse();
        }
    }
}
