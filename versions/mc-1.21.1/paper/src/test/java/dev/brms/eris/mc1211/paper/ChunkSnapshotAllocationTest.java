// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.block.Biome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Reading the type and the biome of a snapshot cell allocates nothing (ADR-022 Amendment E). It
 * runs in the {@code allocationTest} task with escape analysis off. The capture under it answers
 * constant strings, so what is measured is the binding alone.
 */
class ChunkSnapshotAllocationTest {

    private static final int CELLS = 65_536;
    private static final int ROUNDS = 5;

    private static volatile Object sink;

    @Test
    void readingTypesAndBiomesAllocatesNothing(@TempDir Path tmp) throws IOException {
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
            ErisServer server = (ErisServer) Bukkit.getServer();
            ChunkSnapshot snapshot =
                    new ErisChunkSnapshot(
                            server, new ConstantCapture(), 0, 0, "world", false, true, false);
            assertThat(snapshot.getBlockType(0, 0, 0)).isEqualTo(Material.OAK_PLANKS);
            assertThat(snapshot.getBlockType(1, 0, 0)).isEqualTo(Material.STRUCTURE_VOID);
            assertThat(snapshot.getBiome(0, 0, 0)).isEqualTo(Biome.PLAINS);
            assertThat(snapshot.getBiome(1, 0, 0)).isEqualTo(Biome.CUSTOM);

            com.sun.management.ThreadMXBean bean =
                    (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
            long thread = Thread.currentThread().threadId();
            for (int i = 0; i < 3; i++) {
                scan(snapshot);
            }
            long best = Long.MAX_VALUE;
            for (int round = 0; round < ROUNDS; round++) {
                long before = bean.getThreadAllocatedBytes(thread);
                scan(snapshot);
                best = Math.min(best, bean.getThreadAllocatedBytes(thread) - before);
            }
            // Less than one byte per cell: only the measurement itself.
            assertThat(best).isLessThan(1_024L);
        }
    }

    private static void scan(ChunkSnapshot snapshot) {
        for (int i = 0; i < CELLS; i++) {
            int x = i & 15;
            int z = (i >> 4) & 15;
            int y = i >> 8;
            sink = snapshot.getBlockType(x, y, z);
            sink = snapshot.getBiome(x, y, z);
        }
    }

    private static final class ConstantCapture implements dev.brms.eris.bridge.ChunkCapture {

        @Override
        public int minHeight() {
            return -64;
        }

        @Override
        public int maxHeight() {
            return 320;
        }

        @Override
        public long dayTimeTotal() {
            return 0;
        }

        @Override
        public boolean sectionEmpty(int section) {
            return false;
        }

        @Override
        public String blockState(int x, int y, int z) {
            return (x & 1) == 0 ? "minecraft:oak_planks" : "examplemod:maple_planks";
        }

        @Override
        public boolean containsState(String state) {
            return false;
        }

        @Override
        public int highestBlockY(int x, int z) {
            return 0;
        }

        @Override
        public String biome(int x, int y, int z) {
            return (x & 1) == 0 ? "minecraft:plains" : "examplemod:glow";
        }

        @Override
        public boolean containsBiome(String biomeKey) {
            return false;
        }

        @Override
        public double biomeTemperature(int x, int y, int z) {
            return 0;
        }

        @Override
        public int skyLight(int x, int y, int z) {
            return 0;
        }

        @Override
        public int blockLight(int x, int y, int z) {
            return 0;
        }
    }
}
