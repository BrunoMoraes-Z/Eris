// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.actiondrive;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockShearEntityEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-043): when {@code ErisBot} joins it makes him eat and drink, sleep and get up, shear
 * (by hand and by dispenser) and fish with real client packets, and reports what the events said
 * and what was left. Random values (drop amounts, waits, loot) are reported by kind or replaced by
 * the listener. Every wait is for a condition. The scenario is read from {@code
 * plugins/ActionDrive/scenario.txt}: {@code consume-bed} or {@code shear-fish}.
 */
public final class ActionDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;
    private static final int TIMEOUT = 3000;

    /** What the listeners do with the next events. */
    private enum Act {
        ALLOW,
        CANCEL,
        CANCEL_ONCE,
        EDIT,
        REPLACE,
        HAND,
        DENY,
        FORCE
    }

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();
    private Act act = Act.ALLOW;
    private Player bot;
    private World world;
    private boolean started;
    private int markers;
    private boolean cancelledOnce;
    private boolean reelOnBite;
    private String reelCue;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
        later(20, this::stage);
    }

    private void stage() {
        getServer()
                .dispatchCommand(getServer().getConsoleSender(), "forceload add 208 182 255 246");
        awaitChunks(getServer().getWorlds().get(0));
    }

    private void awaitChunks(World stage) {
        for (int cx = 208 >> 4; cx <= 255 >> 4; cx++) {
            for (int cz = 182 >> 4; cz <= 246 >> 4; cz++) {
                if (!stage.isChunkLoaded(cx, cz)) {
                    later(5, () -> awaitChunks(stage));
                    return;
                }
            }
        }
        for (int x = 208; x <= 255; x++) {
            for (int z = 182; z <= 246; z++) {
                stage.getBlockAt(x, Y, z).setType(Material.OBSIDIAN);
            }
        }
        say("staged");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("action: " + text);
    }

    private static String stack(ItemStack item) {
        return item == null || item.getType() == Material.AIR
                ? "none"
                : item.getType().name() + "x" + item.getAmount();
    }

    // ---- listeners ----------------------------------------------------------------------------

    private boolean refuses() {
        if (act == Act.CANCEL) {
            return true;
        }
        if (act == Act.CANCEL_ONCE && !cancelledOnce) {
            cancelledOnce = true;
            return true;
        }
        return false;
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onConsume(PlayerItemConsumeEvent event) {
        events.add("consume item=" + stack(event.getItem()) + " hand=" + event.getHand());
        if (refuses()) {
            event.setCancelled(true);
        } else if (act == Act.EDIT) {
            event.setItem(new ItemStack(Material.APPLE, 5));
        } else if (act == Act.REPLACE) {
            event.setReplacement(new ItemStack(Material.STICK, 7));
        } else if (act == Act.HAND) {
            event.getPlayer().getInventory().setItemInMainHand(new ItemStack(Material.DIRT, 4));
        }
    }

    @EventHandler
    public void onBedEnter(PlayerBedEnterEvent event) {
        String text = "enter result=" + event.getBedEnterResult() + " bed=" + at(event.getBed());
        if (act == Act.DENY) {
            event.setUseBed(Event.Result.DENY);
        } else if (act == Act.FORCE) {
            event.setUseBed(Event.Result.ALLOW);
        } else if (act == Act.CANCEL) {
            event.setCancelled(true);
        }
        events.add(text + " use=" + event.useBed());
    }

    // Paper still has the deprecated spawn flag and passes true; it is compared with Eris.
    @SuppressWarnings("removal")
    @EventHandler
    public void onBedLeave(PlayerBedLeaveEvent event) {
        if (refuses()) {
            event.setCancelled(true);
        }
        // The game asks again every tick while a refused player should be up: one row each.
        String text =
                "leave bed="
                        + at(event.getBed())
                        + " spawn="
                        + event.shouldSetSpawnLocation()
                        + " cancelled="
                        + event.isCancelled();
        if (!events.contains(text)) {
            events.add(text);
        }
    }

    private static String at(org.bukkit.block.Block block) {
        return block.getX() + "," + block.getY() + "," + block.getZ();
    }

    /** A bogged drops mushrooms of a random colour: the colour is left out. */
    private static String anyColour(String text) {
        return text.replaceAll("(RED|BROWN)_MUSHROOM(, (RED|BROWN)_MUSHROOM)?", "MUSHROOM");
    }

    private static String kinds(List<ItemStack> items) {
        TreeSet<String> kinds = new TreeSet<>();
        items.forEach(item -> kinds.add(item.getType().name()));
        return kinds.toString();
    }

    @EventHandler
    public void onShear(PlayerShearEntityEvent event) {
        events.add(
                "shear entity="
                        + event.getEntity().getType()
                        + " item="
                        + event.getItem().getType()
                        + " hand="
                        + event.getHand()
                        + " drops="
                        + (event.getEntity().getType() == EntityType.BOGGED
                                ? anyColour(kinds(event.getDrops()))
                                : kinds(event.getDrops())));
        if (refuses()) {
            event.setCancelled(true);
        } else if (act == Act.EDIT) {
            event.setDrops(List.of(new ItemStack(Material.STICK, 3)));
        }
    }

    @EventHandler
    public void onBlockShear(BlockShearEntityEvent event) {
        events.add(
                "dispenser="
                        + at(event.getBlock())
                        + " entity="
                        + event.getEntity().getType()
                        + " item="
                        + event.getTool().getType()
                        + " drops="
                        + kinds(event.getDrops()));
        if (refuses()) {
            event.setCancelled(true);
        } else if (act == Act.EDIT) {
            event.setDrops(List.of(new ItemStack(Material.STICK, 3)));
        }
    }

    @EventHandler
    public void onFish(PlayerFishEvent event) {
        PlayerFishEvent.State state = event.getState();
        String text = "fish " + state;
        if (event.getHand() != null) {
            text += " hand=" + event.getHand();
        }
        boolean waiting =
                state == PlayerFishEvent.State.LURED
                        || state == PlayerFishEvent.State.BITE
                        || state == PlayerFishEvent.State.FAILED_ATTEMPT;
        if (state == PlayerFishEvent.State.CAUGHT_ENTITY) {
            text += " caught=" + event.getCaught().getType();
        }
        if (state == PlayerFishEvent.State.CAUGHT_FISH) {
            int experience = event.getExpToDrop();
            text +=
                    " caught="
                            + event.getCaught().getType()
                            + " exp="
                            + (experience >= 1 && experience <= 6 ? "natural" : experience);
            if (act == Act.EDIT || act == Act.CANCEL_ONCE) {
                ((Item) event.getCaught()).setItemStack(new ItemStack(Material.DIAMOND, 2));
                event.setExpToDrop(0);
            }
        }
        // A bite may be missed and tried again: the waiting states are listed once.
        if (!waiting || !events.contains(text)) {
            events.add(text);
        }
        boolean refusedCatch =
                act == Act.CANCEL_ONCE
                        && state == PlayerFishEvent.State.CAUGHT_FISH
                        && !cancelledOnce;
        if (refusedCatch) {
            cancelledOnce = true;
            reelOnBite = true;
        }
        if (act == Act.CANCEL || refusedCatch) {
            event.setCancelled(true);
        } else if (state == PlayerFishEvent.State.BITE && reelOnBite) {
            reelOnBite = false;
            later(1, () -> bot.sendMessage(reelCue));
        }
    }

    // ---- the step queue -----------------------------------------------------------------------

    private void later(int ticks, Runnable task) {
        Bukkit.getScheduler().runTaskLater(this, task, ticks);
    }

    private void run() {
        Consumer<Runnable> step = steps.poll();
        if (step != null) {
            step.accept(this::run);
        }
    }

    private void then(int ticksAfter, Runnable task) {
        steps.add(next -> {
            try {
                task.run();
            } catch (Throwable t) {
                say("step threw " + t);
                getLogger().log(java.util.logging.Level.WARNING, "step", t);
            }
            later(ticksAfter, next);
        });
    }

    private void until(String what, BooleanSupplier condition) {
        steps.add(next -> poll(what, condition, TIMEOUT, next));
    }

    private void poll(String what, BooleanSupplier condition, int left, Runnable next) {
        boolean met = false;
        try {
            met = condition.getAsBoolean();
        } catch (Throwable t) {
            say("condition threw " + t);
        }
        if (met) {
            later(1, next);
        } else if (left <= 0) {
            say("TIMEOUT " + what);
            later(1, next);
        } else {
            later(1, () -> poll(what, condition, left - 1, next));
        }
    }

    /** A console command typed by the harness, awaited with a marker block set after it. */
    private void console(String command) {
        int number = ++markers;
        Material marker = number % 2 == 0 ? Material.GOLD_BLOCK : Material.IRON_BLOCK;
        int x = 210 + number % 8;
        then(
                1,
                () -> {
                    bot.sendMessage("wg: console " + command);
                    bot.sendMessage(
                            "wg: console setblock "
                                    + x
                                    + " "
                                    + (Y + 6)
                                    + " 186 "
                                    + marker.getKey());
                });
        until("marker after " + command, () -> world.getBlockAt(x, Y + 6, 186).getType() == marker);
        then(1, () -> world.getBlockAt(x, Y + 6, 186).setType(Material.AIR));
    }

    private void begin(Act what) {
        then(
                2,
                () -> {
                    events.clear();
                    act = what;
                    cancelledOnce = false;
                    reelOnBite = false;
                });
    }

    private void report(String label, Supplier<String> state) {
        then(
                2,
                () -> {
                    say(label + ": events=" + events + " | " + state.get());
                    act = Act.ALLOW;
                });
    }

    private void cue(String cue) {
        then(1, () -> bot.sendMessage(cue));
    }

    private void stand(double x, double z) {
        then(10, () -> bot.teleport(new Location(world, x, Y + 1, z)));
    }

    @Override
    public boolean onCommand(
            org.bukkit.command.CommandSender sender,
            org.bukkit.command.Command command,
            String label,
            String[] args) {
        return true;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT) || started) {
            return;
        }
        started = true;
        bot = event.getPlayer();
        world = bot.getWorld();
        bot.sendMessage("wg: welcome");
        String scenario;
        try {
            scenario = Files.readString(Path.of(getDataFolder().getPath(), "scenario.txt")).trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        then(
                20,
                () -> {
                    bot.setGameMode(GameMode.SURVIVAL);
                    bot.teleport(new Location(world, 236.5, Y + 1, 186.5));
                    bot.setOp(true);
                });
        then(40, () -> bot.sendMessage("wg: walk 237.5 186.5 playerdone"));
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doWeatherCycle false",
                    "gamerule doDaylightCycle false",
                    "gamerule doMobSpawning false",
                    // Loot of the mobs the fixture removes, and lines that depend on random loot
                    // or on when an item is picked up, would differ between the servers.
                    "gamerule doMobLoot false",
                    "gamerule announceAdvancements false",
                    "gamerule sendCommandFeedback false",
                    "gamerule randomTickSpeed 0",
                    "gamerule playersSleepingPercentage 101",
                    "weather clear",
                    "time set noon",
                    "difficulty normal",
                    "kill @e[type=!minecraft:player]"
                }) {
            console(command);
        }
        if (scenario.equals("consume-bed")) {
            consume();
            beds();
        } else {
            shearing();
            fishing();
        }
        then(1, () -> bot.sendMessage("wg: scenario done"));
        later(40, this::run);
    }

    // ---- consume ------------------------------------------------------------------------------

    private String hands() {
        return "main="
                + stack(bot.getInventory().getItemInMainHand())
                + " off="
                + stack(bot.getInventory().getItemInOffHand())
                + " food="
                + bot.getFoodLevel();
    }

    private void use(String label, Act what, Material item, int amount, boolean offHand) {
        then(
                5,
                () -> {
                    bot.getInventory().clear();
                    bot.setFoodLevel(10);
                    bot.setSaturation(0f);
                    ItemStack held = new ItemStack(item, amount);
                    if (offHand) {
                        bot.getInventory().setItemInOffHand(held);
                    } else {
                        bot.getInventory().setItemInMainHand(held);
                    }
                });
        begin(what);
        cue("wg: bucket 237 " + Y + " 188 1 " + (offHand ? "off" : "main") + " 0 60");
        until(label + " asked", () -> !events.isEmpty());
        then(5, () -> {});
        report(label, this::hands);
    }

    private void consume() {
        use("eat", Act.ALLOW, Material.BREAD, 3, false);
        use("eat refused", Act.CANCEL, Material.BREAD, 3, false);
        use("eat changed item", Act.EDIT, Material.BREAD, 3, false);
        use("eat replacement", Act.REPLACE, Material.BREAD, 3, false);
        use("eat and change hand", Act.HAND, Material.BREAD, 3, false);
        use("drink milk", Act.ALLOW, Material.MILK_BUCKET, 1, false);
        use("drink refused", Act.CANCEL, Material.MILK_BUCKET, 1, false);
        use("off hand", Act.ALLOW, Material.BREAD, 2, true);
    }

    // ---- beds ---------------------------------------------------------------------------------

    private String bed() {
        return "occupied="
                + world.getBlockAt(240, Y + 1, 186)
                        .getBlockData()
                        .getAsString()
                        .contains("occupied=true");
    }

    private void click(String label, Act what) {
        begin(what);
        cue("wg: use 240 " + (Y + 1) + " 186 1");
        until(label + " asked", () -> !events.isEmpty());
        then(3, () -> {});
    }

    private void wake() {
        begin(Act.ALLOW);
        console("time set noon");
        then(5, () -> {});
        console("time set midnight");
    }

    private void beds() {
        console("setblock 239 " + (Y + 1) + " 186 minecraft:red_bed[facing=east,part=foot]");
        console("setblock 240 " + (Y + 1) + " 186 minecraft:red_bed[facing=east,part=head]");
        stand(238.5, 186.5);
        then(2, () -> bot.getInventory().clear());
        click("day", Act.ALLOW);
        report("bed by day", this::bed);
        click("day refused", Act.DENY);
        report("bed by day refused", this::bed);
        click("day forced", Act.FORCE);
        report("bed by day forced", this::bed);
        wake();
        click("night refused", Act.DENY);
        report("bed at night refused", this::bed);
        click("night cancelled", Act.CANCEL);
        report("bed at night cancelled", this::bed);
        click("night", Act.ALLOW);
        report("bed at night", this::bed);
        begin(Act.CANCEL_ONCE);
        console("time set noon");
        until("morning leave", () -> !bed().equals("occupied=true"));
        report("leave in the morning, refused once", this::bed);
        console("time set midnight");
        click("damage sleep", Act.ALLOW);
        begin(Act.ALLOW);
        console("damage " + BOT + " 1");
        until("hurt leave", () -> !events.isEmpty());
        report("leave on damage", this::bed);
        console("summon minecraft:zombie 240.5 " + (Y + 1) + " 189.5 {NoAI:1b}");
        click("monster", Act.ALLOW);
        report("bed beside a monster", this::bed);
        click("monster forced", Act.FORCE);
        report("bed beside a monster forced", this::bed);
        wake();
        console("kill @e[type=minecraft:zombie]");
        stand(236.2, 186.5);
        click("far", Act.ALLOW);
        report("bed too far", this::bed);
    }

    // ---- shearing -----------------------------------------------------------------------------

    private Entity find(EntityType type) {
        for (Entity entity : world.getEntities()) {
            if (entity.getType() == type && entity.isValid()) {
                return entity;
            }
        }
        return null;
    }

    /** The item kinds in the world and in the inventory; amounts of random drops are left out. */
    private String items(boolean exact) {
        Map<String, Integer> items = new TreeMap<>();
        for (Entity entity : world.getEntities()) {
            if (entity instanceof Item item && item.isValid()) {
                ItemStack stack = item.getItemStack();
                items.merge(stack.getType().name(), stack.getAmount(), Integer::sum);
            }
        }
        for (ItemStack stack : bot.getInventory().getContents()) {
            if (stack != null
                    && stack.getType() != Material.AIR
                    && stack.getType() != Material.SHEARS
                    && stack.getType() != Material.FISHING_ROD) {
                items.merge(stack.getType().name(), stack.getAmount(), Integer::sum);
            }
        }
        return exact ? "items=" + items : "items=" + items.keySet();
    }

    private void clean() {
        console("kill @e[type=!minecraft:player]");
        then(30, () -> bot.getInventory().clear());
    }

    private void byHand(String label, Act what, String summon, EntityType type) {
        clean();
        stand(237.5, 186.5);
        console("summon " + summon + " 239.5 " + (Y + 1) + " 186.5 {NoAI:1b}");
        then(2, () -> bot.getInventory().setItemInMainHand(new ItemStack(Material.SHEARS)));
        until(label + " spawned", () -> find(type) != null);
        begin(what);
        then(1, () -> bot.sendMessage("wg: click " + find(type).getEntityId()));
        until(label + " asked", () -> !events.isEmpty());
        then(3, () -> {});
        report(
                label,
                () ->
                        (type == EntityType.BOGGED
                                        ? anyColour(items(false))
                                        : items(what == Act.EDIT))
                                + " cow="
                                + (find(EntityType.COW) != null));
    }

    private void byDispenser(String label, Act what) {
        clean();
        stand(237.5, 186.5);
        console("setblock 244 " + (Y + 2) + " 186 air");
        console("setblock 244 " + (Y + 1) + " 186 air");
        console(
                "setblock 244 "
                        + (Y + 1)
                        + " 186 minecraft:dispenser[facing=east]{Items:[{Slot:0b,id:\"minecraft:shears\",count:1}]}");
        console("summon minecraft:sheep 245.5 " + (Y + 1) + " 186.5 {NoAI:1b}");
        until(label + " spawned", () -> find(EntityType.SHEEP) != null);
        begin(what);
        console("setblock 244 " + (Y + 2) + " 186 minecraft:redstone_block");
        until(label + " asked", () -> !events.isEmpty());
        then(3, () -> {});
        report(label, () -> items(what == Act.EDIT));
        console("setblock 244 " + (Y + 2) + " 186 air");
    }

    private void shearing() {
        byHand("shear sheep", Act.ALLOW, "minecraft:sheep", EntityType.SHEEP);
        byHand("shear sheep refused", Act.CANCEL, "minecraft:sheep", EntityType.SHEEP);
        byHand("shear sheep set drops", Act.EDIT, "minecraft:sheep", EntityType.SHEEP);
        byHand("shear mooshroom", Act.ALLOW, "minecraft:mooshroom", EntityType.MOOSHROOM);
        byHand("shear snow golem", Act.ALLOW, "minecraft:snow_golem", EntityType.SNOW_GOLEM);
        byHand("shear bogged", Act.ALLOW, "minecraft:bogged", EntityType.BOGGED);
        byDispenser("dispenser", Act.ALLOW);
        byDispenser("dispenser refused", Act.CANCEL);
        byDispenser("dispenser set drops", Act.EDIT);
    }

    // ---- fishing ------------------------------------------------------------------------------

    private String bobbers() {
        return "bobber=" + (find(EntityType.FISHING_BOBBER) != null) + " " + items(true);
    }

    private void rod(double x, double z) {
        clean();
        stand(x, z);
        then(5, () -> bot.getInventory().setItemInMainHand(new ItemStack(Material.FISHING_ROD)));
    }

    /** Waits until an event of this state was reported; a click takes a while to arrive. */
    private void awaitFish(String label, String state) {
        until(label, () -> events.stream().anyMatch(e -> e.startsWith("fish " + state)));
    }

    private void fishing() {
        console("fill 243 " + (Y - 3) + " 189 251 " + Y + " 197 minecraft:obsidian");
        console("fill 244 " + (Y - 2) + " 190 250 " + Y + " 196 minecraft:water");
        String water = "wg: bucket 243 " + Y + " 193 1 main -90 35";
        then(1, () -> reelCue = water);

        rod(242.5, 193.5);
        begin(Act.CANCEL);
        cue(water);
        until("cast refused asked", () -> !events.isEmpty());
        then(10, () -> {});
        report("cast refused", this::bobbers);

        rod(242.5, 193.5);
        begin(Act.ALLOW);
        cue(water);
        awaitFish("cast", "FISHING");
        then(40, () -> {});
        then(1, () -> act = Act.CANCEL);
        cue(water);
        awaitFish("reel refused asked", "REEL_IN");
        then(10, () -> {});
        report("reel in refused", this::bobbers);
        begin(Act.ALLOW);
        cue(water);
        until("reeled in", () -> find(EntityType.FISHING_BOBBER) == null);
        then(5, () -> {});
        report("reel in", this::bobbers);

        rod(242.5, 193.5);
        begin(Act.EDIT);
        then(1, () -> reelOnBite = true);
        cue(water);
        until("catch", () -> events.stream().anyMatch(e -> e.startsWith("fish CAUGHT_FISH")));
        then(20, () -> {});
        report("catch changed", this::bobbers);

        rod(242.5, 193.5);
        begin(Act.CANCEL_ONCE);
        then(1, () -> reelOnBite = true);
        cue(water);
        until(
                "second catch",
                () -> events.stream().filter(e -> e.startsWith("fish CAUGHT_FISH")).count() == 2);
        then(20, () -> {});
        report("catch refused then taken", this::bobbers);

        String ground = "wg: bucket 243 " + Y + " 186 1 main -90 45";
        rod(238.5, 186.5);
        begin(Act.ALLOW);
        cue(ground);
        awaitFish("cast to the ground", "FISHING");
        then(40, () -> {});
        cue(ground);
        awaitFish("from the ground", "IN_GROUND");
        then(10, () -> {});
        report("reel in from the ground", this::bobbers);

        rod(238.5, 186.5);
        console("summon minecraft:armor_stand 241.5 " + (Y + 1) + " 186.5");
        begin(Act.ALLOW);
        String stand = "wg: bucket 243 " + Y + " 186 1 main -90 10";
        cue(stand);
        awaitFish("cast at the stand", "FISHING");
        then(30, () -> {});
        cue(stand);
        awaitFish("from the stand", "CAUGHT_ENTITY");
        then(10, () -> {});
        report("reel in an entity", this::bobbers);
    }
}
