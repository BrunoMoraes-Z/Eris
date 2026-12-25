// SPDX-License-Identifier: GPL-3.0-only

package org.spigotmc;

import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.craftbukkit.CraftServer;

/**
 * The part of Paper's {@code org.spigotmc.WatchdogThread} that plugins reach (ADR-059): the private
 * static {@code instance}, its {@code lastTick} field and {@code tick()}. It is not a thread here:
 * the watchdog that runs is vanilla's {@code ServerWatchdog}.
 *
 * <p>Shape verified with {@code javap} on the Paper 1.21.1 server jar. WorldEdit's {@code
 * PaperweightAdapter$SpigotWatchdog} reads {@code instance} and {@code lastTick} by reflection and
 * calls {@code tick()} only while {@code lastTick} is not zero (0 means "not started" on Paper,
 * where the server ticks it every tick). Eris does not tick it from the server loop, so it starts
 * non-zero and changes only when a plugin calls {@code tick()}.
 */
public final class WatchdogThread {

    private static final WatchdogThread instance = new WatchdogThread();

    private volatile long lastTick = monotonicMillis();

    private WatchdogThread() {}

    private static long monotonicMillis() {
        long millis = System.nanoTime() / 1_000_000L;
        return millis == 0 ? 1 : millis;
    }

    /**
     * Tells the watchdog that the server is alive. A tick longer than {@code max-tick-time} that
     * keeps calling this is not taken for a hang; one that stops calling it still is.
     */
    public static void tick() {
        instance.lastTick = monotonicMillis();
        Server server = Bukkit.getServer();
        if (server instanceof CraftServer craft) {
            craft.erisTickWatchdog();
        }
    }
}
