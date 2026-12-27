// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.NmsAccess;
import dev.brms.eris.plugin.loader.FacadeLoader;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.block.CraftBlockState;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** Every case of {@link BlockContainerStateTest} with the block and state classes of the facade. */
class BlockContainerStateFacadeTest extends BlockContainerStateTest {

    private FacadeLoader facade;

    @Override
    PaperBinding binding(Path tmp) throws IOException {
        Path services = Files.createDirectories(tmp.resolve("facade/META-INF/services"));
        Files.writeString(
                services.resolve(CraftFacade.class.getName()),
                BlockEntityDataFacadeTest.StateFacade.class.getName() + "\n",
                StandardCharsets.UTF_8);
        ClassLoader layer = getClass().getClassLoader();
        // The test class path also lists the real facade provider, which needs a game.
        ClassLoader withoutRealProvider =
                new ClassLoader(layer) {
                    @Override
                    public Enumeration<URL> getResources(String name) throws IOException {
                        return name.startsWith("META-INF/services/")
                                ? Collections.emptyEnumeration()
                                : super.getResources(name);
                    }
                };
        facade = new FacadeLoader(List.of(tmp.resolve("facade")), withoutRealProvider, layer);
        return new PaperBinding(
                game,
                layer,
                Files.createDirectories(tmp.resolve("plugins")),
                System.getLogger("eris-test"),
                new NmsAccess(facade, new Object(), NmsGrants.parse(List.of())));
    }

    @AfterAll
    void closeFacade() throws IOException {
        facade.close();
    }

    @Test
    void theStatesAreTheFacadeClasses() {
        Block block = Bukkit.getWorld("world").getBlockAt(5, 70, 5);
        for (Material type :
                List.of(
                        Material.BARREL,
                        Material.FURNACE,
                        Material.SPAWNER,
                        Material.SHULKER_BOX)) {
            block.setType(type);
            assertThat(block.getState()).isInstanceOf(CraftBlockState.class);
            assertThat(block.getState().copy()).isInstanceOf(CraftBlockState.class);
        }
    }
}
