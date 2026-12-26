// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.LocationRecord;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** ADR-062 track V0: {@code Entity#leaveVehicle}, as Paper's {@code CraftEntity} answers it. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LeaveVehicleTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private FakeWorlds.FakeEntity fake(String type) {
        return new FakeWorlds.FakeEntity(
                bridge, type, new LocationRecord("minecraft:overworld", 2, 65, 2, 0, 0));
    }

    private Entity wrap(FakeWorlds.FakeEntity entity) {
        return ((ErisServer) Bukkit.getServer()).objects().entity(entity);
    }

    @Test
    void leaveVehicleIsFalseOnlyWhenNothingIsRidden() {
        var rider = fake("minecraft:armor_stand");
        var mount = fake("minecraft:armor_stand");
        Entity wrapper = wrap(rider);
        assertThat(wrapper.leaveVehicle()).isFalse();
        assertThat(bridge.worlds.rides).doesNotContain("stop minecraft:armor_stand");

        rider.startRiding(mount, true);
        assertThat(wrapper.leaveVehicle()).isTrue();
        assertThat(rider.vehicle).isNull();

        // Refused by a mod: still true, as Paper's.
        rider.startRiding(mount, true);
        rider.refusesDismounts = true;
        assertThat(wrapper.leaveVehicle()).isTrue();
        assertThat(rider.vehicle).isSameAs(mount);
    }
}
