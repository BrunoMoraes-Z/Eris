// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.dropsdrive;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-031 Amendment B): when {@code ErisBot} joins it is put on a stone platform high over
 * the spawn, and for each case a torch is placed four blocks away and the bot is cued to break it
 * with a real "start destroying" packet (a torch breaks in one hit). The plugin edits {@code
 * BlockBreakEvent} and {@code BlockDropItemEvent} differently per case and reports, as console
 * lines {@code drops: ...}, what each event showed, what the plugin did and what the world holds
 * afterwards (the items on the platform and the experience popped, read once the bot has collected
 * every orb). Only vanilla content is used. Nothing printed depends on a UUID, a time, a position
 * or a hash code.
 */
public final class DropsDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 250;
    private static final long CASE_TICKS = 70L;
    private static final long ORB_WAIT_TICKS = 600L;

    private final List<String> cases =
            List.of(
                    "baseline",
                    "dropsoff",
                    "removed",
                    "replaced",
                    "inplace",
                    "cancelled",
                    "added",
                    "creative",
                    "creativexp",
                    "creativeoff");

    private String current;
    private int dropEvents;
    private Player bot;
    private Location where;
    private int torchX;
    private int torchZ;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("drops: " + text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!player.getName().equals(BOT)) {
            return;
        }
        bot = player;
        player.sendMessage("drops: welcome");
        Bukkit.getScheduler().runTaskLater(this, () -> setUp(player), 20L);
    }

    private void setUp(Player player) {
        World world = player.getWorld();
        int x0 = world.getSpawnLocation().getBlockX();
        int z0 = world.getSpawnLocation().getBlockZ();
        for (int dx = -2; dx <= 6; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                world.getBlockAt(x0 + dx, Y, z0 + dz).setType(Material.STONE);
                world.getBlockAt(x0 + dx, Y + 1, z0 + dz).setType(Material.AIR);
            }
        }
        where = new Location(world, x0 + 0.5, Y + 1, z0 + 0.5);
        torchX = x0 + 4;
        torchZ = z0;
        player.setGameMode(GameMode.SURVIVAL);
        player.teleport(where);
        say("set up mode=" + player.getGameMode());
        Bukkit.getScheduler().runTaskLater(this, () -> run(0), 40L);
    }

    private void run(int index) {
        if (index >= cases.size()) {
            bot.setGameMode(GameMode.SURVIVAL);
            bot.sendMessage("drops: scenario done");
            return;
        }
        current = cases.get(index);
        World world = where.getWorld();
        clear(world);
        bot.setGameMode(current.startsWith("creative") ? GameMode.CREATIVE : GameMode.SURVIVAL);
        dropEvents = 0;
        Block torch = world.getBlockAt(torchX, Y + 1, torchZ);
        torch.setType(Material.TORCH);
        int before = bot.getTotalExperience();
        say(current + " start mode=" + bot.getGameMode() + " block=" + torch.getType());
        // The cue travels to the real client, which sends the dig packet back.
        bot.sendMessage("wg: dig " + torchX + " " + (Y + 1) + " " + torchZ);
        Bukkit.getScheduler()
                .runTaskLater(this, () -> report(index, torch, before, 0L), CASE_TICKS);
    }

    /**
     * Prints the result of a case once every experience orb of it has been collected, so that the
     * number is the experience the break popped and not what the bot happened to pick up in time.
     * Eris exposes no orb value to plugins, so the orbs cannot be summed where they lie. After
     * {@link #ORB_WAIT_TICKS} the line is printed anyway, with the number of orbs left.
     */
    private void report(int index, Block torch, int before, long waited) {
        World world = where.getWorld();
        int orbs = 0;
        for (Entity entity : world.getEntities()) {
            if (entity.getType() == EntityType.EXPERIENCE_ORB) {
                orbs++;
            }
        }
        if (orbs > 0 && waited < ORB_WAIT_TICKS) {
            Bukkit.getScheduler()
                    .runTaskLater(this, () -> report(index, torch, before, waited + 5L), 5L);
            return;
        }
        say(
                current
                        + " result items="
                        + describe(groundItems(world))
                        + " dropEvents="
                        + dropEvents
                        + " xp="
                        + (bot.getTotalExperience() - before)
                        + (orbs > 0 ? " orbsLeft=" + orbs : "")
                        + " block="
                        + torch.getType());
        current = null;
        run(index + 1);
    }

    private void clear(World world) {
        for (Entity entity : world.getEntities()) {
            if (entity instanceof Item || entity.getType() == EntityType.EXPERIENCE_ORB) {
                entity.remove();
            }
        }
    }

    /** The items on the platform; items elsewhere in the world are not this fixture's business. */
    private List<ItemStack> groundItems(World world) {
        List<ItemStack> stacks = new ArrayList<>();
        for (Entity entity : world.getEntities()) {
            if (entity instanceof Item item
                    && Math.abs(item.getLocation().getX() - where.getX()) < 12
                    && Math.abs(item.getLocation().getZ() - where.getZ()) < 12
                    && item.getLocation().getY() > Y - 3) {
                stacks.add(item.getItemStack());
            }
        }
        return stacks;
    }

    private static String describe(List<ItemStack> stacks) {
        List<String> out = new ArrayList<>();
        for (ItemStack stack : stacks) {
            out.add(stack.getAmount() + "x" + stack.getType());
        }
        Collections.sort(out);
        return out.toString();
    }

    private static List<ItemStack> stacksOf(List<Item> items) {
        List<ItemStack> stacks = new ArrayList<>();
        for (Item item : items) {
            stacks.add(item.getItemStack());
        }
        return stacks;
    }

    @EventHandler
    public void onBreak(BlockBreakEvent event) {
        if (current == null || !event.getPlayer().getName().equals(BOT)) {
            return;
        }
        say(
                current
                        + " break type="
                        + event.getBlock().getType()
                        + " exp="
                        + event.getExpToDrop()
                        + " dropItems="
                        + event.isDropItems()
                        + " cancelled="
                        + event.isCancelled());
        switch (current) {
            case "dropsoff" -> {
                event.setExpToDrop(5);
                event.setDropItems(false);
            }
            case "removed", "cancelled", "added" -> event.setExpToDrop(3);
            case "creativexp" -> event.setExpToDrop(4);
            case "creativeoff" -> {
                event.setExpToDrop(4);
                event.setDropItems(false);
            }
            default -> {}
        }
    }

    @EventHandler
    public void onDrops(BlockDropItemEvent event) {
        if (current == null) {
            return;
        }
        dropEvents++;
        say(
                current
                        + " drops block="
                        + event.getBlock().getType()
                        + " state="
                        + event.getBlockState().getType()
                        + " player="
                        + event.getPlayer().getName()
                        + " cancelled="
                        + event.isCancelled()
                        + " items="
                        + describe(stacksOf(event.getItems()))
                        + " valid="
                        + event.getItems().stream().map(Item::isValid).toList()
                        + " pickupDelay="
                        + event.getItems().stream().map(Item::getPickupDelay).toList());
        switch (current) {
            case "removed" -> event.getItems().remove(0);
            case "replaced" ->
                    event.getItems().get(0).setItemStack(new ItemStack(Material.DIAMOND, 3));
            case "inplace" -> event.getItems().get(0).getItemStack().setAmount(5);
            case "cancelled" -> event.setCancelled(true);
            case "added" ->
                    event.getBlock()
                            .getWorld()
                            .dropItem(
                                    event.getBlock().getLocation().add(0.5, 0.5, 0.5),
                                    new ItemStack(Material.STICK, 2));
            default -> {}
        }
        say(
                current
                        + " edited cancelled="
                        + event.isCancelled()
                        + " items="
                        + describe(stacksOf(event.getItems())));
    }
}
