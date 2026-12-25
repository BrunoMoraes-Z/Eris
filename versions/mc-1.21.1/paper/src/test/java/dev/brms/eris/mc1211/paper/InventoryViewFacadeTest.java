// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.plugin.NmsAccess;
import dev.brms.eris.plugin.loader.FacadeLoader;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** Every row of {@link InventoryViewTest} with the stacks made by a CraftBukkit facade. */
class InventoryViewFacadeTest extends InventoryViewTest {

    /** The stack class of the test facade, in the place of {@code CraftItemStack}. */
    static final class FacadeStack extends ErisItemStack {
        FacadeStack(ErisServer server, ItemSnapshot snapshot) {
            super(server, snapshot);
        }

        FacadeStack(ErisServer server, LiveStack stack) {
            super(server, stack);
        }
    }

    /** Found through {@code ServiceLoader}. */
    public static final class StackFacade implements CraftFacade {
        // The anonymous subclass repeats the unchecked signatures of the generated stubs.
        @SuppressWarnings({"unchecked", "deprecation", "removal"})
        @Override
        public ErisServer newServer(GameBridge bridge, Object serverHandle) {
            return new ErisServer(bridge, this) {};
        }

        @Override
        public ErisItemStack newItemStack(ErisServer server, ItemSnapshot snapshot) {
            return new FacadeStack(server, snapshot);
        }

        @Override
        public ErisItemStack newItemStackMirror(ErisServer server, LiveStack stack) {
            return new FacadeStack(server, stack);
        }

        @Override
        public Player newPlayer(ErisServer server, PlayerBridge player) {
            return new ErisPlayer(server, player);
        }

        @Override
        public ErisWorld newWorld(ErisServer server, WorldBridge world) {
            return new ErisWorld(server, world);
        }

        @Override
        public ErisChunk newChunk(ErisServer server, ChunkBridge chunk) {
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

    private FacadeLoader facade;

    @Override
    PaperBinding binding(Path tmp) throws IOException {
        Path services = Files.createDirectories(tmp.resolve("facade/META-INF/services"));
        Files.writeString(
                services.resolve(CraftFacade.class.getName()),
                StackFacade.class.getName() + "\n",
                StandardCharsets.UTF_8);
        ClassLoader layer = getClass().getClassLoader();
        facade = new FacadeLoader(List.of(tmp.resolve("facade")), layer, layer);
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
    void viewsAreStacksOfTheFacade() {
        Inventory chest = Bukkit.createInventory(null, 9);
        chest.setItem(0, new ItemStack(Material.DIAMOND, 2));

        assertThat(chest.getItem(0)).isInstanceOf(FacadeStack.class);
        assertThat(chest.getContents()[0]).isInstanceOf(FacadeStack.class);
    }
}
