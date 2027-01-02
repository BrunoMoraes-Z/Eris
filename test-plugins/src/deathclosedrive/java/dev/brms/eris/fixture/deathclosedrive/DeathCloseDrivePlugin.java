// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.deathclosedrive;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import io.papermc.paper.entity.TeleportFlag;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071): a player dies with a plugin window open, and the close handler moves the
 * window's diamonds to the player. One case with {@code keepInventory} on, one with it off; each
 * prints the order of the two events and, on a line of its own, where the diamonds ended. Then the
 * respawn cases: what the two respawn events give the player, and an inventory saved at the death
 * and written back at the respawn. Last the close reasons (piece G4): each case closes a window one
 * way and prints the reasons heard, with how far the player had moved.
 */
public final class DeathCloseDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";

    private final List<String> events = new ArrayList<>();
    private Inventory loot;
    private boolean quitting;

    // The close reason cases: what each close said, and where they are measured from.
    private static final List<String> REASON_CASES =
            List.of(
                    "plugin",
                    "given",
                    "open-new",
                    "client",
                    "gone",
                    "teleport",
                    "retain",
                    "own",
                    "death",
                    "quit");
    private final List<String> heard = new ArrayList<>();
    private Location base;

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
                                // Lost drops are counted while the player is dead: the walking
                                // client respawns beside them and picks them up.
                                if (!keep) {
                                    report(false, () -> {});
                                }
                                player().spigot().respawn();
                                later(
                                        10,
                                        keep
                                                ? () -> report(true, then)
                                                : () -> {
                                                    // Picked up or still lying there.
                                                    say(
                                                            "lost total="
                                                                    + (count(
                                                                                    player().getInventory())
                                                                            + ground(player())));
                                                    then.run();
                                                });
                            });
                });
    }

    private void report(boolean keep, Runnable then) {
        Player player = player();
        int ground = ground(player);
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

    private static int ground(Player player) {
        int found = 0;
        for (Item item : player.getWorld().getEntitiesByClass(Item.class)) {
            if (item.getItemStack().getType() == Material.DIAMOND) {
                found += item.getItemStack().getAmount();
            }
        }
        return found;
    }

    private void kits() {
        kit("give", true, () -> kit("give", false, () -> kit("restore", false, () -> reasons(0))));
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

    @SuppressWarnings("deprecation")
    private void reasons(int index) {
        Player player = player();
        String name = REASON_CASES.get(index);
        player.getWorld().setGameRule(GameRule.KEEP_INVENTORY, true);
        player.closeInventory();
        if (base == null) {
            base = player.getLocation().getBlock().getLocation().add(0.5, 0, 0.5);
        }
        later(
                10,
                () -> {
                    loot = null;
                    player().teleport(base);
                    later(
                            10,
                            () -> {
                                heard.clear();
                                loot = Bukkit.createInventory(null, 9, "Loot");
                                if (name.equals("quit")) {
                                    // The harness disconnects on the line that follows.
                                    player().openInventory(loot);
                                    quitting = true;
                                    player().sendMessage("dc: done");
                                    return;
                                }
                                act(name);
                                later(
                                        15,
                                        () -> {
                                            say("reason " + name + " " + heard);
                                            if (name.equals("death")) {
                                                player().spigot().respawn();
                                            }
                                            later(10, () -> reasons(index + 1));
                                        });
                            });
                });
    }

    @SuppressWarnings("deprecation")
    private void act(String name) {
        Player player = player();
        if (!name.equals("own") && !name.equals("gone")) {
            player.openInventory(loot);
        }
        switch (name) {
            case "plugin" -> player.closeInventory();
            case "given" -> player.closeInventory(InventoryCloseEvent.Reason.UNLOADED);
            case "open-new" -> {
                player.openInventory(Bukkit.createInventory(null, 9, "Other"));
            }
            case "client" -> later(5, () -> player.sendMessage("wg: closewindow 1"));
            case "gone" -> {
                Block block = base.getBlock().getRelative(2, 0, 0);
                block.setType(Material.CHEST);
                player.openInventory(((Chest) block.getState()).getBlockInventory());
                later(5, () -> block.setType(Material.AIR));
            }
            case "teleport" -> player.teleport(base.clone().add(3, 0, 0));
            case "retain" ->
                    player.teleport(
                            base.clone().add(3, 0, 0),
                            PlayerTeleportEvent.TeleportCause.PLUGIN,
                            TeleportFlag.EntityState.RETAIN_OPEN_INVENTORY);
            case "own" -> player.teleport(base.clone().add(3, 0, 0));
            case "death" -> player.setHealth(0);
            default -> throw new IllegalStateException(name);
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
        if (base != null) {
            heard.add(
                    event.getReason()
                            + " "
                            + event.getInventory().getType()
                            + " moved="
                            + (int) Math.round(event.getPlayer().getLocation().distance(base)));
            if (quitting) {
                say("reason quit " + heard);
                quitting = false;
            }
            return;
        }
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
