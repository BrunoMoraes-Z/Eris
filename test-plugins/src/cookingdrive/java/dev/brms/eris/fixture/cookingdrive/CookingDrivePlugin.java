// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.cookingdrive;

import io.papermc.paper.event.block.CompostItemEvent;
import io.papermc.paper.event.entity.EntityCompostItemEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockCookEvent;
import org.bukkit.event.block.BrewingStartEvent;
import org.bukkit.event.block.CampfireStartEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionType;

/**
 * Fixture (ADR-071 track I7): when {@code ErisBot} joins, brewing stands, hoppers over composters,
 * campfires and crafters work, and the bot right clicks composters and campfires. The plugin
 * records the events and what is left in the machines, the hand and the world. It calls no event.
 * Nothing here rolls a die: pumpkin pie always raises a composter.
 */
public final class CookingDrivePlugin extends JavaPlugin implements Listener {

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
        getServer().getConsoleSender().sendMessage("cooking: " + text);
    }

    private static String describe(ItemStack item) {
        return item.getType() + "x" + item.getAmount();
    }

    @EventHandler
    public void on(BrewingStartEvent event) {
        seen.add(
                "brew start "
                        + describe(event.getSource())
                        + " time="
                        + event.getBrewingTime()
                        + " recipeTime="
                        + event.getRecipeBrewTime());
        if (answer.equals("quick")) {
            event.setBrewingTime(20);
        } else if (answer.equals("remove")) {
            event.getBlock().setType(Material.AIR);
        }
    }

    @EventHandler
    public void on(CompostItemEvent event) {
        String entity =
                event instanceof EntityCompostItemEvent compost
                        ? " entity=" + compost.getEntity().getType()
                        : "";
        seen.add(
                event.getClass().getSimpleName()
                        + " "
                        + event.getItem().getType()
                        + " raise="
                        + event.willRaiseLevel()
                        + entity);
        if (answer.equals("noraise")) {
            event.setWillRaiseLevel(false);
        } else if (answer.equals("cancel") && event instanceof EntityCompostItemEvent compost) {
            compost.setCancelled(true);
        } else if (answer.equals("remove")) {
            event.getBlock().setType(Material.AIR);
        }
    }

    @EventHandler
    public void on(CampfireStartEvent event) {
        seen.add(
                "campfire start "
                        + event.getSource().getType()
                        + " time="
                        + event.getTotalCookTime()
                        + " recipe="
                        + event.getRecipe().getKey());
        if (!answer.equals("slow")) {
            event.setTotalCookTime(20);
        }
    }

    @EventHandler
    public void on(BlockCookEvent event) {
        seen.add(
                "cook "
                        + describe(event.getSource())
                        + " result="
                        + describe(event.getResult())
                        + " recipe="
                        + (event.getRecipe() == null ? "none" : event.getRecipe().getKey()));
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        } else if (answer.equals("edit")) {
            event.setResult(new ItemStack(Material.DIAMOND, 3));
        }
    }

    @EventHandler
    public void on(CrafterCraftEvent event) {
        seen.add(
                "craft result="
                        + describe(event.getResult())
                        + " recipe="
                        + event.getRecipe().getKey()
                        + " shaped="
                        + (event.getRecipe() instanceof ShapedRecipe)
                        + " recipeResult="
                        + describe(event.getRecipe().getResult()));
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        } else if (answer.equals("edit")) {
            event.setResult(new ItemStack(Material.DIAMOND, 2));
        } else if (answer.equals("nothing")) {
            event.setResult(new ItemStack(Material.AIR));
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

    private Block at(int dx, int dy, int dz) {
        return world.getBlockAt(x + dx, Y + 1 + dy, z + dz);
    }

    private Collection<Entity> nearby() {
        return world.getNearbyEntities(at(0, 0, 0).getLocation(), 6, 4, 6);
    }

    private static Player bot() {
        return Bukkit.getPlayerExact(BOT);
    }

    private void reset() {
        answer = "";
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -3; dz <= 2; dz++) {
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
            if (!(entity instanceof Player)) {
                entity.remove();
            }
        }
        bot().getInventory().clear();
        seen.clear();
    }

    /**
     * What came out, by type: on the ground, or already in the bot's inventory, whose main hand
     * keeps what it clicked with. The game splits and throws drops at random.
     */
    private Map<String, Integer> out() {
        Map<String, Integer> items = new TreeMap<>();
        for (Entity entity : nearby()) {
            if (entity instanceof Item item) {
                add(items, item.getItemStack());
            }
        }
        int hand = bot().getInventory().getHeldItemSlot();
        for (int slot = 0; slot < 36; slot++) {
            ItemStack item = bot().getInventory().getItem(slot);
            if (slot != hand && item != null) {
                add(items, item);
            }
        }
        return items;
    }

    private static void add(Map<String, Integer> items, ItemStack item) {
        items.merge(item.getType().name(), item.getAmount(), Integer::sum);
    }

    private String held() {
        ItemStack item = bot().getInventory().getItemInMainHand();
        return item.getType().isAir() ? "nothing" : describe(item);
    }

    private String contents(Block block) {
        List<String> out = new ArrayList<>();
        if (block.getState() instanceof Container container) {
            for (ItemStack item : container.getInventory().getContents()) {
                if (item != null) {
                    out.add(describe(item));
                }
            }
        }
        return out.toString();
    }

    private static String kind(Block block) {
        return block.getBlockData().getAsString();
    }

    private void report(String label, int after, java.util.function.Supplier<String> left) {
        then(
                after,
                () -> {
                    say(label + ": " + left.get() + " events=" + seen);
                    seen.clear();
                });
    }

    private void brew(String label, String how) {
        then(
                2,
                () -> {
                    reset();
                    answer = how;
                    Block block = at(0, 0, 0);
                    block.setType(Material.BREWING_STAND, false);
                    Container stand = (Container) block.getState();
                    for (int i = 0; i < 3; i++) {
                        ItemStack water = new ItemStack(Material.POTION);
                        PotionMeta meta = (PotionMeta) water.getItemMeta();
                        meta.setBasePotionType(PotionType.WATER);
                        water.setItemMeta(meta);
                        stand.getInventory().setItem(i, water);
                    }
                    stand.getInventory().setItem(3, new ItemStack(Material.NETHER_WART, 2));
                    stand.getInventory().setItem(4, new ItemStack(Material.BLAZE_POWDER, 2));
                });
        report(
                label,
                60,
                () -> {
                    Block block = at(0, 0, 0);
                    return "block="
                            + block.getType()
                            + " held="
                            + contents(block)
                            + " out="
                            + out();
                });
    }

    private void hopper(String label, String how) {
        then(
                2,
                () -> {
                    reset();
                    answer = how;
                    at(0, 0, 0).setType(Material.COMPOSTER, false);
                    at(0, 1, 0).setType(Material.HOPPER, false);
                    ((Container) at(0, 1, 0).getState())
                            .getInventory()
                            .setItem(0, new ItemStack(Material.PUMPKIN_PIE, 3));
                });
        report(
                label,
                60,
                () ->
                        "block="
                                + kind(at(0, 0, 0))
                                + " hopper="
                                + contents(at(0, 1, 0))
                                + " out="
                                + out());
    }

    private void click(Block block, ItemStack held) {
        bot().getInventory().setItemInMainHand(held);
        bot().sendMessage(
                        "wg: use " + block.getX() + " " + block.getY() + " " + block.getZ() + " 1");
    }

    private void compost(String label, String how) {
        then(
                2,
                () -> {
                    reset();
                    answer = how;
                    at(0, 0, 0).setType(Material.COMPOSTER, false);
                });
        then(5, () -> click(at(0, 0, 0), new ItemStack(Material.PUMPKIN_PIE, 3)));
        report(label, 20, () -> "block=" + kind(at(0, 0, 0)) + " hand=" + held());
    }

    private void campfire(String label, String how) {
        then(
                2,
                () -> {
                    reset();
                    answer = how;
                    at(0, 0, 0).setType(Material.CAMPFIRE, false);
                });
        then(5, () -> click(at(0, 0, 0), new ItemStack(Material.BEEF, 3)));
        report(label, 60, () -> "hand=" + held() + " out=" + out());
        then(1, () -> at(0, 0, 0).breakNaturally());
        // What was still on the fire lies there now; what a drop is made of is not compared.
        report(label + " broken", 5, () -> "out=" + out());
    }

    private void crafter(String label, String how) {
        then(
                2,
                () -> {
                    reset();
                    answer = how;
                    Block block = at(0, 0, 0);
                    block.setType(Material.CRAFTER, false);
                    Container crafter = (Container) block.getState();
                    crafter.getInventory().setItem(0, new ItemStack(Material.OAK_PLANKS, 3));
                    crafter.getInventory().setItem(3, new ItemStack(Material.OAK_PLANKS, 3));
                });
        then(3, () -> at(1, 0, 0).setType(Material.REDSTONE_BLOCK));
        report(label, 20, () -> "held=" + contents(at(0, 0, 0)) + " out=" + out());
    }

    private void script() {
        brew("brew none", "");
        brew("brew quick", "quick");
        brew("brew removed", "remove");
        hopper("hopper none", "");
        hopper("hopper noraise", "noraise");
        hopper("hopper removed", "remove");
        compost("compost none", "");
        compost("compost cancel", "cancel");
        compost("compost noraise", "noraise");
        campfire("campfire slow", "slow");
        campfire("campfire quick", "");
        campfire("campfire cancel", "cancel");
        campfire("campfire edit", "edit");
        crafter("crafter none", "");
        crafter("crafter cancel", "cancel");
        crafter("crafter edit", "edit");
        crafter("crafter nothing", "nothing");
        then(1, () -> bot().sendMessage("wg: scenario done"));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        Player player = event.getPlayer();
        world = player.getWorld();
        x = player.getLocation().getBlockX();
        z = player.getLocation().getBlockZ();
        player.sendMessage("wg: welcome");
        then(
                20,
                () -> {
                    world.setGameRule(org.bukkit.GameRule.DO_MOB_SPAWNING, false);
                    for (int dx = -2; dx <= 2; dx++) {
                        for (int dz = -3; dz <= 3; dz++) {
                            at(dx, -1, dz).setType(Material.STONE, false);
                        }
                    }
                    // Near enough to click, too far to pick up what drops.
                    player.teleport(at(0, 0, 3).getLocation().add(0.5, 0, 0.5));
                    player.setGameMode(GameMode.SURVIVAL);
                });
        script();
        run();
    }
}
