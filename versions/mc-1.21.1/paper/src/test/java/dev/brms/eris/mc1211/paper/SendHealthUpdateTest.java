// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code Player#sendHealthUpdate} against a fake bridge (ADR-035 Amendment C). Paper's two forms
 * were read with {@code javap} on build 133: the three-argument form sends its values unchanged,
 * the zero-argument form sends the current health, food level and saturation.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SendHealthUpdateTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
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

    @Test
    void threeArgumentFormDelegatesTheValuesUnchanged() {
        FakeBridge.FakePlayer fake = bridge.connect("Hal");
        Player player = Bukkit.getPlayer(fake.uuid());

        player.sendHealthUpdate(35.5, -3, 99f);

        assertThat(fake.healthUpdates)
                .containsExactly(new FakeBridge.FakePlayer.HealthUpdate(35.5, -3, 99f));
    }

    @Test
    void zeroArgumentFormPassesTheCurrentValues() {
        FakeBridge.FakePlayer fake = bridge.connect("Ivy");
        Player player = Bukkit.getPlayer(fake.uuid());
        fake.health = 7.5;
        fake.food = 13;
        fake.saturation = 2.25f;

        player.sendHealthUpdate();

        assertThat(fake.healthUpdates)
                .containsExactly(new FakeBridge.FakePlayer.HealthUpdate(7.5, 13, 2.25f));
    }

    @Test
    void offThreadCallIsQueuedOnceWithTheWarning() throws Exception {
        FakeBridge.FakePlayer fake = bridge.connect("Jon");
        Player player = Bukkit.getPlayer(fake.uuid());
        fake.health = 11;
        List<LogRecord> warnings = new CopyOnWriteArrayList<>();
        Handler handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        if (record.getLevel() == Level.WARNING) {
                            warnings.add(record);
                        }
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        Bukkit.getServer().getLogger().addHandler(handler);
        try {
            Thread thread = new Thread(player::sendHealthUpdate);
            thread.start();
            thread.join();
            assertThat(fake.healthUpdates).isEmpty();
            bridge.tick(1);
            assertThat(fake.healthUpdates)
                    .containsExactly(new FakeBridge.FakePlayer.HealthUpdate(11, 20, 5f));
            bridge.tick(1);
            assertThat(fake.healthUpdates).hasSize(1);
        } finally {
            Bukkit.getServer().getLogger().removeHandler(handler);
        }
        assertThat(warnings)
                .anyMatch(r -> r.getMessage().contains("Player#sendHealthUpdate was called off"));
    }
}
