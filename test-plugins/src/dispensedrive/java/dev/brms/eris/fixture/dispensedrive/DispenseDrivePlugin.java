// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.dispensedrive;

import io.papermc.paper.event.block.BlockBreakBlockEvent;
import io.papermc.paper.event.block.BlockFailedDispenseEvent;
import io.papermc.paper.event.block.BlockPreDispenseEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.TreeSet;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Container;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Pig;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseArmorEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.VaultDisplayItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 track I5): when {@code ErisBot} joins, redstone triggers dispensers and
 * droppers, a piston and water break blocks and a vault shows items; the plugin records the events
 * and what is left in the machine, in the world and on the target. It calls no event.
 */
public final class DispenseDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    private final Collection<String> seen = new TreeSet<>();
    private final Deque<Runnable> steps = new ArrayDeque<>();
    private final Deque<Integer> waits = new ArrayDeque<>();

    private World world;
    private int x;
    private int z;
    private String answer = "";

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("dispense: " + text);
    }

    @EventHandler
    public void on(BlockPreDispenseEvent event) {
        seen.add(
                "pre "
                        + event.getItemStack().getType()
                        + "x"
                        + event.getItemStack().getAmount()
                        + " slot="
                        + event.getSlot());
        if (answer.equals("pre")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(BlockFailedDispenseEvent event) {
        seen.add("failed effect=" + event.shouldPlayEffect());
        if (answer.equals("silent")) {
            event.shouldPlayEffect(false);
        }
    }

    @EventHandler
    public void on(BlockDispenseEvent event) {
        String target =
                event instanceof BlockDispenseArmorEvent armor
                        ? " target=" + armor.getTargetEntity().getType()
                        : "";
        seen.add(
                event.getClass().getSimpleName()
                        + " "
                        + event.getItem().getType()
                        + "x"
                        + event.getItem().getAmount()
                        + target);
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        } else if (answer.equals("edit")) {
            event.setItem(new ItemStack(Material.DIAMOND_CHESTPLATE));
        }
    }

    @EventHandler
    public void on(BlockBreakBlockEvent event) {
        seen.add(
                "broke "
                        + (event.getBlock().getX() - x)
                        + " source="
                        + (event.getSource().getX() - x)
                        + " drops="
                        + describe(event.getDrops())
                        + " exp="
                        + event.getExpToDrop());
        if (answer.equals("drops")) {
            event.getDrops().clear();
            event.getDrops().add(new ItemStack(Material.DIAMOND, 3));
            event.setExpToDrop(5);
        }
    }

    @EventHandler
    public void on(VaultDisplayItemEvent event) {
        seen.add("vault display");
    }

    private static String describe(List<ItemStack> items) {
        List<String> out = new ArrayList<>();
        for (ItemStack item : items) {
            out.add(item.getType() + "x" + item.getAmount());
        }
        return out.toString();
    }

    private void then(int ticks, Runnable step) {
        waits.add(ticks);
        steps.add(step);
    }

    private void run() {
        Runnable step = steps.poll();
        if (step == null) {
            return;
        }
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            step.run();
                            run();
                        },
                        waits.poll());
    }

    private Block at(int dx, int dy, int dz) {
        return world.getBlockAt(x + dx, Y + 1 + dy, z + dz);
    }

    /** Only what is by the machines: the world around spawns entities of its own. */
    private Collection<Entity> nearby() {
        return world.getNearbyEntities(at(2, 0, 0).getLocation(), 6, 4, 4);
    }

    /** An empty floor, without what the case before left. */
    private void reset() {
        answer = "";
        for (int dx = -2; dx <= 6; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy <= 1; dy++) {
                    Block block = at(dx, dy, dz);
                    if (block.getState() instanceof Container container) {
                        container.getInventory().clear();
                    }
                    block.setType(Material.AIR, false);
                }
                at(dx, -1, dz).setType(Material.STONE, false);
            }
        }
        for (Entity entity : nearby()) {
            if (!(entity instanceof org.bukkit.entity.Player)) {
                entity.remove();
            }
        }
        seen.clear();
    }

    private String left() {
        List<String> items = new ArrayList<>();
        int orbs = 0;
        List<String> worn = new ArrayList<>();
        for (Entity entity : nearby()) {
            if (entity instanceof Item item) {
                items.add(item.getItemStack().getType() + "x" + item.getItemStack().getAmount());
            } else if (entity instanceof ExperienceOrb) {
                // Only whether there are any: the game splits and merges orbs at random.
                orbs++;
            } else if (entity instanceof ArmorStand stand) {
                worn.add("chest=" + stand.getEquipment().getChestplate().getType());
            } else if (entity instanceof Pig pig) {
                worn.add("saddle=" + pig.hasSaddle());
            }
        }
        items.sort(null);
        worn.sort(null);
        List<String> held = new ArrayList<>();
        if (at(0, 0, 0).getState() instanceof Container container) {
            for (ItemStack item : container.getInventory().getContents()) {
                if (item != null) {
                    held.add(item.getType() + "x" + item.getAmount());
                }
            }
        }
        return "held="
                + held
                + " lying="
                + items
                + " worn="
                + worn
                + " orbs="
                + (orbs > 0 ? "some" : "none");
    }

    private void report(String label, int after) {
        then(
                after,
                () -> {
                    say(label + ": " + left() + " events=" + seen);
                    seen.clear();
                });
    }

    private void machine(Material type, ItemStack item) {
        Block block = at(0, 0, 0);
        block.setType(type, false);
        Directional data = (Directional) block.getBlockData();
        data.setFacing(BlockFace.EAST);
        block.setBlockData(data, false);
        if (item != null) {
            ((Container) block.getState()).getInventory().setItem(0, item);
        }
    }

    private void dispense(
            String label, Material type, ItemStack item, EntityType target, String refused) {
        then(
                2,
                () -> {
                    reset();
                    answer = refused;
                    machine(type, item);
                    if (target != null) {
                        Location front = at(1, 0, 0).getLocation().add(0.5, 0, 0.5);
                        Entity entity = world.spawnEntity(front, target);
                        if (entity instanceof org.bukkit.entity.LivingEntity living) {
                            living.setAI(false);
                        }
                    }
                    at(-1, 0, 0).setType(Material.REDSTONE_BLOCK);
                });
        report(label, 12);
    }

    private void piston(String label, String refused) {
        then(
                2,
                () -> {
                    reset();
                    answer = refused;
                    Block piston = at(0, 0, 0);
                    piston.setType(Material.PISTON, false);
                    Directional data = (Directional) piston.getBlockData();
                    data.setFacing(BlockFace.EAST);
                    piston.setBlockData(data, false);
                    at(1, 0, 0).setType(Material.PUMPKIN, false);
                    at(-1, 0, 0).setType(Material.REDSTONE_BLOCK);
                });
        report(label, 12);
    }

    private void water(String label, String refused) {
        then(
                2,
                () -> {
                    reset();
                    answer = refused;
                    for (int dx = -1; dx <= 2; dx++) {
                        at(dx, 0, -1).setType(Material.STONE, false);
                        at(dx, 0, 1).setType(Material.STONE, false);
                    }
                    at(-1, 0, 0).setType(Material.STONE, false);
                    at(2, 0, 0).setType(Material.STONE, false);
                    at(1, -1, 0).setType(Material.DIRT, false);
                    at(1, 0, 0).setType(Material.DANDELION, false);
                    // With physics: that is what starts the flow on both servers.
                    at(0, 0, 0).setType(Material.WATER);
                });
        report(label, 20);
    }

    private static Player bot() {
        return Bukkit.getPlayerExact(BOT);
    }

    private void script() {
        ItemStack cobble = new ItemStack(Material.COBBLESTONE, 5);
        ItemStack chest = new ItemStack(Material.IRON_CHESTPLATE);
        // Orbs drift to a player and are picked up, which made their count differ between runs.
        then(1, () -> bot().setGameMode(GameMode.SPECTATOR));
        for (Material type : new Material[] {Material.DISPENSER, Material.DROPPER}) {
            String name = type.name().toLowerCase(java.util.Locale.ROOT);
            dispense(name + " none", type, cobble, null, "");
            dispense(name + " pre", type, cobble, null, "pre");
            dispense(name + " cancel", type, cobble, null, "cancel");
            dispense(name + " empty", type, null, null, "");
            dispense(name + " silent", type, null, null, "silent");
        }
        dispense("armor none", Material.DISPENSER, chest, EntityType.ARMOR_STAND, "");
        dispense("armor pre", Material.DISPENSER, chest, EntityType.ARMOR_STAND, "pre");
        dispense("armor edit", Material.DISPENSER, chest, EntityType.ARMOR_STAND, "edit");
        dispense("armor cancel", Material.DISPENSER, chest, EntityType.ARMOR_STAND, "cancel");
        ItemStack saddle = new ItemStack(Material.SADDLE);
        dispense("saddle none", Material.DISPENSER, saddle, EntityType.PIG, "");
        dispense("saddle cancel", Material.DISPENSER, saddle, EntityType.PIG, "cancel");
        piston("piston none", "");
        piston("piston drops", "drops");
        water("water none", "");
        water("water drops", "drops");
        then(
                2,
                () -> {
                    reset();
                    // A vault shows items only with a player who is not a spectator nearby.
                    bot().setGameMode(GameMode.SURVIVAL);
                    at(1, 0, 0).setType(Material.VAULT);
                });
        report("vault", 80);
        then(1, () -> Bukkit.getPlayerExact(BOT).sendMessage("wg: scenario done"));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        org.bukkit.entity.Player player = event.getPlayer();
        world = player.getWorld();
        x = player.getLocation().getBlockX();
        z = player.getLocation().getBlockZ();
        player.sendMessage("wg: welcome");
        then(
                20,
                () -> {
                    world.setGameRule(org.bukkit.GameRule.DO_MOB_SPAWNING, false);
                    player.setGameMode(GameMode.CREATIVE);
                    // The bot stands by the machines, out of their way, near enough for the vault.
                    for (int dx = -2; dx <= 6; dx++) {
                        for (int dz = -2; dz <= 3; dz++) {
                            at(dx, -1, dz).setType(Material.STONE, false);
                        }
                    }
                    player.teleport(at(1, 0, 3).getLocation().add(0.5, 0, 0.5));
                });
        script();
        run();
    }
}
