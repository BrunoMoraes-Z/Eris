// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.ProfileData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The server stops while a ban waits for Mojang, and calls during the stop (ADR-054). */
@SuppressWarnings({"deprecation", "unchecked"})
class BanStopTest {

    @Test
    void openRequestsAreNamedAndOffThreadCallsThrow(@TempDir Path tmp) throws IOException {
        FakeBridge bridge = new FakeBridge();
        bridge.serverInfo.onlineMode = true;
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        List<LogRecord> logs = new CopyOnWriteArrayList<>();
        Handler handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        logs.add(record);
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        Logger.getLogger("Minecraft").addHandler(handler);
        try {
            var list = Bukkit.getBanList(BanList.Type.NAME);
            list.addBan("First", "r", (Date) null, "s");
            list.addBan("Second", "r", (Date) null, "s");

            binding.close();

            assertThat(logs)
                    .filteredOn(r -> r.getLevel() == Level.WARNING)
                    .extracting(LogRecord::getMessage)
                    .filteredOn(m -> m.contains("First, Second"))
                    .hasSize(1);
            // A late answer changes nothing.
            bridge.profiles
                    .lookups
                    .get(0)
                    .answer()
                    .complete(Optional.of(new ProfileData(UUID.randomUUID(), "First", List.of())));
            assertThat(bridge.serverInfo.profileBans).isEmpty();
            list.addBan("Third", "r", (Date) null, "s");
            assertThat(logs)
                    .extracting(LogRecord::getMessage)
                    .anyMatch(m -> m.contains("'Third' was NOT banned"));
            assertThatThrownBy(() -> CompletableFuture.runAsync(() -> list.pardon("First")).join())
                    .hasMessageContaining("Asynchronous ban list write!");
        } finally {
            Logger.getLogger("Minecraft").removeHandler(handler);
        }
    }
}
