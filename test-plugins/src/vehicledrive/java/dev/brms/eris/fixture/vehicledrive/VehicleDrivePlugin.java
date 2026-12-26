// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.vehicledrive;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-062): when {@code ErisBot} joins it stages boats and minecarts on a floor in the sky
 * and reports what is left of each, with the vehicle events seen. It calls no event: the hits and
 * shots are real packets of the client, asked of the harness through chat cues, and the blast is
 * primed TNT. Vehicles in the column {@code keep} have only their destruction refused, by this
 * plugin. The scenario is read from {@code plugins/VehicleDrive/scenario.txt}: {@code worldguard}
 * or {@code griefprevention}.
 */
public final class VehicleDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    /** The column of cases inside the protected area, outside it, and with a refused destroy. */
    private static final int INSIDE = 220;

    private static final int OUTSIDE = 248;
    private static final int KEEP = 264;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();

    /** Where the bot goes as soon as the vehicle of the case is hit; null otherwise. */
    private Location retreat;

    /** Whether the damage of the case is the same on every run: a sword's is, a blast's is not. */
    private boolean steadyAmount;
    private Player bot;
    private World world;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("vehicle: " + text);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void keep(VehicleDestroyEvent event) {
        if (event.getVehicle().getLocation().getX() >= KEEP - 6) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void damaged(VehicleDamageEvent event) {
        record(
                "damage",
                event.getVehicle(),
                event.getAttacker(),
                (steadyAmount
                                ? " amount="
                                        + String.format(Locale.ROOT, "%.1f", event.getDamage())
                                : "")
                        + " cancelled="
                        + event.isCancelled());
        // Before what drops can reach the bot.
        Location to = retreat;
        if (to != null) {
            retreat = null;
            later(1, () -> bot.teleport(to));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void destroyed(VehicleDestroyEvent event) {
        record(
                "destroy",
                event.getVehicle(),
                event.getAttacker(),
                " cancelled=" + event.isCancelled());
        // What a refused hit leaves: just below the point where the vehicle breaks.
        if (event.getVehicle() instanceof Minecart cart) {
            later(
                    1,
                    () -> {
                        if (cart.isValid()) {
                            events.add("a tick later damage=" + cart.getDamage());
                        }
                    });
        }
    }

    private void record(String what, Vehicle vehicle, Entity attacker, String rest) {
        events.add(
                what
                        + " "
                        + vehicle.getType().getKey().getKey()
                        + " by="
                        + (attacker == null ? "none" : attacker.getType().getKey().getKey())
                        + rest);
    }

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
                    floor();
                    bot.teleport(new Location(world, 236.5, Y + 1, 186.5));
                    bot.setOp(true);
                });
        // One real step of the client, so that the chunks around the stages count as loaded.
        then(40, () -> bot.sendMessage("wg: walk 237.5 186.5 vehicledone"));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doWeatherCycle false",
                    "gamerule doDaylightCycle false",
                    "gamerule doMobSpawning false",
                    "gamerule randomTickSpeed 0",
                    "weather clear",
                    "time set noon",
                    "difficulty normal"
                }) {
            console(command);
        }
        if (scenario.equals("worldguard")) {
            worldGuard();
        } else {
            griefPrevention();
        }
        stranger();
        if (scenario.equals("worldguard")) {
            member();
        }
        then(1, () -> bot.sendMessage("wg: scenario done"));
        // Not from inside the join event: the stage starts once the player is settled.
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

    // ---- the step queue -----------------------------------------------------------------------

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

    private void console(String command) {
        then(6, () -> bot.sendMessage("wg: console " + command));
    }

    private void command(String line) {
        then(10, () -> bot.performCommand(line));
    }

    // ---- protection -----------------------------------------------------------------------------

    private void floor() {
        for (int x = 200; x <= 272; x++) {
            for (int z = 180; z <= 300; z++) {
                world.getBlockAt(x, Y - 1, z).setType(Material.OBSIDIAN);
                world.getBlockAt(x, Y, z).setType(Material.OBSIDIAN);
            }
        }
    }

    private void worldGuard() {
        command("/pos1 210," + (Y - 1) + ",190");
        command("/pos2 228," + (Y + 10) + ",300");
        command("rg define inside");
        // WorldGuard caches the bypass permission of an operator for a moment.
        then(80, () -> bot.setOp(false));
    }

    private void griefPrevention() {
        command("adminclaims");
        then(5, () -> bot.getInventory().setItemInMainHand(new ItemStack(Material.GOLDEN_SHOVEL)));
        corner(210, 190);
        corner(228, 300);
        command("basicclaims");
        then(80, () -> bot.setOp(false));
    }

    private void corner(int x, int z) {
        then(20, () -> bot.teleport(new Location(world, x - 1.5, Y + 1, z + 0.5, -90f, 30f)));
        then(20, () -> bot.sendMessage("wg: use " + x + " " + Y + " " + z + " 1"));
    }

    // ---- cases ----------------------------------------------------------------------------------

    private enum Kind {
        HIT,
        CREATIVE,
        SHOOT,
        BLAST
    }

    private void stranger() {
        String[] names = {
            "boat", "chest_boat", "minecart", "chest_minecart", "hopper_minecart",
            "tnt_minecart", "ridden boat"
        };
        int z = 194;
        for (String name : names) {
            vehicle("inside stranger " + name, name, INSIDE, z, Kind.HIT);
            vehicle("outside " + name, name, OUTSIDE, z, Kind.HIT);
            vehicle("keep " + name, name, KEEP, z, Kind.HIT);
            z += 10;
        }
        vehicle("keep creative chest_boat", "chest_boat", KEEP, z, Kind.CREATIVE);
        vehicle("inside stranger creative chest_boat", "chest_boat", INSIDE, z, Kind.CREATIVE);
        z += 10;
        vehicle("keep shot chest_boat", "chest_boat", KEEP, z, Kind.SHOOT);
        vehicle("inside stranger shot chest_boat", "chest_boat", INSIDE, z, Kind.SHOOT);
        z += 10;
        vehicle("keep blast chest_minecart", "chest_minecart", KEEP, z, Kind.BLAST);
        vehicle("inside stranger blast chest_minecart", "chest_minecart", INSIDE, z, Kind.BLAST);
    }

    private void member() {
        then(
                10,
                () -> {
                    bot.setOp(true);
                    bot.performCommand("rg addmember -w world inside uuid:" + bot.getUniqueId());
                });
        then(80, () -> bot.setOp(false));
        int z = 194;
        for (String name : new String[] {"boat", "chest_boat", "chest_minecart"}) {
            vehicle("inside member " + name, name, INSIDE, z, Kind.HIT);
            z += 10;
        }
    }

    private void vehicle(String label, String name, int x, int z, Kind kind) {
        boolean ridden = name.startsWith("ridden ");
        String type = ridden ? name.substring("ridden ".length()) : name;
        then(
                5,
                () -> {
                    for (Entity old : near(x, z)) {
                        // A removed container would drop what an earlier case left in it.
                        if (old instanceof InventoryHolder holder) {
                            holder.getInventory().clear();
                        }
                        old.remove();
                    }
                });
        then(
                10,
                () -> {
                    Location at = new Location(world, x + 0.5, Y + 1, z + 0.5);
                    Entity spawned = world.spawnEntity(at, type(type));
                    if (spawned instanceof InventoryHolder holder) {
                        holder.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 5));
                    }
                    if (ridden) {
                        spawned.addPassenger(world.spawnEntity(at, EntityType.ARMOR_STAND));
                    }
                });
        then(
                10,
                () -> {
                    bot.getInventory().clear();
                    bot.setGameMode(kind == Kind.CREATIVE ? GameMode.CREATIVE : GameMode.SURVIVAL);
                    float pitch = 30f;
                    double away = 2.5;
                    if (kind == Kind.SHOOT) {
                        bot.getInventory().setItemInMainHand(new ItemStack(Material.BOW));
                        bot.getInventory().setItem(9, new ItemStack(Material.ARROW, 4));
                        pitch = 14f;
                        away = 4;
                    } else if (kind == Kind.HIT) {
                        bot.getInventory()
                                .setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
                    }
                    bot.teleport(
                            new Location(world, x + 0.5 - away, Y + 1, z + 0.5, -90f, pitch));
                    events.clear();
                    steadyAmount = kind == Kind.HIT || kind == Kind.CREATIVE;
                    retreat = new Location(world, 236.5, Y + 1, z + 0.5);
                });
        then(
                30,
                () -> {
                    Entity target = target(x, z, type);
                    if (target == null) {
                        say(label + ": no target");
                    } else if (kind == Kind.SHOOT) {
                        bot.sendMessage("wg: shoot -90 14");
                    } else if (kind == Kind.BLAST) {
                        world.spawnEntity(
                                new Location(world, x + 2.0, Y + 1, z + 0.5), EntityType.TNT);
                        // Out of the blast before it goes off.
                        bot.teleport(retreat);
                        retreat = null;
                    } else {
                        bot.sendMessage("wg: attack " + target.getEntityId() + " 1");
                    }
                });
        // Longer than the fuse of primed TNT.
        then(kind == Kind.BLAST ? 150 : 60, () -> {});
        park(z);
        then(
                2,
                () -> {
                    bot.setGameMode(GameMode.SURVIVAL);
                    retreat = null;
                    report(label, x, z);
                });
    }

    private static EntityType type(String name) {
        return EntityType.valueOf(name.toUpperCase(Locale.ROOT));
    }

    /**
     * Out of pickup and blast range but beside the case: the harness simulates four chunks. The step
     * after the teleport is a real movement packet, without which a headless client leaves the
     * server's idea of which chunks to tick behind.
     */
    private void park(int z) {
        then(20, () -> bot.teleport(new Location(world, 236.5, Y + 1, z + 0.5)));
        then(20, () -> bot.sendMessage("wg: walk 237.5 " + (z + 0.5) + " vehicledone"));
    }

    // ---- observation ----------------------------------------------------------------------------

    private List<Entity> near(int x, int z) {
        List<Entity> found = new ArrayList<>();
        for (Entity entity : world.getEntities()) {
            if (entity.equals(bot)) {
                continue;
            }
            Location at = entity.getLocation();
            // The height too: chests of a mineshaft far below drop their own loot.
            if (Math.abs(at.getX() - x - 0.5) < 6
                    && Math.abs(at.getY() - Y) < 8
                    && Math.abs(at.getZ() - z - 0.5) < 4.5) {
                found.add(entity);
            }
        }
        return found;
    }

    private Entity target(int x, int z, String type) {
        for (Entity entity : near(x, z)) {
            if (entity.getType() == type(type)) {
                return entity;
            }
        }
        return null;
    }

    private void report(String label, int x, int z) {
        List<String> left = new ArrayList<>();
        // What fell, whether still on the ground or already picked up by the bot.
        Map<Material, Integer> drops = new TreeMap<>();
        for (ItemStack stack : bot.getInventory().getContents()) {
            if (stack != null
                    && stack.getType() != Material.AIR
                    && stack.getType() != Material.DIAMOND_SWORD
                    && stack.getType() != Material.BOW
                    && stack.getType() != Material.ARROW) {
                drops.merge(stack.getType(), stack.getAmount(), Integer::sum);
            }
        }
        for (Entity entity : near(x, z)) {
            if (entity instanceof Item item) {
                ItemStack stack = item.getItemStack();
                drops.merge(stack.getType(), stack.getAmount(), Integer::sum);
            } else if (entity instanceof Vehicle vehicle
                    && entity.getType() != EntityType.ARMOR_STAND) {
                StringBuilder text =
                        new StringBuilder(entity.getType().getKey().getKey())
                                .append(" riders=")
                                .append(entity.getPassengers().size());
                if (vehicle instanceof InventoryHolder holder) {
                    ItemStack held = holder.getInventory().getItem(0);
                    text.append(" holds=").append(held == null ? "nothing" : name(held));
                }
                if (vehicle instanceof Minecart cart) {
                    text.append(" damage=").append(cart.getDamage());
                }
                left.add(text.toString());
            }
        }
        left.sort(null);
        say(label + ": left=" + left + " drops=" + drops + " events=" + events);
    }

    private static String name(ItemStack stack) {
        return stack.getType().name().toLowerCase(Locale.ROOT) + "x" + stack.getAmount();
    }
}
