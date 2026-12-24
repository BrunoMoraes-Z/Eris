// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.weatherdrive;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.weather.LightningStrikeEvent;
import org.bukkit.event.weather.ThunderChangeEvent;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-050): when {@code ErisBot} joins it drives weather and lightning and records the
 * three events. It calls no event. Commands and bolts come from the console, asked of the harness
 * through chat cues, and the trident is thrown by the client. The scenario is read from {@code
 * plugins/WeatherDrive/scenario.txt}: {@code events} (WorldGuard's weather settings off) or {@code
 * refused} (the test turns them on).
 *
 * <p>Natural strikes of a thunderstorm fall anywhere and at random times, so bolts of cause {@code
 * WEATHER} are not recorded.
 */
public final class WeatherDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    /** The centre of the region where WorldGuard denies lightning, and of the control. */
    private static final double INSIDE_X = 303.5;

    private static final double OUTSIDE_X = 333.5;
    private static final double Z = 203.5;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();
    private Player bot;
    private World world;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("weather: " + text);
    }

    // ---- the record -----------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(WeatherChangeEvent event) {
        events.add(
                "rain to="
                        + event.toWeatherState()
                        + " cause="
                        + event.getCause()
                        + " world="
                        + event.getWorld().getName()
                        + " cancelled="
                        + event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(ThunderChangeEvent event) {
        events.add(
                "thunder to="
                        + event.toThunderState()
                        + " cause="
                        + event.getCause()
                        + " world="
                        + event.getWorld().getName()
                        + " cancelled="
                        + event.isCancelled());
    }

    private static String zone(Location at) {
        if (Math.abs(at.getX() - INSIDE_X) < 3) {
            return "inside";
        }
        return Math.abs(at.getX() - OUTSIDE_X) < 3 ? "outside" : "mob";
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(LightningStrikeEvent event) {
        if (event.getCause() == LightningStrikeEvent.Cause.WEATHER) {
            return;
        }
        LightningStrike bolt = event.getLightning();
        String where = zone(bolt.getLocation());
        Player causing = bolt.getCausingPlayer();
        org.bukkit.entity.Entity entity = bolt.getCausingEntity();
        events.add(
                "bolt "
                        + where
                        + " cause="
                        + event.getCause()
                        + " effect="
                        + bolt.isEffect()
                        + " player="
                        + (causing == null ? "-" : causing.getName())
                        + " entity="
                        + (entity == null ? "-" : entity.getType().name())
                        + " cancelled="
                        + event.isCancelled());
        // Bolts live a few ticks: one tick later an accepted one is in the world.
        UUID id = bolt.getUniqueId();
        later(
                1,
                () ->
                        events.add(
                                "bolt "
                                        + where
                                        + " present="
                                        + world.getEntities().stream()
                                                .anyMatch(e -> e.getUniqueId().equals(id))));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(EntitySpawnEvent event) {
        if (event.getEntity() instanceof LightningStrike) {
            events.add("spawn event for a bolt");
        }
    }

    private void reset() {
        then(1, events::clear);
    }

    /** Prints what happened since the last report, and the weather now. */
    private void report(String label) {
        then(
                1,
                () -> {
                    say(
                            label
                                    + ": storm="
                                    + world.hasStorm()
                                    + " thunder="
                                    + world.isThundering()
                                    + " events="
                                    + events);
                    events.clear();
                });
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
        String scenario;
        try {
            scenario = Files.readString(Path.of(getDataFolder().getPath(), "scenario.txt")).trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        then(
                20,
                () -> {
                    bot.setGameMode(GameMode.SURVIVAL);
                    for (int x = 294; x <= 350; x++) {
                        for (int z = 195; z <= 222; z++) {
                            world.getBlockAt(x, Y, z).setType(Material.STONE);
                        }
                    }
                    bot.teleport(new Location(world, 318.5, Y + 1, 216.5));
                    bot.setOp(true);
                });
        // The game moves the chunk tickets on a movement packet; the test client sends one only
        // when it walks.
        then(40, () -> bot.sendMessage("wg: walk 319.5 216.5 weatherdone"));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doWeatherCycle false",
                    "gamerule doDaylightCycle false",
                    "gamerule doMobSpawning false",
                    "gamerule doFireTick false",
                    "weather clear",
                    "time set noon"
                }) {
            console(command);
        }
        then(20, () -> {});
        reset();
        if (scenario.equals("events")) {
            events();
        } else {
            refused();
        }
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

    private void command(String line) {
        then(10, () -> bot.performCommand(line));
    }

    private void weather(String label, String argument) {
        console("weather " + argument);
        report(label);
    }

    private void set(String label, Runnable change) {
        then(10, change);
        report(label);
    }

    private void apiWeather() {
        set("set storm on", () -> world.setStorm(true));
        set("set thunder on", () -> world.setThundering(true));
        set("set storm on again", () -> world.setStorm(true));
        set("set storm off", () -> world.setStorm(false));
        set("set thunder off", () -> world.setThundering(false));
    }

    private void events() {
        weather("command rain", "rain");
        weather("command thunder", "thunder");
        weather("command clear", "clear");
        weather("command rain once", "rain");
        weather("command rain twice", "rain");
        weather("command clear again", "clear");
        apiWeather();
        lightning();
        trident();
    }

    private void refused() {
        weather("command rain", "rain");
        weather("command thunder", "thunder");
        weather("command clear", "clear");
        apiWeather();
    }

    private void lightning() {
        command("/pos1 300," + Y + ",200");
        command("/pos2 306," + (Y + 20) + ",206");
        command("rg define storm");
        command("rg flag storm lightning deny");
        // WorldGuard caches the bypass permission of an operator for a moment.
        then(80, () -> bot.setOp(false));
        reset();
        console("summon lightning_bolt " + INSIDE_X + " " + (Y + 1) + " " + Z);
        then(20, () -> {});
        report("summon inside");
        console("summon lightning_bolt " + OUTSIDE_X + " " + (Y + 1) + " " + Z);
        then(20, () -> {});
        report("summon outside");
        for (boolean effect : new boolean[] {false, true}) {
            for (double x : new double[] {INSIDE_X, OUTSIDE_X}) {
                String label =
                        (effect ? "effect " : "strike ") + (x == INSIDE_X ? "inside" : "outside");
                then(
                        20,
                        () -> {
                            Location at = new Location(world, x, Y + 1, Z);
                            LightningStrike bolt =
                                    effect
                                            ? world.strikeLightningEffect(at)
                                            : world.strikeLightning(at);
                            say(
                                    label
                                            + " returned: "
                                            + (bolt != null)
                                            + " valid="
                                            + (bolt != null && bolt.isValid())
                                            + " effect="
                                            + (bolt != null && bolt.isEffect()));
                        });
                report(label);
            }
        }
    }

    private void trident() {
        console("weather thunder");
        // The rain and thunder levels ramp up; channeling needs a full thunderstorm.
        then(220, () -> {});
        console("summon iron_golem 327.5 " + (Y + 1) + " 216.5 {NoAI:1b,PersistenceRequired:1b}");
        // Not "/item replace": Paper turns "weapon.mainhand" in the chat cue into a link.
        console("give " + BOT + " minecraft:trident");
        console("enchant " + BOT + " minecraft:channeling");
        then(20, () -> bot.teleport(new Location(world, 319.5, Y + 1, 216.5, -90f, 0f)));
        reset();
        then(100, () -> bot.sendMessage("wg: shoot -90 0"));
        then(40, () -> {});
        report("trident");
    }
}
