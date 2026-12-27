// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.ridedrive;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-062): when {@code ErisBot} joins it stages boats, minecarts, pigs and armor stands
 * inside and outside a WorldGuard region, lets the client right click them and get off by sneaking,
 * and reports the riding events in order with the rider's final vehicle. It calls no event. The
 * cases {@code keep-enter} and {@code keep-exit} have this plugin refuse.
 */
public final class RideDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;
    private static final int INSIDE = 220;
    private static final int OUTSIDE = 248;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();

    /** What this plugin refuses in the running case: {@code enter}, {@code exit} or nothing. */
    private String refuse = "";

    private Player bot;
    private World world;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("ride: " + text);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void refuseEnter(VehicleEnterEvent event) {
        if (refuse.equals("enter")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void refuseExit(VehicleExitEvent event) {
        if (refuse.equals("exit")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void entered(VehicleEnterEvent event) {
        events.add(
                "enter "
                        + name(event.getVehicle())
                        + " by "
                        + name(event.getEntered())
                        + " cancelled="
                        + event.isCancelled()
                        + " riding="
                        + name(event.getEntered().getVehicle()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void mounted(EntityMountEvent event) {
        events.add(
                "mount "
                        + name(event.getMount())
                        + " by "
                        + name(event.getEntity())
                        + " cancelled="
                        + event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void exited(VehicleExitEvent event) {
        events.add(
                "exit "
                        + name(event.getVehicle())
                        + " by "
                        + name(event.getExited())
                        + " cancellable="
                        + event.isCancellable()
                        + " cancelled="
                        + event.isCancelled()
                        + " riding="
                        + name(event.getExited().getVehicle()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void dismounted(EntityDismountEvent event) {
        events.add(
                "dismount "
                        + name(event.getDismounted())
                        + " by "
                        + name(event.getEntity())
                        + " cancellable="
                        + event.isCancellable()
                        + " cancelled="
                        + event.isCancelled());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void refuseBook(PlayerTakeLecternBookEvent event) {
        if (refuse.equals("book")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void book(PlayerTakeLecternBookEvent event) {
        Location at = event.getLectern().getLocation();
        org.bukkit.inventory.ItemStack book = event.getBook();
        events.add(
                "book "
                        + (book == null ? "none" : book.getType().getKey().getKey())
                        + " at "
                        + at.getBlockX()
                        + ","
                        + at.getBlockZ()
                        + " block="
                        + event.getLectern().getBlock().getType().getKey().getKey()
                        + " cancelled="
                        + event.isCancelled());
    }

    /** Movement events while the bot rides: only whether there was any, their number is timing. */
    private boolean vehicleMoved;

    private boolean riderMoved;

    @EventHandler(priority = EventPriority.MONITOR)
    public void rode(VehicleMoveEvent event) {
        if (event.getVehicle().getPassengers().contains(bot)) {
            vehicleMoved = true;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void drove(PlayerMoveEvent event) {
        if (event.getPlayer().isInsideVehicle()) {
            riderMoved = true;
        }
    }

    private static String name(Entity entity) {
        return entity == null ? "none" : entity.getType().getKey().getKey();
    }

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
                    bot.setGameMode(GameMode.SURVIVAL);
                    floor();
                    bot.teleport(new Location(world, 236.5, Y + 1, 186.5));
                    bot.setOp(true);
                });
        then(40, () -> bot.sendMessage("wg: walk 237.5 186.5 ridedone"));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doMobSpawning false",
                    "gamerule randomTickSpeed 0",
                    "weather clear",
                    "time set noon"
                }) {
            then(6, () -> bot.sendMessage("wg: console " + command));
        }
        then(10, () -> bot.performCommand("/pos1 210," + (Y - 1) + ",190"));
        then(10, () -> bot.performCommand("/pos2 228," + (Y + 10) + ",300"));
        then(10, () -> bot.performCommand("rg define inside"));
        then(80, () -> bot.setOp(false));
        int z = 194;
        for (String type : new String[] {"boat", "minecart", "pig", "armor_stand"}) {
            ride("outside " + type, type, OUTSIDE, z, "");
            ride("inside stranger " + type, type, INSIDE, z, "");
            z += 10;
        }
        ride("keep-enter boat", "boat", OUTSIDE, z, "enter");
        ride("keep-exit boat", "boat", OUTSIDE, z + 10, "exit");
        ride("keep-exit armor_stand", "armor_stand", OUTSIDE, z + 20, "exit");
        calls("calls minecart", OUTSIDE, z + 30);
        lectern("lectern outside", OUTSIDE, z + 40, "");
        lectern("lectern keep", OUTSIDE, z + 50, "book");
        lectern("lectern inside stranger", INSIDE, z + 40, "");
        then(10, () -> bot.setOp(true));
        then(10, () -> bot.performCommand("/pos1 262," + (Y - 1) + ",180"));
        then(10, () -> bot.performCommand("/pos2 272," + (Y + 10) + ",300"));
        then(10, () -> bot.performCommand("rg define noentry"));
        then(10, () -> bot.performCommand("rg flag noentry entry deny"));
        then(80, () -> bot.setOp(false));
        entry("entry cart", "minecart", 186);
        entry("entry boat", "boat", 198);
        then(1, () -> bot.sendMessage("wg: scenario done"));
        later(40, this::run);
    }

    @Override
    public boolean onCommand(
            org.bukkit.command.CommandSender sender,
            org.bukkit.command.Command command,
            String label,
            String[] args) {
        return true;
    }

    private void floor() {
        for (int x = 200; x <= 272; x++) {
            for (int z = 180; z <= 300; z++) {
                world.getBlockAt(x, Y - 1, z).setType(Material.OBSIDIAN);
                world.getBlockAt(x, Y, z).setType(Material.OBSIDIAN);
            }
        }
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
                getLogger().log(java.util.logging.Level.WARNING, "step", t);
            }
            later(ticksAfter, next);
        });
    }

    private Entity staged;

    private void stage(String type, int x, int z) {
        then(
                5,
                () -> {
                    bot.leaveVehicle();
                    if (staged != null) {
                        staged.remove();
                    }
                });
        then(5, () -> bot.teleport(new Location(world, 236.5, Y + 1, z + 0.5)));
        then(10, () -> bot.sendMessage("wg: walk 237.5 " + (z + 0.5) + " ridedone"));
        then(
                10,
                () -> {
                    staged =
                            world.spawnEntity(
                                    new Location(world, x + 0.5, Y + 1, z + 0.5),
                                    EntityType.valueOf(type.toUpperCase(java.util.Locale.ROOT)));
                });
        then(
                10,
                () -> {
                    bot.getInventory().clear();
                    bot.teleport(new Location(world, x - 1.5, Y + 1, z + 0.5, -90f, 30f));
                });
    }

    private void ride(String label, String type, int x, int z, String refused) {
        stage(type, x, z);
        then(
                20,
                () -> {
                    events.clear();
                    refuse = refused;
                    // A right click, as the client sends it: an armor stand takes no rider that
                    // way, and a pig only with a saddle.
                    if (type.equals("armor_stand") || type.equals("pig")) {
                        say(label + ": added=" + staged.addPassenger(bot));
                    } else {
                        bot.sendMessage("wg: attack " + staged.getEntityId() + " 0");
                    }
                });
        then(20, () -> report(label + " mounted"));
        // Sneaking is how a player gets off; the game does it on its next tick.
        then(10, () -> bot.setSneaking(true));
        then(10, () -> bot.setSneaking(false));
        then(
                10,
                () -> {
                    report(label + " sneaked");
                    refuse = "";
                });
    }

    /** Screens opened so far: the client's window ids count up from one. */
    private int windows;

    private void lectern(String label, int x, int z, String refused) {
        then(5, () -> bot.leaveVehicle());
        then(5, () -> bot.teleport(new Location(world, 236.5, Y + 1, z + 0.5)));
        then(10, () -> bot.sendMessage("wg: walk 237.5 " + (z + 0.5) + " ridedone"));
        then(
                10,
                () ->
                        bot.sendMessage(
                                "wg: console setblock "
                                        + x
                                        + " "
                                        + (Y + 1)
                                        + " "
                                        + z
                                        + " minecraft:lectern[has_book=true]{Book:{id:\"minecraft:writable_book\",count:1}}"));
        then(
                10,
                () -> {
                    bot.getInventory().clear();
                    bot.teleport(new Location(world, x - 1.5, Y + 1, z + 0.5, -90f, 30f));
                });
        then(
                20,
                () -> {
                    events.clear();
                    refuse = refused;
                    bot.sendMessage("wg: use " + x + " " + (Y + 1) + " " + z + " 4");
                });
        then(
                20,
                () -> {
                    // Server log only: the type is not part of what is compared here.
                    getLogger().info(label + " view=" + bot.getOpenInventory().getType());
                    // The take button is pressed for a stranger too: nothing but the refused right
                    // click
                    // keeps the book inside the region. A screen that did not open ignores it.
                    bot.sendMessage("wg: button " + (windows + 1) + " 3");
                    if (x != INSIDE) {
                        windows++;
                    }
                });
        then(
                20,
                () -> {
                    bot.closeInventory();
                    refuse = "";
                    say(
                            label
                                    + ": book="
                                    + bot.getInventory().contains(Material.WRITABLE_BOOK)
                                    + " block="
                                    + world.getBlockAt(x, Y + 1, z).getBlockData().getAsString()
                                    + " events="
                                    + events);
                });
    }

    /** A ride from x 252 towards the region that starts at x 262. */
    private void entry(String label, String type, int z) {
        then(
                5,
                () -> {
                    bot.leaveVehicle();
                    if (staged != null) {
                        staged.remove();
                    }
                });
        then(5, () -> bot.teleport(new Location(world, 236.5, Y + 1, z + 0.5)));
        then(10, () -> bot.sendMessage("wg: walk 237.5 " + (z + 0.5) + " ridedone"));
        then(
                10,
                () -> {
                    if (type.equals("minecart")) {
                        for (int x = 248; x <= 270; x++) {
                            world.getBlockAt(x, Y + 1, z).setType(Material.RAIL);
                        }
                    }
                    bot.teleport(new Location(world, 250.5, Y + 1, z + 0.5, -90f, 0f));
                });
        then(
                10,
                () -> {
                    staged =
                            world.spawnEntity(
                                    new Location(world, 252.5, Y + 1, z + 0.5),
                                    EntityType.valueOf(type.toUpperCase(java.util.Locale.ROOT)));
                });
        then(10, () -> say(label + ": added=" + staged.addPassenger(bot)));
        then(
                20,
                () -> {
                    vehicleMoved = false;
                    riderMoved = false;
                    if (type.equals("minecart")) {
                        staged.setVelocity(new org.bukkit.util.Vector(0.4, 0, 0));
                    } else {
                        bot.sendMessage(
                                "wg: drive 252.5 "
                                        + (Y + 1)
                                        + " "
                                        + (z + 0.5)
                                        + " 270.5 "
                                        + (z + 0.5));
                    }
                });
        then(120, () -> {});
        then(
                1,
                () ->
                        say(
                                label
                                        + ": outside="
                                        + (bot.getLocation().getX() < 262)
                                        + " vehicleOutside="
                                        + (staged.getLocation().getX() < 263)
                                        + " moved="
                                        + vehicleMoved
                                        + " playerMoved="
                                        + riderMoved));
    }

    private void calls(String label, int x, int z) {
        stage("minecart", x, z);
        then(
                20,
                () -> {
                    events.clear();
                    say(label + ": added=" + staged.addPassenger(bot));
                    report(label + " added");
                });
        then(
                10,
                () -> {
                    refuse = "exit";
                    say(label + ": left=" + bot.leaveVehicle());
                    report(label + " refused");
                });
        then(
                10,
                () -> {
                    refuse = "";
                    say(label + ": left=" + bot.leaveVehicle());
                    report(label + " left");
                });
    }

    private void report(String label) {
        say(
                label
                        + ": riding="
                        + name(bot.getVehicle())
                        + " passengers="
                        + staged.getPassengers().size()
                        + " events="
                        + events);
        events.clear();
    }
}
