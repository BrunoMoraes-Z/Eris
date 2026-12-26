// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The first use of a registry-backed API type from two threads at once: one reads a constant of the
 * type, one looks an entry up. Without the initialisation at load the two wait for each other's
 * class initialisation for good. The lookup hook holds the first thread inside the static
 * initialiser until the second has started, so the interleaving does not depend on timing.
 */
class ApiConstantsRaceTest {

    @Test
    void theFirstUseFromTwoThreadsDoesNotDeadlock(@TempDir Path tmp) throws Exception {
        FakeBridge bridge = new FakeBridge();
        PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        Files.createDirectories(tmp.resolve("plugins")),
                        System.getLogger("eris-test"));
        binding.start();
        try {
            ErisServer server = (ErisServer) org.bukkit.Bukkit.getServer();
            race(
                    bridge,
                    () -> org.bukkit.enchantments.Enchantment.SHARPNESS.getKey(),
                    () -> server.items().enchantment("minecraft:unbreaking"));
            race(
                    bridge,
                    () -> org.bukkit.potion.PotionEffectType.SPEED.getKey(),
                    () -> Registry.EFFECT.get(NamespacedKey.minecraft("slowness")));
            race(
                    bridge,
                    () -> org.bukkit.entity.Villager.Profession.FARMER.getKey(),
                    () ->
                            server.getRegistry(org.bukkit.entity.Villager.Profession.class)
                                    .get(NamespacedKey.minecraft("mason")));
        } finally {
            binding.close();
        }
    }

    private static void race(FakeBridge bridge, Runnable constant, Runnable lookup)
            throws IOException, InterruptedException {
        CountDownLatch inside = new CountDownLatch(1);
        Thread first = new Thread(constant, "constant");
        Thread second =
                new Thread(
                        () -> {
                            await(inside, 500);
                            lookup.run();
                        },
                        "lookup");
        bridge.items.onLookup =
                asked -> {
                    if (Thread.currentThread() == first && inside.getCount() > 0) {
                        inside.countDown();
                        await(new CountDownLatch(1), 1500);
                    }
                };
        first.setDaemon(true);
        second.setDaemon(true);
        first.start();
        second.start();
        first.join(TimeUnit.SECONDS.toMillis(10));
        second.join(TimeUnit.SECONDS.toMillis(10));
        bridge.items.onLookup = asked -> {};
        assertThat(first.isAlive() || second.isAlive()).as("deadlock").isFalse();
    }

    private static void await(CountDownLatch latch, long millis) {
        try {
            latch.await(millis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
