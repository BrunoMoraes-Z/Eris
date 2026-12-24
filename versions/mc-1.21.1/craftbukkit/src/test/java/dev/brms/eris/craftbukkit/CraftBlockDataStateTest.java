// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockBridge;
import dev.brms.eris.bridge.BlockTypeInfo;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.mc1211.paper.ErisServer;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.loading.LoadingModList;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.junit.jupiter.api.Test;

/** The game state of a facade block data follows what its typed setters change. */
class CraftBlockDataStateTest {

    /** A bridge that knows one block and answers nothing else. */
    private static <T> T stub(Class<T> type) {
        return type.cast(
                Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) -> {
                            Class<?> result = method.getReturnType();
                            if (type == BlockBridge.class && method.getName().equals("type")) {
                                return Optional.of(stairs());
                            }
                            if (result.isInterface() && result.getPackage() == type.getPackage()) {
                                return stub(result);
                            }
                            if (result == Path.class) {
                                return Path.of("build", "tmp", "no-plugins");
                            }
                            if (result == String.class) {
                                return "1.21.1";
                            }
                            if (result == Optional.class) {
                                return Optional.empty();
                            }
                            if (result == List.class) {
                                return List.of();
                            }
                            if (result == boolean.class) {
                                return false;
                            }
                            return result == int.class ? 0 : null;
                        }));
    }

    private static BlockTypeInfo stairs() {
        return new BlockTypeInfo(
                "minecraft:oak_stairs",
                "minecraft:oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]",
                Map.of(
                        "facing", List.of("north", "south", "west", "east"),
                        "half", List.of("top", "bottom"),
                        "shape", List.of("straight"),
                        "waterlogged", List.of("true", "false")),
                false,
                true,
                false,
                false,
                2f,
                3f,
                "block.minecraft.oak_stairs",
                "minecraft:oak_stairs");
    }

    @Test
    @SuppressWarnings({
        "unchecked",
        "deprecation"
    }) // the anonymous server inherits the erased stubs
    void getStateSeesASetterCalledAfterAnEarlierGet() {
        SharedConstants.tryDetectVersion();
        // NeoForge reads the mods' feature flags while the game boots: there are none here.
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
        ErisServer server = new ErisServer(stub(GameBridge.class), new CraftFacadeImpl()) {};
        CraftBlockData data = (CraftBlockData) server.blocks().dataOf(stairs().defaultState());
        assertThat(data.getState().getValue(BlockStateProperties.HORIZONTAL_FACING))
                .isEqualTo(Direction.NORTH);

        ((Directional) data).setFacing(BlockFace.WEST);

        assertThat(data.getState().getValue(BlockStateProperties.HORIZONTAL_FACING))
                .isEqualTo(Direction.WEST);
    }
}
