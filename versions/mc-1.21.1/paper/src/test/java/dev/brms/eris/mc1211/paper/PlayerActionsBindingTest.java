// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.GameModeKind;
import io.papermc.paper.entity.LookAnchor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** ADR-072 piece B1: the binding of what a player does, against the fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"}) // the legacy calls plugins make
class PlayerActionsBindingTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private FakeBridge.FakePlayer fake;
    private Player player;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        fake = bridge.connect("Actor");
        player = Bukkit.getPlayer("Actor");
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @Test
    void attackCooldownsAndUse() {
        fake.actions.clear();
        assertThat(player.getAttackCooldown()).isEqualTo(0.25f);
        player.getCooledAttackStrength(2);
        assertThat(fake.actions).containsExactly("strength 0.5", "strength 2.0");
        assertThat(player.getCooldownPeriod()).isEqualTo(12.5f);
        assertThat(player.isHandRaised()).isTrue();
        assertThat(player.isBlocking()).isTrue();

        player.setSprinting(true);
        assertThat(player.isSprinting()).isTrue();

        player.setCooldown(Material.ENDER_PEARL, 30);
        assertThat(fake.itemCooldowns).containsEntry("minecraft:ender_pearl", 30);
        assertThat(player.getCooldown(Material.ENDER_PEARL)).isEqualTo(30);
        assertThat(player.hasCooldown(Material.ENDER_PEARL)).isTrue();
        assertThat(player.hasCooldown(Material.STONE)).isFalse();
        assertThatThrownBy(() -> player.setCooldown(Material.STONE, -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> player.getCooldown(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void experienceFollowsPapersFormulas() {
        player.setExperienceLevelAndProgress(0);
        assertThat(player.getLevel()).isZero();
        for (int points : new int[] {1, 352, 353, 1507, 1508, 5000}) {
            player.setExperienceLevelAndProgress(points);
            assertThat(player.calculateTotalExperiencePoints()).as("points").isEqualTo(points);
        }
        player.setExperienceLevelAndProgress(352);
        assertThat(player.getLevel()).isEqualTo(16);
        assertThat(player.getExpToLevel()).isEqualTo(42);
        assertThat(player.getExperiencePointsNeededForNextLevel()).isEqualTo(42);
        player.giveExpLevels(2);
        assertThat(player.getLevel()).isEqualTo(18);
        assertThatThrownBy(() -> player.setExperienceLevelAndProgress(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sleepDeathPointAndMode() {
        fake.actions.clear();
        fake.lying = java.util.Optional.empty();
        assertThatThrownBy(player::getBedLocation).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> player.wakeup(true)).isInstanceOf(IllegalStateException.class);
        assertThat(player.sleep(new Location(player.getWorld(), 1.5, 64, -0.5), true)).isTrue();
        assertThatThrownBy(() -> player.sleep(new Location(null, 0, 0, 0), true))
                .isInstanceOf(IllegalArgumentException.class);

        fake.lying = java.util.Optional.of(new BlockCoord(1, 64, -1));
        fake.sleepTicks = 100;
        assertThat(player.getSleepTicks()).isEqualTo(100);
        assertThat(player.isDeeplySleeping()).isTrue();
        assertThat(player.getBedLocation().getBlockZ()).isEqualTo(-1);
        player.wakeup(false);
        assertThat(fake.actions).containsExactly("sleep 1 64 -1 true", "wake false");
        fake.lying = java.util.Optional.empty();
        fake.sleepTicks = 0;

        assertThat(player.getLastDeathLocation()).isNull();
        player.setLastDeathLocation(new Location(player.getWorld(), 4, 70, 4));
        assertThat(player.getLastDeathLocation().getBlockX()).isEqualTo(4);
        player.setLastDeathLocation(null);
        assertThat(player.getLastDeathLocation()).isNull();

        assertThat(player.getPreviousGameMode()).isNull();
        fake.previousMode = java.util.Optional.of(GameModeKind.CREATIVE);
        assertThat(player.getPreviousGameMode()).isEqualTo(GameMode.CREATIVE);
        assertThat(player.getIdleDuration()).isEqualTo(Duration.ofMillis(1500));
    }

    @Test
    void actionsGoToTheBridge() {
        fake.actions.clear();
        assertThat(player.breakBlock(player.getWorld().getBlockAt(1, 2, 3))).isTrue();
        assertThat(player.dropItem(true)).isTrue();
        player.saveData();
        player.lookAt(1, 2, 3, LookAnchor.FEET);
        assertThat(fake.actions)
                .containsExactly("break 1 2 3", "drop true", "save", "look 1.0 2.0 3.0 false");
        assertThat(player.isConnected()).isTrue();
        assertThat(player.getFishHook()).isNull();
        assertThat(player.getSpectatorTarget()).isNull();
        assertThatThrownBy(() -> player.setSpectatorTarget(player))
                .isInstanceOf(IllegalArgumentException.class);

        player.setRespawnLocation(new Location(player.getWorld(), 7, 65, 7), true);
        assertThat(player.getRespawnLocation().getBlockX()).isEqualTo(7);
        player.setRespawnLocation(null);
        assertThat(player.getRespawnLocation()).isNull();
    }
}
