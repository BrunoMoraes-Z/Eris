// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.cartdrive;

import io.papermc.paper.tag.EntityTags;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.material.MaterialData;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

/**
 * Fixture (ADR-057 track 5): {@code /cartdrive} spawns each vanilla minecart, calls every member of
 * {@code Minecart} on it and prints each answer, or the class of what was thrown, one line a cart.
 * Everything about one cart happens in one tick, so its movement adds nothing.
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
        say("done yes");
        return true;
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
