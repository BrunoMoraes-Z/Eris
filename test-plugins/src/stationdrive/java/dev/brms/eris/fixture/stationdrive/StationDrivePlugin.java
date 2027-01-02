// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.stationdrive;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.EnchantmentOffer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.CartographyInventory;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EnchantingInventory;
import org.bukkit.inventory.GrindstoneInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.LoomInventory;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.SmithingInventory;
import org.bukkit.inventory.StonecutterInventory;
import org.bukkit.inventory.view.AnvilView;
import org.bukkit.inventory.view.EnchantmentView;
import org.bukkit.inventory.view.LoomView;
import org.bukkit.inventory.view.MerchantView;
import org.bukkit.inventory.view.StonecutterView;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-069 track 0): the workstation windows a plugin opens without a block. Every case
 * fills the window through the slots of its top inventory and prints what the player and the ground
 * hold afterwards, one {@code station: ...} line each. ADR-070 adds what each window says of
 * itself, for a window a plugin opened and, when {@code Walker} joins, for the placed blocks and a
 * trader it right clicks.
 */
public final class StationDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";

    /** A station, its opener and what goes into its top slots. */
    private record Station(String name, Opener opener, Map<Integer, ItemStack> inputs) {}

    private interface Opener {
        InventoryView open(Player player);
    }

    /** What the close handler does: nothing, empty the window, or move it to the player. */
    private String mode = "keep";

    private String open = "none";

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        results = new ResultCases(this);
        getServer().getPluginManager().registerEvents(results, this);
        enchants = new EnchantCases(this);
        getServer().getPluginManager().registerEvents(enchants, this);
        trades = new TradeCases(this);
        getServer().getPluginManager().registerEvents(trades, this);
        stations = new TradeStationCases(this);
        getServer().getPluginManager().registerEvents(stations, this);
        getLogger().info("station: enabled");
    }

    @Override
    public void onDisable() {
        getLogger().info("station: disabled");
    }

    private static Station station(String name) {
        return switch (name) {
            case "workbench" ->
                    new Station(
                            name,
                            p -> p.openWorkbench(null, true),
                            Map.of(1, stack(Material.OAK_LOG, 3)));
            case "anvil" ->
                    new Station(
                            name,
                            p -> p.openAnvil(null, true),
                            Map.of(0, stack(Material.DIAMOND, 4), 1, stack(Material.STICK, 2)));
            case "grindstone" ->
                    new Station(
                            name,
                            p -> p.openGrindstone(null, true),
                            Map.of(0, stack(Material.IRON_SWORD, 1)));
            case "smithing" ->
                    new Station(
                            name,
                            p -> p.openSmithingTable(null, true),
                            Map.of(
                                    0, stack(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, 1),
                                    1, stack(Material.DIAMOND_SWORD, 1),
                                    2, stack(Material.NETHERITE_INGOT, 2)));
            case "stonecutter" ->
                    new Station(
                            name,
                            p -> p.openStonecutter(null, true),
                            Map.of(0, stack(Material.STONE, 5)));
            case "loom" ->
                    new Station(
                            name,
                            p -> p.openLoom(null, true),
                            Map.of(
                                    0, stack(Material.WHITE_BANNER, 2),
                                    1, stack(Material.RED_DYE, 3)));
            case "cartography" ->
                    new Station(
                            name,
                            p -> p.openCartographyTable(null, true),
                            Map.of(0, stack(Material.MAP, 2), 1, stack(Material.PAPER, 3)));
            default -> throw new IllegalArgumentException(name);
        };
    }

    private static ItemStack stack(Material type, int amount) {
        return new ItemStack(type, amount);
    }

    @Override
    @SuppressWarnings("deprecation") // kickPlayer(String) is what Paper and Eris both have
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Player player = Bukkit.getPlayerExact(BOT);
        String what = args[0];
        switch (what) {
            case "reset" -> {
                player.setGameMode(GameMode.SURVIVAL);
                clean(player);
                later(2, () -> say("ready"));
            }
            case "keep", "clear", "move" -> run(player, station("workbench"), what, args[0]);
            case "station" -> run(player, station(args[1]), "keep", args[1]);
            case "quit" -> {
                fill(player, station("workbench"), "quit");
                player.setItemOnCursor(stack(Material.APPLE, 2));
                later(
                        2,
                        () -> {
                            player.kickPlayer("station quit");
                            later(5, () -> say("quit done"));
                        });
            }
            case "stop" -> {
                fill(player, station("workbench"), "stop");
                player.setItemOnCursor(stack(Material.APPLE, 2));
                later(2, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "stop"));
            }
            case "crafts" -> {
                crafts = true;
                say("crafts armed");
            }
            case "results" -> {
                results.arm();
                say("results armed");
            }
            case "enchants" -> {
                enchants.arm();
                say("enchants armed");
            }
            case "trades" -> {
                trades.arm();
                say("trades armed");
            }
            case "i6" -> {
                stations.arm();
                say("i6 armed");
            }
            case "result" -> result(player, station(args[1]), args[1]);
            case "probe" -> probe(player, station(args[1]), args[1]);
            case "essentials" -> run(player, station("workbench"), what, args[0]);
            case "count" -> later(40, () -> say("count " + args[1] + " " + holdings(player)));
            default -> say("unknown " + what);
        }
        return true;
    }

    /** Writes the result slot after the inputs and reads it back, then closes. */
    private void result(Player player, Station station, String name) {
        InventoryView view = fill(player, station, name);
        later(
                2,
                () -> {
                    Inventory top = view.getTopInventory();
                    int slot = name.equals("workbench") ? 0 : top.getSize() - 1;
                    top.setItem(slot, stack(Material.EMERALD, 2));
                    say(name + " result " + contents(top));
                    top.setItem(slot, null);
                    open = "none";
                    player.closeInventory();
                    later(
                            2,
                            () -> {
                                clean(player);
                                say(name + " done");
                            });
                });
    }

    /** Whether the next join runs the crafting cases, and the windows opened since that join. */
    private boolean crafts;

    private int windows;

    private ResultCases results;
    private EnchantCases enchants;
    private TradeCases trades;
    private TradeStationCases stations;

    private static final List<String> CRAFTS =
            List.of("pickup", "shift", "places", "placed", "replaced", "recipe");

    /**
     * The cases run while the client that clicks is joined: it confirms the cues it is sent, and
     * leaves on "wg: crafts done".
     */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (event.getPlayer().getName().equals("Walker")) {
            startPlaced(event.getPlayer());
            return;
        }
        if (!crafts) {
            return;
        }
        crafts = false;
        windows = 0;
        Player player = event.getPlayer();
        later(
                20,
                () -> {
                    player.setGameMode(GameMode.SURVIVAL);
                    clean(player);
                    craft(player, 0);
                });
    }

    /** A grid and the click that takes the result the plugin puts over it. */
    private void craft(Player player, int index) {
        if (index == CRAFTS.size()) {
            player.sendMessage("wg: crafts done");
            return;
        }
        String name = CRAFTS.get(index);
        Map<Integer, ItemStack> grid =
                switch (name) {
                    case "replaced" -> Map.of(1, stack(Material.HONEY_BOTTLE, 16));
                    case "recipe" -> Map.of(1, stack(Material.OAK_LOG, 16));
                    case "places" ->
                            Map.of(
                                    5, stack(Material.DIAMOND, 16),
                                    6, stack(Material.DIAMOND, 1),
                                    9, stack(Material.DIAMOND, 3));
                    default -> Map.of(1, stack(Material.DIAMOND, 16));
                };
        Block table = player.getLocation().add(1, 0, 0).getBlock();
        InventoryView view;
        if (name.equals("placed")) {
            table.setType(Material.CRAFTING_TABLE);
            view = player.openWorkbench(table.getLocation(), false);
        } else {
            view = player.openWorkbench(null, true);
        }
        int window = ++windows;
        Inventory top = view.getTopInventory();
        grid.forEach((slot, item) -> top.setItem(slot, item.clone()));
        if (!name.equals("recipe")) {
            top.setItem(0, stack(Material.EMERALD, 1));
        }
        int mode = name.equals("shift") ? 1 : 0;
        later(2, () -> player.sendMessage("wg: clickslot " + window + " 0 " + mode));
        later(
                20,
                () -> {
                    say("craft " + name + " " + contents(top) + " " + holdings(player));
                    player.setItemOnCursor(null);
                    top.clear();
                    player.closeInventory();
                    if (name.equals("placed")) {
                        table.setType(Material.AIR);
                    }
                    later(
                            2,
                            () -> {
                                clean(player);
                                craft(player, index + 1);
                            });
                });
    }

    private InventoryView fill(Player player, Station station, String name) {
        open = name;
        InventoryView view = station.opener().open(player);
        station.inputs()
                .forEach((slot, item) -> view.getTopInventory().setItem(slot, item.clone()));
        return view;
    }

    private void run(Player player, Station station, String handler, String name) {
        mode = handler;
        InventoryView view = fill(player, station, name);
        later(
                2,
                () -> {
                    say(name + " open " + contents(view.getTopInventory()));
                    player.closeInventory();
                    later(
                            2,
                            () -> {
                                say(name + " closed " + holdings(player));
                                mode = "keep";
                                clean(player);
                                say(name + " done");
                            });
                });
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (open.equals("none")) {
            return;
        }
        Inventory top = event.getInventory();
        say(
                open
                        + " event "
                        + contents(top)
                        + " cursor="
                        + text(event.getPlayer().getItemOnCursor()));
        open = "none";
        if (mode.equals("move")) {
            for (int slot = 1; slot < top.getSize(); slot++) {
                ItemStack item = top.getItem(slot);
                if (item != null && !item.getType().isAir()) {
                    event.getPlayer().getInventory().addItem(item.clone());
                }
            }
        }
        if (mode.equals("essentials")) {
            // The close listener of EssentialsX for /recipe: only a workbench window is emptied.
            if (event.getView().getTopInventory().getType() == InventoryType.WORKBENCH) {
                top.clear();
            }
        } else if (!mode.equals("keep")) {
            top.clear();
        }
    }

    /** What the window is, then what addItem makes of it, then what is left after closing it. */
    private void probe(Player player, Station station, String name) {
        InventoryView view = fill(player, station, name);
        later(
                2,
                () -> {
                    describe(name + " probe", player, view);
                    Inventory top = view.getTopInventory();
                    Map<Integer, ItemStack> left = top.addItem(stack(Material.DIRT, 700));
                    say(name + " probe added left=" + left.size() + " " + contents(top));
                    say(
                            name
                                    + " probe first="
                                    + top.first(Material.DIRT)
                                    + " empty="
                                    + top.firstEmpty()
                                    + " isEmpty="
                                    + top.isEmpty());
                    open = "none";
                    player.closeInventory();
                    later(
                            2,
                            () -> {
                                say(name + " probe closed " + holdings(player));
                                clean(player);
                                say(name + " done");
                            });
                });
    }

    private void describe(String what, Player player, InventoryView view) {
        Inventory top = view.getTopInventory();
        List<String> api = new ArrayList<>();
        for (Class<?> type : API) {
            if (type.isInstance(top)) {
                api.add(type.getSimpleName());
            }
            if (type.isInstance(view)) {
                api.add(type.getSimpleName());
            }
        }
        say(what + " type=" + top.getType() + " viewType=" + view.getType() + " api=" + api);
        say(
                what
                        + " size="
                        + top.getSize()
                        + " contents="
                        + top.getContents().length
                        + " storage="
                        + top.getStorageContents().length
                        + " holder="
                        + holder(top)
                        + " at="
                        + place(top.getLocation(), player));
    }

    private static final List<Class<?>> API =
            List.of(
                    CraftingInventory.class,
                    AnvilInventory.class,
                    SmithingInventory.class,
                    GrindstoneInventory.class,
                    StonecutterInventory.class,
                    LoomInventory.class,
                    CartographyInventory.class,
                    EnchantingInventory.class,
                    MerchantInventory.class,
                    AnvilView.class,
                    EnchantmentView.class,
                    MerchantView.class,
                    StonecutterView.class,
                    LoomView.class);

    private static String holder(Inventory top) {
        if (top instanceof MerchantInventory) {
            return "unchecked"; // a known difference: no villager wrapper is an InventoryHolder
        }
        InventoryHolder holder = top.getHolder();
        if (holder == null) {
            return "null";
        }
        if (holder instanceof Entity entity) {
            return entity.getType().name();
        }
        return holder instanceof BlockState state ? state.getType().name() : "other";
    }

    /** A location relative to the block the player stands in. */
    private static String place(Location at, Player player) {
        if (at == null) {
            return "null";
        }
        Location from = player.getLocation();
        return (at.getBlockX() - from.getBlockX())
                + ","
                + (at.getBlockY() - from.getBlockY())
                + ","
                + (at.getBlockZ() - from.getBlockZ());
    }

    // --- the placed stations -------------------------------------------------------------------

    private static final List<Material> PLACED =
            List.of(
                    Material.CRAFTING_TABLE,
                    Material.ANVIL,
                    Material.GRINDSTONE,
                    Material.SMITHING_TABLE,
                    Material.STONECUTTER,
                    Material.LOOM,
                    Material.CARTOGRAPHY_TABLE,
                    Material.ENCHANTING_TABLE);

    private String placed = "none";

    private int next;

    private Player walker;

    private void startPlaced(Player joined) {
        walker = joined;
        walker.setGameMode(GameMode.CREATIVE);
        walker.teleport(new Location(walker.getWorld(), 100.5, 100, 100.5));
        walker.getWorld().getBlockAt(100, 99, 100).setType(Material.STONE);
        // Under the stations too: an anvil falls.
        walker.getWorld().getBlockAt(101, 99, 100).setType(Material.STONE);
        walker.setFlying(false);
        walker.sendMessage("wg: welcome");
        next = 0;
        later(40, this::nextStation);
    }

    private void nextStation() {
        Block block = walker.getWorld().getBlockAt(101, 100, 100);
        walker.getInventory().clear();
        if (next < PLACED.size()) {
            Material type = PLACED.get(next++);
            placed = type.name();
            block.setType(type);
            later(5, () -> walker.sendMessage("wg: use 101 100 100 4"));
        } else if (next == PLACED.size()) {
            next++;
            placed = "TRADER";
            block.setType(Material.AIR);
            Bukkit.dispatchCommand(
                    Bukkit.getConsoleSender(),
                    "summon minecraft:wandering_trader 101.5 100 100.5 {NoAI:1b,NoGravity:1b,"
                            + "Offers:{Recipes:[{buy:{id:\"minecraft:emerald\",count:1},"
                            + "sell:{id:\"minecraft:bread\",count:4},maxUses:8}]}}");
            later(
                    10,
                    () -> {
                        Entity trader =
                                walker.getNearbyEntities(4, 4, 4).stream()
                                        .filter(e -> e.getType() == EntityType.WANDERING_TRADER)
                                        .findFirst()
                                        .orElseThrow();
                        walker.sendMessage("wg: click " + trader.getEntityId());
                    });
        } else {
            placed = "none";
            walker.sendMessage("wg: scenario done");
        }
    }

    @EventHandler
    public void onOpen(InventoryOpenEvent event) {
        if (placed.equals("none")) {
            return;
        }
        String name = placed;
        describe(name + " placed event", walker, event.getView());
        later(
                3,
                () -> {
                    InventoryView view = walker.getOpenInventory();
                    describe(name + " placed", walker, view);
                    inside(name, view);
                    walker.closeInventory();
                    later(3, this::nextStation);
                });
    }

    /** The members of the typed inventory and view of a placed station. */
    @SuppressWarnings({"deprecation", "removal"})
    private void inside(String name, InventoryView view) {
        Inventory top = view.getTopInventory();
        if (top instanceof CraftingInventory crafting) {
            crafting.setMatrix(new ItemStack[] {stack(Material.OAK_LOG, 2)});
            say(
                    name
                            + " placed matrix="
                            + crafting.getMatrix().length
                            + " result="
                            + text(crafting.getResult()));
            crafting.setMatrix(new ItemStack[9]);
        }
        if (view instanceof AnvilView anvil) {
            anvil.getTopInventory().setItem(0, stack(Material.IRON_SWORD, 1));
            anvil.getTopInventory().setItem(1, stack(Material.IRON_SWORD, 1));
            say(
                    name
                            + " placed cost="
                            + anvil.getRepairCost()
                            + " items="
                            + anvil.getRepairItemCountCost()
                            + " max="
                            + anvil.getMaximumRepairCost()
                            + " rename="
                            + anvil.getRenameText());
            anvil.setRepairCost(7);
            say(name + " placed cost set=" + anvil.getRepairCost());
            anvil.getTopInventory().setItem(0, null);
            anvil.getTopInventory().setItem(1, null);
        }
        if (view instanceof EnchantmentView table) {
            table.setEnchantmentSeed(12345);
            table.getTopInventory().setItem(stack(Material.IRON_SWORD, 1));
            EnchantmentOffer[] offers = table.getOffers();
            StringBuilder out = new StringBuilder();
            for (EnchantmentOffer offer : offers) {
                out.append(' ').append(offer == null ? "-" : offer.getCost());
            }
            say(name + " placed seed=" + table.getEnchantmentSeed() + " offers=" + out);
            table.getTopInventory().setItem((ItemStack) null);
        }
        if (view instanceof MerchantView trading) {
            MerchantInventory merchant = trading.getTopInventory();
            merchant.setItem(0, stack(Material.EMERALD, 3));
            say(
                    name
                            + " placed index="
                            + merchant.getSelectedRecipeIndex()
                            + " recipe="
                            + (merchant.getSelectedRecipe() == null
                                    ? "null"
                                    : text(merchant.getSelectedRecipe().getResult()))
                            + " "
                            + contents(merchant));
            merchant.setItem(0, null);
        }
    }

    static String contents(Inventory top) {
        StringBuilder out = new StringBuilder("size=" + top.getSize());
        for (int slot = 0; slot < top.getSize(); slot++) {
            out.append(' ').append(slot).append(':').append(text(top.getItem(slot)));
        }
        return out.toString();
    }

    static String text(ItemStack item) {
        return item == null || item.getType().isAir()
                ? "-"
                : item.getType() + "x" + item.getAmount();
    }

    /** What the player carries and what lies around, by type. */
    static String holdings(Player player) {
        Map<String, Integer> carried = new TreeMap<>();
        for (ItemStack item : player.getInventory().getContents()) {
            add(carried, item);
        }
        add(carried, player.getItemOnCursor());
        Map<String, Integer> ground = new TreeMap<>();
        for (Entity entity : near(player)) {
            add(ground, ((Item) entity).getItemStack());
        }
        Map<String, Integer> all = new TreeMap<>(carried);
        ground.forEach((type, amount) -> all.merge(type, amount, Integer::sum));
        return "total=" + all;
    }

    private static void add(Map<String, Integer> to, ItemStack item) {
        if (item != null && !item.getType().isAir()) {
            to.merge(item.getType().name(), item.getAmount(), Integer::sum);
        }
    }

    private static List<Entity> near(Player player) {
        return player.getNearbyEntities(32, 32, 32).stream()
                .filter(entity -> entity instanceof Item)
                .toList();
    }

    static void clean(Player player) {
        player.getInventory().clear();
        player.setItemOnCursor(null);
        near(player).forEach(Entity::remove);
    }

    void later(int ticks, Runnable task) {
        Bukkit.getScheduler().runTaskLater(this, task, ticks);
    }

    void say(String text) {
        getLogger().info("station: " + text);
    }
}
