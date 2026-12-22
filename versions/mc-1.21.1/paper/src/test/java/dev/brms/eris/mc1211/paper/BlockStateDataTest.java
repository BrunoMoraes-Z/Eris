// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.LocationRecord;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.type.Sign;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The data a {@code BlockState} holds, as Paper: copies, and no named properties. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BlockStateDataTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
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
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private static BlockState state() {
        Block block = Bukkit.getWorld("world").getBlockAt(9, 70, 9);
        return block.getState();
    }

    @Test
    void aTypedSetterWorksOnDataSetFromAText() {
        BlockState state = state();
        state.setBlockData(Bukkit.createBlockData("minecraft:oak_sign[rotation=3]"));

        Sign data = (Sign) state.getBlockData();
        data.setRotation(BlockFace.EAST);
        state.setBlockData(data);

        assertThat(((Sign) state.getBlockData()).getRotation()).isEqualTo(BlockFace.EAST);
    }

    @Test
    void aStateNamesNoPropertyWhateverItWasGiven() {
        BlockState state = state();
        state.setBlockData(Bukkit.createBlockData("minecraft:oak_sign[rotation=3]"));
        assertThat(state.getBlockData().getAsString(true))
                .isEqualTo(state.getBlockData().getAsString());

        state.setType(Material.OAK_LOG);
        assertThat(state.getBlockData().getAsString(true)).isEqualTo("minecraft:oak_log[axis=y]");
    }

    @Test
    void aTypedSetterWorksAfterSetTypeAndTheSameTypeKeepsTheState() {
        BlockState state = state();
        state.setType(Material.OAK_SIGN);
        Sign data = (Sign) state.getBlockData();
        data.setRotation(BlockFace.EAST);
        assertThat(((Sign) state.getBlockData()).getRotation())
                .as("the data handed out is a copy")
                .isNotEqualTo(BlockFace.EAST);
        state.setBlockData(data);

        state.setType(Material.OAK_SIGN);

        assertThat(((Sign) state.getBlockData()).getRotation()).isEqualTo(BlockFace.EAST);
    }

    @Test
    void aSetterDropsTheNamedPropertiesOfTheDataItChanges() {
        Sign data = (Sign) Bukkit.createBlockData("minecraft:oak_sign[rotation=3]");

        data.setRotation(BlockFace.EAST);

        assertThat(data.getAsString(true)).isEqualTo(data.getAsString());
    }

    @Test
    void theTwoFireballsAnswerTheirInterfaces() {
        var at = new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0);
        var objects = ((ErisServer) Bukkit.getServer()).objects();

        assertThat(
                        objects.entity(
                                new FakeWorlds.FakeEntity(bridge, "minecraft:small_fireball", at)))
                .isInstanceOf(org.bukkit.entity.SmallFireball.class)
                .isInstanceOf(org.bukkit.entity.Fireball.class);
        assertThat(objects.entity(new FakeWorlds.FakeEntity(bridge, "minecraft:fireball", at)))
                .isInstanceOf(org.bukkit.entity.LargeFireball.class)
                .isInstanceOf(org.bukkit.entity.Fireball.class);
    }
}
