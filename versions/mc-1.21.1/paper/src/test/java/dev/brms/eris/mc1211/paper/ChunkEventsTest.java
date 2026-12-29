// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.ChunkUnloading;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ADR-070 track K: {@code setSaveChunk(false)} is ignored and logged once per plugin. */
class ChunkEventsTest {

    @Test
    void notSavingAnUnloadedChunkIsIgnoredAndLoggedOnce(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        List<LogRecord> records = new ArrayList<>();
        Handler capture =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        if (String.valueOf(record.getMessage()).contains("setSaveChunk")) {
                            records.add(record);
                        }
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        Logger log = Logger.getLogger("Eris");
        log.addHandler(capture);
        FakeBridge bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            var plugin = Bukkit.getPluginManager().getPlugin("Hello");
            List<Boolean> seenByLaterListener = new ArrayList<>();
            Listener marker = new Listener() {};
            Bukkit.getPluginManager()
                    .registerEvent(
                            ChunkUnloadEvent.class,
                            marker,
                            EventPriority.LOWEST,
                            (listener, event) -> ((ChunkUnloadEvent) event).setSaveChunk(false),
                            plugin);
            Bukkit.getPluginManager()
                    .registerEvent(
                            ChunkUnloadEvent.class,
                            marker,
                            EventPriority.MONITOR,
                            (listener, event) ->
                                    seenByLaterListener.add(
                                            ((ChunkUnloadEvent) event).isSaveChunk()),
                            plugin);
            var chunk = bridge.worlds.world("minecraft:overworld").chunk(0, 0, true).orElseThrow();
            var hooks = (FakeEventContracts.FakeChunkHooks) bridge.worldHooks().chunks();

            hooks.unload.fire(new ChunkUnloading(chunk));
            hooks.unload.fire(new ChunkUnloading(chunk));

            assertThat(seenByLaterListener).containsExactly(true, true);
            assertThat(records).hasSize(1);
        } finally {
            log.removeHandler(capture);
        }
    }
}
