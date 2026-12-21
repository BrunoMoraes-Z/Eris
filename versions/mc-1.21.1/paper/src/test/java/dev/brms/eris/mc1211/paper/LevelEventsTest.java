// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.Axis;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Effect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-022 Amendment C in the binding: the spawn radius, the pose flags and {@code playEffect},
 * against the fake bridge. Expected values are the ones read from Paper 1.21.1 build 133.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation") // the legacy playEffect and setSwimming are what plugins call
class LevelEventsTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private Path plugins;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        bridge.serverInfo.pluginsFolder = plugins;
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

    private <T> T offThread(java.util.concurrent.Callable<T> action) throws Exception {
        AtomicReference<Object> result = new AtomicReference<>();
        Thread thread =
                new Thread(() -> {
                    try {
                        result.set(action.call());
                    } catch (Throwable t) {
                        result.set(t);
                    }
                });
        thread.start();
        thread.join();
        if (result.get() instanceof Exception e) {
            throw e;
        }
        @SuppressWarnings("unchecked")
        T value = (T) result.get();
        return value;
    }

    // --- Spawn radius -------------------------------------------------------------------------

    @Test
    void theSpawnRadiusIsTheGamesAndTheSetterOnlyWritesBukkitYml() {
        bridge.serverInfo.spawnProtection = 9;
        assertThat(Bukkit.getServer().getSpawnRadius()).isEqualTo(9);

        Bukkit.getServer().setSpawnRadius(3);

        assertThat(Bukkit.getServer().getSpawnRadius()).isEqualTo(9);
        dev.brms.eris.meta.config.ErisConfigFile file;
        try {
            file =
                    dev.brms.eris.meta.config.ErisConfigFile.read(
                            plugins.toAbsolutePath().getParent().resolve("eris.toml"));
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
        assertThat(file.getInt("bukkit", "spawn-radius", -1)).isEqualTo(3);
        assertThat(plugins.toAbsolutePath().getParent().resolve("bukkit.yml")).doesNotExist();
    }

    // --- Pose flags ---------------------------------------------------------------------------

    @Test
    void poseFlagsGoThroughTheBridgeAndAnOffThreadSetterIsQueued() throws Exception {
        World world = Bukkit.getWorlds().get(0);
        LivingEntity zombie =
                (LivingEntity) world.spawnEntity(new Location(world, 1, 65, 1), EntityType.ZOMBIE);

        assertThat(zombie.isGliding()).isFalse();
        zombie.setGliding(true);
        zombie.setSwimming(true);
        assertThat(zombie.isGliding()).isTrue();
        assertThat(zombie.isSwimming()).isTrue();

        offThread(() -> {
            zombie.setGliding(false);
            return null;
        });
        assertThat(zombie.isGliding()).isTrue(); // queued, not applied yet
        bridge.tick(1);
        assertThat(zombie.isGliding()).isFalse();
    }

    // --- playEffect ---------------------------------------------------------------------------

    private Location at() {
        return new Location(Bukkit.getWorlds().get(0), 4, 65, 5);
    }

    @Test
    void aPlayerEffectIsOnePacketToThatPlayerOnly() {
        FakeBridge.FakePlayer fake = bridge.connect("Effects");
        Player player = Bukkit.getPlayer(fake.uuid());

        player.playEffect(at(), Effect.SMOKE, BlockFace.UP);
        player.playEffect(at(), Effect.RECORD_PLAY, Material.MUSIC_DISC_13);
        player.playEffect(at(), Effect.STEP_SOUND, Material.STONE);
        player.playEffect(at(), Effect.BONE_MEAL_USE, 5);
        player.playEffect(at(), Effect.VAULT_ACTIVATE, true);
        player.playEffect(at(), Effect.POTION_BREAK, Color.fromRGB(0x112233));
        player.playEffect(at(), Effect.SHOOT_WHITE_SMOKE, BlockFace.WEST);
        player.playEffect(at(), Effect.ELECTRIC_SPARK, Axis.Z);
        player.playEffect(at(), Effect.CLICK1, 0);

        assertThat(fake.levelEvents)
                .extracting(
                        FakeBridge.FakePlayer.LevelEvent::eventId,
                        FakeBridge.FakePlayer.LevelEvent::data,
                        FakeBridge.FakePlayer.LevelEvent::radius)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(Effect.SMOKE.getId(), 1, -1),
                        org.assertj.core.groups.Tuple.tuple(Effect.RECORD_PLAY.getId(), 1000, -1),
                        org.assertj.core.groups.Tuple.tuple(Effect.STEP_SOUND.getId(), 1, -1),
                        org.assertj.core.groups.Tuple.tuple(Effect.BONE_MEAL_USE.getId(), 5, -1),
                        org.assertj.core.groups.Tuple.tuple(Effect.VAULT_ACTIVATE.getId(), 1, -1),
                        org.assertj.core.groups.Tuple.tuple(
                                Effect.POTION_BREAK.getId(), 0x112233, -1),
                        org.assertj.core.groups.Tuple.tuple(
                                Effect.SHOOT_WHITE_SMOKE.getId(), 4, -1),
                        org.assertj.core.groups.Tuple.tuple(Effect.ELECTRIC_SPARK.getId(), 2, -1),
                        org.assertj.core.groups.Tuple.tuple(Effect.CLICK1.getId(), 0, -1));
    }

    @Test
    void theSmokeTableAndTheMessagesAreThePapersOnes() {
        FakeBridge.FakePlayer fake = bridge.connect("Smoker");
        Player player = Bukkit.getPlayer(fake.uuid());
        for (BlockFace face :
                new BlockFace[] {
                    BlockFace.DOWN,
                    BlockFace.NORTH_EAST,
                    BlockFace.SELF,
                    BlockFace.UP,
                    BlockFace.NORTH,
                    BlockFace.SOUTH,
                    BlockFace.WEST,
                    BlockFace.EAST
                }) {
            player.playEffect(at(), Effect.SMOKE, face);
        }
        assertThat(fake.levelEvents)
                .extracting(FakeBridge.FakePlayer.LevelEvent::data)
                .containsExactly(0, 0, 0, 1, 2, 3, 4, 5);

        assertThatThrownBy(() -> player.playEffect(at(), Effect.SMOKE, BlockFace.NORTH_NORTH_EAST))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Bad smoke direction!");
        assertThatThrownBy(() -> player.playEffect(null, Effect.SMOKE, BlockFace.UP))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Location cannot be null");
        assertThatThrownBy(() -> player.playEffect(at(), (Effect) null, BlockFace.UP))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Effect cannot be null");
        assertThatThrownBy(() -> player.playEffect(at(), Effect.CLICK1, "x"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Effect.CLICK1 does not have a valid Data");
        assertThatThrownBy(() -> player.playEffect(at(), Effect.SMOKE, Integer.valueOf(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("java.lang.Integer data cannot be used for the SMOKE effect");
        assertThatThrownBy(() -> player.playEffect(at(), Effect.SMOKE, (Object) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Wrong kind of data for the SMOKE effect");
    }

    @Test
    void aWorldEffectCarriesTheRadiusWithADefaultOf64() {
        World world = Bukkit.getWorlds().get(0);
        FakeWorlds.FakeWorld fake = bridge.worlds.world("minecraft:overworld");
        fake.levelEvents.clear();

        world.playEffect(at(), Effect.CLICK1, 0);
        world.playEffect(at(), Effect.SMOKE, BlockFace.UP);
        world.playEffect(at(), Effect.SMOKE, BlockFace.UP, 10);

        assertThat(fake.levelEvents)
                .extracting(
                        FakeBridge.FakePlayer.LevelEvent::eventId,
                        FakeBridge.FakePlayer.LevelEvent::data,
                        FakeBridge.FakePlayer.LevelEvent::radius)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(Effect.CLICK1.getId(), 0, 64),
                        org.assertj.core.groups.Tuple.tuple(Effect.SMOKE.getId(), 1, 64),
                        org.assertj.core.groups.Tuple.tuple(Effect.SMOKE.getId(), 1, 10));
        assertThatThrownBy(() -> world.playEffect(at(), (Effect) null, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Effect cannot be null");
    }
}
