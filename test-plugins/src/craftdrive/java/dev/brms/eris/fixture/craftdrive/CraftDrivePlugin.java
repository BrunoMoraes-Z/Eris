// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.craftdrive;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-070 track X, ADR-069 section 2): what a plugin reads of the recipes, and what it
 * sees of a crafting grid while a client takes the result. Each case prints one {@code craft: case
 * ...} line with the last prepare event, the click events and what the player holds afterwards.
 * Only the last prepare event: Paper asks once per item a take removes, Eris once per take.
 */
public final class CraftDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";

    private enum Answer {
        NONE,
        REFUSE,
        CUSTOM,
        CANCEL
    }

    private record Case(
            String name, boolean table, List<ItemStack> grid, Answer answer, String click) {}

    private final List<Case> cases = new ArrayList<>();
    private final List<String> clicks = new ArrayList<>();
    private String prepared = "none";
    private Case running;
    private int windows;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("craft: enabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        build();
        facts();
        say("armed");
        later(20, () -> start(sender, command, label, args));
        return true;
    }

    private void start(CommandSender sender, Command command, String label, String[] args) {
        Player player = Bukkit.getPlayerExact(BOT);
        if (player == null) {
            later(20, () -> start(sender, command, label, args));
            return;
        }
        player.setGameMode(GameMode.SURVIVAL);
        clean(player);
        run(player, 0);
    }

    private static ItemStack stack(Material type, int amount) {
        return new ItemStack(type, amount);
    }

    /** The items of a grid, by slot from 1; null places are skipped. */
    private static List<ItemStack> grid(ItemStack... items) {
        return java.util.Arrays.asList(items);
    }

    private void build() {
        cases.clear();
        List<ItemStack> logs = grid(stack(Material.OAK_LOG, 3));
        List<ItemStack> cake =
                grid(
                        stack(Material.MILK_BUCKET, 1),
                        stack(Material.MILK_BUCKET, 1),
                        stack(Material.MILK_BUCKET, 1),
                        stack(Material.SUGAR, 2),
                        stack(Material.EGG, 2),
                        stack(Material.SUGAR, 2),
                        stack(Material.WHEAT, 2),
                        stack(Material.WHEAT, 2),
                        stack(Material.WHEAT, 2));
        // One item: with more and no recipe, Paper duplicates the grid (ADR-070) and Eris does not.
        List<ItemStack> dirt = grid(stack(Material.DIRT, 1));
        for (boolean table : new boolean[] {true, false}) {
            String at = table ? "table-" : "own-";
            add(at + "click", table, logs, Answer.NONE, "0 0 0");
            add(at + "shift", table, logs, Answer.NONE, "0 1 0");
            add(at + "key", table, logs, Answer.NONE, "0 2 0");
            add(at + "drop", table, logs, Answer.NONE, "0 4 0");
            add(at + "drop-all", table, logs, Answer.NONE, "0 4 1");
            add(at + "refused-click", table, logs, Answer.REFUSE, "0 0 0");
            add(at + "refused-shift", table, logs, Answer.REFUSE, "0 1 0");
            add(at + "custom-click", table, dirt, Answer.CUSTOM, "0 0 0");
            add(at + "custom-shift", table, dirt, Answer.CUSTOM, "0 1 0");
            add(at + "cancelled", table, logs, Answer.CANCEL, "0 1 0");
            add(at + "close", table, logs, Answer.NONE, null);
        }
        add("table-cake", true, cake, Answer.NONE, "0 1 0");
        add("table-honey", true, grid(stack(Material.HONEY_BOTTLE, 3)), Answer.NONE, "0 1 0");
    }

    private void add(
            String name, boolean table, List<ItemStack> grid, Answer answer, String click) {
        cases.add(new Case(name, table, grid, answer, click));
    }

    private void run(Player player, int index) {
        if (index == cases.size()) {
            player.sendMessage("wg: craft done");
            return;
        }
        Case next = cases.get(index);
        clean(player);
        later(
                3,
                () -> {
                    running = next;
                    clicks.clear();
                    prepared = "none";
                    int window = 0;
                    if (next.table()) {
                        player.openWorkbench(null, true);
                        window = ++windows;
                    }
                    Inventory top = player.getOpenInventory().getTopInventory();
                    for (int slot = 0; slot < next.grid().size(); slot++) {
                        top.setItem(slot + 1, next.grid().get(slot));
                    }
                    int opened = window;
                    later(
                            10,
                            () -> {
                                say("case " + next.name() + " shown " + prepared);
                                player.sendMessage(
                                        next.click() == null
                                                ? "wg: closewindow " + opened
                                                : "wg: windowclick " + opened + " " + next.click());
                            });
                    later(30, () -> report(player, next, index));
                });
    }

    private void report(Player player, Case next, int index) {
        say("case " + next.name() + " prepare " + prepared);
        say("case " + next.name() + " clicks " + clicks);
        say("case " + next.name() + " after " + holds(player));
        running = null;
        player.setItemOnCursor(null);
        player.getOpenInventory().getTopInventory().clear();
        if (next.table()) {
            player.closeInventory();
        }
        later(5, () -> run(player, index + 1));
    }

    @EventHandler
    public void onPrepare(PrepareItemCraftEvent event) {
        if (running == null) {
            return;
        }
        CraftingInventory inventory = event.getInventory();
        if (running.answer() == Answer.REFUSE) {
            inventory.setResult(null);
        } else if (running.answer() == Answer.CUSTOM
                && inventory.getRecipe() == null
                && inventory.getItem(1) != null
                && !inventory.getItem(1).getType().isAir()) {
            inventory.setResult(stack(Material.EMERALD, 1));
        }
        prepared =
                "recipe="
                        + key(event.getRecipe())
                        + " result="
                        + text(inventory.getResult())
                        + " repair="
                        + event.isRepair()
                        + " view="
                        + event.getView().getType()
                        + " size="
                        + inventory.getSize();
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (running == null) {
            return;
        }
        StringBuilder line =
                new StringBuilder(event.getClass().getSimpleName())
                        .append(' ')
                        .append(event.getRawSlot())
                        .append(' ')
                        .append(event.getSlotType())
                        .append(' ')
                        .append(event.getClick())
                        .append(' ')
                        .append(event.getAction())
                        .append(" current=")
                        .append(text(event.getCurrentItem()));
        if (event instanceof CraftItemEvent craft) {
            line.append(" recipe=")
                    .append(key(craft.getRecipe()))
                    .append(" made=")
                    .append(text(craft.getRecipe().getResult()));
        }
        clicks.add(line.toString());
        if (running.answer() == Answer.CANCEL) {
            event.setCancelled(true);
        }
    }

    /** The recipe listing: one recipe of each shape, and what a result is looked up by. */
    private void facts() {
        for (String name :
                new String[] {
                    "oak_planks",
                    "stick",
                    "cake",
                    "iron_ingot_from_blasting_raw_iron",
                    "stone_slab_from_stone_stonecutting",
                    "netherite_sword_smithing",
                    "coast_armor_trim_smithing_template_smithing_trim",
                    "armor_dye",
                    "nothing"
                }) {
            say("recipe " + name + " " + describe(Bukkit.getRecipe(NamespacedKey.minecraft(name))));
        }
        for (Material type : new Material[] {Material.STICK, Material.CAKE, Material.IRON_INGOT}) {
            say(
                    "for "
                            + type
                            + " "
                            + Bukkit.getRecipesFor(new ItemStack(type)).stream()
                                    .map(CraftDrivePlugin::key)
                                    .sorted()
                                    .collect(Collectors.joining(",")));
        }
        int total = 0;
        var recipes = Bukkit.recipeIterator();
        while (recipes.hasNext()) {
            recipes.next();
            total++;
        }
        say("iterator " + total);
    }

    private static String describe(Recipe recipe) {
        if (recipe == null) {
            return "none";
        }
        StringBuilder out =
                new StringBuilder(
                                recipe instanceof org.bukkit.inventory.ComplexRecipe
                                        ? "ComplexRecipe"
                                        : recipe.getClass().getSimpleName().replace("Craft", ""))
                        .append(' ')
                        .append(text(recipe.getResult()));
        if (recipe instanceof ShapedRecipe shaped) {
            out.append(' ').append(String.join("/", shaped.getShape()));
            shaped.getChoiceMap().entrySet().stream()
                    .sorted(java.util.Map.Entry.comparingByKey())
                    .forEach(e ->
                            out.append(' ')
                                    .append(e.getKey())
                                    .append('=')
                                    .append(choice(e.getValue())));
        } else if (recipe instanceof ShapelessRecipe shapeless) {
            shapeless.getChoiceList().forEach(c -> out.append(' ').append(choice(c)));
        } else if (recipe instanceof org.bukkit.inventory.CookingRecipe<?> cooking) {
            out.append(' ')
                    .append(choice(cooking.getInputChoice()))
                    .append(" xp=")
                    .append(cooking.getExperience())
                    .append(" ticks=")
                    .append(cooking.getCookingTime());
        } else if (recipe instanceof org.bukkit.inventory.StonecuttingRecipe cut) {
            out.append(' ').append(choice(cut.getInputChoice()));
        } else if (recipe instanceof org.bukkit.inventory.SmithingRecipe smithing) {
            out.append(' ')
                    .append(choice(smithing.getBase()))
                    .append(' ')
                    .append(choice(smithing.getAddition()));
        }
        return out.toString();
    }

    private static String choice(RecipeChoice choice) {
        if (choice instanceof RecipeChoice.MaterialChoice materials) {
            return materials.getChoices().stream()
                    .map(Enum::name)
                    .sorted()
                    .collect(Collectors.joining("|"));
        }
        return choice == null ? "null" : choice.getClass().getSimpleName();
    }

    private static String key(Recipe recipe) {
        return recipe instanceof org.bukkit.Keyed keyed ? keyed.getKey().getKey() : "none";
    }

    private static String text(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return "-";
        }
        return item.getType() + "x" + item.getAmount();
    }

    /** Where every item of the player is: inventory, grid, cursor and the ground around. */
    private static String holds(Player player) {
        StringBuilder out = new StringBuilder("inv=");
        for (int slot = 0; slot < 41; slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (item != null && !item.getType().isAir()) {
                out.append(slot).append(':').append(text(item)).append(',');
            }
        }
        out.append(" grid=");
        Inventory top = player.getOpenInventory().getTopInventory();
        for (int slot = 0; slot < top.getSize(); slot++) {
            out.append(text(top.getItem(slot))).append(',');
        }
        out.append(" cursor=").append(text(player.getItemOnCursor()));
        int ground = 0;
        for (Entity entity : player.getNearbyEntities(12, 6, 12)) {
            if (entity instanceof Item item) {
                ground += item.getItemStack().getAmount();
            }
        }
        return out.append(" ground=").append(ground).toString();
    }

    private static void clean(Player player) {
        player.getInventory().clear();
        player.setItemOnCursor(null);
        for (Entity entity : player.getNearbyEntities(12, 6, 12)) {
            if (entity instanceof Item) {
                entity.remove();
            }
        }
    }

    private void later(int ticks, Runnable task) {
        Bukkit.getScheduler().runTaskLater(this, task, ticks);
    }

    private void say(String text) {
        getLogger().info("craft: " + text);
    }
}
