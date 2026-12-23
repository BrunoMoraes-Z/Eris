// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.hopperload;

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
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-039 section 9): 1000 hoppers, each between a full barrel and an empty one, and what
 * they cost the main thread in allocation and CPU time, over several windows of 200 ticks. The mode
 * is read from {@code plugins/HopperLoad/mode.txt}: {@code none} (no listener), {@code empty} (a
 * listener that only counts), {@code holders} (one that also asks the three holders, as a
 * protection plugin does) or {@code worldguard} (counting beside the real plugin).
 */
public final class HopperLoadPlugin extends JavaPlugin implements Listener {

    private static final int HOPPERS = 1000;
    private static final int SIDE = 32;
    private static final int Y = 100;
    private static final int WINDOW = 200;
    private static final int WINDOWS = 5;

    private int events;
    private boolean holders;
    private long holderCount;

    @Override
    public void onEnable() {
        String mode;
        try {
            mode = Files.readString(Path.of(getDataFolder().getPath(), "mode.txt")).trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        holders = mode.equals("holders");
        if (!mode.equals("none")) {
            getServer().getPluginManager().registerEvents(this, this);
        }
        later(40, () -> build(mode));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMove(InventoryMoveItemEvent event) {
        events++;
        if (holders) {
            if (event.getInitiator().getHolder(false) != null) {
                holderCount++;
            }
            if (event.getSource().getHolder(false) != null) {
                holderCount++;
            }
            if (event.getDestination().getHolder(false) != null) {
                holderCount++;
            }
        }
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
        command("forceload add 0 0 " + (SIDE - 1) + " " + (SIDE - 1));
        StringBuilder items = new StringBuilder("{Items:[");
        for (int slot = 0; slot < 8; slot++) {
            items.append(slot == 0 ? "" : ",")
                    .append("{Slot:")
                    .append(slot)
                    .append("b,id:\"minecraft:stone\",count:64}");
        }
        String full = "minecraft:barrel" + items.append("]}");
        later(
                20,
                () -> {
                    for (int i = 0; i < HOPPERS; i++) {
                        String at = " " + (i % SIDE) + " ";
                        String z = " " + (i / SIDE) + " ";
                        command("setblock" + at + (Y - 1) + z + "minecraft:barrel");
                        command("setblock" + at + Y + z + "minecraft:hopper[facing=down]");
                        command("setblock" + at + (Y + 1) + z + full);
                    }
                    say("built " + mode);
                    // Time for the compiler to settle.
                    later(500, () -> say("warming " + mode));
                    later(1000, () -> say("warmed " + mode));
                    later(1100, () -> measure(mode, 1));
                });
    }

    /** One window after another: the reader takes the median, which a stray pause cannot move. */
    private void measure(String mode, int window) {
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        int eventsBefore = events;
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
                                    + (events - eventsBefore)
                                    + " bytes="
                                    + (bean.getCurrentThreadAllocatedBytes() - bytes)
                                    + " cpuMicros="
                                    + (bean.getCurrentThreadCpuTime() - cpu) / 1000);
                    if (window < WINDOWS) {
                        measure(mode, window + 1);
                    }
                });
    }
}
