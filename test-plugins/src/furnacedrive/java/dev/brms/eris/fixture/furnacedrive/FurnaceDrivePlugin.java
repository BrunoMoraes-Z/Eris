// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.furnacedrive;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BrewingStand;
import org.bukkit.block.Furnace;
import org.bukkit.block.data.Lightable;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.InventoryBlockStartEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.BrewingStandFuelEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.FurnaceExtractEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.FurnaceStartSmeltEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.CookingRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionType;

/**
 * Fixture (ADR-070 tracks B and M): the furnace and brewing stand events. Every case is one block
 * whose position picks what the handler does, one {@code furnace: ...} line each. The client that
 * joins keeps the blocks ticking and takes from the furnaces, and leaves on "wg: furnaces done".
 */
public final class FurnaceDrivePlugin extends JavaPlugin implements Listener {

    private static final List<String> BURNS =
            List.of("untouched", "cancel", "zero", "keep", "unlit-keep", "short");
    private static final List<String> FUELS =
            List.of("untouched", "cancel", "zero", "five", "keep");
    private static final List<String> BREWS = List.of("untouched", "cancel", "edit", "clear");

    private static final List<String> SMELTS =
            List.of("untouched", "cancel", "edit", "no-stack", "quick", "blast");

    /** The click modes of the takes: pick up, shift, number key, drop. */
    private static final int[] TAKES = {0, 1, 2, 4};

    private final Map<Block, String> cases = new HashMap<>();
    private final Map<String, List<String>> seen = new HashMap<>();
    private final List<Block> takes = new ArrayList<>();
    private boolean armed;
    private int windows;
    private int broken;
    private String taking = "none";

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("furnace: enabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        armed = true;
        say("armed");
        return true;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!armed) {
            return;
        }
        armed = false;
        Player player = event.getPlayer();
        later(20, () -> setUp(player));
    }

    private void setUp(Player player) {
        player.setGameMode(GameMode.SURVIVAL);
        player.getInventory().clear();
        Block feet = player.getLocation().getBlock();
        int z = -3;
        for (String name : BURNS) {
            Block block = place(feet, -3, z++, Material.FURNACE, "burn " + name);
            Inventory inventory = ((Furnace) block.getState()).getInventory();
            inventory.setItem(0, new ItemStack(Material.RAW_IRON, 1));
            inventory.setItem(1, new ItemStack(Material.COAL, 3));
        }
        z = -2;
        for (String name : FUELS) {
            Block block = place(feet, -5, z++, Material.BREWING_STAND, "fuel " + name);
            ((BrewingStand) block.getState())
                    .getInventory()
                    .setItem(4, new ItemStack(Material.BLAZE_POWDER, 3));
        }
        z = -2;
        for (String name : BREWS) {
            Block block = place(feet, 5, z++, Material.BREWING_STAND, "brew " + name);
            Inventory inventory = ((BrewingStand) block.getState()).getInventory();
            for (int i = 0; i < 3; i++) {
                ItemStack water = new ItemStack(Material.POTION);
                PotionMeta meta = (PotionMeta) water.getItemMeta();
                meta.setBasePotionType(PotionType.WATER);
                water.setItemMeta(meta);
                inventory.setItem(i, water);
            }
            inventory.setItem(3, new ItemStack(Material.NETHER_WART, 2));
            inventory.setItem(4, new ItemStack(Material.BLAZE_POWDER, 1));
        }
        z = -3;
        for (String name : SMELTS) {
            Material type = name.equals("blast") ? Material.BLAST_FURNACE : Material.FURNACE;
            Block block = place(feet, -7, z++, type, "smelt " + name);
            Inventory inventory = ((Furnace) block.getState()).getInventory();
            inventory.setItem(0, new ItemStack(Material.RAW_IRON, 2));
            inventory.setItem(1, new ItemStack(Material.COAL, 1));
            if (name.equals("no-stack")) {
                inventory.setItem(2, new ItemStack(Material.IRON_INGOT, 1));
            }
        }
        z = -2;
        for (int mode : TAKES) {
            Block block = place(feet, 2, z++, Material.FURNACE, "take " + mode);
            Inventory inventory = ((Furnace) block.getState()).getInventory();
            inventory.setItem(0, new ItemStack(Material.ANCIENT_DEBRIS, 2));
            inventory.setItem(1, new ItemStack(Material.COAL, 1));
            takes.add(block);
        }
        later(20, this::reportBurns);
        later(30, this::reportFuels);
        later(440, this::reportBrews);
        later(450, this::reportSmelts);
        later(460, () -> take(player, 0));
    }

    private Block place(Block feet, int x, int z, Material type, String name) {
        Block block = feet.getRelative(x, 0, z);
        block.setType(type);
        cases.put(block, name);
        seen.put(name, new ArrayList<>());
        return block;
    }

    private void reportBurns() {
        for (String name : BURNS) {
            Block block = block("burn " + name);
            Inventory inventory = ((Furnace) block.getState()).getInventory();
            List<String> events = seen.get("burn " + name);
            say(
                    "burn "
                            + name
                            + " lit="
                            + ((Lightable) block.getBlockData()).isLit()
                            + " input="
                            + item(inventory.getItem(0))
                            + " fuel="
                            + item(inventory.getItem(1))
                            + " asked="
                            + (events.size() > 1 ? "often" : Integer.toString(events.size()))
                            + " first="
                            + (events.isEmpty() ? "-" : events.get(0)));
        }
    }

    private void reportFuels() {
        for (String name : FUELS) {
            Block block = block("fuel " + name);
            Inventory inventory = ((BrewingStand) block.getState()).getInventory();
            List<String> events = seen.get("fuel " + name);
            say(
                    "fuel "
                            + name
                            + " powder="
                            + item(inventory.getItem(4))
                            + " asked="
                            + (events.size() > 1 ? "often" : Integer.toString(events.size()))
                            + " first="
                            + (events.isEmpty() ? "-" : events.get(0)));
        }
    }

    private void reportBrews() {
        for (String name : BREWS) {
            Block block = block("brew " + name);
            Inventory inventory = ((BrewingStand) block.getState()).getInventory();
            List<String> events = seen.get("brew " + name);
            say(
                    "brew "
                            + name
                            + " slots="
                            + slots(inventory)
                            + " asked="
                            + events.size()
                            + " first="
                            + (events.isEmpty() ? "-" : events.get(0)));
        }
    }

    private void reportSmelts() {
        for (String name : SMELTS) {
            Block block = block("smelt " + name);
            Inventory inventory = ((Furnace) block.getState()).getInventory();
            List<String> events = seen.get("smelt " + name);
            say(
                    "smelt "
                            + name
                            + " input="
                            + item(inventory.getItem(0))
                            + " output="
                            + item(inventory.getItem(2))
                            + " starts="
                            + count(events, "start ")
                            + " smelts="
                            + count(events, "smelt ")
                            + " parents="
                            + count(events, "blockstart ")
                            + " parent="
                            + first(events, "blockstart ")
                            + " first="
                            + first(events, "start ")
                            + " then="
                            + first(events, "smelt "));
        }
    }

    private static long count(List<String> events, String kind) {
        return events.stream().filter(e -> e.startsWith(kind)).count();
    }

    private static String first(List<String> events, String kind) {
        return events.stream().filter(e -> e.startsWith(kind)).findFirst().orElse("-");
    }

    private Block block(String name) {
        return cases.entrySet().stream()
                .filter(e -> e.getValue().equals(name))
                .findFirst()
                .orElseThrow()
                .getKey();
    }

    private void take(Player player, int index) {
        if (index == TAKES.length) {
            say("breaks " + broken);
            player.sendMessage("wg: furnaces done");
            return;
        }
        int mode = TAKES[index];
        Block block = takes.get(index);
        taking = "take " + mode;
        player.getInventory().clear();
        player.setTotalExperience(0);
        player.setLevel(0);
        player.setExp(0);
        int window = ++windows;
        player.sendMessage(
                "wg: use " + block.getX() + " " + block.getY() + " " + block.getZ() + " 1");
        later(10, () -> player.sendMessage("wg: clickslot " + window + " 2 " + mode));
        later(
                80,
                () -> {
                    say(
                            "take "
                                    + mode
                                    + " output="
                                    + item(((Furnace) block.getState()).getInventory().getItem(2))
                                    + " events="
                                    + seen.get("take " + mode)
                                    + " experience="
                                    + player.getTotalExperience());
                    player.setItemOnCursor(null);
                    player.closeInventory();
                    later(5, () -> take(player, index + 1));
                });
    }

    @EventHandler
    public void onBurn(FurnaceBurnEvent event) {
        String name = cases.get(event.getBlock());
        if (name == null || !name.startsWith("burn ")) {
            return;
        }
        seen.get(name)
                .add(
                        item(event.getFuel())
                                + "/"
                                + event.getBurnTime()
                                + "/"
                                + event.isBurning()
                                + "/"
                                + event.willConsumeFuel());
        switch (name.substring(5)) {
            case "cancel" -> event.setCancelled(true);
            case "zero" -> event.setBurnTime(0);
            case "keep" -> event.setConsumeFuel(false);
            case "unlit-keep" -> event.setBurning(false);
            case "short" -> event.setBurnTime(5);
            default -> {}
        }
    }

    @EventHandler
    public void onStart(FurnaceStartSmeltEvent event) {
        String name = cases.get(event.getBlock());
        if (name == null || !name.startsWith("smelt ")) {
            return;
        }
        seen.get(name)
                .add(
                        "start "
                                + item(event.getSource())
                                + " "
                                + recipe(event.getRecipe())
                                + " total="
                                + event.getTotalCookTime());
        if (name.endsWith(" quick")) {
            event.setTotalCookTime(20);
        }
    }

    /** The parent class, heard through the furnace's start (ADR-071); brewing is not compared. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockStart(InventoryBlockStartEvent event) {
        String name = cases.get(event.getBlock());
        if (event instanceof FurnaceStartSmeltEvent && name != null && name.startsWith("smelt ")) {
            seen.get(name).add("blockstart " + item(event.getSource()));
        }
    }

    @EventHandler
    public void onSmelt(FurnaceSmeltEvent event) {
        String name = cases.get(event.getBlock());
        if (name == null || !name.startsWith("smelt ")) {
            return;
        }
        seen.get(name)
                .add(
                        "smelt "
                                + item(event.getSource())
                                + " result="
                                + item(event.getResult())
                                + " "
                                + recipe(event.getRecipe()));
        switch (name.substring(6)) {
            case "cancel" -> event.setCancelled(true);
            case "edit", "no-stack" -> event.setResult(new ItemStack(Material.DIAMOND, 2));
            default -> {}
        }
    }

    private String recipe(CookingRecipe<?> recipe) {
        // Paper hands out its own subclasses: the API type is what both sides promise.
        return (recipe instanceof BlastingRecipe
                        ? "BlastingRecipe"
                        : recipe instanceof FurnaceRecipe ? "FurnaceRecipe" : "other")
                + " "
                + recipe.getKey()
                + " makes="
                + item(recipe.getResult())
                + " takes="
                + recipe.getInputChoice().test(new ItemStack(Material.RAW_IRON))
                + " time="
                + recipe.getCookingTime()
                + " experience="
                + recipe.getExperience()
                + " group="
                + recipe.getGroup()
                + " category="
                + recipe.getCategory();
    }

    @EventHandler
    public void onFuel(BrewingStandFuelEvent event) {
        String name = cases.get(event.getBlock());
        if (name == null || !name.startsWith("fuel ")) {
            return;
        }
        seen.get(name)
                .add(
                        item(event.getFuel())
                                + "/"
                                + event.getFuelPower()
                                + "/"
                                + event.isConsuming());
        switch (name.substring(5)) {
            case "cancel" -> event.setCancelled(true);
            case "zero" -> event.setFuelPower(0);
            case "five" -> event.setFuelPower(5);
            case "keep" -> event.setConsuming(false);
            default -> {}
        }
    }

    @EventHandler
    public void onBrew(BrewEvent event) {
        String name = cases.get(event.getBlock());
        if (name == null) {
            return;
        }
        seen.get(name)
                .add(
                        event.getFuelLevel()
                                + " "
                                + event.getContents().getType()
                                + " ingredient="
                                + item(event.getContents().getIngredient())
                                + " results="
                                + event.getResults().stream().map(this::item).toList());
        switch (name.substring(5)) {
            case "cancel" -> event.setCancelled(true);
            case "edit" -> event.getResults().set(1, new ItemStack(Material.DIAMOND, 3));
            case "clear" -> event.getResults().clear();
            default -> {}
        }
    }

    @EventHandler
    public void onExtract(FurnaceExtractEvent event) {
        seen.computeIfAbsent(taking, key -> new ArrayList<>())
                .add(
                        event.getPlayer().getName()
                                + "/"
                                + event.getItemType()
                                + "x"
                                + event.getItemAmount()
                                + "/"
                                + event.getExpToDrop());
        event.setExpToDrop(11);
    }

    @EventHandler
    public void onBreak(BlockBreakEvent event) {
        broken++;
    }

    private String slots(Inventory inventory) {
        List<String> slots = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            slots.add(item(inventory.getItem(i)));
        }
        return slots.toString();
    }

    private String item(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR) {
            return "-";
        }
        String potion =
                stack.getItemMeta() instanceof PotionMeta meta
                        ? ":" + meta.getBasePotionType()
                        : "";
        return stack.getType() + potion + "x" + stack.getAmount();
    }

    private void say(String line) {
        getLogger().info("furnace: " + line);
    }

    private void later(long ticks, Runnable action) {
        Bukkit.getScheduler().runTaskLater(this, action, ticks);
    }
}
