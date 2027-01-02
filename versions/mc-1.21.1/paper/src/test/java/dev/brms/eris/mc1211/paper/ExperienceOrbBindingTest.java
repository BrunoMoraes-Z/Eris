// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.LocationRecord;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.Bukkit;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The orb's value and count and the player's experience cooldown (ADR-071 G3). */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ExperienceOrbBindingTest {

    private static final LocationRecord AT =
            new LocationRecord("minecraft:overworld", 2, 64, 2, 0, 0);

    private final FakeBridge game = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        binding =
                new PaperBinding(
                        game,
                        getClass().getClassLoader(),
                        Files.createDirectories(tmp.resolve("plugins")),
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private ErisServer server() {
        return (ErisServer) Bukkit.getServer();
    }

    @Test
    void anOrbAnswersAndTakesItsValueAndCount() {
        FakeWorlds.FakeEntity entity =
                new FakeWorlds.FakeEntity(game, "minecraft:experience_orb", AT);
        entity.orb = new FakeWorlds.FakeOrb(game);
        ExperienceOrb orb = (ExperienceOrb) server().objects().entity(entity);

        orb.setExperience(12);
        orb.setCount(3);

        assertThat(entity.orb.value).isEqualTo(12);
        assertThat(entity.orb.count).isEqualTo(3);
        assertThat(orb.getExperience()).isEqualTo(12);
        assertThat(orb.getCount()).isEqualTo(3);
    }

    @Test
    void theExperienceCooldownIsThePlatforms() {
        FakeBridge.FakePlayer buyer = game.connect("Collector");
        Player player = server().objects().player(buyer);

        player.setExpCooldown(7);

        assertThat(buyer.experienceCooldown).isEqualTo(7);
        assertThat(player.getExpCooldown()).isEqualTo(7);
    }
}
