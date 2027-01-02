// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.deathclosedrive;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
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
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071): a player dies with a plugin window open, and the close handler moves the
 * window's diamonds to the player. One case with {@code keepInventory} on, one with it off; each
 * prints the order of the two events and, on a line of its own, where the diamonds ended. Then the
 * respawn cases: what the two respawn events give the player, and an inventory saved at the death
 * and written back at the respawn.
 */
public final class DeathCloseDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";

    private final List<String> events = new ArrayList<>();
    private Inventory loot;

    // The respawn case that runs: null outside one.
    private String kit;
    private ItemStack[] saved;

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
                        run(true, () -> run(false, this::kits));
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

    private void kits() {
        kit(
                "give",
                true,
                () ->
                        kit(
                                "give",
                                false,
                                () ->
                                        kit(
                                                "restore",
                                                false,
                                                () -> player().sendMessage("dc: done"))));
    }

    @SuppressWarnings("deprecation")
    private void kit(String name, boolean keep, Runnable then) {
        Player player = player();
        player.getWorld().setGameRule(GameRule.KEEP_INVENTORY, keep);
        player.getInventory().clear();
        player.getEnderChest().clear();
        player.setLevel(0);
        player.getInventory().setItem(8, new ItemStack(Material.DIRT, 10));
        player.getInventory().setHeldItemSlot(2);
        later(
                10,
                () -> {
                    player.getWorld().getEntitiesByClass(Item.class).forEach(Item::remove);
                    kit = name;
                    player.setHealth(0);
                    later(
                            10,
                            () -> {
                                player().spigot().respawn();
                                later(20, () -> reportKit(name, keep, then));
                            });
                });
    }

    private void reportKit(String name, boolean keep, Runnable then) {
        Player player = player();
        int dropped = 0;
        for (Item item : player.getWorld().getEntitiesByClass(Item.class)) {
            if (item.getItemStack().getType() == Material.DIRT) {
                dropped += item.getItemStack().getAmount();
                item.remove();
            }
        }
        say(
                "kit "
                        + name
                        + " keep="
                        + keep
                        + " dirt="
                        + count(player.getInventory(), Material.DIRT)
                        + " dropped="
                        + dropped
                        + " emerald="
                        + count(player.getInventory(), Material.EMERALD)
                        + " helmet="
                        + (player.getInventory().getHelmet() != null)
                        + " after="
                        + count(player.getInventory(), Material.GOLD_INGOT)
                        + " ender="
                        + count(player.getEnderChest(), Material.APPLE)
                        + " slot="
                        + player.getInventory().getHeldItemSlot()
                        + " level="
                        + player.getLevel()
                        + " health="
                        + (int) player.getHealth());
        kit = null;
        then.run();
    }

    @EventHandler
    public void onKitDeath(PlayerDeathEvent event) {
        if ("restore".equals(kit)) {
            saved = event.getEntity().getInventory().getContents().clone();
            for (int i = 0; i < saved.length; i++) {
                saved[i] = saved[i] == null ? null : saved[i].clone();
            }
            event.getDrops().clear();
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if ("restore".equals(kit)) {
            player.getInventory().setContents(saved);
        } else if ("give".equals(kit)) {
            player.getInventory().addItem(new ItemStack(Material.EMERALD, 3));
            player.getInventory().setHelmet(new ItemStack(Material.IRON_HELMET));
            player.getEnderChest().addItem(new ItemStack(Material.APPLE, 2));
            player.getInventory().setHeldItemSlot(4);
            player.setLevel(5);
            player.setHealth(5);
        }
    }

    @EventHandler
    public void onPostRespawn(PlayerPostRespawnEvent event) {
        if ("give".equals(kit)) {
            event.getPlayer().getInventory().addItem(new ItemStack(Material.GOLD_INGOT, 4));
        }
    }

    private static int count(Inventory inventory, Material type) {
        int found = 0;
        for (ItemStack stack : inventory.getContents()) {
            if (stack != null && stack.getType() == type) {
                found += stack.getAmount();
            }
        }
        return found;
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
        if (kit != null) {
            return;
        }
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
