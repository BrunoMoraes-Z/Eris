// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockPhysics;
import dev.brms.eris.bridge.BlockRef;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The physics binding of ADR-071 H1 against the fake bridge. */
class PhysicsEventsTest {

    private static BlockRef at(int x) {
        return new BlockRef("minecraft:overworld", new BlockCoord(x, 65, 1));
    }

    /** One test: a JVM publishes one server, so the class boots one binding. */
    @Test
    void theEventCarriesBlockStateSourceAndCancel(@TempDir Path tmp) throws Exception {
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
            List<BlockPhysicsEvent> seen = new ArrayList<>();
            Bukkit.getPluginManager()
                    .registerEvent(
                            BlockPhysicsEvent.class,
                            new Listener() {},
                            EventPriority.NORMAL,
                            (listener, event) -> {
                                BlockPhysicsEvent physics = (BlockPhysicsEvent) event;
                                seen.add(physics);
                                physics.setCancelled(physics.getBlock().getX() == 1);
                            },
                            Bukkit.getPluginManager().getPlugin("Hello"));
            binding.reconcileHooks();

            var neighbour = new BlockPhysics(at(1), () -> "minecraft:stone", at(2));
            bridge.blocks.adr071.blockPhysics.fire(neighbour);
            var own = new BlockPhysics(at(3), () -> "mod:ore", at(3));
            bridge.blocks.adr071.blockPhysics.fire(own);

            assertThat(seen).hasSize(2);
            assertThat(seen.get(0).getChangedType()).isEqualTo(Material.STONE);
            assertThat(seen.get(0).getBlock().getX()).isEqualTo(1);
            assertThat(seen.get(0).getSourceBlock().getX()).isEqualTo(2);
            assertThat(neighbour.cancelled()).isTrue();
            // A mod's state keeps its text, and its type is what block data of it says.
            assertThat(seen.get(1).getChangedBlockData().getAsString()).isEqualTo("mod:ore");
            assertThat(seen.get(1).getChangedType()).isEqualTo(Blocks.materialOf("mod:ore"));
            assertThat(seen.get(1).getSourceBlock()).isEqualTo(seen.get(1).getBlock());
            assertThat(own.cancelled()).isFalse();
        }
    }
}
