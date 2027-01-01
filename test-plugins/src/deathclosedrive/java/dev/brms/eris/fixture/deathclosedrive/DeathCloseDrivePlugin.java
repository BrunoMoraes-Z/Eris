// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.deathclosedrive;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071): a player dies with a plugin window open, and the close handler moves the
 * window's diamonds to the player. One case with {@code keepInventory} on, one with it off; each
 * prints the order of the two events and, on a line of its own, where the diamonds ended.
 */
public final class DeathCloseDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";

    private final List<String> events = new ArrayList<>();
    private Inventory loot;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("dc: enabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        say("armed");
        waitForPlayer();
        return true;
    }

    private void waitForPlayer() {
        later(
                20,
                () -> {
                    if (Bukkit.getPlayerExact(BOT) == null) {
                        waitForPlayer();
                    } else {
                        run(true, () -> run(false, () -> player().sendMessage("dc: done")));
                    }
                });
    }

    @SuppressWarnings("deprecation")
    private void run(boolean keep, Runnable then) {
        Player player = player();
        player.getWorld().setGameRule(GameRule.KEEP_INVENTORY, keep);
        player.setGameMode(GameMode.SURVIVAL);
        player.getInventory().clear();
        player.getWorld().getEntitiesByClass(Item.class).forEach(Item::remove);
        later(
                10,
                () -> {
                    events.clear();
                    loot = Bukkit.createInventory(null, 9, "Loot");
                    loot.setItem(0, new ItemStack(Material.DIAMOND, 5));
                    player.openInventory(loot);
                    player.setHealth(0);
                    later(
                            5,
                            () -> {
                                say("events keep=" + keep + " " + events);
                                player().spigot().respawn();
                                later(10, () -> report(keep, then));
                            });
                });
    }

    private void report(boolean keep, Runnable then) {
        Player player = player();
        int ground = 0;
        for (Item item : player.getWorld().getEntitiesByClass(Item.class)) {
            if (item.getItemStack().getType() == Material.DIAMOND) {
                ground += item.getItemStack().getAmount();
            }
        }
        say(
                "items keep="
                        + keep
                        + " chest="
                        + count(loot)
                        + " held="
                        + count(player.getInventory())
                        + " ground="
                        + ground);
        loot = null;
        then.run();
    }

    private static int count(Inventory inventory) {
        int found = 0;
        for (ItemStack stack : inventory.getContents()) {
            if (stack != null && stack.getType() == Material.DIAMOND) {
                found += stack.getAmount();
            }
        }
        return found;
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        events.add("death(top=" + event.getEntity().getOpenInventory().getType() + ")");
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (loot == null || !event.getInventory().equals(loot)) {
            return;
        }
        events.add("close");
        ItemStack stack = loot.getItem(0);
        if (stack != null) {
            event.getPlayer().getInventory().addItem(stack);
            loot.setItem(0, null);
        }
    }

    private static Player player() {
        return Bukkit.getPlayerExact(BOT);
    }

    private void later(long ticks, Runnable task) {
        Bukkit.getScheduler().runTaskLater(this, task, ticks);
    }

    private void say(String line) {
        getLogger().info("dc: " + line);
    }
}
