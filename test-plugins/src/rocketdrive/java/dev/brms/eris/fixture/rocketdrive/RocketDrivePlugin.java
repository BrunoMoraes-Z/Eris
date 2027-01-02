// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.rocketdrive;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Dispenser;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: {@code /rocketdrive <x> <z>} places a dispenser facing up at that place, high above the
 * ground, loads one item, powers it with a redstone block and reports, some ticks later, whether
 * the dispenser fired, for a rocket and for a plain item.
 */
public final class RocketDrivePlugin extends JavaPlugin implements Listener {

    private static final int Y = 208;

    private final List<String> dispensed = new ArrayList<>();
    private final ArrayDeque<Runnable> steps = new ArrayDeque<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("rockets: " + text);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDispense(BlockDispenseEvent event) {
        dispensed.add(event.getItem().getType().name());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        World world = getServer().getWorlds().get(0);
        int x = Integer.parseInt(args[0]);
        int z = Integer.parseInt(args[1]);
        String where = x + "," + z;
        run(
                world,
                x,
                z,
                Material.FIREWORK_ROCKET,
                where + " rocket",
                () -> {
                    run(
                            world,
                            x,
                            z,
                            Material.COBBLESTONE,
                            where + " stone",
                            () -> say("done " + where));
                });
        return true;
    }

    private void run(World world, int x, int z, Material item, String name, Runnable then) {
        Block dispenser = world.getBlockAt(x, Y, z);
        Block power = world.getBlockAt(x + 1, Y, z);
        dispensed.clear();
        dispenser.setBlockData(getServer().createBlockData("minecraft:dispenser[facing=up]"));
        ((Dispenser) dispenser.getState()).getInventory().addItem(new ItemStack(item));
        long start = world.getFullTime();
        power.setType(Material.REDSTONE_BLOCK);
        say(
                name
                        + " chunk loaded="
                        + world.isChunkLoaded(x >> 4, z >> 4)
                        + " after set "
                        + dispenser.getBlockData().getAsString());
        getServer()
                .getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            ItemStack held =
                                    ((Dispenser) dispenser.getState()).getInventory().getItem(0);
                            say(
                                    name
                                            + " ticks="
                                            + (world.getFullTime() - start > 0)
                                            + " left="
                                            + (held == null ? 0 : held.getAmount())
                                            + " events="
                                            + dispensed
                                            + " flying="
                                            + world.getEntitiesByClass(Firework.class).size()
                                            + " state="
                                            + dispenser.getBlockData().getAsString());
                            power.setType(Material.AIR);
                            dispenser.setType(Material.AIR);
                            world.getEntitiesByClass(Firework.class).forEach(Firework::remove);
                            world.getEntitiesByClass(Item.class).forEach(Item::remove);
                            then.run();
                        },
                        8L);
    }
}
