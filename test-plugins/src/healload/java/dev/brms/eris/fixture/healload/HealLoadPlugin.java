// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.healload;

import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Fixture (ADR-043 section 10): 200 pigs with regeneration, healed by one instant health command
 * every tick (200 heals: the game merges a second instant effect of the same tick), and what that
 * costs the main thread in allocation and CPU time, over several windows of 200 ticks. The mode is
 * read from {@code plugins/HealLoad/mode.txt}: {@code none} (no listener), {@code empty} (a
 * listener that only counts) or {@code worldguard} (counting beside the real plugin).
 */
public final class HealLoadPlugin extends JavaPlugin implements Listener {

    private static final int PIGS = 200;
    private static final int Y = 100;
    private static final int WINDOW = 200;
    private static final int WINDOWS = 5;

    private long events;
    private BukkitTask load;

    @Override
    public void onEnable() {
        String mode;
        try {
            mode = Files.readString(Path.of(getDataFolder().getPath(), "mode.txt")).trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (!mode.equals("none")) {
            getServer().getPluginManager().registerEvents(this, this);
        }
        later(40, () -> build(mode));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onHeal(EntityRegainHealthEvent event) {
        events++;
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("load: " + text);
    }

    private void later(int ticks, Runnable action) {
        Bukkit.getScheduler().runTaskLater(this, action, ticks);
    }

    private void command(String line) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line);
    }

    private void build(String mode) {
        command("gamerule doMobSpawning false");
        command("gamerule sendCommandFeedback false");
        command("gamerule logAdminCommands false");
        command("gamerule maxEntityCramming 0");
        command("forceload add 0 0 31 31");
        later(
                100,
                () -> {
                    command("fill 0 " + (Y - 1) + " 0 31 " + (Y - 1) + " 31 minecraft:stone");
                    for (int i = 0; i < PIGS; i++) {
                        command(
                                "summon minecraft:pig "
                                        + (2 + i % 20)
                                        + " "
                                        + Y
                                        + " "
                                        + (2 + i / 20)
                                        + " {NoAI:1b,PersistenceRequired:1b}");
                    }
                    command("effect give @e[type=minecraft:pig] minecraft:regeneration 10000 0");
                    say("built " + mode);
                    load = Bukkit.getScheduler().runTaskTimer(this, this::heal, 1, 1);
                    // Time for the compiler to settle.
                    later(500, () -> say("warming " + mode));
                    later(1000, () -> say("warmed " + mode));
                    later(1100, () -> measure(mode, 1));
                });
    }

    private void heal() {
        command("effect give @e[type=minecraft:pig] minecraft:instant_health 1 0");
    }

    /** One window after another: the reader takes the median, which a stray pause cannot move. */
    private void measure(String mode, int window) {
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long before = events;
        long bytes = bean.getCurrentThreadAllocatedBytes();
        long cpu = bean.getCurrentThreadCpuTime();
        later(
                WINDOW,
                () -> {
                    say(
                            "window "
                                    + window
                                    + " mode="
                                    + mode
                                    + " events="
                                    + (events - before)
                                    + " bytes="
                                    + (bean.getCurrentThreadAllocatedBytes() - bytes)
                                    + " cpuMicros="
                                    + (bean.getCurrentThreadCpuTime() - cpu) / 1000);
                    if (window < WINDOWS) {
                        measure(mode, window + 1);
                    } else {
                        load.cancel();
                    }
                });
    }
}
