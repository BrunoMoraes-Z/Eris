// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.physload;

import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 choice 4): 192 observer clocks with redstone dust and lamps, and 48 water
 * channels filled and drained, with the main thread's allocation and CPU time over windows of 200
 * ticks. The mode is read from {@code plugins/PhysLoad/mode.txt}: {@code none} (no listener),
 * {@code empty} (a listener that only counts) or {@code worldguard} (no listener of its own beside
 * the real plugin, so the events are WorldGuard's alone).
 */
public final class PhysLoadPlugin extends JavaPlugin implements Listener {

    private static final int Y = 120;
    private static final int WINDOW = 200;
    private static final int WINDOWS = 5;

    private int events;
    private int flows;

    @Override
    public void onEnable() {
        String mode;
        try {
            mode = Files.readString(Path.of(getDataFolder().getPath(), "mode.txt")).trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (mode.equals("empty")) {
            getServer().getPluginManager().registerEvents(this, this);
        }
        later(40, () -> build(mode));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPhysics(BlockPhysicsEvent event) {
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
        command("gamerule randomTickSpeed 0");
        command("gamerule sendCommandFeedback false");
        command("forceload add 0 0 127 127");
        later(
                40,
                () -> {
                    clocks();
                    channels();
                    say("built " + mode);
                    // Time for the compiler to settle.
                    later(500, () -> say("warming " + mode));
                    later(1000, () -> say("warmed " + mode));
                    later(1100, () -> measure(mode, 1));
                });
    }

    /** Each clock: two observers that watch each other, with dust and a lamp on both outputs. */
    private void clocks() {
        for (int i = 0; i < 192; i++) {
            int x = 2 + (i % 12) * 10;
            int z = 2 + (i / 12) * 3;
            for (int dx = 0; dx < 8; dx++) {
                command("setblock " + (x + dx) + " " + (Y - 1) + " " + z + " minecraft:stone");
            }
            command("setblock " + x + " " + Y + " " + z + " minecraft:redstone_lamp");
            command("setblock " + (x + 1) + " " + Y + " " + z + " minecraft:redstone_wire");
            command("setblock " + (x + 2) + " " + Y + " " + z + " minecraft:redstone_wire");
            command("setblock " + (x + 5) + " " + Y + " " + z + " minecraft:redstone_wire");
            command("setblock " + (x + 6) + " " + Y + " " + z + " minecraft:redstone_wire");
            command("setblock " + (x + 7) + " " + Y + " " + z + " minecraft:redstone_lamp");
            command("setblock " + (x + 3) + " " + Y + " " + z + " minecraft:observer[facing=east]");
            command("setblock " + (x + 4) + " " + Y + " " + z + " minecraft:observer[facing=west]");
        }
    }

    /** Walled channels, seven blocks of water each, filled and drained in turn. */
    private void channels() {
        for (int i = 0; i < 48; i++) {
            int x = 2 + (i % 12) * 10;
            int z = 60 + (i / 12) * 4;
            command(
                    "fill "
                            + x
                            + " "
                            + (Y - 1)
                            + " "
                            + z
                            + " "
                            + (x + 8)
                            + " "
                            + (Y - 1)
                            + " "
                            + (z + 2)
                            + " minecraft:stone");
            command(
                    "fill "
                            + x
                            + " "
                            + Y
                            + " "
                            + z
                            + " "
                            + (x + 8)
                            + " "
                            + Y
                            + " "
                            + z
                            + " minecraft:stone");
            command(
                    "fill "
                            + x
                            + " "
                            + Y
                            + " "
                            + (z + 2)
                            + " "
                            + (x + 8)
                            + " "
                            + Y
                            + " "
                            + (z + 2)
                            + " minecraft:stone");
            command("setblock " + (x + 8) + " " + Y + " " + (z + 1) + " minecraft:stone");
        }
        flow();
    }

    private void flow() {
        World world = Bukkit.getWorlds().get(0);
        Material next = (flows++ & 1) == 0 ? Material.WATER : Material.AIR;
        for (int i = 0; i < 48; i++) {
            world.getBlockAt(2 + (i % 12) * 10, Y, 61 + (i / 12) * 4).setType(next);
        }
        later(50, this::flow);
    }

    /** One window after another: the reader takes the median, which a stray pause cannot move. */
    private void measure(String mode, int window) {
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        int eventsBefore = events;
        long bytes = bean.getCurrentThreadAllocatedBytes();
        long cpu = bean.getCurrentThreadCpuTime();
        long nanos = System.nanoTime();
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
                                    + (bean.getCurrentThreadCpuTime() - cpu) / 1000
                                    + " wallMillis="
                                    + (System.nanoTime() - nanos) / 1_000_000);
                    if (window < WINDOWS) {
                        measure(mode, window + 1);
                    }
                });
    }
}
