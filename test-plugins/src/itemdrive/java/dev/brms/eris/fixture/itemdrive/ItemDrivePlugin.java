// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.itemdrive;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.Hopper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-044): when {@code ErisBot} joins it stages deaths, dropped items, hoppers and
 * travel, and reports what is on the ground and in the inventories. The game does everything with
 * {@code /kill}, {@code /summon}, {@code /tp} and hoppers: the fixture calls no event and never
 * writes {@code GP_ITEMOWNER}. A second client, {@code Stranger}, may be online.
 *
 * <p>The scenario is read from {@code plugins/ItemDrive/scenario.txt}: {@code lock}, {@code
 * merge-larger}, {@code edit}, {@code spawn}, {@code keep-essentials}, {@code keep-fixture}, {@code
 * grave}, {@code partial} (ADR-049: repeated partial changes in a death) or {@code overfill}
 * (ADR-049: a chest set past its limit through a view).
 *
 * <p>In the {@code grave} scenario the bot dies once for each way a grave plugin can take the items
 * in {@code PlayerDeathEvent}. The fixture keeps the stacks as the API hands them out, without
 * copying them, and reports them long after the event.
 */
public final class ItemDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final String STRANGER = "Stranger";
    private static final int Y = 208;

    private static final double DEATH_X = 222.5;
    private static final double DEATH_Z = 206.5;
    private static final double PICKUP_Z = 200.5;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();

    private String scenario;
    private World world;

    private boolean editing;
    private boolean cancelBones;
    private boolean refused;
    private boolean traveling;
    private final List<String> travelSpawns = new ArrayList<>();
    private final List<String> despawns = new ArrayList<>();
    private String lastDrops = "none";
    private String grave;
    private String graveSeen = "no event";
    private final List<ItemStack> store = new ArrayList<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("item: " + text);
    }

    // ---- events ---------------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.LOW)
    public void onDeathEdit(EntityDeathEvent event) {
        if (editing) {
            List<ItemStack> drops = event.getDrops();
            drops.removeIf(
                    s -> s.getType() == Material.IRON_INGOT || s.getType() == Material.APPLE);
            for (ItemStack stack : drops) {
                if (stack.getType() == Material.DIAMOND || stack.getType() == Material.EMERALD) {
                    stack.setAmount(stack.getAmount() / 2);
                }
            }
            drops.add(new ItemStack(Material.TORCH, 3));
        }
        if ("keep-fixture".equals(scenario) && event instanceof PlayerDeathEvent died) {
            died.setKeepInventory(true);
            died.getDrops().clear();
        }
    }

    /** What grave plugins do, one way for each death of the {@code grave} scenario. */
    @EventHandler(priority = EventPriority.NORMAL)
    @SuppressWarnings("deprecation") // setType is what the retype ways are about
    public void onGrave(PlayerDeathEvent event) {
        if (grave == null) {
            return;
        }
        Player dead = event.getEntity();
        PlayerInventory inventory = dead.getInventory();
        List<ItemStack> drops = event.getDrops();
        graveSeen =
                changesBeforeReading(grave)
                        ? "unread"
                        : "listedInInventory="
                                + drops.stream().allMatch(drop -> holds(inventory, drop))
                                + " drops="
                                + texts(drops)
                                + " inventory="
                                + inventory(dead);
        switch (grave) {
            // ADR-049: a listed stack emptied or retyped through a view, then the list read or not.
            case "empty" -> inventory.getItem(0).setAmount(0);
            case "emptyread" -> {
                inventory.getItem(0).setAmount(0);
                graveSeen = "after=" + texts(drops);
            }
            case "retype" -> inventory.getItem(0).setType(Material.EMERALD);
            case "retyperead" -> {
                inventory.getItem(0).setType(Material.EMERALD);
                graveSeen = "after=" + texts(drops);
            }
            // Stored without clearing: the drops are picked up again later.
            case "store" -> keep(inventory.getContents());
            case "both" -> {
                keep(inventory.getContents());
                inventory.clear();
                drops.clear();
            }
            case "probe" -> {
                for (ItemStack drop : drops) {
                    if (!holds(inventory, drop)) {
                        store.add(drop);
                    }
                }
                keep(inventory.getContents());
                inventory.clear();
                event.setKeepInventory(true);
                drops.clear();
            }
            case "full" -> {
                List<ItemStack> present = new ArrayList<>();
                for (ItemStack stack : inventory.getContents()) {
                    if (stack != null) {
                        present.add(stack);
                    }
                }
                store.addAll(present.subList(0, 4));
                List<ItemStack> over = present.subList(4, present.size());
                inventory.clear();
                event.setKeepInventory(true);
                drops.clear();
                drops.addAll(over);
            }
            case "drops" -> {
                store.addAll(drops);
                drops.clear();
            }
            case "inventory" -> inventory.clear();
            case "rule" -> {
                keep(inventory.getContents());
                inventory.clear();
                event.setKeepInventory(false);
                drops.clear();
            }
            case "toll" -> {
                inventory.getItem(0).setAmount(2);
                inventory.getItem(1).setAmount(0);
            }
            // ADR-049: repeated partial changes of one listed stack, the list never read.
            case "removetwice" -> {
                inventory.removeItem(new ItemStack(Material.DIAMOND, 2));
                inventory.removeItem(new ItemStack(Material.DIAMOND, 2));
            }
            case "removeadd" -> {
                inventory.removeItem(new ItemStack(Material.DIAMOND, 2));
                inventory.addItem(new ItemStack(Material.DIAMOND, 2));
            }
            case "addtwice" -> {
                inventory.addItem(new ItemStack(Material.DIAMOND, 2));
                inventory.addItem(new ItemStack(Material.DIAMOND, 2));
            }
            default -> {
                drops.remove(0);
                event.getItemsToKeep().add(inventory.getItem(0).clone());
            }
        }
    }

    /**
     * The ways that change a stack before anything reads the drop list: two never read it, two read
     * it afterwards. Neither the header of the grave listener nor the monitor listener may read it.
     */
    private static boolean changesBeforeReading(String mode) {
        return switch (mode) {
            case "empty", "emptyread", "retype", "retyperead" -> true;
            case "removetwice", "removeadd", "addtwice" -> true;
            default -> false;
        };
    }

    private static boolean holds(PlayerInventory inventory, ItemStack wanted) {
        for (ItemStack stack : inventory.getContents()) {
            if (stack != null && wanted.equals(stack) && stack.equals(wanted)) {
                return true;
            }
        }
        return false;
    }

    /** Keeps the stacks themselves, as a grave plugin that does not copy them. */
    private void keep(ItemStack[] stacks) {
        for (ItemStack stack : stacks) {
            if (stack != null) {
                store.add(stack);
            }
        }
    }

    private static String texts(List<ItemStack> stacks) {
        List<String> found = new ArrayList<>();
        for (ItemStack stack : stacks) {
            if (stack != null && !stack.getType().isAir()) {
                found.add(text(stack));
            }
        }
        found.sort(null);
        return "[" + String.join(" ", found) + "]";
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent event) {
        if (grave != null && changesBeforeReading(grave)) {
            return;
        }
        List<String> drops = new ArrayList<>();
        for (ItemStack stack : event.getDrops()) {
            drops.add(text(stack));
        }
        drops.sort(null);
        lastDrops = String.join(" ", drops);
    }

    @EventHandler
    public void onSpawn(ItemSpawnEvent event) {
        if (cancelBones && event.getEntity().getItemStack().getType() == Material.BONE) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAnySpawn(EntitySpawnEvent event) {
        EntityType type = event.getEntity().getType();
        if (traveling && (type == EntityType.ITEM || type == EntityType.COW)) {
            travelSpawns.add(type.name());
        }
    }

    @EventHandler
    public void onDespawn(ItemDespawnEvent event) {
        Material type = event.getEntity().getItemStack().getType();
        despawns.add(type.name());
        if (type == Material.EMERALD && !refused) {
            refused = true;
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        Player bot = event.getPlayer();
        world = bot.getWorld();
        bot.sendMessage("wg: welcome");
        try {
            scenario = Files.readString(Path.of(getDataFolder().getPath(), "scenario.txt")).trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if ("keep-essentials".equals(scenario)) {
            bot.addAttachment(this, "essentials.keepinv", true);
        }
        then(
                20,
                () -> {
                    bot().setGameMode(GameMode.CREATIVE);
                    floor();
                    bot().teleport(new Location(world, DEATH_X, Y + 1, DEATH_Z));
                    bot().setOp(true);
                });
        then(40, () -> bot().sendMessage("wg: walk 223.5 206.5 itemdone"));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doMobSpawning false",
                    "gamerule doDaylightCycle false",
                    "gamerule doWeatherCycle false",
                    "gamerule announceAdvancements false",
                    "spawnpoint " + BOT + " 200 " + (Y + 1) + " 236",
                    kill() + " @e[type=!minecraft:player]"
                }) {
            console(command);
        }
        then(
                20,
                () -> {
                    bot().setGameMode(GameMode.SURVIVAL);
                    bot().getInventory().clear();
                    Player stranger = Bukkit.getPlayerExact(STRANGER);
                    if (stranger != null) {
                        stranger.setGameMode(GameMode.SURVIVAL);
                        stranger.getInventory().clear();
                    }
                });
        if (Bukkit.getPlayerExact(STRANGER) != null) {
            console("tp " + STRANGER + " 250.5 " + (Y + 1) + " 236.5");
        }
        switch (scenario) {
            case "lock" -> lock();
            case "merge-larger" -> mergeLarger();
            case "edit" -> edit();
            case "spawn" -> spawns();
            case "grave" -> graves();
            case "partial" -> partials();
            case "overfill" -> overfill();
            default -> keep();
        }
        then(1, () -> bot().sendMessage("wg: scenario done"));
        later(40, this::run);
    }

    /** The walking client reports that its step ended. */
    @Override
    public boolean onCommand(
            org.bukkit.command.CommandSender sender,
            org.bukkit.command.Command command,
            String label,
            String[] args) {
        return true;
    }

    /**
     * EssentialsX takes {@code /kill}, as on Paper, and the game's command is then {@code
     * minecraft:kill}. Eris has that name only while a plugin has taken the plain one.
     */
    private String kill() {
        return "keep-essentials".equals(scenario) ? "minecraft:kill" : "kill";
    }

    private Player bot() {
        return Bukkit.getPlayerExact(BOT);
    }

    // ---- scenarios ------------------------------------------------------------------------------

    /** GriefPrevention's lock: the drops, merges, hoppers and pickups of a death. */
    private void lock() {
        // Both hoppers stand disabled until their stage.
        block(240, 200, "minecraft:hopper[facing=down]", 241);
        block(250, 200, "minecraft:hopper[facing=down]", 251);
        die(
                new ItemStack(Material.DIAMOND, 5),
                new ItemStack(Material.IRON_INGOT, 16),
                new ItemStack(Material.GOLD_INGOT, 3),
                new ItemStack(Material.STONE, 64),
                new ItemStack(Material.DIAMOND_SWORD, 1),
                new ItemStack(Material.OAK_LOG, 7));
        then(1, () -> say("death drops: " + lastDrops));
        // Past the three seconds in which GriefPrevention claims a spawning item.
        after(60, () -> say("death ground: " + ground(DEATH_X, DEATH_Z, 20)));
        gather(DEATH_X, DEATH_Z, DEATH_X, Y + 1, PICKUP_Z);
        summonItem(DEATH_X, Y + 1, PICKUP_Z, "minecraft:diamond", 3, "");
        summonItem(232.5, Y + 1, PICKUP_Z, "minecraft:diamond", 5, "");
        summonItem(232.5, Y + 1, PICKUP_Z, "minecraft:diamond", 20, "");
        after(
                100,
                () -> {
                    say("merge locked: " + ground(DEATH_X, PICKUP_Z, 3));
                    say("merge control: " + ground(232.5, PICKUP_Z, 3));
                    clearGround(232.5, PICKUP_Z, 3);
                });
        // The hoppers.
        gather(DEATH_X, PICKUP_Z, 240.5, Y + 2.3, PICKUP_Z);
        summonItem(250.5, Y + 2.3, PICKUP_Z, "minecraft:emerald", 9, "");
        console("setblock 241 " + (Y + 1) + " 200 minecraft:air");
        console("setblock 251 " + (Y + 1) + " 200 minecraft:air");
        after(
                200,
                () -> {
                    say(
                            "hopper locked: took="
                                    + hopper(240)
                                    + " left="
                                    + ground(240.5, PICKUP_Z, 3));
                    say(
                            "hopper control: took="
                                    + hopper(250)
                                    + " left="
                                    + ground(250.5, PICKUP_Z, 3));
                });
        console("setblock 241 " + (Y + 1) + " 200 minecraft:redstone_block");
        gather(240.5, PICKUP_Z, DEATH_X, Y + 1, PICKUP_Z);
        if (Bukkit.getPlayerExact(STRANGER) != null) {
            console("tp " + STRANGER + " " + DEATH_X + " " + (Y + 1) + " " + PICKUP_Z);
            after(
                    60,
                    () ->
                            say(
                                    "stranger: has="
                                            + inventory(Bukkit.getPlayerExact(STRANGER))
                                            + " ground="
                                            + ground(DEATH_X, PICKUP_Z, 3)));
            console("tp " + STRANGER + " 250.5 " + (Y + 1) + " 236.5");
        }
        console("tp " + BOT + " " + DEATH_X + " " + (Y + 1) + " " + PICKUP_Z);
        after(
                60,
                () ->
                        say(
                                "owner: has="
                                        + inventory(bot())
                                        + " ground="
                                        + ground(DEATH_X, PICKUP_Z, 3)));
    }

    /** A free stack larger than the locked one beside it: the two servers merge differently. */
    private void mergeLarger() {
        die(new ItemStack(Material.DIAMOND, 5));
        after(60, () -> {});
        gather(DEATH_X, DEATH_Z, DEATH_X, Y + 1, PICKUP_Z);
        summonItem(DEATH_X, Y + 1, PICKUP_Z, "minecraft:diamond", 20, "");
        after(
                100,
                () -> {
                    say(
                            "merge larger: diamonds="
                                    + diamonds(false)
                                    + " lockKept="
                                    + (diamonds(true) >= 5));
                    say("merge larger detail: " + ground(DEATH_X, PICKUP_Z, 3));
                });
    }

    /** The diamonds at the pickup spot, all of them or those under a death lock. */
    private int diamonds(boolean locked) {
        return items(DEATH_X, PICKUP_Z, 3).stream()
                .filter(item -> !locked || !item.getMetadata("GP_ITEMOWNER").isEmpty())
                .mapToInt(item -> item.getItemStack().getAmount())
                .sum();
    }

    /** A listener removes one drop, halves one and adds one, for the bot and for a cow. */
    private void edit() {
        then(1, () -> editing = true);
        die(
                new ItemStack(Material.DIAMOND, 6),
                new ItemStack(Material.IRON_INGOT, 16),
                new ItemStack(Material.GOLD_INGOT, 3));
        then(1, () -> say("edit player drops: " + lastDrops));
        after(
                60,
                () -> {
                    say("edit player ground: " + ground(DEATH_X, DEATH_Z, 20));
                    clearGround(DEATH_X, DEATH_Z, 20);
                });
        console(
                "summon minecraft:cow 230.5 "
                        + (Y + 1)
                        + " 206.5 {NoAI:1b,DeathLootTable:\"minecraft:empty\",HandItems:[{id:"
                        + "\"minecraft:emerald\",count:4},{id:\"minecraft:apple\",count:2}],"
                        + "HandDropChances:[2.0f,2.0f],ArmorItems:[{},{},{},{id:"
                        + "\"minecraft:carved_pumpkin\",count:1}],"
                        + "ArmorDropChances:[2.0f,2.0f,2.0f,2.0f]}");
        console(kill() + " @e[type=minecraft:cow]");
        then(1, () -> say("edit cow drops: " + lastDrops));
        after(60, () -> say("edit cow ground: " + ground(230.5, DEATH_Z, 8)));
    }

    /** A cancelled spawn, a trip to the nether and a refused despawn. */
    private void spawns() {
        then(1, () -> cancelBones = true);
        summonItem(230.5, Y + 1, PICKUP_Z, "minecraft:bone", 2, "");
        summonItem(232.5, Y + 1, PICKUP_Z, "minecraft:string", 3, "");
        after(
                40,
                () -> {
                    say("cancel: " + ground(231.5, PICKUP_Z, 4));
                    clearGround(231.5, PICKUP_Z, 4);
                });
        console("execute in minecraft:the_nether run forceload add 0 0 15 15");
        summonItem(230.5, Y + 1, PICKUP_Z, "minecraft:flint", 2, "Tags:[\"traveller\"],");
        console("summon minecraft:cow 232.5 " + (Y + 1) + " 200.5 {NoAI:1b,Tags:[\"traveller\"]}");
        then(100, () -> traveling = true);
        console("execute in minecraft:the_nether run tp @e[tag=traveller] 8.5 129 8.5");
        after(
                100,
                () -> {
                    traveling = false;
                    say("travel: spawn events=" + travelSpawns + " nether=" + nether());
                });
        then(1, () -> despawns.clear());
        summonItem(230.5, Y + 1, PICKUP_Z, "minecraft:emerald", 1, "Age:5990s,");
        summonItem(236.5, Y + 1, PICKUP_Z, "minecraft:feather", 1, "Age:5990s,");
        after(
                120,
                () -> {
                    List<String> asked = new ArrayList<>(despawns);
                    asked.sort(null);
                    say("despawn: events=" + asked + " ground=" + ground(233.5, PICKUP_Z, 5));
                });
    }

    private void partials() {
        graveDeath("removetwice");
        graveDeath("removeadd");
        graveDeath("addtwice");
    }

    /** Sets a chest slot to 127 through a view; the test restarts the server and reads it. */
    private void overfill() {
        console("forceload add 222 220");
        then(
                20,
                () -> {
                    Block block = world.getBlockAt(222, Y + 1, 220);
                    block.setType(Material.CHEST);
                    Inventory chest = ((Chest) block.getState()).getInventory();
                    chest.setItem(0, new ItemStack(Material.DIAMOND, 5));
                    ItemStack view = chest.getItem(0);
                    view.setAmount(127);
                    say(
                            "overfill set: view="
                                    + view.getAmount()
                                    + " slot="
                                    + chest.getItem(0).getAmount());
                });
    }

    /** One death for each way a grave plugin takes the items. */
    private void graves() {
        graveDeath("both");
        graveDeath("probe");
        graveDeath("full");
        graveDeath("drops");
        graveDeath("inventory");
        console("gamerule keepInventory true");
        graveDeath("rule");
        console("gamerule keepInventory false");
        graveDeath("toll");
        graveDeath("empty");
        graveDeath("emptyread");
        graveDeath("retype");
        graveDeath("retyperead");
        graveDeath("store");
        pickUpAgain();
        graveDeath("twin");
    }

    private void graveDeath(String mode) {
        console("tp " + BOT + " " + DEATH_X + " " + (Y + 1) + " " + DEATH_Z);
        after(
                20,
                () -> {
                    PlayerInventory inventory = bot().getInventory();
                    inventory.clear();
                    if ("twin".equals(mode)) {
                        inventory.setItem(0, new ItemStack(Material.STONE, 3));
                        inventory.setItem(1, new ItemStack(Material.STONE, 3));
                    } else {
                        inventory.setItem(0, new ItemStack(Material.DIAMOND, 5));
                        inventory.setItem(1, new ItemStack(Material.IRON_INGOT, 16));
                        inventory.setItem(9, new ItemStack(Material.GOLD_INGOT, 3));
                        inventory.setItem(35, new ItemStack(Material.STONE, 64));
                        inventory.setItem(36, new ItemStack(Material.IRON_BOOTS, 1));
                        inventory.setItem(40, new ItemStack(Material.OAK_LOG, 7));
                    }
                    store.clear();
                    graveSeen = "no event";
                    grave = mode;
                });
        console(kill() + " " + BOT);
        then(20, () -> bot().sendMessage("wg: respawn"));
        after(
                60,
                () -> {
                    say("grave " + mode + " seen: " + graveSeen);
                    say(
                            "grave "
                                    + mode
                                    + ": store="
                                    + texts(store)
                                    + " ground="
                                    + totals(DEATH_X, DEATH_Z, 20)
                                    + " has="
                                    + inventory(bot()));
                    if (!"store".equals(mode)) {
                        clearGround(DEATH_X, DEATH_Z, 20);
                    }
                    grave = null;
                });
        then(10, () -> {});
    }

    /** The bot picks up what the {@code store} death dropped; the stored stacks are read again. */
    private void pickUpAgain() {
        gather(DEATH_X, DEATH_Z, DEATH_X, Y + 1, PICKUP_Z);
        console("tp " + BOT + " " + DEATH_X + " " + (Y + 1) + " " + PICKUP_Z);
        after(
                100,
                () -> {
                    say(
                            "grave picked: store="
                                    + texts(store)
                                    + " ground="
                                    + totals(DEATH_X, PICKUP_Z, 20)
                                    + " has="
                                    + inventory(bot()));
                    clearGround(DEATH_X, PICKUP_Z, 20);
                });
    }

    /** The items near a point summed by type: equal stacks may merge on the ground. */
    private String totals(double x, double z, double radius) {
        Map<String, Integer> sums = new TreeMap<>();
        for (Item item : items(x, z, radius)) {
            ItemStack stack = item.getItemStack();
            sums.merge(stack.getType().name(), stack.getAmount(), Integer::sum);
        }
        List<String> found = new ArrayList<>();
        sums.forEach((type, amount) -> found.add(type + "x" + amount));
        return "[" + String.join(" ", found) + "]";
    }

    /** A plugin asks to keep the inventory and clears the drops. */
    private void keep() {
        die(
                new ItemStack(Material.DIAMOND, 5),
                new ItemStack(Material.IRON_INGOT, 16),
                new ItemStack(Material.OAK_LOG, 7));
        after(
                60,
                () ->
                        say(
                                "keep: ground="
                                        + ground(DEATH_X, DEATH_Z, 20)
                                        + " has="
                                        + inventory(bot())));
    }

    // ---- actions --------------------------------------------------------------------------------

    private void die(ItemStack... carried) {
        console("tp " + BOT + " " + DEATH_X + " " + (Y + 1) + " " + DEATH_Z);
        then(
                20,
                () -> {
                    bot().getInventory().clear();
                    for (int i = 0; i < carried.length; i++) {
                        bot().getInventory().setItem(i, carried[i]);
                    }
                });
        console(kill() + " " + BOT);
        then(20, () -> bot().sendMessage("wg: respawn"));
        then(40, () -> {});
    }

    private void summonItem(double x, double y, double z, String id, int count, String extra) {
        console(
                "summon minecraft:item "
                        + x
                        + " "
                        + y
                        + " "
                        + z
                        + " {"
                        + extra
                        + "Item:{id:\""
                        + id
                        + "\",count:"
                        + count
                        + "}}");
    }

    /** Teleports the items around one point to another, the game's own way. */
    private void gather(double fromX, double fromZ, double x, double y, double z) {
        console(
                "execute positioned "
                        + fromX
                        + " "
                        + (Y + 1)
                        + " "
                        + fromZ
                        + " run tp @e[type=minecraft:item,distance=..20] "
                        + x
                        + " "
                        + y
                        + " "
                        + z);
        then(40, () -> {});
    }

    // ---- observations ---------------------------------------------------------------------------

    private List<Item> items(double x, double z, double radius) {
        List<Item> found = new ArrayList<>();
        for (Entity entity : world.getEntities()) {
            if (entity instanceof Item item && !item.isDead()) {
                Location at = item.getLocation();
                if (Math.hypot(at.getX() - x, at.getZ() - z) <= radius) {
                    found.add(item);
                }
            }
        }
        return found;
    }

    /** The items near a point as a sorted list, each with the owner of its death lock. */
    private String ground(double x, double z, double radius) {
        List<String> found = new ArrayList<>();
        for (Item item : items(x, z, radius)) {
            String owner = "none";
            for (MetadataValue value : item.getMetadata("GP_ITEMOWNER")) {
                Player bot = bot();
                owner = bot != null && bot.getUniqueId().equals(value.value()) ? "bot" : "other";
            }
            found.add(text(item.getItemStack()) + "(" + owner + ")");
        }
        found.sort(null);
        return "[" + String.join(" ", found) + "]";
    }

    private void clearGround(double x, double z, double radius) {
        items(x, z, radius).forEach(Item::remove);
    }

    private String nether() {
        List<String> found = new ArrayList<>();
        for (World other : Bukkit.getWorlds()) {
            if (other.getEnvironment() == World.Environment.NETHER) {
                for (Entity entity : other.getEntities()) {
                    if (entity.getType() == EntityType.ITEM || entity.getType() == EntityType.COW) {
                        found.add(entity.getType().name().toLowerCase(Locale.ROOT));
                    }
                }
            }
        }
        found.sort(null);
        return found.toString();
    }

    private static String text(ItemStack stack) {
        return stack.getType().name() + "x" + stack.getAmount();
    }

    private static String inventory(Player player) {
        List<String> found = new ArrayList<>();
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && !stack.getType().isAir()) {
                found.add(text(stack));
            }
        }
        found.sort(null);
        return "[" + String.join(" ", found) + "]";
    }

    private String hopper(int x) {
        List<String> found = new ArrayList<>();
        if (world.getBlockAt(x, Y + 1, 200).getState() instanceof Hopper state) {
            for (ItemStack stack : state.getInventory().getContents()) {
                if (stack != null && !stack.getType().isAir()) {
                    found.add(text(stack));
                }
            }
        }
        found.sort(null);
        return "[" + String.join(" ", found) + "]";
    }

    // ---- blocks and the step queue --------------------------------------------------------------

    private void floor() {
        for (int x = 196; x <= 256; x++) {
            for (int z = 192; z <= 240; z++) {
                world.getBlockAt(x, Y, z).setType(Material.STONE);
            }
        }
    }

    /** A block held still by a redstone block beside it. */
    private void block(int x, int z, String data, int redstoneX) {
        then(
                2,
                () -> {
                    Block power = world.getBlockAt(redstoneX, Y + 1, z);
                    power.setType(Material.REDSTONE_BLOCK);
                    world.getBlockAt(x, Y + 1, z).setBlockData(Bukkit.createBlockData(data));
                });
    }

    private void later(int ticks, Runnable action) {
        Bukkit.getScheduler().runTaskLater(this, action, ticks);
    }

    private void run() {
        Consumer<Runnable> step = steps.poll();
        if (step != null) {
            step.accept(this::run);
        }
    }

    private void then(int ticksAfter, Runnable action) {
        steps.add(next -> {
            try {
                action.run();
            } catch (Throwable t) {
                say("step threw " + t);
                getLogger().log(java.util.logging.Level.WARNING, "step", t);
            }
            later(ticksAfter, next);
        });
    }

    /** Waits, then acts: {@link #then} acts first and waits afterwards. */
    private void after(int ticks, Runnable action) {
        then(ticks, () -> {});
        then(1, action);
    }

    private void console(String command) {
        then(6, () -> bot().sendMessage("wg: console " + command));
    }
}
