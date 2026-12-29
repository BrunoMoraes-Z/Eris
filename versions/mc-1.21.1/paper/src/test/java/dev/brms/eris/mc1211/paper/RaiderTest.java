// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.LocationRecord;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Raider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The members of {@code Raider} (ADR-070 Amendment A) over a fake bridge. */
class RaiderTest {

    private static final LocationRecord AT =
            new LocationRecord("minecraft:overworld", 3, 70, 4, 0, 0);

    @Test
    void aModsRaiderIsARaiderAndEveryMemberReachesTheBridge(@TempDir Path tmp) throws Exception {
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
            ErisServer server = (ErisServer) Bukkit.getServer();
            var modded = new FakeWorlds.FakeLiving(bridge, "erismod:brigand", AT);
            var fake = new FakeWorlds.FakeRaider(bridge);
            modded.raider = fake;
            var plain = new FakeWorlds.FakeLiving(bridge, "erismod:brute", AT);
            assertThat((Object) server.objects().entity(plain)).isNotInstanceOf(Raider.class);

            Entity wrapped = server.objects().entity(modded);
            assertThat(wrapped).isInstanceOf(Raider.class).isInstanceOf(Monster.class);
            Raider raider = (Raider) wrapped;
            World world = raider.getWorld();

            raider.setWave(4);
            assertThat(raider.getWave()).isEqualTo(4);
            raider.setPatrolTarget(world.getBlockAt(1, 2, 3));
            assertThat(fake.target).isEqualTo(new BlockCoord(1, 2, 3));
            assertThat(raider.getPatrolTarget()).isEqualTo(world.getBlockAt(1, 2, 3));
            raider.setPatrolTarget(null);
            assertThat(raider.getPatrolTarget()).isNull();
            raider.setPatrolLeader(true);
            assertThat(raider.isPatrolLeader()).isTrue();
            raider.setCanJoinRaid(true);
            assertThat(raider.isCanJoinRaid()).isTrue();
            raider.setTicksOutsideRaid(9);
            assertThat(raider.getTicksOutsideRaid()).isEqualTo(9);
            raider.setCelebrating(true);
            assertThat(raider.isCelebrating()).isTrue();

            assertThat(raider.getRaid()).isNull();
            var raid = new FakeEventContracts.FakeRaid();
            raider.setRaid(new ErisRaid(server, raid));
            assertThat(fake.raid).isSameAs(raid);
            assertThat(raider.getRaid().getId()).isEqualTo(raid.id());
            raider.setRaid(null);
            assertThat(fake.raid).isNull();

            assertThat(raider.getCelebrationSound()).isEqualTo(Sound.ENTITY_VINDICATOR_CELEBRATE);
            fake.sound = "erismod:entity.brigand.cheer";
            assertThat(raider.getCelebrationSound()).isEqualTo(Sound.ENTITY_PILLAGER_CELEBRATE);
            fake.sound = null;
            assertThat(raider.getCelebrationSound()).isEqualTo(Sound.ENTITY_PILLAGER_CELEBRATE);

            assertThatThrownBy(() -> raider.setWave(-1)).hasMessage("wave must be >= 0");
            assertThatThrownBy(() -> raider.setTicksOutsideRaid(-1))
                    .hasMessage("ticks must be >= 0");
        }
    }
}
