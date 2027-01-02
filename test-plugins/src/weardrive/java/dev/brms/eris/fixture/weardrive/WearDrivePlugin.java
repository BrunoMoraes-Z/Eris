// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.weardrive;

import io.papermc.paper.event.entity.EntityDamageItemEvent;
import io.papermc.paper.event.player.PlayerItemCooldownEvent;
import io.papermc.paper.event.player.PlayerShieldDisableEvent;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.TreeSet;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerItemBreakEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 track I2): when {@code ErisBot} joins, the bot hits and is hit, and mobs are
 * damaged by console commands; the plugin records the events and what the items and mobs end with.
 */
public final class WearDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final String TAG = "weardrive";
    private static final int Y = 208;

    private final TreeSet<String> seen = new TreeSet<>();
    private final Deque<Runnable> steps = new ArrayDeque<>();
    private final Deque<Integer> waits = new ArrayDeque<>();

    private String answer = "";

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return true;
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("wear: " + text);
    }

    @EventHandler
    public void on(PlayerItemDamageEvent event) {
        seen.add(
                "damage "
                        + event.getItem().getType()
                        + " "
                        + event.getDamage()
                        + " of "
                        + event.getOriginalDamage());
        if (answer.equals("refuse")) {
            event.setCancelled(true);
        } else if (answer.equals("edit")) {
            event.setDamage(5);
        }
    }

    @EventHandler
    public void on(EntityDamageItemEvent event) {
        seen.add(
                "entitydamage "
                        + event.getEntity().getType()
                        + " "
                        + event.getItem().getType()
                        + " "
                        + event.getDamage());
        if (answer.equals("refuse")) {
            event.setCancelled(true);
        } else if (answer.equals("edit")) {
            event.setDamage(5);
        }
    }

    @EventHandler
    public void on(PlayerItemBreakEvent event) {
        seen.add(
                "break "
                        + event.getBrokenItem().getType()
                        + " x"
                        + event.getBrokenItem().getAmount());
    }

    @EventHandler
    public void on(PlayerItemCooldownEvent event) {
        seen.add("cooldown " + event.getType() + " " + event.getCooldown());
        if (answer.equals("nocooldown")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerShieldDisableEvent event) {
        seen.add("shield " + event.getDamager().getType() + " " + event.getCooldown());
        if (answer.equals("refuse")) {
            event.setCancelled(true);
        } else if (answer.equals("edit")) {
            event.setCooldown(13);
        }
    }

    @EventHandler
    public void on(EntityResurrectEvent event) {
        if (!event.getEntity().getScoreboardTags().contains(TAG)) {
            return;
        }
        seen.add("resurrect " + event.getHand() + " cancelled=" + event.isCancelled());
        if (answer.equals("refuse")) {
            event.setCancelled(true);
        } else if (answer.equals("lift")) {
            event.setCancelled(false);
        }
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

    private void command(String line) {
        Bukkit.dispatchCommand(getServer().getConsoleSender(), line);
    }

    private void summon(Location at, String type, String data) {
        command(
                String.format(
                        Locale.ROOT,
                        "summon minecraft:%s %.1f %.1f %.1f {Tags:[\"%s\"],NoAI:1b%s}",
                        type,
                        at.getX(),
                        at.getY(),
                        at.getZ(),
                        TAG,
                        data));
    }

    private LivingEntity mob(Player player, String type) {
        for (Entity entity : player.getWorld().getEntities()) {
            if (entity instanceof LivingEntity living
                    && entity.getScoreboardTags().contains(TAG)
                    && entity.getType().getKey().getKey().equals(type)) {
                return living;
            }
        }
        return null;
    }

    private void clear(Player player) {
        answer = "";
        command("kill @e[tag=" + TAG + "]");
        command("kill @e[type=minecraft:item]");
        player.getInventory().clear();
    }

    private static ItemStack worn(Material material, int left) {
        ItemStack stack = new ItemStack(material);
        if (left > 0) {
            ItemMeta meta = stack.getItemMeta();
            ((Damageable) meta).setDamage(material.getMaxDurability() - left);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private static String held(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return "none";
        }
        int damage =
                stack.hasItemMeta() && stack.getItemMeta() instanceof Damageable meta
                        ? meta.getDamage()
                        : 0;
        return stack.getType() + " damage=" + damage;
    }

    /** The bot hits a zombie with a sword of {@code left} uses (0 for a new one). */
    private void hit(Player player, Location home, String label, String mode, int left) {
        then(
                10,
                () -> {
                    clear(player);
                    player.getInventory().setItemInMainHand(worn(Material.IRON_SWORD, left));
                    summon(home.clone().add(0, 0, 2), "zombie", "");
                });
        then(
                30,
                () -> {
                    seen.clear();
                    answer = mode;
                    LivingEntity zombie = mob(player, "zombie");
                    if (zombie != null) {
                        player.attack(zombie);
                    }
                });
        then(
                5,
                () -> {
                    say(
                            label
                                    + ": "
                                    + held(player.getInventory().getItemInMainHand())
                                    + " "
                                    + seen);
                    answer = "";
                });
    }

    /** A wolf in wolf armor is damaged by the console. */
    private void wolf(Player player, Location home, String label, String mode) {
        then(
                10,
                () -> {
                    clear(player);
                    summon(
                            home.clone().add(3, 0, 0),
                            "wolf",
                            ",body_armor_item:{id:\"minecraft:wolf_armor\",count:1}");
                });
        then(
                20,
                () -> {
                    seen.clear();
                    answer = mode;
                    command("damage @e[tag=" + TAG + ",limit=1] 3 minecraft:generic");
                });
        then(
                5,
                () -> {
                    say(label + ": " + seen);
                    answer = "";
                });
    }

    /** A zombie with an axe hits the bot while it holds its shield up. */
    private void shield(Player player, Location home, String label, String mode) {
        int x = home.getBlockX();
        int z = home.getBlockZ();
        then(
                10,
                () -> {
                    clear(player);
                    player.teleport(home);
                    player.setHealth(20);
                    player.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
                    summon(
                            home.clone().add(0, 0, 1.5),
                            "zombie",
                            ",HandItems:[{id:\"minecraft:iron_axe\",count:1},{}]");
                });
        // Long enough for the shield's own cooldown of the case before to have ended.
        then(
                110,
                () ->
                        player.sendMessage(
                                "wg: bucket " + x + " " + Y + " " + (z + 1) + " 1 off 0 0"));
        then(
                20,
                () -> {
                    seen.clear();
                    answer = mode;
                    LivingEntity zombie = mob(player, "zombie");
                    if (zombie != null) {
                        zombie.attack(player);
                    }
                });
        then(
                5,
                () -> {
                    say(label + ": " + seen);
                    answer = "";
                });
    }

    /** The bot throws an ender pearl upwards. */
    private void pearl(Player player, Location home, String label, String mode) {
        int x = home.getBlockX();
        int z = home.getBlockZ();
        then(
                40,
                () -> {
                    clear(player);
                    player.teleport(home);
                    player.setHealth(20);
                    player.getInventory().setItemInMainHand(new ItemStack(Material.ENDER_PEARL, 4));
                });
        then(
                20,
                () -> {
                    seen.clear();
                    answer = mode;
                    player.sendMessage(
                            "wg: bucket " + x + " " + Y + " " + (z + 1) + " 1 main 0 -90");
                });
        then(
                60,
                () -> {
                    say(
                            label
                                    + ": left="
                                    + player.getInventory().getItemInMainHand().getAmount()
                                    + " "
                                    + seen);
                    answer = "";
                    command("kill @e[type=minecraft:ender_pearl]");
                });
    }

    /** A zombie, with two totems or none, takes a deadly blow. */
    private void totem(Player player, Location home, String label, String mode, boolean totems) {
        then(
                10,
                () -> {
                    clear(player);
                    String one = "{id:\"minecraft:totem_of_undying\",count:1}";
                    summon(
                            home.clone().add(-3, 0, 0),
                            "zombie",
                            totems ? ",HandItems:[" + one + "," + one + "]" : "");
                });
        then(
                20,
                () -> {
                    seen.clear();
                    answer = mode;
                    command("damage @e[tag=" + TAG + ",limit=1] 1000 minecraft:generic");
                });
        then(
                5,
                () -> {
                    LivingEntity zombie = mob(player, "zombie");
                    StringBuilder row = new StringBuilder(label).append(": ");
                    if (zombie == null || zombie.isDead() || zombie.getHealth() <= 0) {
                        row.append("dead");
                    } else {
                        row.append("alive health=")
                                .append(zombie.getHealth())
                                .append(" main=")
                                .append(zombie.getEquipment().getItemInMainHand().getType())
                                .append(" off=")
                                .append(zombie.getEquipment().getItemInOffHand().getType());
                    }
                    say(row.append(' ').append(seen).toString());
                    answer = "";
                });
    }

    private void script(Player player) {
        Location home = new Location(player.getWorld(), 8.5, Y + 1, 8.5, 0, 0);
        then(
                5,
                () -> {
                    command("gamerule doMobSpawning false");
                    command("gamerule doDaylightCycle false");
                    command("time set midnight");
                    command("difficulty normal");
                    player.setGameMode(GameMode.CREATIVE);
                    player.teleport(home);
                });
        // The server moves the player's chunks, and so ticks them, only on a movement packet.
        then(5, () -> player.sendMessage("wg: walk 8.5 8.6 wearwalked"));
        then(
                60,
                () -> {
                    command("fill -8 208 -8 24 208 24 minecraft:stone");
                    command("fill -8 209 -8 24 212 24 minecraft:air");
                    player.setGameMode(GameMode.SURVIVAL);
                    player.teleport(home);
                });
        hit(player, home, "hit none", "", 0);
        hit(player, home, "hit refuse", "refuse", 0);
        hit(player, home, "hit edit", "edit", 0);
        hit(player, home, "break", "", 1);
        hit(player, home, "break refuse", "refuse", 1);
        wolf(player, home, "wolf none", "");
        wolf(player, home, "wolf refuse", "refuse");
        shield(player, home, "shield none", "");
        shield(player, home, "shield refuse", "refuse");
        shield(player, home, "shield edit", "edit");
        pearl(player, home, "pearl none", "");
        pearl(player, home, "pearl refuse", "nocooldown");
        totem(player, home, "totem none", "", true);
        totem(player, home, "totem refuse", "refuse", true);
        totem(player, home, "no totem", "", false);
        totem(player, home, "no totem lifted", "lift", false);
        then(
                10,
                () -> {
                    clear(player);
                    say("done");
                    player.sendMessage("wg: scenario done");
                });
        run();
    }

    @EventHandler
    public void on(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!player.getName().equals(BOT)) {
            return;
        }
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            player.sendMessage("wg: welcome");
                            script(player);
                        },
                        40);
    }
}
