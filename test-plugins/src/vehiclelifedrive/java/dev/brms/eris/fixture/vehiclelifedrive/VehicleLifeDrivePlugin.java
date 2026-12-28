// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.vehiclelifedrive;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Dispenser;
import org.bukkit.block.data.Directional;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.vehicle.VehicleBlockCollisionEvent;
import org.bukkit.event.vehicle.VehicleCreateEvent;
import org.bukkit.event.vehicle.VehicleEntityCollisionEvent;
import org.bukkit.event.vehicle.VehicleUpdateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

/** Reports what the vehicle events of ADR-070 do, on Paper and on Eris. */
public final class VehicleLifeDrivePlugin extends JavaPlugin implements Listener {

    private static final int Y = 200;

    private final List<String> seen = new ArrayList<>();
    private boolean refuseCreate;
    private boolean refuseContact;
    private int updates;
    private boolean boarding;
    private boolean boardingAsked;
    private String wall;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String line) {
        getLogger().info("veh: " + line);
    }

    @EventHandler
    public void onCreate(VehicleCreateEvent event) {
        seen.add("create:" + event.getVehicle().getType());
        if (refuseCreate) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onSpawn(EntitySpawnEvent event) {
        EntityType type = event.getEntityType();
        if (type == EntityType.PIG || type == EntityType.MINECART || type == EntityType.BOAT) {
            seen.add(event.getClass().getSimpleName() + ":" + type);
        }
    }

    @EventHandler
    public void onUpdate(VehicleUpdateEvent event) {
        if (event.getVehicle().getScoreboardTags().contains("watched")) {
            updates++;
        }
    }

    @EventHandler
    public void onContact(VehicleEntityCollisionEvent event) {
        if (boarding && event.getEntity().getType() == EntityType.PIG) {
            boardingAsked = true;
            if (refuseContact) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onWall(VehicleBlockCollisionEvent event) {
        Vehicle vehicle = event.getVehicle();
        if (wall == null && vehicle.getScoreboardTags().contains("watched")) {
            wall =
                    event.getBlock().getType()
                            + " x="
                            + event.getBlock().getX()
                            + " forward="
                            + (event.getVelocity().getX() > 0);
        }
    }

    private World world() {
        return Bukkit.getWorlds().get(0);
    }

    private void set(int x, int y, int z, Material material) {
        world().getBlockAt(x, y, z).setType(material, false);
    }

    private Entity spawn(int x, int z, EntityType type) {
        return world().spawnEntity(new org.bukkit.Location(world(), x + 0.5, Y, z + 0.5), type);
    }

    private void clear() {
        for (Entity entity : world().getEntities()) {
            if (entity.getLocation().getY() > Y - 10) {
                entity.remove();
            }
        }
    }

    private void later(int ticks, Runnable task) {
        Bukkit.getScheduler().runTaskLater(this, task, ticks);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName()) {
            case "vehfloor" -> floor();
            case "vehspawn" -> spawns();
            case "vehdispense" -> dispense(args[0]);
            case "vehupdate" -> update();
            case "vehboard" -> board(args[0].equals("refused"));
            case "vehwall" -> wall();
            default -> {
                return false;
            }
        }
        return true;
    }

    private void floor() {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                set(x, Y - 1, z, Material.STONE);
                for (int y = Y; y < Y + 3; y++) {
                    set(x, y, z, Material.AIR);
                }
            }
        }
        // A server without players stops ticking entities outside forced chunks.
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "minecraft:forceload add 0 0");
        // The forced chunk takes a while to tick its entities and blocks on either server.
        later(100, () -> say("floor"));
    }

    private void spawns() {
        for (EntityType type : List.of(EntityType.MINECART, EntityType.BOAT, EntityType.PIG)) {
            for (boolean refuse : new boolean[] {false, true}) {
                seen.clear();
                refuseCreate = refuse;
                Entity entity = spawn(3, 3, type);
                refuseCreate = false;
                say(
                        "spawn "
                                + type
                                + " refuse="
                                + refuse
                                + " valid="
                                + entity.isValid()
                                + " events="
                                + seen);
                entity.remove();
            }
        }
    }

    private void dispense(String name) {
        Material item = Material.valueOf(name);
        set(5, Y, 8, Material.DISPENSER);
        var data = (Directional) world().getBlockAt(5, Y, 8).getBlockData();
        data.setFacing(BlockFace.EAST);
        world().getBlockAt(5, Y, 8).setBlockData(data, false);
        if (item == Material.MINECART) {
            set(6, Y, 8, Material.RAIL);
        } else {
            set(6, Y - 1, 8, Material.WATER);
        }
        var dispenser = (Dispenser) world().getBlockAt(5, Y, 8).getState();
        dispenser.getInventory().clear();
        dispenser.getInventory().setItem(0, new ItemStack(item, 1));
        dispenser.getInventory().setItem(1, new ItemStack(item, 1));
        dispenser.getInventory().setItem(2, new ItemStack(item, 1));
        say(
                "dispenser "
                        + name
                        + " front="
                        + world().getBlockAt(6, Y, 8).getType()
                        + " below="
                        + world().getBlockAt(6, Y - 1, 8).getType()
                        + " loaded="
                        + count(dispenser));
        seen.clear();
        refuseCreate = true;
        world().getBlockAt(4, Y, 8).setType(Material.REDSTONE_BLOCK, true);
        later(
                15,
                () -> {
                    refuseCreate = false;
                    var now = (Dispenser) world().getBlockAt(5, Y, 8).getState();
                    int left = count(now);
                    long items =
                            world().getEntities().stream()
                                    .filter(e ->
                                            e.getType() == EntityType.ITEM && e.getY() > Y - 10)
                                    .count();
                    long there =
                            world().getEntities().stream()
                                    .filter(e -> e instanceof Vehicle && e.getY() > Y - 10)
                                    .count();
                    say(
                            "dispense "
                                    + name
                                    + " left="
                                    + left
                                    + " vehicles="
                                    + there
                                    + " items="
                                    + items
                                    + " asked="
                                    + !seen.isEmpty());
                    set(4, Y, 8, Material.AIR);
                    set(5, Y, 8, Material.AIR);
                    set(6, Y, 8, Material.AIR);
                    set(6, Y - 1, 8, Material.STONE);
                });
    }

    private static int count(Dispenser dispenser) {
        int count = 0;
        for (ItemStack stack : dispenser.getInventory().getContents()) {
            count += stack == null ? 0 : stack.getAmount();
        }
        return count;
    }

    private void update() {
        clear();
        Entity cart = spawn(3, 3, EntityType.MINECART);
        cart.addScoreboardTag("watched");
        updates = 0;
        later(
                10,
                () -> {
                    say(
                            "update heard="
                                    + (updates > 0)
                                    + " every="
                                    + (updates >= 8 && updates <= 11));
                    cart.remove();
                });
    }

    /**
     * The pig starts inside the cart's box: a cart that only approaches a pig is stopped by it, and
     * there Paper asks from its movement collision test, which Eris does not hook (ADR-070).
     */
    private void board(boolean refused) {
        clear();
        refuseContact = refused;
        boardingAsked = false;
        Entity cart = spawn(6, 12, EntityType.MINECART);
        List<Entity> pigs = new ArrayList<>();
        later(
                2,
                () -> {
                    boarding = true;
                    Entity pig = spawn(6, 12, EntityType.PIG);
                    ((org.bukkit.entity.Pig) pig).setAI(false);
                    pigs.add(pig);
                    cart.setVelocity(new Vector(0.4, 0, 0));
                });
        later(
                12,
                () -> {
                    boarding = false;
                    Entity pig = pigs.get(0);
                    say(
                            "board refused="
                                    + refused
                                    + " asked="
                                    + boardingAsked
                                    + " riding="
                                    + (pig.getVehicle() != null));
                    pig.remove();
                    cart.remove();
                });
    }

    private void wall() {
        clear();
        for (int z = 2; z <= 6; z++) {
            set(10, Y, z, Material.OBSIDIAN);
        }
        Entity boat = spawn(7, 4, EntityType.BOAT);
        boat.addScoreboardTag("watched");
        wall = null;
        later(2, () -> boat.setVelocity(new Vector(1.5, 0, 0)));
        later(
                20,
                () -> {
                    say("wall " + wall);
                    boat.remove();
                });
    }
}
