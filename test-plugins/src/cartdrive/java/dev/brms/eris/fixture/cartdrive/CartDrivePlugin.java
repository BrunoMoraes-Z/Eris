// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.cartdrive;

import io.papermc.paper.tag.EntityTags;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.TreeSpecies;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Boat;
import org.bukkit.entity.ChestBoat;
import org.bukkit.entity.Egg;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.material.MaterialData;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

/**
 * Fixture (ADR-057 track 5): {@code /cartdrive} spawns each vanilla minecart, calls every member of
 * {@code Minecart} on it and prints each answer, or the class of what was thrown, one line a cart.
 * Everything about one cart happens in one tick, so its movement adds nothing.
 *
 * <p>ADR-062: the same for the boats, the thrown egg, the inventory of a container cart outside a
 * transfer and {@code Entity#leaveVehicle}.
 */
@SuppressWarnings({"deprecation", "removal"}) // the legacy display calls plugins still make
public final class CartDrivePlugin extends JavaPlugin {

    private static final List<EntityType> CARTS =
            List.of(
                    EntityType.MINECART,
                    EntityType.CHEST_MINECART,
                    EntityType.FURNACE_MINECART,
                    EntityType.TNT_MINECART,
                    EntityType.HOPPER_MINECART,
                    EntityType.SPAWNER_MINECART,
                    EntityType.COMMAND_BLOCK_MINECART);

    /** The answers about the cart in progress. */
    private final List<String> answers = new ArrayList<>();

    @Override
    public void onEnable() {
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("carts: " + text);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        World world = getServer().getWorlds().get(0);
        Location at = world.getSpawnLocation().add(0.5, 40, 0.5);
        for (EntityType type : CARTS) {
            Entity spawned = world.spawnEntity(at, type);
            drive(spawned);
            spawned.remove();
            flush(type.name());
        }
        report(
                "cart",
                () -> {
                    Minecart cart = world.spawn(at, Minecart.class);
                    String answer = cart.getType() + " " + cart.getMinecartMaterial();
                    cart.remove();
                    return answer;
                });
        flush("by-class");
        for (EntityType type : List.of(EntityType.BOAT, EntityType.CHEST_BOAT)) {
            report("spawn", () -> boat(world.spawnEntity(at, type)));
            flush(type.name());
        }
        report("spawn", () -> egg(world.spawnEntity(at, EntityType.EGG)));
        flush("egg");
        for (EntityType type : List.of(EntityType.CHEST_MINECART, EntityType.HOPPER_MINECART)) {
            report(type.name(), () -> inventory(world.spawnEntity(at, type)));
        }
        flush("cart-inventory");
        report("spawn", () -> leave(world, at));
        flush("leave");
        say("done yes");
        return true;
    }

    private String boat(Entity entity) {
        answers.add(
                "shape boat="
                        + (entity instanceof Boat)
                        + " chest="
                        + (entity instanceof ChestBoat)
                        + " vehicle="
                        + (entity instanceof Vehicle)
                        + " holder="
                        + (entity instanceof InventoryHolder));
        Boat boat = (Boat) entity;
        report("type", boat::getBoatType);
        report("wood", boat::getWoodType);
        report("material", boat::getBoatMaterial);
        report("status", boat::getStatus);
        settings("unset", boat);
        attempt("setMaxSpeed", () -> boat.setMaxSpeed(0.8));
        attempt("setMaxSpeed-negative", () -> boat.setMaxSpeed(-1));
        attempt("setOccupied", () -> boat.setOccupiedDeceleration(0.3));
        attempt("setOccupied-negative", () -> boat.setOccupiedDeceleration(-3));
        attempt("setUnoccupied", () -> boat.setUnoccupiedDeceleration(-5));
        attempt("setWorkOnLand", () -> boat.setWorkOnLand(true));
        settings("set", boat);
        for (Boat.Type type : Boat.Type.values()) {
            report(
                    "as " + type,
                    () -> {
                        boat.setBoatType(type);
                        return boat.getBoatType()
                                + " "
                                + boat.getWoodType()
                                + " "
                                + boat.getBoatMaterial();
                    });
        }
        for (TreeSpecies species : TreeSpecies.values()) {
            report(
                    "wood " + species,
                    () -> {
                        boat.setWoodType(species);
                        return boat.getBoatType();
                    });
        }
        if (boat instanceof ChestBoat chest) {
            report("inventory", () -> inventory(chest));
            report("lootTable", chest::hasLootTable);
            report("entity", () -> chest.getEntity().equals(chest));
        }
        boat.remove();
        return "done";
    }

    private void settings(String row, Boat boat) {
        report(row + " maxSpeed", boat::getMaxSpeed);
        report(row + " occupied", boat::getOccupiedDeceleration);
        report(row + " unoccupied", boat::getUnoccupiedDeceleration);
        report(row + " land", boat::getWorkOnLand);
    }

    private String inventory(Entity entity) {
        Inventory inventory = ((InventoryHolder) entity).getInventory();
        inventory.setItem(2, new ItemStack(Material.DIAMOND, 3));
        String answer =
                inventory.getSize()
                        + " "
                        + inventory.getType()
                        + " "
                        + inventory.getItem(2).getType()
                        + "x"
                        + inventory.getItem(2).getAmount()
                        + " holder="
                        + entity.equals(inventory.getHolder())
                        + " same="
                        + inventory.equals(((InventoryHolder) entity).getInventory());
        inventory.clear();
        if (!(entity instanceof ChestBoat)) {
            entity.remove();
        }
        return answer;
    }

    private String egg(Entity entity) {
        Egg egg = (Egg) entity;
        String answer = egg.getItem().getType() + "x" + egg.getItem().getAmount();
        egg.remove();
        return answer;
    }

    private String leave(World world, Location at) {
        Entity boat = world.spawnEntity(at, EntityType.BOAT);
        Entity pig = world.spawnEntity(at, EntityType.PIG);
        answers.add("alone=" + pig.leaveVehicle());
        answers.add("mounted=" + boat.addPassenger(pig));
        answers.add("left=" + pig.leaveVehicle());
        answers.add("inside=" + pig.isInsideVehicle());
        answers.add("passengers=" + boat.getPassengers().size());
        pig.remove();
        boat.remove();
        return "done";
    }

    private void flush(String name) {
        say(name + ": " + String.join("; ", answers) + ";");
        answers.clear();
    }

    private void drive(Entity entity) {
        answers.add(
                "shape minecart="
                        + (entity instanceof Minecart)
                        + " vehicle="
                        + (entity instanceof Vehicle)
                        + " storage="
                        + (entity instanceof StorageMinecart)
                        + " hopper="
                        + (entity instanceof HopperMinecart)
                        + " explosive="
                        + (entity instanceof ExplosiveMinecart)
                        + " tagged="
                        + EntityTags.MINECARTS.isTagged(entity.getType()));
        if (!(entity instanceof Minecart cart)) {
            return;
        }
        report("material", cart::getMinecartMaterial);
        read("unset", cart);

        attempt("setDamage", () -> cart.setDamage(12.5));
        attempt("setMaxSpeed", () -> cart.setMaxSpeed(0.8));
        attempt("setMaxSpeed-negative", () -> cart.setMaxSpeed(-1));
        attempt("setSlowWhenEmpty", () -> cart.setSlowWhenEmpty(false));
        attempt("setFlying", () -> cart.setFlyingVelocityMod(new Vector(0.5, 0.6, 0.7)));
        attempt("setDerailed", () -> cart.setDerailedVelocityMod(new Vector(0.1, 0.2, 0.3)));
        attempt(
                "setDisplayBlockData",
                () -> cart.setDisplayBlockData(getServer().createBlockData(Material.STONE)));
        attempt("setOffset", () -> cart.setDisplayBlockOffset(9));
        attempt("setVelocity", () -> cart.setVelocity(new Vector(0.0, 0.25, 0.0)));
        read("set", cart);

        attempt("clearData", () -> cart.setDisplayBlockData(null));
        display("cleared-data", cart);
        attempt("setDisplayBlock", () -> cart.setDisplayBlock(new MaterialData(Material.DIRT)));
        display("legacy-set", cart);
        attempt("clearBlock", () -> cart.setDisplayBlock(null));
        display("cleared-block", cart);
    }

    private void read(String row, Minecart cart) {
        report(row + " damage", cart::getDamage);
        report(row + " maxSpeed", cart::getMaxSpeed);
        report(row + " slow", cart::isSlowWhenEmpty);
        report(row + " flying", cart::getFlyingVelocityMod);
        report(row + " derailed", cart::getDerailedVelocityMod);
        report(row + " velocity", cart::getVelocity);
        display(row, cart);
    }

    private void display(String row, Minecart cart) {
        report(row + " data", () -> cart.getDisplayBlockData().getAsString());
        // Paper names the legacy material here (LEGACY_MOB_SPAWNER for the spawner), so the name
        // is compared only for the blocks both call the same; for any other, that it answers.
        report(
                row + " block",
                () -> {
                    String legacy = cart.getDisplayBlock().getItemType().name();
                    Material shown = cart.getDisplayBlockData().getMaterial();
                    return shown == Material.STONE || shown == Material.DIRT
                            ? legacy.replace("LEGACY_", "")
                            : "answered";
                });
        report(row + " offset", cart::getDisplayBlockOffset);
    }

    private void report(String row, Supplier<?> read) {
        try {
            answers.add(row + "=" + read.get());
        } catch (RuntimeException e) {
            answers.add(row + " threw " + e.getClass().getSimpleName());
        }
    }

    private void attempt(String row, Runnable write) {
        report(
                row,
                () -> {
                    write.run();
                    return "ok";
                });
    }
}
