// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The fake block packets of a player. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "unchecked", "rawtypes"})
class BlockChangeAndNearbyTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private FakeBridge.FakePlayer fake;
    private Player player;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        fake = bridge.connect("Alice");
        player = Bukkit.getPlayer(fake.uuid());
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @BeforeEach
    void forget() {
        fake.blockChanges.clear();
    }

    private static World overworld() {
        return Bukkit.getWorld("world");
    }

    private static World nether() {
        return Bukkit.getWorld("world_nether");
    }

    @Test
    void aLegacyShapedChangeSendsTheDefaultStateInThePlayersWorld() {
        player.sendBlockChange(new Location(nether(), 1.5, 70, -0.5), Material.STONE, (byte) 0);
        player.sendBlockChange(new Location(null, 2, 70, 2), Material.DIAMOND, (byte) 0);
        player.sendBlockChange(new Location(null, 3, 70, 3), Material.LEGACY_STONE, (byte) 1);

        assertThat(fake.blockChanges)
                .containsExactly(
                        "minecraft:overworld 1,70,-1 minecraft:stone",
                        "minecraft:overworld 2,70,2 minecraft:air",
                        "minecraft:overworld 3,70,3 minecraft:stone");
        assertThatThrownBy(() -> player.sendBlockChange(null, Material.STONE, (byte) 0))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void statesAreSentAsTheyWereAndTheWorldOfTheStateDoesNotMatter() {
        BlockState first = nether().getBlockAt(1, 62, 1).getState();
        first.setType(Material.OAK_LOG);
        BlockState second = overworld().getBlockAt(40, 62, 1).getState();

        player.sendBlockChanges(List.of(first, second));
        player.sendBlockChanges(List.of(second), true);

        String sent = "minecraft:overworld 40,62,1 " + second.getBlockData().getAsString();
        assertThat(fake.blockChanges)
                .containsExactly(
                        "minecraft:overworld 1,62,1 minecraft:oak_log[axis=y]", sent, sent);
    }

    @Test
    void badCollectionsFailAsOnPaperAndSendNothing() {
        BlockState state = overworld().getBlockAt(0, 62, 0).getState();
        BlockState foreign =
                (BlockState)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {BlockState.class},
                                (proxy, method, args) -> null);

        assertThatThrownBy(() -> player.sendBlockChanges(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("blocks must not be null");
        assertThatThrownBy(() -> player.sendBlockChanges(Arrays.asList(state, null)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> player.sendBlockChanges(Arrays.asList(state, foreign)))
                .isInstanceOf(ClassCastException.class);
        player.sendBlockChanges(List.of());

        assertThat(fake.blockChanges).isEmpty();
    }
}
