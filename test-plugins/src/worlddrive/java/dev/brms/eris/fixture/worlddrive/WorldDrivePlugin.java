// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.worlddrive;

import io.papermc.paper.event.world.WorldGameRuleChangeEvent;
import io.papermc.paper.event.world.border.WorldBorderBoundsChangeEvent;
import io.papermc.paper.event.world.border.WorldBorderBoundsChangeFinishEvent;
import io.papermc.paper.event.world.border.WorldBorderCenterChangeEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.SpawnChangeEvent;
import org.bukkit.event.world.TimeSkipEvent;
import org.bukkit.event.world.WorldSaveEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-070 track W): when {@code ErisBot} joins it drives world saves, the spawn, game
 * rules, time skips, a night in a bed and the world border, and records the events. It calls no
 * event. Commands come from the console, asked of the harness through chat cues, and the bed is
 * clicked by the client.
 *
 * <p>Time skips of other worlds than the first are not recorded: the game's {@code /time} moves
 * every world, Paper's by default only the sender's.
 */
public final class WorldDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();
    private Player bot;
    private World world;

    // What the listeners do to the next events.
    private Consumer<TimeSkipEvent> onTime = event -> {};
    private Consumer<WorldGameRuleChangeEvent> onRule = event -> {};
    private Consumer<WorldBorderBoundsChangeEvent> onBounds = event -> {};
    private Consumer<WorldBorderCenterChangeEvent> onCenter = event -> {};
    private boolean recordSaves;
    private int nightAsks;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("world: " + text);
    }

    // ---- the record -----------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(WorldSaveEvent event) {
        if (recordSaves) {
            events.add("save " + event.getWorld().getName());
        }
    }

    @EventHandler
    public void on(TimeSkipEvent event) {
        if (!event.getWorld().equals(world)) {
            return;
        }
        onTime.accept(event);
        if (event.getSkipReason() == TimeSkipEvent.SkipReason.NIGHT_SKIP) {
            // A refused night is asked about every tick.
            nightAsks++;
            if (nightAsks > 1) {
                return;
            }
            events.add("skip NIGHT_SKIP cancelled=" + event.isCancelled());
            return;
        }
        events.add(
                "skip "
                        + event.getSkipReason()
                        + " amount="
                        + event.getSkipAmount()
                        + " cancelled="
                        + event.isCancelled());
    }

    @EventHandler
    public void on(SpawnChangeEvent event) {
        Location was = event.getPreviousLocation();
        Location now = event.getWorld().getSpawnLocation();
        events.add(
                "spawn "
                        + event.getWorld().getName()
                        + " "
                        + was.getBlockX()
                        + ","
                        + was.getBlockY()
                        + ","
                        + was.getBlockZ()
                        + " yaw="
                        + was.getYaw()
                        + " -> "
                        + now.getBlockX()
                        + ","
                        + now.getBlockY()
                        + ","
                        + now.getBlockZ()
                        + " yaw="
                        + now.getYaw());
    }

    @EventHandler
    public void on(WorldGameRuleChangeEvent event) {
        onRule.accept(event);
        events.add(
                "rule "
                        + event.getGameRule().getName()
                        + "="
                        + event.getValue()
                        + " world="
                        + event.getWorld().getName()
                        + " sender="
                        + (event.getCommandSender() == null
                                ? "-"
                                : event.getCommandSender().getName())
                        + " cancelled="
                        + event.isCancelled());
    }

    @EventHandler
    public void on(WorldBorderCenterChangeEvent event) {
        onCenter.accept(event);
        events.add(
                "center "
                        + event.getWorld().getName()
                        + " "
                        + event.getOldCenter().getX()
                        + ","
                        + event.getOldCenter().getZ()
                        + " -> "
                        + event.getNewCenter().getX()
                        + ","
                        + event.getNewCenter().getZ()
                        + " cancelled="
                        + event.isCancelled());
    }

    @EventHandler
    public void on(WorldBorderBoundsChangeEvent event) {
        onBounds.accept(event);
        events.add(
                "bounds "
                        + event.getWorld().getName()
                        + " "
                        + event.getType()
                        + " "
                        + event.getOldSize()
                        + " -> "
                        + event.getNewSize()
                        + " duration="
                        + event.getDuration()
                        + " cancelled="
                        + event.isCancelled());
    }

    @EventHandler
    public void on(WorldBorderBoundsChangeFinishEvent event) {
        events.add(
                "finish "
                        + event.getWorld().getName()
                        + " "
                        + event.getOldSize()
                        + " -> "
                        + event.getNewSize()
                        + " duration="
                        + event.getDuration());
    }

    // ---- the drive ------------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        bot = event.getPlayer();
        world = bot.getWorld();
        bot.sendMessage("wg: welcome");
        then(
                20,
                () -> {
                    bot.setGameMode(GameMode.CREATIVE);
                    for (int x = 312; x <= 324; x++) {
                        for (int z = 210; z <= 222; z++) {
                            world.getBlockAt(x, Y, z).setType(Material.STONE);
                        }
                    }
                    bot.teleport(new Location(world, 318.5, Y + 1, 216.5));
                    bot.setOp(true);
                });
        // The game moves the chunk tickets on a movement packet; the test client sends one only
        // when it walks.
        then(40, () -> bot.sendMessage("wg: walk 319.5 216.5 worlddone"));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doWeatherCycle false",
                    "gamerule doDaylightCycle false",
                    "gamerule doMobSpawning false",
                    "difficulty peaceful",
                    "time set 1000",
                    "worldborder center 0 0"
                }) {
            console(command);
        }
        then(20, () -> {});
        then(1, events::clear);
        saves();
        spawns();
        rules();
        times();
        night();
        border();
        then(1, () -> bot.sendMessage("wg: scenario done"));
        later(40, this::run);
    }

    /** The walking client reports that its step ended. */
    @Override
    public boolean onCommand(
            org.bukkit.command.CommandSender sender,
            org.bukkit.command.Command command,
            String label,
            String[] args) {
        return true;
    }

    private void later(int ticks, Runnable action) {
        Bukkit.getScheduler().runTaskLater(this, action, ticks);
    }

    private void run() {
        Consumer<Runnable> step = steps.poll();
        if (step != null) {
            step.accept(this::run);
        }
    }

    private void then(int ticksAfter, Runnable action) {
        steps.add(next -> {
            try {
                action.run();
            } catch (Throwable t) {
                say("step threw " + t);
            }
            later(ticksAfter, next);
        });
    }

    private void console(String command) {
        then(10, () -> bot.sendMessage("wg: console " + command));
    }

    private void report(String label, java.util.function.Supplier<String> state) {
        then(
                1,
                () -> {
                    say(label + ": " + state.get() + " events=" + events);
                    events.clear();
                });
    }

    private void saves() {
        then(1, () -> recordSaves = true);
        console("save-all");
        then(1, () -> Collections.sort(events));
        report("save-all", () -> "done");
        then(1, () -> recordSaves = false);
    }

    private String spawn() {
        Location at = world.getSpawnLocation();
        return "spawn="
                + at.getBlockX()
                + ","
                + at.getBlockY()
                + ","
                + at.getBlockZ()
                + " yaw="
                + at.getYaw();
    }

    private void spawns() {
        console("setworldspawn 10 80 10");
        then(1, events::clear);
        console("setworldspawn 20 81 20 45");
        report("command spawn", this::spawn);
        console("setworldspawn 20 81 20 45");
        report("same spawn", this::spawn);
        then(10, () -> world.setSpawnLocation(new Location(world, 30, 82, 30, 90f, 0f)));
        report("api spawn", this::spawn);
    }

    private String rule() {
        return "randomTickSpeed=" + world.getGameRuleValue(GameRule.RANDOM_TICK_SPEED);
    }

    private void rules() {
        console("gamerule randomTickSpeed 5");
        report("command rule", this::rule);
        then(1, () -> onRule = event -> event.setValue("8"));
        console("gamerule randomTickSpeed 6");
        report("edited rule", this::rule);
        then(1, () -> onRule = event -> event.setCancelled(true));
        console("gamerule randomTickSpeed 7");
        report("refused rule", this::rule);
        then(10, () -> say("refused api: " + world.setGameRule(GameRule.RANDOM_TICK_SPEED, 2)));
        report("refused api rule", this::rule);
        then(1, () -> onRule = event -> {});
        then(10, () -> bot.performCommand("gamerule randomTickSpeed 4"));
        report("player rule", this::rule);
        then(10, () -> say("api: " + world.setGameRule(GameRule.RANDOM_TICK_SPEED, 0)));
        report("api rule", this::rule);
    }

    private String time() {
        return "time=" + world.getFullTime();
    }

    private void times() {
        console("time set 1000");
        then(1, events::clear);
        console("time add 100");
        report("time add", this::time);
        console("time set 6000");
        report("time set", this::time);
        then(10, () -> world.setTime(8000));
        report("set time", this::time);
        then(10, () -> world.setFullTime(30000));
        report("set full time", this::time);
        then(1, () -> onTime = event -> event.setSkipAmount(7));
        console("time add 500");
        report("edited add", this::time);
        then(1, () -> onTime = event -> event.setCancelled(true));
        console("time set 9000");
        report("refused set", this::time);
        then(10, () -> world.setFullTime(100));
        report("refused full time", this::time);
        then(1, () -> onTime = event -> {});
    }

    private void night() {
        int head = 320;
        console("setblock 319 " + (Y + 1) + " 214 red_bed[part=foot,facing=east]");
        console("setblock " + head + " " + (Y + 1) + " 214 red_bed[part=head,facing=east]");
        console("gamerule playersSleepingPercentage 0");
        console("gamerule doDaylightCycle true");
        console("time set 14000");
        then(10, () -> bot.teleport(new Location(world, 319.5, Y + 1, 215.5)));
        then(
                10,
                () -> {
                    events.clear();
                    nightAsks = 0;
                    onTime = event -> event.setCancelled(true);
                });
        then(10, () -> bot.sendMessage("wg: use " + head + " " + (Y + 1) + " 214 1"));
        then(160, () -> {});
        report(
                "refused night",
                () ->
                        "sleeping="
                                + bot.isSleeping()
                                + " asked="
                                + (nightAsks > 1)
                                + " night="
                                + (world.getTime() > 12000));
        then(
                40,
                () -> {
                    nightAsks = 0;
                    onTime = event -> event.setSkipAmount(100);
                });
        report(
                "edited night",
                () ->
                        "sleeping="
                                + bot.isSleeping()
                                + " night="
                                + (world.getTime() > 12000 && world.getTime() < 15000));
        then(1, () -> onTime = event -> {});
        console("gamerule doDaylightCycle false");
        then(10, () -> events.clear());
    }

    private String size() {
        WorldBorder border = world.getWorldBorder();
        return "size="
                + border.getSize()
                + " center="
                + border.getCenter().getX()
                + ","
                + border.getCenter().getZ();
    }

    private void border() {
        console("worldborder set 2000");
        then(20, events::clear);
        console("worldborder center 5 6");
        report("command center", this::size);
        console("worldborder set 1000");
        report("command size", this::size);
        console("worldborder set 900 1");
        then(60, () -> {});
        report("command move", this::size);
        then(10, () -> world.getWorldBorder().setSize(800));
        report("api size", this::size);
        then(10, () -> world.getWorldBorder().setSize(700, 1));
        then(60, () -> {});
        report("api move", this::size);
        then(
                1,
                () -> {
                    onCenter =
                            event -> event.setNewCenter(new Location(event.getWorld(), 11, 0, 12));
                    onBounds = event -> event.setNewSize(650);
                });
        then(10, () -> world.getWorldBorder().setCenter(1, 2));
        console("worldborder set 600");
        report("edited", this::size);
        // An instant change given a duration becomes a move.
        then(
                1,
                () -> {
                    onCenter = event -> {};
                    onBounds =
                            event -> {
                                if (event.getType()
                                        == WorldBorderBoundsChangeEvent.Type.INSTANT_MOVE) {
                                    event.setDuration(1000);
                                }
                            };
                });
        console("worldborder set 500");
        then(60, () -> {});
        report("instant to move", this::size);
        then(1, () -> onBounds = event -> event.setDuration(0));
        console("worldborder set 400 30");
        then(20, () -> {});
        report("zero move", this::size);
        then(
                1,
                () -> {
                    onBounds = event -> event.setCancelled(true);
                    onCenter = event -> event.setCancelled(true);
                });
        console("worldborder set 100");
        console("worldborder center 50 50");
        then(10, () -> world.getWorldBorder().setSize(200, 1));
        then(40, () -> {});
        report("refused", this::size);
        then(
                1,
                () -> {
                    onBounds = event -> {};
                    onCenter = event -> {};
                });
        then(10, () -> world.getWorldBorder().reset());
        report("reset", this::size);
    }
}
