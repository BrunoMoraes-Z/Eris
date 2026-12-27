// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.WorldBridge;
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
import org.bukkit.craftbukkit.block.CraftBlock;
import org.bukkit.craftbukkit.block.CraftChest;
import org.bukkit.craftbukkit.block.CraftHopper;
import org.bukkit.craftbukkit.block.CraftSign;
import org.bukkit.craftbukkit.block.CraftTileState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** Every case of {@link BlockEntityDataTest} with the block and state classes of the facade. */
class BlockEntityDataFacadeTest extends BlockEntityDataTest {

    /**
     * The state half of the real facade over the binding's server and worlds; the facade's own
     * server needs a game. Found through {@code ServiceLoader}.
     */
    public static final class StateFacade implements CraftFacade {
        @SuppressWarnings({"unchecked", "deprecation", "removal"})
        @Override
        public ErisServer newServer(GameBridge bridge, Object serverHandle) {
            return new ErisServer(bridge, this) {};
        }

        @Override
        public ErisWorld newWorld(ErisServer server, WorldBridge world) {
            return new FacadeWorld(server, world);
        }

        @SuppressWarnings({"unchecked", "deprecation", "removal"})
        @Override
        public ErisChunk newChunk(ErisServer server, ChunkBridge chunk) {
            return new ErisChunk(server, chunk) {};
        }

        @Override
        public ErisBlockState newSignState(
                ErisBlock block, ErisBlockData data, boolean placed, ErisSign sign) {
            return new CraftSign((CraftBlock) block, data, placed, sign);
        }

        @Override
        public ErisBlockState newChestState(
                ErisBlock block, ErisBlockData data, boolean placed, ErisChest chest) {
            return new CraftChest((CraftBlock) block, data, placed, chest);
        }

        @Override
        public ErisBlockState newHopperState(
                ErisBlock block, ErisBlockData data, boolean placed, ErisHopper hopper) {
            return new CraftHopper((CraftBlock) block, data, placed, hopper);
        }

        @Override
        public ErisBlockState newTileState(
                ErisBlock block, ErisBlockData data, boolean placed, ErisTileState state) {
            return CraftTileState.of((CraftBlock) block, data, placed, state);
        }

        @Override
        public Player newPlayer(ErisServer server, PlayerBridge player) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Entity newEntity(ErisServer server, EntityBridge entity, EntityShape shape) {
            throw new UnsupportedOperationException();
        }

        @Override
        public LivingEntity newLivingEntity(
                ErisServer server, LivingEntityBridge entity, EntityShape shape) {
            throw new UnsupportedOperationException();
        }
    }

    @SuppressWarnings({"unchecked", "deprecation", "removal"})
    private static final class FacadeWorld extends ErisWorld {
        private final ErisServer owner;

        FacadeWorld(ErisServer server, WorldBridge world) {
            super(server, world);
            this.owner = server;
        }

        @Override
        protected Block newBlock(int x, int y, int z) {
            return new CraftBlock(owner, this, x, y, z);
        }
    }

    private FacadeLoader facade;

    @Override
    PaperBinding binding(Path tmp) throws IOException {
        Path services = Files.createDirectories(tmp.resolve("facade/META-INF/services"));
        Files.writeString(
                services.resolve(CraftFacade.class.getName()),
                StateFacade.class.getName() + "\n",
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
        Block block = Bukkit.getWorld("world").getBlockAt(3, 70, 3);
        block.setType(Material.OAK_SIGN);
        assertThat(block.getState()).isInstanceOf(CraftSign.class);
        assertThat(block.getState(false)).isInstanceOf(CraftSign.class);
        block.setType(Material.CHEST);
        assertThat(block.getState()).isInstanceOf(CraftChest.class);
        block.setType(Material.HOPPER);
        assertThat(block.getState()).isInstanceOf(CraftHopper.class);
    }
}
