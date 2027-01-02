// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.playerdrive;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-043): when {@code ErisBot} joins it makes the game change his mode, food and health,
 * and a pig's health, and reports the events. It calls no event: modes change by console commands
 * and {@code Player#setGameMode}, food by eating, cake, effects and hunger, health by food, effects
 * and peaceful difficulty. A listener at the lowest priority cancels or edits on request, one at
 * monitor priority records. A recurring source (hunger, healing over time) reports its first event
 * only, and every later one of the step is cancelled so the state stays put. Every wait is for a
 * condition, never for a time. The scenario is read from {@code plugins/PlayerDrive/scenario.txt}:
 * {@code plain} or {@code worldguard}.
 */
public final class PlayerDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;
    private static final int FROM_X = 208;
    private static final int TO_X = 255;
    private static final int FROM_Z = 182;
    private static final int TO_Z = 246;
    private static final int TIMEOUT = 2400;

    /** Which event the current step watches. */
    private enum Watch {
        NONE,
        MODE,
        FOOD,
        HEAL
    }

    private enum Action {
        ALLOW,
        CANCEL,
        EDIT
    }

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();
    private Player bot;
    private World world;

    private Watch watch = Watch.NONE;
    private Action action = Action.ALLOW;
    private double edit;
    private boolean recurring;
    private String watched = BOT;
    private boolean handled;
    private String original;
    private int markers;
    private boolean started;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getConsoleSender().sendMessage("player: enabled");
        stage();
    }

    /**
     * Builds the floor before the client joins, once the chunks are loaded: a floor built during
     * the join generates chunks on the server thread, which can stall it long enough to drop the
     * client.
     */
    private void stage() {
        later(
                20,
                () -> {
                    World stage = getServer().getWorlds().get(0);
                    getServer()
                            .dispatchCommand(
                                    getServer().getConsoleSender(),
                                    "forceload add "
                                            + FROM_X
                                            + " "
                                            + FROM_Z
                                            + " "
                                            + TO_X
                                            + " "
                                            + TO_Z);
                    awaitChunks(stage);
                });
    }

    private void awaitChunks(World stage) {
        for (int cx = FROM_X >> 4; cx <= TO_X >> 4; cx++) {
            for (int cz = FROM_Z >> 4; cz <= TO_Z >> 4; cz++) {
                if (!stage.isChunkLoaded(cx, cz)) {
                    later(5, () -> awaitChunks(stage));
                    return;
                }
            }
        }
        say("chunks loaded");
        for (int x = FROM_X; x <= TO_X; x++) {
            for (int z = FROM_Z; z <= TO_Z; z++) {
                stage.getBlockAt(x, Y, z).setType(Material.OBSIDIAN);
            }
        }
        say("staged");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("player: " + text);
    }

    // ---- listeners ------------------------------------------------------------------------------

    private boolean watching(Watch kind, Entity entity) {
        if (watch != kind) {
            return false;
        }
        return watched.equals(BOT)
                ? entity == bot || entity.getName().equals(BOT)
                : entity.getType().name().equals(watched);
    }

    /**
     * True when this event is the one reported and acted on; later recurring ones are cancelled.
     */
    private boolean first() {
        return !(recurring && handled);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMode(PlayerGameModeChangeEvent event) {
        if (!watching(Watch.MODE, event.getPlayer())) {
            return;
        }
        if (action == Action.CANCEL) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void seeMode(PlayerGameModeChangeEvent event) {
        if (!watching(Watch.MODE, event.getPlayer())) {
            return;
        }
        Object message = event.cancelMessage();
        events.add(
                "mode new="
                        + event.getNewGameMode()
                        + " old="
                        + event.getPlayer().getGameMode()
                        + " cause="
                        + event.getCause()
                        + " message="
                        + (message == null
                                ? "null"
                                : net.kyori.adventure.text.Component.empty().equals(message)
                                        ? "empty"
                                        : "other")
                        + " cancelled="
                        + event.isCancelled());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFood(FoodLevelChangeEvent event) {
        if (!watching(Watch.FOOD, event.getEntity())) {
            return;
        }
        if (!first()) {
            event.setCancelled(true);
            return;
        }
        original =
                "food level="
                        + event.getFoodLevel()
                        + " current="
                        + event.getEntity().getFoodLevel()
                        + " item="
                        + describe(event.getItem());
        if (action == Action.CANCEL) {
            event.setCancelled(true);
        } else if (action == Action.EDIT) {
            event.setFoodLevel((int) edit);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void seeFood(FoodLevelChangeEvent event) {
        if (watching(Watch.FOOD, event.getEntity()) && original != null) {
            events.add(original + " cancelled=" + event.isCancelled());
            original = null;
            handled = true;
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHeal(EntityRegainHealthEvent event) {
        if (!watching(Watch.HEAL, event.getEntity())) {
            return;
        }
        if (!first()) {
            event.setCancelled(true);
            return;
        }
        LivingEntity living = (LivingEntity) event.getEntity();
        original =
                "heal amount="
                        + round(event.getAmount())
                        + " reason="
                        + event.getRegainReason()
                        + " fast="
                        + event.isFastRegen()
                        + " health="
                        + round(living.getHealth());
        if (action == Action.CANCEL) {
            event.setCancelled(true);
        } else if (action == Action.EDIT) {
            event.setAmount(edit);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void seeHeal(EntityRegainHealthEvent event) {
        if (watching(Watch.HEAL, event.getEntity()) && original != null) {
            events.add(original + " cancelled=" + event.isCancelled());
            original = null;
            handled = true;
        }
    }

    private static String describe(ItemStack item) {
        return item == null ? "none" : item.getType() + "x" + item.getAmount();
    }

    private static String round(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    // ---- scenario -------------------------------------------------------------------------------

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
                    "gamerule randomTickSpeed 0",
                    "weather clear",
                    "time set noon",
                    "difficulty normal"
                }) {
            console(command);
        }
        if (scenario.equals("worldguard")) {
            worldGuard();
        } else if (scenario.equals("actions")) {
            actions();
        } else {
            gameModes();
            food();
            healthCases();
        }
        then(1, () -> bot.sendMessage("wg: scenario done"));
        later(40, this::run);
    }

    @Override
    public boolean onCommand(
            org.bukkit.command.CommandSender sender,
            org.bukkit.command.Command command,
            String label,
            String[] args) {
        return true;
    }

    // ---- the step queue -------------------------------------------------------------------------

    private void later(int ticks, Runnable task) {
        Bukkit.getScheduler().runTaskLater(this, task, ticks);
    }

    private void run() {
        Consumer<Runnable> step = steps.poll();
        if (step != null) {
            step.accept(this::run);
        }
    }

    private void guard(Runnable task) {
        try {
            task.run();
        } catch (Throwable t) {
            say("step threw " + t);
            getLogger().log(java.util.logging.Level.WARNING, "step", t);
        }
    }

    private void then(int ticksAfter, Runnable task) {
        steps.add(next -> {
            guard(task);
            later(ticksAfter, next);
        });
    }

    /** Waits until the condition holds, and reports when it never does. */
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

    /**
     * Has the harness type a console command and waits until it ran: a marker block that the
     * console sets afterwards, in the same input, is in place.
     */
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
        // The marker is removed so the next use of the position is seen anew.
        then(1, () -> world.getBlockAt(x, Y + 6, 186).setType(Material.AIR));
    }

    private void start(Watch kind, Action what, double value, boolean many, String target) {
        then(
                1,
                () -> {
                    events.clear();
                    watch = kind;
                    action = what;
                    edit = value;
                    recurring = many;
                    watched = target;
                    handled = false;
                    original = null;
                });
    }

    private void report(String label, java.util.function.Supplier<String> state) {
        then(
                2,
                () -> {
                    say(label + ": events=" + events + " | " + state.get());
                    watch = Watch.NONE;
                });
    }

    private void clearEffects() {
        console("effect clear " + BOT);
    }

    /** Full health, the given food and saturation, no exhaustion, empty hands. */
    private void reset(double health, int food, float saturation) {
        then(
                2,
                () -> {
                    watch = Watch.NONE;
                    bot.getInventory().clear();
                    bot.setFoodLevel(food);
                    bot.setSaturation(saturation);
                    bot.setExhaustion(0f);
                    bot.setHealth(health);
                });
    }

    private String foodState() {
        return "food=" + bot.getFoodLevel() + " saturation=" + round(bot.getSaturation());
    }

    private String health() {
        return "health=" + round(bot.getHealth());
    }

    // ---- game modes -----------------------------------------------------------------------------

    private void modeState(String label) {
        report(label, () -> "mode=" + bot.getGameMode());
    }

    private void modeByCommand(String label, Action what, String command) {
        start(Watch.MODE, what, 0, false, BOT);
        console(command);
        modeState(label);
    }

    private void modeByPlugin(String label, Action what, GameMode mode) {
        start(Watch.MODE, what, 0, false, BOT);
        then(1, () -> bot.setGameMode(mode));
        modeState(label);
    }

    private void gameModes() {
        modeByCommand("command creative", Action.ALLOW, "gamemode creative " + BOT);
        modeByCommand("command refused", Action.CANCEL, "gamemode survival " + BOT);
        modeByCommand("command same mode", Action.ALLOW, "gamemode creative " + BOT);
        modeByPlugin("plugin survival", Action.ALLOW, GameMode.SURVIVAL);
        modeByPlugin("plugin refused", Action.CANCEL, GameMode.ADVENTURE);
        // force-gamemode is on: the default mode is forced onto everyone.
        modeByCommand("default forced", Action.ALLOW, "defaultgamemode adventure");
        modeByCommand("default forced refused", Action.CANCEL, "defaultgamemode creative");
        modeByCommand("default back", Action.ALLOW, "defaultgamemode survival");
    }

    // ---- what a plugin makes a player do (ADR-072) ----------------------------------------------

    private final class ActionListener implements org.bukkit.event.Listener {
        private boolean refuse;

        @org.bukkit.event.EventHandler
        public void cooldown(io.papermc.paper.event.player.PlayerItemCooldownEvent event) {
            events.add("cooldown " + event.getType() + " " + event.getCooldown());
            event.setCancelled(refuse);
        }

        @org.bukkit.event.EventHandler
        public void level(org.bukkit.event.player.PlayerLevelChangeEvent event) {
            events.add("level " + event.getOldLevel() + ">" + event.getNewLevel());
        }

        @org.bukkit.event.EventHandler
        public void enter(org.bukkit.event.player.PlayerBedEnterEvent event) {
            events.add("bedEnter " + event.getBedEnterResult());
        }

        @org.bukkit.event.EventHandler
        public void leave(org.bukkit.event.player.PlayerBedLeaveEvent event) {
            events.add("bedLeave");
        }

        @org.bukkit.event.EventHandler
        public void broke(org.bukkit.event.block.BlockBreakEvent event) {
            events.add("break " + event.getBlock().getType() + " xp=" + event.getExpToDrop());
            event.setCancelled(refuse);
        }

        @org.bukkit.event.EventHandler
        public void drop(org.bukkit.event.player.PlayerDropItemEvent event) {
            events.add(
                    "drop "
                            + event.getItemDrop().getItemStack().getType()
                            + "x"
                            + event.getItemDrop().getItemStack().getAmount());
            event.setCancelled(refuse);
        }
    }

    private void act(
            ActionListener listener,
            String label,
            boolean refuse,
            Runnable task,
            java.util.function.Supplier<String> state) {
        then(
                2,
                () -> {
                    events.clear();
                    listener.refuse = refuse;
                    task.run();
                    say(label + ": events=" + events + " | " + state.get());
                    listener.refuse = false;
                });
    }

    private static String two(float value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }

    private void actions() {
        ActionListener listener = new ActionListener();
        Location bed = new Location(null, 240, Y + 1, 190);
        Location stone = new Location(null, 238, Y + 1, 188);
        then(
                2,
                () -> {
                    getServer().getPluginManager().registerEvents(listener, this);
                    bot.getInventory().clear();
                    bot.getInventory().setItemInMainHand(new ItemStack(Material.IRON_SWORD));
                });
        StringBuilder strength = new StringBuilder();
        act(
                listener,
                "attack",
                false,
                () -> {
                    bot.resetCooldown();
                    strength.append(two(bot.getAttackCooldown()))
                            .append(' ')
                            .append(two(bot.getCooledAttackStrength(100)))
                            .append(' ')
                            .append(two(bot.getCooldownPeriod()));
                },
                strength::toString);
        java.util.function.Supplier<String> pearl =
                () ->
                        "has="
                                + bot.hasCooldown(Material.ENDER_PEARL)
                                + " left="
                                + bot.getCooldown(Material.ENDER_PEARL);
        act(listener, "cooldown", false, () -> bot.setCooldown(Material.ENDER_PEARL, 40), pearl);
        act(
                listener,
                "cooldown zero",
                false,
                () -> bot.setCooldown(Material.ENDER_PEARL, 0),
                pearl);
        act(
                listener,
                "cooldown refused",
                true,
                () -> bot.setCooldown(Material.ENDER_PEARL, 40),
                pearl);
        java.util.function.Supplier<String> xp =
                () ->
                        "level="
                                + bot.getLevel()
                                + " exp="
                                + two(bot.getExp())
                                + " total="
                                + bot.calculateTotalExperiencePoints()
                                + " next="
                                + bot.getExpToLevel()
                                + " "
                                + bot.getExperiencePointsNeededForNextLevel();
        act(listener, "experience set", false, () -> bot.setExperienceLevelAndProgress(500), xp);
        act(listener, "experience levels", false, () -> bot.giveExpLevels(3), xp);
        act(listener, "experience none", false, () -> bot.setExperienceLevelAndProgress(0), xp);
        then(
                2,
                () -> {
                    bed.setWorld(world);
                    stone.setWorld(world);
                    org.bukkit.block.data.type.Bed foot =
                            (org.bukkit.block.data.type.Bed) Material.RED_BED.createBlockData();
                    foot.setFacing(org.bukkit.block.BlockFace.EAST);
                    foot.setPart(org.bukkit.block.data.type.Bed.Part.FOOT);
                    org.bukkit.block.data.type.Bed head =
                            (org.bukkit.block.data.type.Bed) foot.clone();
                    head.setPart(org.bukkit.block.data.type.Bed.Part.HEAD);
                    world.getBlockAt(239, Y + 1, 190).setBlockData(foot, false);
                    bed.getBlock().setBlockData(head, false);
                    bot.teleport(new Location(world, 238.5, Y + 1, 190.5));
                });
        StringBuilder slept = new StringBuilder();
        act(
                listener,
                "sleep by day",
                false,
                () -> slept.append(bot.sleep(bed, false)),
                () -> "slept=" + slept + " sleeping=" + bot.isSleeping());
        StringBuilder forced = new StringBuilder();
        act(
                listener,
                "sleep forced",
                false,
                () -> {
                    forced.append(bot.sleep(bed, true))
                            .append(" sleeping=")
                            .append(bot.isSleeping())
                            .append(" ticks=")
                            .append(bot.getSleepTicks())
                            .append(" deep=")
                            .append(bot.isDeeplySleeping());
                    Location at = bot.getBedLocation();
                    forced.append(" bed=")
                            .append(at.getBlockX())
                            .append(',')
                            .append(at.getBlockZ());
                    bot.wakeup(false);
                },
                () -> forced + " after=" + bot.isSleeping());
        act(
                listener,
                "hands",
                false,
                () -> {},
                () ->
                        "raised="
                                + bot.isHandRaised()
                                + " blocking="
                                + bot.isBlocking()
                                + " sprinting="
                                + bot.isSprinting()
                                + " previous="
                                + bot.getPreviousGameMode()
                                + " connected="
                                + bot.isConnected());
        act(
                listener,
                "death point",
                false,
                () -> bot.setLastDeathLocation(new Location(world, 1, 70, 2)),
                () ->
                        "x="
                                + bot.getLastDeathLocation().getBlockX()
                                + " z="
                                + bot.getLastDeathLocation().getBlockZ());
        act(
                listener,
                "break refused",
                true,
                () -> {
                    stone.getBlock().setType(Material.STONE);
                    bot.getInventory().setItemInMainHand(new ItemStack(Material.IRON_PICKAXE));
                    bot.breakBlock(stone.getBlock());
                },
                () -> "block=" + stone.getBlock().getType() + " wear=" + wear());
        StringBuilder broke = new StringBuilder();
        act(
                listener,
                "break",
                false,
                () -> broke.append(bot.breakBlock(stone.getBlock())),
                () ->
                        "broken="
                                + broke
                                + " block="
                                + stone.getBlock().getType()
                                + " wear="
                                + wear());
        act(
                listener,
                "drop refused",
                true,
                () -> {
                    bot.getInventory().setItemInMainHand(new ItemStack(Material.DIRT, 5));
                    bot.dropItem(true);
                },
                () -> "held=" + held());
        act(listener, "drop one", false, () -> bot.dropItem(false), () -> "held=" + held());
        act(listener, "drop all", false, () -> bot.dropItem(true), () -> "held=" + held());
        StringBuilder empty = new StringBuilder();
        act(listener, "drop empty", false, () -> empty.append(bot.dropItem(true)), empty::toString);
    }

    private int wear() {
        return ((org.bukkit.inventory.meta.Damageable)
                        bot.getInventory().getItemInMainHand().getItemMeta())
                .getDamage();
    }

    // ---- food -----------------------------------------------------------------------------------

    private void give(Material material, int amount) {
        then(2, () -> bot.getInventory().setItemInMainHand(new ItemStack(material, amount)));
    }

    private int held() {
        ItemStack item = bot.getInventory().getItemInMainHand();
        return item.getType() == Material.AIR ? 0 : item.getAmount();
    }

    /** The client right clicks the floor beside its feet with bread in the hand: it eats. */
    private void eat(String label, Action what, double value, int food) {
        reset(20, food, 0f);
        give(Material.BREAD, 3);
        start(Watch.FOOD, what, value, false, BOT);
        then(1, () -> bot.sendMessage("wg: bucket 237 " + Y + " 188 1 main 0 60"));
        until(label + " eaten", () -> held() < 3);
        report(label, () -> foodState() + " bread=" + held());
    }

    private void cake(String label, Action what, double value) {
        reset(20, 10, 0f);
        then(5, () -> world.getBlockAt(238, Y + 1, 187).setType(Material.CAKE));
        start(Watch.FOOD, what, value, false, BOT);
        then(1, () -> bot.sendMessage("wg: use 238 " + (Y + 1) + " 187 1"));
        until(label + " bitten", () -> !events.isEmpty());
        report(
                label,
                () ->
                        foodState()
                                + " cake="
                                + world.getBlockAt(238, Y + 1, 187).getBlockData().getAsString());
        then(2, () -> world.getBlockAt(238, Y + 1, 187).setType(Material.AIR));
    }

    private void saturation(String label, Action what, double value) {
        reset(20, 10, 0f);
        start(Watch.FOOD, what, value, false, BOT);
        console("effect give " + BOT + " minecraft:saturation 1 0");
        until(label + " applied", () -> !events.isEmpty());
        report(label, this::foodState);
    }

    private void hunger(String label, Action what, double value) {
        reset(20, 10, 0f);
        start(Watch.FOOD, what, value, true, BOT);
        console("effect give " + BOT + " minecraft:hunger 100 255");
        until(label + " hungry", () -> !events.isEmpty());
        clearEffects();
        report(label, this::foodState);
    }

    private void food() {
        eat("bread nearly full", Action.ALLOW, 0, 17);
        eat("bread refused", Action.CANCEL, 0, 10);
        eat("bread edited", Action.EDIT, 15, 10);
        cake("cake allowed", Action.ALLOW, 0);
        cake("cake refused", Action.CANCEL, 0);
        cake("cake edited", Action.EDIT, 19);
        saturation("saturation allowed", Action.ALLOW, 0);
        saturation("saturation refused", Action.CANCEL, 0);
        saturation("saturation edited", Action.EDIT, 14);
        hunger("hunger allowed", Action.ALLOW, 0);
        hunger("hunger refused", Action.CANCEL, 0);
        hunger("hunger edited", Action.EDIT, 5);
    }

    // ---- health ---------------------------------------------------------------------------------

    private void heal(
            String label,
            Action what,
            double value,
            int food,
            float saturation,
            String... commands) {
        reset(10, food, saturation);
        start(Watch.HEAL, what, value, true, BOT);
        for (String command : commands) {
            console(command);
        }
        until(label + " healed", () -> !events.isEmpty());
        clearEffects();
        report(label, this::health);
    }

    private void healthCases() {
        heal("satiated fast", Action.ALLOW, 0, 20, 5f);
        heal("satiated slow", Action.ALLOW, 0, 18, 0f);
        heal("satiated refused", Action.CANCEL, 0, 20, 5f);
        heal("satiated edited", Action.EDIT, 3, 20, 5f);
        String regeneration = "effect give " + BOT + " minecraft:regeneration 30 0";
        heal("regeneration", Action.ALLOW, 0, 10, 0f, regeneration);
        heal("regeneration refused", Action.CANCEL, 0, 10, 0f, regeneration);
        heal("regeneration edited", Action.EDIT, 2.5, 10, 0f, regeneration);
        String instant = "effect give " + BOT + " minecraft:instant_health 1 0";
        heal("instant health", Action.ALLOW, 0, 10, 0f, instant);
        heal("instant health refused", Action.CANCEL, 0, 10, 0f, instant);
        heal("instant health edited", Action.EDIT, 2.5, 10, 0f, instant);
        // Food 10 keeps the food bar from healing, so the first event is peaceful's own.
        heal("peaceful", Action.ALLOW, 0, 10, 0f, "difficulty peaceful");
        console("difficulty normal");
        mob("pig instant health", "pig", Action.ALLOW, 0, "instant_health 1 0");
        mob("pig refused", "pig", Action.CANCEL, 0, "instant_health 1 0");
        mob("pig regeneration", "pig", Action.EDIT, 2, "regeneration 30 0");
        mob("husk harmed", "husk", Action.ALLOW, 0, "instant_damage 1 0");
    }

    private LivingEntity mobOf(String type) {
        EntityType wanted = EntityType.valueOf(type.toUpperCase(Locale.ROOT));
        for (Entity entity : world.getEntities()) {
            if (entity.getType() == wanted
                    && entity.isValid()
                    // Not one of the animals the world spawned.
                    && entity.getLocation()
                                    .distanceSquared(new Location(world, 242.5, Y + 1, 188.5))
                            < 9) {
                return (LivingEntity) entity;
            }
        }
        return null;
    }

    private void mob(String label, String type, Action what, double value, String effect) {
        console("summon minecraft:" + type + " 242.5 " + (Y + 1) + " 188.5 {NoAI:1b}");
        until(label + " summoned", () -> mobOf(type) != null);
        then(5, () -> mobOf(type).setHealth(2));
        start(Watch.HEAL, what, value, true, type.toUpperCase(Locale.ROOT));
        console(
                "effect give @e[type=minecraft:"
                        + type
                        + ",limit=1,x=242,y="
                        + (Y + 1)
                        + ",z=188,distance=..5] minecraft:"
                        + effect);
        until(label + " healed", () -> !events.isEmpty());
        console("effect clear @e[type=minecraft:" + type + "]");
        report(label, () -> "health=" + round(mobOf(type).getHealth()));
        then(2, () -> mobOf(type).remove());
    }

    // ---- WorldGuard -----------------------------------------------------------------------------

    private void command(String line) {
        then(10, () -> bot.performCommand(line));
    }

    private void region(String name, int fromZ, int toZ) {
        command("/pos1 210," + (Y - 1) + "," + fromZ);
        command("/pos2 228," + (Y + 10) + "," + toZ);
        command("rg define " + name);
    }

    /** Teleports near the spot, then takes one real step so that the region rules see it. */
    private void walkTo(double x, double z) {
        then(10, () -> bot.teleport(new Location(world, x - 1.0, Y + 1, z)));
        then(10, () -> bot.sendMessage("wg: walk " + x + " " + z + " playerdone"));
        until("walked to " + x + " " + z, () -> Math.abs(bot.getLocation().getX() - x) < 0.3);
        then(10, () -> {});
    }

    private void worldGuard() {
        then(1, () -> say("craftplayer=" + bot.getClass().getName().endsWith("CraftPlayer")));
        region("calm", 190, 210);
        command("rg flag calm natural-hunger-drain deny");
        command("rg flag calm natural-health-regen deny");
        region("mode", 230, 250);
        command("rg flag mode game-mode creative");
        // WorldGuard caches the bypass permission of an operator for a moment.
        then(80, () -> bot.setOp(false));
        for (String area : new String[] {"calm", "open"}) {
            double x = area.equals("calm") ? 215.5 : 250.5;
            walkTo(x, 200.5);
            hunger(area + " hunger", Action.ALLOW, 0);
            heal(area + " satiated", Action.ALLOW, 0, 20, 5f);
            // Refused inside the calm region: wait for the event, which arrives cancelled.
            heal(
                    area + " instant health",
                    Action.ALLOW,
                    0,
                    10,
                    0f,
                    "effect give " + BOT + " minecraft:instant_health 1 0");
        }
        reset(20, 20, 0f);
        walkTo(250.5, 240.5);
        start(Watch.MODE, Action.ALLOW, 0, false, BOT);
        walkTo(215.5, 240.5);
        until("flag sets creative", () -> bot.getGameMode() == GameMode.CREATIVE);
        modeState("enter mode region");
        modeByCommand("command inside mode region", Action.ALLOW, "gamemode survival " + BOT);
        modeByPlugin("plugin inside mode region", Action.ALLOW, GameMode.ADVENTURE);
        start(Watch.MODE, Action.ALLOW, 0, false, BOT);
        walkTo(250.5, 240.5);
        modeState("leave mode region");
    }
}
