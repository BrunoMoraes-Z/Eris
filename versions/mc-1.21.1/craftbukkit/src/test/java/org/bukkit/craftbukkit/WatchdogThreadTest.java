// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import org.junit.jupiter.api.Test;
import org.spigotmc.WatchdogThread;

/** The shape WorldEdit reads by reflection (ADR-059); the effect on the server is a GameTest. */
class WatchdogThreadTest {

    @Test
    void theFieldsAreTheOnesPluginsReadAndTickAdvancesLastTick() throws Exception {
        Field instanceField = WatchdogThread.class.getDeclaredField("instance");
        Field lastTickField = WatchdogThread.class.getDeclaredField("lastTick");
        instanceField.setAccessible(true);
        lastTickField.setAccessible(true);
        assertThat(Modifier.isStatic(instanceField.getModifiers())).isTrue();
        assertThat(lastTickField.getType()).isEqualTo(long.class);

        Object instance = instanceField.get(null);
        assertThat(instance).isInstanceOf(WatchdogThread.class);
        // WorldEdit ticks only while lastTick is not zero.
        long before = (Long) lastTickField.get(instance);
        assertThat(before).isNotZero();

        lastTickField.set(instance, before - 1000);
        // No Bukkit server here: tick() must still be harmless.
        WatchdogThread.tick();
        assertThat((Long) lastTickField.get(instance)).isGreaterThanOrEqualTo(before);
    }
}
