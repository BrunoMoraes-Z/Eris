// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.xpdrive;

import com.destroystokyo.paper.event.entity.ExperienceOrbMergeEvent;
import com.destroystokyo.paper.event.player.PlayerPickupExperienceEvent;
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
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockExpEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerExpCooldownChangeEvent;
import org.bukkit.event.player.PlayerItemMendEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLevelChangeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 track X1): when {@code ErisBot} joins, console commands summon experience orbs
 * on the bot and break furnaces; the plugin records the events and what the player and the item end
 * with. Orbs drift and merge at random, so only counts that do not depend on that are printed.
 */
public final class XpDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    private final TreeSet<String> seen = new TreeSet<>();
    private final Deque<Runnable> steps = new ArrayDeque<>();
    private final Deque<Integer> waits = new ArrayDeque<>();

    private String answer = "";
    private int merges;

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
        getServer().getConsoleSender().sendMessage("xp: " + text);
    }

    @EventHandler
    public void on(PlayerPickupExperienceEvent event) {
        seen.add("pickup");
        if (answer.equals("orb")) {
            ExperienceOrb orb = event.getExperienceOrb();
            seen.add("orb value=" + orb.getExperience() + " count=" + orb.getCount());
            orb.setExperience(4);
            orb.setCount(2);
            answer = "";
        }
        if (answer.equals("refuse")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerExpCooldownChangeEvent event) {
        seen.add("cooldown " + event.getReason() + " " + event.getNewCooldown());
        if (answer.equals("cooldown")) {
            event.setNewCooldown(10);
        }
    }

    @EventHandler
    public void on(PlayerExpChangeEvent event) {
        seen.add(
                "gain "
                        + event.getAmount()
                        + " source="
                        + (event.getSource() instanceof ExperienceOrb));
        if (answer.equals("gain")) {
            event.setAmount(20);
        }
    }

    @EventHandler
    public void on(PlayerItemMendEvent event) {
        seen.add(
                "mend "
                        + event.getItem().getType()
                        + " "
                        + event.getSlot()
                        + " repair="
                        + event.getRepairAmount()
                        + " cost="
                        + event.getConsumedExperience());
        if (answer.equals("mend-refuse")) {
            event.setCancelled(true);
        } else if (answer.equals("mend-edit")) {
            event.setRepairAmount(2);
            answer = "";
        }
    }

    @EventHandler
    public void on(PlayerLevelChangeEvent event) {
        seen.add("level " + event.getOldLevel() + ">" + event.getNewLevel());
    }

    @EventHandler
    public void on(ExperienceOrbMergeEvent event) {
        merges++;
        if (answer.equals("merge-refuse")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(BlockExpEvent event) {
        seen.add(event.getEventName() + " " + event.getExpToDrop());
        if (answer.equals("exp")) {
            event.setExpToDrop(3);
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

    private static String at(Location at) {
        return String.format(Locale.ROOT, "%.1f %.1f %.1f", at.getX(), at.getY(), at.getZ());
    }

    private void orb(Location at, int value) {
        command("summon minecraft:experience_orb " + at(at) + " {Value:" + value + "s}");
    }

    private static int orbs(Player player) {
        return (int)
                player.getWorld().getEntitiesByClass(ExperienceOrb.class).stream()
                        .filter(orb ->
                                orb.getLocation().distanceSquared(player.getLocation()) < 400)
                        .count();
    }

    private void clear(Player player) {
        answer = "";
        player.getWorld().getEntitiesByClass(ExperienceOrb.class).forEach(ExperienceOrb::remove);
        player.setLevel(0);
        player.setExp(0);
        player.setTotalExperience(0);
        player.getInventory().clear();
    }

    private ItemStack pickaxe() {
        ItemStack stack = new ItemStack(Material.DIAMOND_PICKAXE);
        ItemMeta meta = stack.getItemMeta();
        meta.addEnchant(Enchantment.MENDING, 1, true);
        ((Damageable) meta).setDamage(8);
        stack.setItemMeta(meta);
        return stack;
    }

    private static int damage(Player player) {
        ItemStack held = player.getInventory().getItemInMainHand();
        return held.hasItemMeta() && held.getItemMeta() instanceof Damageable meta
                ? meta.getDamage()
                : -1;
    }

    /** One orb summoned on the bot, after the bot is clean. */
    private void pickup(Player player, String label, String mode, int value, boolean mending) {
        then(
                5,
                () -> {
                    clear(player);
                    if (mending) {
                        player.getInventory().setItemInMainHand(pickaxe());
                    }
                });
        // The reset's own level changes are reported before the case starts.
        then(
                5,
                () -> {
                    seen.clear();
                    answer = mode;
                    orb(player.getLocation(), value);
                });
        then(
                30,
                () -> {
                    say(
                            label
                                    + ": total="
                                    + player.getTotalExperience()
                                    + " orbs="
                                    + orbs(player)
                                    + (mending ? " damage=" + damage(player) : "")
                                    + " "
                                    + seen);
                    answer = "";
                });
    }

    private void give(Player player, String label, String mode, int points, boolean mending) {
        then(
                5,
                () -> {
                    clear(player);
                    if (mending) {
                        player.getInventory().setItemInMainHand(pickaxe());
                    }
                });
        then(
                5,
                () -> {
                    seen.clear();
                    answer = mode;
                    player.giveExp(points, mending);
                });
        then(
                5,
                () -> {
                    say(
                            label
                                    + ": total="
                                    + player.getTotalExperience()
                                    + (mending ? " damage=" + damage(player) : "")
                                    + " "
                                    + seen);
                    answer = "";
                });
    }

    /** The wait a plugin sets, and what it reads right after. */
    private void wait(Player player, String label, String mode, int ticks) {
        then(40, () -> clear(player));
        then(
                5,
                () -> {
                    seen.clear();
                    answer = mode;
                    player.setExpCooldown(ticks);
                    say(label + ": read=" + player.getExpCooldown() + " " + seen);
                    answer = "";
                });
    }

    /** 41 equal orbs in one place away from the bot: at least one pair may merge. */
    private void merge(Player player, Location home, String label, String mode) {
        Location away = home.clone().add(16, 0, 0);
        then(
                5,
                () -> {
                    clear(player);
                    merges = 0;
                    answer = mode;
                    for (int i = 0; i < 41; i++) {
                        orb(away, 3);
                    }
                });
        then(
                60,
                () -> {
                    say(label + ": asked=" + (merges > 0));
                    seen.clear();
                    answer = "";
                    player.getWorld()
                            .getEntitiesByClass(ExperienceOrb.class)
                            .forEach(orb -> orb.teleport(player.getLocation()));
                });
        // Every orb, one each two ticks at most.
        then(
                200,
                () ->
                        say(
                                label
                                        + " picked: total="
                                        + player.getTotalExperience()
                                        + " orbs="
                                        + orbs(player)));
    }

    /** A furnace with ten gold recipes stored, broken with its drops next to the bot. */
    private void furnace(Player player, Location home, String label, String mode) {
        Location spot = home.clone().add(0, 0, 3);
        String block = spot.getBlockX() + " " + spot.getBlockY() + " " + spot.getBlockZ();
        then(
                10,
                () -> {
                    clear(player);
                    command(
                            "setblock "
                                    + block
                                    + " minecraft:furnace{RecipesUsed:"
                                    + "{\"minecraft:gold_ingot_from_smelting_raw_gold\":10}}");
                });
        then(
                10,
                () -> {
                    seen.clear();
                    answer = mode;
                    command("setblock " + block + " minecraft:air destroy");
                });
        then(
                5,
                () -> {
                    answer = "";
                    // The pickup events of the orbs that already reached the bot are not the
                    // case's.
                    seen.removeIf(row -> !row.startsWith("BlockExpEvent"));
                    say(label + ": " + seen);
                });
        then(80, () -> say(label + " picked: total=" + player.getTotalExperience()));
    }

    private void script(Player player) {
        Location home = new Location(player.getWorld(), 8.5, Y + 1, 8.5);
        then(
                5,
                () -> {
                    command("gamerule doMobSpawning false");
                    player.setGameMode(GameMode.CREATIVE);
                    player.teleport(home);
                });
        // The server moves the player's chunks, and so ticks them, only on a movement packet.
        then(5, () -> player.sendMessage("wg: walk 8.5 8.6 xpwalked"));
        then(
                60,
                () -> {
                    command("fill -8 208 -8 40 208 24 minecraft:stone");
                    command("fill -8 209 -8 40 212 24 minecraft:air");
                    player.setGameMode(GameMode.SURVIVAL);
                });
        pickup(player, "pickup none", "", 7, false);
        pickup(player, "pickup refuse", "refuse", 7, false);
        pickup(player, "pickup gain", "gain", 7, false);
        pickup(player, "pickup cooldown", "cooldown", 7, false);
        pickup(player, "pickup levels", "", 100, false);
        pickup(player, "pickup orb", "orb", 7, false);
        wait(player, "wait plugin", "cooldown", 7);
        pickup(player, "mend none", "", 10, true);
        pickup(player, "mend refuse", "mend-refuse", 10, true);
        pickup(player, "mend edit", "mend-edit", 10, true);
        give(player, "give mend", "", 10, true);
        give(player, "give mend-refuse", "mend-refuse", 10, true);
        give(player, "give plain", "", 100, false);
        merge(player, home, "merge none", "");
        merge(player, home, "merge refuse", "merge-refuse");
        furnace(player, home, "furnace none", "");
        furnace(player, home, "furnace edit", "exp");
        if (getServer().getPluginManager().isPluginEnabled("WorldGuard")) {
            then(5, () -> command("rg flag -w world __global__ exp-drops deny"));
            furnace(player, home, "furnace worldguard", "");
            then(5, () -> command("rg flag -w world __global__ exp-drops"));
        }
        then(
                10,
                () -> {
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
