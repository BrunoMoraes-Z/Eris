// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.LocationRecord;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** No tick follows a stop, yet no queued entity data write is lost (ADR-019). */
class EntityPersistentDataShutdownTest {

    @Test
    void writesQueuedBeforeAndDuringTheStopAreApplied(@TempDir Path tmp) throws Exception {
        AsyncStopFixture server = new AsyncStopFixture(tmp);
        ErisServer eris = (ErisServer) Bukkit.getServer();
        FakeWorlds.FakeEntity fake =
                new FakeWorlds.FakeLiving(
                        (FakeBridge) eris.bridge(),
                        "minecraft:panda",
                        new LocationRecord("minecraft:overworld", 0, 70, 0, 0, 0));
        Entity entity = eris.objects().entity(fake);
        NamespacedKey before = new NamespacedKey("test", "before");
        NamespacedKey during = new NamespacedKey("test", "during");

        Thread early =
                new Thread(() ->
                        entity.getPersistentDataContainer()
                                .set(before, PersistentDataType.INTEGER, 1));
        early.start();
        early.join();
        CountDownLatch started = new CountDownLatch(1);
        server.async(() -> {
            started.countDown();
            AsyncStopFixture.await(server.release);
            entity.getPersistentDataContainer().set(during, PersistentDataType.INTEGER, 2);
        });
        AsyncStopFixture.await(started);
        boolean[] seenInOnDisable = new boolean[1];
        AsyncStopFixture.onDisable(() -> {
            seenInOnDisable[0] = entity.getPersistentDataContainer().has(before);
            server.release.countDown();
        });
        assertThat(entity.getPersistentDataContainer().has(before)).isFalse();

        server.binding.close();

        assertThat(seenInOnDisable[0]).isTrue();
        assertThat(entity.getPersistentDataContainer().getKeys())
                .containsExactlyInAnyOrder(before, during);
    }
}
