// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.Vec3d;
import io.papermc.paper.math.Position;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The fake block packets of a player and the argument checks of the nearby entity search. */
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

    @Test
    void aMultiBlockChangeIsSentInThePlayersWorldAndTheLastEntryOfABlockWins() {
        var stone = Material.STONE.createBlockData();
        var log = Material.OAK_LOG.createBlockData();
        Map<Position, BlockData> changes = new LinkedHashMap<>();
        changes.put(Position.block(1, 70, -2), stone);
        changes.put(Position.fine(1.5, 70.5, -1.5), log);
        changes.put(Position.block(2, 70, 2), stone);

        player.sendMultiBlockChange(changes);
        player.sendMultiBlockChange(Map.of(Position.block(3, 70, 3), log), true);

        assertThat(fake.blockChanges)
                .containsExactly(
                        "minecraft:overworld 1,70,-2 minecraft:oak_log[axis=y]",
                        "minecraft:overworld 2,70,2 minecraft:stone",
                        "minecraft:overworld 3,70,3 minecraft:oak_log[axis=y]");
    }

    @Test
    void aBadMultiBlockChangeFailsAsOnPaperAndSendsNothing() {
        var stone = Material.STONE.createBlockData();
        BlockData foreign =
                (BlockData)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {BlockData.class},
                                (proxy, method, args) -> null);

        assertThatThrownBy(() -> player.sendMultiBlockChange((Map) null))
                .isInstanceOf(NullPointerException.class);
        for (var bad :
                Arrays.asList(
                        new Object[] {null, stone},
                        new Object[] {Position.block(0, 0, 0), null},
                        new Object[] {Position.block(0, 0, 0), foreign})) {
            Map changes = new LinkedHashMap<>();
            changes.put(Position.block(9, 9, 9), stone);
            changes.put(bad[0], bad[1]);
            assertThatThrownBy(() -> player.sendMultiBlockChange(changes))
                    .isInstanceOf(
                            bad[1] == foreign
                                    ? ClassCastException.class
                                    : NullPointerException.class);
        }
        player.sendMultiBlockChange(Map.of());

        assertThat(fake.blockChanges).isEmpty();
    }

    @Test
    void theNearbySearchChecksItsArgumentsAsOnPaper() {
        Location there = new Location(nether(), 0, 62, 0);

        assertThatThrownBy(() -> overworld().getNearbyEntities((Location) null, 1, 1, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Location cannot be null");
        assertThatThrownBy(() -> overworld().getNearbyEntities(there, 1, 1, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Location cannot be in a different world");
        assertThatThrownBy(() -> overworld().getNearbyEntities((BoundingBox) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("BoundingBox cannot be null");
        assertThatThrownBy(() ->
                        CompletableFuture.runAsync(
                                        () -> overworld().getNearbyEntities((BoundingBox) null))
                                .join())
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("Asynchronous getNearbyEntities!");
    }

    @Test
    void theSearchAsksTheBridgeAndAppliesTheFilter() {
        var world = bridge.worlds.world("minecraft:the_nether");
        var inside =
                new FakeWorlds.FakeEntity(
                        bridge,
                        "minecraft:tnt",
                        new LocationRecord("minecraft:the_nether", 0.5, 62, 0.5, 0, 0));
        new FakeWorlds.FakeEntity(
                bridge,
                "minecraft:tnt",
                new LocationRecord("minecraft:the_nether", 40, 62, 0, 0, 0));
        BoundingBox box = new BoundingBox(0, 60, 0, 1, 64, 1);

        assertThat(nether().getNearbyEntities(box))
                .extracting(e -> e.getUniqueId())
                .containsExactly(inside.uuid);
        assertThat(nether().getNearbyEntities(box, e -> false)).isEmpty();
        assertThat(world.searches.get(0)).containsExactly(new Vec3d(0, 60, 0), new Vec3d(1, 64, 1));
        inside.remove();
    }

    @Test
    void anInfiniteSideIsClampedForTheBridge() {
        var world = bridge.worlds.world("minecraft:the_nether");
        world.searches.clear();
        // Every mutator of the API refuses a non-finite side: only a subclass can answer one.
        BoundingBox box =
                new BoundingBox(0, 0, 0, 1, 1, 1) {
                    @Override
                    public double getMaxX() {
                        return Double.POSITIVE_INFINITY;
                    }
                };

        nether().getNearbyEntities(box);

        assertThat(world.searches.get(0)[1].x()).isEqualTo(Double.MAX_VALUE);
    }
}
