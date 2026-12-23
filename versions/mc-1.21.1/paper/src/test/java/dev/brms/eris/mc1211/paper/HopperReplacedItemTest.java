// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.InventoryMove;
import dev.brms.eris.bridge.ItemEndpoint;
import dev.brms.eris.bridge.ItemSnapshot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Replacing the moved item is not supported (ADR-039): one warning per plugin, and no stack walk on
 * every move. Its own class, as the warnings already given are state of the binding.
 */
class HopperReplacedItemTest {

    @Test
    void replacingTheItemWarnsOncePerPluginAndSeldomWalksTheStack(@TempDir Path tmp)
            throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        List<String> warnings = new ArrayList<>();
        Handler handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        warnings.add(record.getMessage());
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        AtomicInteger walks = new AtomicInteger();
        String[] calling = new String[1];
        var source = CallerPlugin.source;
        FakeBridge bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            CallerPlugin.source =
                    () -> {
                        walks.incrementAndGet();
                        return calling[0];
                    };
            Bukkit.getLogger().addHandler(handler);
            // Two plugins taking turns on every event.
            for (String name : new String[] {"First", "Second"}) {
                Bukkit.getPluginManager()
                        .registerEvent(
                                InventoryMoveItemEvent.class,
                                new Listener() {},
                                EventPriority.NORMAL,
                                (listener, event) -> {
                                    calling[0] = name;
                                    ((InventoryMoveItemEvent) event)
                                            .setItem(new ItemStack(Material.DIAMOND, 3));
                                },
                                Bukkit.getPluginManager().getPlugin("Hello"));
            }

            fire(bridge, 400);
            assertThat(walks).hasValue(1);
            assertThat(warnings).filteredOn(w -> w.contains("InventoryMoveItemEvent")).hasSize(1);

            fire(bridge, 200);
            assertThat(walks).hasValue(2);
            assertThat(warnings)
                    .filteredOn(w -> w.contains("InventoryMoveItemEvent"))
                    .hasSize(2)
                    .anyMatch(w -> w.startsWith("First "))
                    .anyMatch(w -> w.startsWith("Second "));
        } finally {
            CallerPlugin.source = source;
            Bukkit.getLogger().removeHandler(handler);
        }
    }

    private static void fire(FakeBridge bridge, int events) {
        var end =
                new ItemEndpoint.Block(
                        new BlockRef("minecraft:overworld", new BlockCoord(1, 70, 1)),
                        Optional.empty());
        for (int i = 0; i < events; i++) {
            InventoryMove move =
                    new InventoryMove(
                            end, end, true, () -> ItemSnapshot.of("minecraft:diamond", 1));
            bridge.inventoryHooks.move.fire(move);
            assertThat(move.cancelled()).isFalse();
        }
    }
}
