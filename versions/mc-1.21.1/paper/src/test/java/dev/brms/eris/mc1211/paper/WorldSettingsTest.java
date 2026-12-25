// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.GameRule;
import org.bukkit.World;
import org.bukkit.scoreboard.ScoreboardManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The world settings and the scoreboard manager of ADR-058 T1. */
@SuppressWarnings({"deprecation", "removal"}) // the old calls plugins still make
class WorldSettingsTest {

    /** One test: a JVM publishes one server, so the class boots one binding. */
    @Test
    void theCallsOfMultiverseReachTheBridge(@TempDir Path tmp) throws Exception {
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
            scoreboardManager(bridge);
            World world = Bukkit.getWorld("world");
            World nether = Bukkit.getWorld("world_nether");
            difficulty(bridge, world, nether);
            pvp(bridge, world, nether);
            keepSpawn(bridge, world, nether);
            reads(bridge, world, nether);
        }
    }

    private static void scoreboardManager(FakeBridge bridge) {
        bridge.worlds.worlds.forEach(world -> world.loaded = false);
        assertThat(Bukkit.getScoreboardManager()).isNull();
        bridge.worlds.worlds.forEach(world -> world.loaded = true);
        ScoreboardManager manager = Bukkit.getScoreboardManager();
        assertThat(manager).isNotNull().isSameAs(Bukkit.getServer().getScoreboardManager());
        // Not implemented yet (tracks T2 and T3): using it says so.
        assertThatThrownBy(manager::getMainScoreboard)
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(manager::getNewScoreboard)
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static void difficulty(FakeBridge bridge, World world, World nether) {
        List<String> warnings = new ArrayList<>();
        Handler capture =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        if (record.getMessage().contains("one difficulty")) {
                            warnings.add(record.getMessage());
                        }
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        Bukkit.getLogger().addHandler(capture);
        try {
            assertThat(world.getDifficulty()).isEqualTo(Difficulty.EASY);
            // The value already set is no change, so nothing to warn about.
            nether.setDifficulty(Difficulty.EASY);
            assertThat(warnings).isEmpty();
            nether.setDifficulty(Difficulty.HARD);
            nether.setDifficulty(Difficulty.PEACEFUL);
            assertThat(warnings).hasSize(1);
            assertThat(warnings.get(0)).contains("world_nether");
            assertThat(bridge.worlds.world("minecraft:overworld").difficulty.name())
                    .isEqualTo("EASY");
            world.setDifficulty(Difficulty.NORMAL);
            assertThat(world.getDifficulty()).isEqualTo(Difficulty.NORMAL);
            assertThat(warnings).hasSize(1);
        } finally {
            Bukkit.getLogger().removeHandler(capture);
        }
    }

    private static void pvp(FakeBridge bridge, World world, World nether) {
        boolean rule = bridge.serverInfo().pvpAllowed();
        assertThat(world.getPVP()).isEqualTo(rule);
        nether.setPVP(!rule);
        assertThat(nether.getPVP()).isEqualTo(!rule);
        assertThat(world.getPVP()).isEqualTo(rule);
    }

    private static void keepSpawn(FakeBridge bridge, World world, World nether) {
        FakeWorlds.FakeWorld overworld = bridge.worlds.world("minecraft:overworld");
        overworld.rules.put("spawnChunkRadius", "5");
        nether.setKeepSpawnInMemory(false);
        world.setKeepSpawnInMemory(true);
        assertThat(overworld.rules).containsEntry("spawnChunkRadius", "5");
        assertThat(nether.getKeepSpawnInMemory()).isFalse();
        world.setKeepSpawnInMemory(false);
        assertThat(overworld.rules).containsEntry("spawnChunkRadius", "0");
        assertThat(world.getKeepSpawnInMemory()).isFalse();
        world.setKeepSpawnInMemory(true);
        assertThat(overworld.rules).containsEntry("spawnChunkRadius", "2");
    }

    private static void reads(FakeBridge bridge, World world, World nether) {
        assertThat(world.getGameRuleDefault(GameRule.SPAWN_CHUNK_RADIUS)).isEqualTo(2);
        assertThat(world.getGameRuleDefault(GameRule.DO_DAYLIGHT_CYCLE)).isEqualTo(Boolean.TRUE);
        assertThat(world.getGameRuleDefault(GameRule.DO_FIRE_TICK)).isNull();

        FakeWorlds.FakeWorld fake = bridge.worlds.world("minecraft:the_nether");
        fake.coordinateScale = 8.0;
        fake.skyLight = false;
        assertThat(nether.getCoordinateScale()).isEqualTo(8.0);
        assertThat(nether.hasSkyLight()).isFalse();
        assertThat(world.getWorldType()).isEqualTo(org.bukkit.WorldType.NORMAL);
        fake.flat = true;
        assertThat(nether.getWorldType()).isEqualTo(org.bukkit.WorldType.FLAT);
        assertThat(world.canGenerateStructures()).isTrue();

        world.setStorm(false);
        world.setThundering(false);
        assertThat(world.isClearWeather()).isTrue();
        world.setStorm(true);
        assertThat(world.isClearWeather()).isFalse();
    }
}
