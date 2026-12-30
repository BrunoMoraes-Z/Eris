// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.eventsdrive;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ExpBottleEvent;
import org.bukkit.event.entity.LingeringPotionSplashEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;

/**
 * The events of ADR-064 and ADR-065, every action done by the game: dispensers, commands and
 * summoned projectiles. The scenario file picks what is staged: {@code events} (this plugin allows
 * or refuses), {@code griefprevention} and {@code worldguard} (a claim or a region east of x = 0 of
 * the stage, and the same actions across or inside its border, decided by that plugin). Only the
 * claim itself is made with synthetic shovel clicks, as the {@code protdrive} fixture does.
 */
@SuppressWarnings({"deprecation", "removal"})
public final class EventsDrivePlugin extends JavaPlugin implements Listener {

    private static final int Y = 200;

    /**
     * Wheat grows by chance: at randomTickSpeed 1000 a block is picked about every 4.6 ticks and a
     * lone crop on wet farmland grows on one pick in seven. This many ticks leave less than 2 in a
     * million that a server sees no growth attempt, which would compare nothing.
     */
    private static final int WHEAT_TICKS = 400;

    private final Set<String> events = new TreeSet<>();
    private final List<Runnable> queue = new ArrayList<>();
    private String scenario = "events";
    private String refused = "";
    private boolean started;
    private World world;
    private int x0;
    private int z0;
    private Player bot;
    private long clock = 40;

    @Override
    public void onEnable() {
        Path file = getDataFolder().toPath().resolve("scenario.txt");
        if (Files.isRegularFile(file)) {
            try {
                scenario = Files.readString(file).trim();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("ev: enabled " + scenario);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (started) {
            return;
        }
        started = true;
        bot = event.getPlayer();
        bot.sendMessage("wg: welcome");
        world = bot.getWorld();
        x0 = world.getSpawnLocation().getBlockX();
        z0 = world.getSpawnLocation().getBlockZ();
        after(1, this::prepare);
        switch (scenario) {
            case "griefprevention" -> claims();
            case "worldguard" -> regions();
            default -> events();
        }
        at(1, () -> bot.sendMessage("wg: scenario done"));
    }

    // --- the clock -------------------------------------------------------------------------

    private void after(long ticks, Runnable action) {
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            try {
                                action.run();
                            } catch (Throwable t) {
                                getLogger().info("ev: step threw " + t);
                            }
                        },
                        ticks);
    }

    /** Queues a step that takes {@code length} ticks. */
    private void at(long length, Runnable action) {
        after(clock, action);
        clock += length;
    }

    private void command(String command) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }

    private void prepare() {
        command("gamerule doDaylightCycle false");
        command("gamerule doMobSpawning false");
        command("gamerule mobGriefing true");
        command("gamerule randomTickSpeed 0");
        // Noon: crops need light. Peaceful would take the skeleton away.
        command("time set noon");
        command("difficulty easy");
        command("forceload add " + (x0 - 24) + " " + (z0 - 8) + " " + (x0 + 24) + " " + (z0 + 8));
        bot.setOp(false);
        watch();
    }

    /** Puts the bot out of the way, above and beside the stage. */
    private void watch() {
        bot.setGameMode(GameMode.CREATIVE);
        bot.setAllowFlight(true);
        bot.teleport(new Location(world, x0 + 0.5, Y + 12, z0 - 7.5));
        bot.setFlying(true);
    }

    // --- the stage -------------------------------------------------------------------------

    private Block block(int x, int y, int z) {
        return world.getBlockAt(x0 + x, Y + y, z0 + z);
    }

    private String pos(int x, int y, int z) {
        return (x0 + x) + " " + (Y + y) + " " + (z0 + z);
    }

    private void set(int x, int y, int z, String state) {
        command("setblock " + pos(x, y, z) + " " + state);
    }

    private boolean onStage(Location at) {
        return at.getWorld().getEnvironment() == World.Environment.NORMAL
                && Math.abs(at.getX() - x0) < 24
                && Math.abs(at.getZ() - z0) < 10
                && at.getY() > Y - 8;
    }

    private void clear() {
        events.clear();
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof Player) && onStage(entity.getLocation())) {
                entity.remove();
            }
        }
        for (int x = -12; x <= 12; x++) {
            for (int z = -5; z <= 5; z++) {
                for (int y = 14; y >= 0; y--) {
                    block(x, y, z).setType(y == 0 ? Material.STONE : Material.AIR, false);
                }
            }
        }
    }

    private void step(String label, String refuse, long length, Runnable stage, ReportLine line) {
        at(
                length,
                () -> {
                    refused = refuse;
                    clear();
                    stage.run();
                    after(
                            length - 4,
                            () -> {
                                getLogger()
                                        .info(
                                                "ev: "
                                                        + label
                                                        + ": "
                                                        + line.state()
                                                        + " events="
                                                        + events);
                                command("gamerule randomTickSpeed 0");
                            });
                });
    }

    private interface ReportLine {
        String state();
    }

    private int count(EntityType type) {
        int found = 0;
        for (Entity entity : world.getEntities()) {
            if (entity.getType() == type && onStage(entity.getLocation())) {
                found++;
            }
        }
        return found;
    }

    private boolean any(int fromX, int toX, java.util.function.Predicate<Material> wanted) {
        for (int x = fromX; x <= toX; x++) {
            for (int z = -5; z <= 5; z++) {
                for (int y = 1; y <= 14; y++) {
                    if (wanted.test(block(x, y, z).getType())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // --- actions of the game -----------------------------------------------------------------

    private void coral(int x) {
        set(x, 1, 0, "tube_coral_block");
    }

    private void leaf(int x) {
        set(x, 4, 0, "oak_leaves[persistent=false,distance=7]");
        command("gamerule randomTickSpeed 1000");
    }

    private void wheat(int x) {
        set(x, 0, 0, "farmland[moisture=7]");
        set(x, 0, 1, "water");
        set(x, 1, 0, "wheat[age=0]");
        command("gamerule randomTickSpeed 1000");
    }

    private boolean grown(int x) {
        return block(x, 1, 0).getBlockData() instanceof Ageable crop && crop.getAge() > 0;
    }

    /** A dispenser of bone meal facing east at (x, 1, 0), pulsed until {@code done}. */
    private void boneMeal(int x, BooleanSupplier done, int pulses) {
        set(
                x - 1,
                1,
                0,
                "dispenser[facing=east]{Items:[{Slot:0b,id:\"minecraft:bone_meal\",count:64}]}");
        pulse(x, done, pulses);
    }

    private void pulse(int x, BooleanSupplier done, int left) {
        if (left == 0 || done.getAsBoolean()) {
            return;
        }
        set(x - 2, 1, 0, "redstone_block");
        after(
                3,
                () -> {
                    set(x - 2, 1, 0, "air");
                    after(3, () -> pulse(x, done, left - 1));
                });
    }

    private void sapling(int x) {
        set(x, 0, 0, "dirt");
        set(x, 1, 0, "spruce_sapling");
        boneMeal(x, () -> block(x, 1, 0).getType() == Material.SPRUCE_LOG, 60);
    }

    private void grass(int x) {
        for (int dx = -1; dx <= 6; dx++) {
            for (int z = -3; z <= 3; z++) {
                set(x + dx, 1, z, "grass_block");
            }
        }
        boneMeal(x, () -> false, 2);
    }

    /** Bone meal in the hand of the bot, with real right clicks. */
    private void playerMeals() {
        for (String[] use :
                new String[][] {{"player meal", ""}, {"player meal refused", "fertilize"}}) {
            step(
                    use[0],
                    use[1],
                    80,
                    () -> {
                        for (int x = -1; x <= 1; x++) {
                            for (int z = -1; z <= 1; z++) {
                                set(x, 0, z, "grass_block");
                            }
                        }
                        holdBoneMeal();
                        after(20, () -> click(0));
                    },
                    () -> {
                        watch();
                        return "plants=" + any(-1, 1, type -> type == Material.SHORT_GRASS);
                    });
        }
        for (String[] use :
                new String[][] {{"player tree", ""}, {"player tree refused", "structure"}}) {
            step(
                    use[0],
                    use[1],
                    300,
                    () -> {
                        set(0, 0, 0, "dirt");
                        set(0, 1, 0, "spruce_sapling[stage=1]");
                        holdBoneMeal();
                        after(20, () -> clickUntilGrown(24));
                    },
                    () -> {
                        watch();
                        return "root=" + block(0, 1, 0).getType();
                    });
        }
    }

    private void holdBoneMeal() {
        bot.setGameMode(GameMode.SURVIVAL);
        bot.getInventory().setHeldItemSlot(0);
        bot.getInventory().setItem(0, new ItemStack(Material.BONE_MEAL, 64));
        bot.teleport(new Location(world, x0 - 1.5, Y + 1, z0 + 0.5, -90f, 30f));
    }

    /** Has the client right click the top of the block at (0, y, 0). */
    private void click(int y) {
        bot.sendMessage("wg: use " + x0 + " " + (Y + y) + " " + z0 + " 1");
    }

    private void clickUntilGrown(int left) {
        if (left == 0 || block(0, 1, 0).getType() != Material.SPRUCE_SAPLING) {
            return;
        }
        click(1);
        after(10, () -> clickUntilGrown(left - 1));
    }

    private String owner() {
        java.util.UUID id = bot.getUniqueId();
        long most = id.getMostSignificantBits();
        long least = id.getLeastSignificantBits();
        return "Owner:[I;"
                + (int) (most >> 32)
                + ","
                + (int) most
                + ","
                + (int) (least >> 32)
                + ","
                + (int) least
                + "]";
    }

    /** An arrow of the bot that falls onto what stands at (x, y, z). */
    private void arrow(int x, int y, int z) {
        command(
                "summon arrow "
                        + (x0 + x + 0.5)
                        + " "
                        + (Y + y + 2.5)
                        + " "
                        + (z0 + z + 0.5)
                        + " {"
                        + owner()
                        + ",Motion:[0.0,-1.0,0.0]}");
    }

    private void chorus(int x) {
        set(x, 1, 0, "end_stone");
        set(x, 2, 0, "chorus_flower");
        after(5, () -> arrow(x, 2, 0));
    }

    private LivingEntity cow(int x) {
        LivingEntity cow =
                (LivingEntity)
                        world.spawnEntity(
                                block(x, 1, 0).getLocation().add(0.5, 0, 0.5), EntityType.COW);
        cow.setAI(false);
        return cow;
    }

    private void potion(int x, String item, String potion) {
        command(
                "summon potion "
                        + (x0 + x + 0.5)
                        + " "
                        + (Y + 4)
                        + " "
                        + (z0 + 0.5)
                        + " {"
                        + owner()
                        + ",Motion:[0.0,-0.5,0.0],Item:{id:\"minecraft:"
                        + item
                        + "\",count:1,components:{\"minecraft:potion_contents\":{potion:\"minecraft:"
                        + potion
                        + "\"}}}}");
    }

    private boolean poisoned(LivingEntity cow) {
        return cow.hasPotionEffect(PotionEffectType.POISON);
    }

    private void splashStep(String label, String refuse, int x) {
        LivingEntity[] target = new LivingEntity[1];
        step(
                label,
                refuse,
                60,
                () -> {
                    target[0] = cow(x);
                    after(10, () -> potion(x, "splash_potion", "poison"));
                },
                () -> "poisoned=" + poisoned(target[0]));
    }

    private void lingeringStep(String label, String refuse, int x) {
        step(
                label,
                refuse,
                60,
                () -> potion(x, "lingering_potion", "poison"),
                () -> "clouds=" + count(EntityType.AREA_EFFECT_CLOUD));
    }

    private void arrowCowStep(String label, String refuse, int x) {
        LivingEntity[] target = new LivingEntity[1];
        step(
                label,
                refuse,
                60,
                () -> {
                    target[0] = cow(x);
                    after(10, () -> arrow(x, 2, 0));
                },
                () -> "hurt=" + (target[0].getHealth() < target[0].getMaxHealth()));
    }

    /** A water bottle on a blaze and a bottle of experience, both thrown by the bot (ADR-071). */
    private void bottleSteps(String side, int x) {
        LivingEntity[] target = new LivingEntity[1];
        step(
                "water " + side,
                "",
                60,
                () -> {
                    target[0] =
                            (LivingEntity)
                                    world.spawnEntity(
                                            block(x, 1, 0).getLocation().add(0.5, 0, 0.5),
                                            EntityType.BLAZE);
                    target[0].setAI(false);
                    after(10, () -> potion(x, "splash_potion", "water"));
                },
                () -> "hurt=" + (target[0].getHealth() < 20));
        step(
                "exp " + side,
                "",
                60,
                () ->
                        command(
                                "summon experience_bottle "
                                        + (x0 + x + 0.5)
                                        + " "
                                        + (Y + 4)
                                        + " "
                                        + (z0 + 0.5)
                                        + " {"
                                        + owner()
                                        + ",Motion:[0.0,-0.5,0.0]}"),
                () -> "orbs=" + (count(EntityType.EXPERIENCE_ORB) > 0));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onExpBottle(ExpBottleEvent event) {
        note(event.getEntity().getLocation(), "exp bottle some=" + (event.getExperience() > 0));
    }

    // --- the scenarios -----------------------------------------------------------------------

    private void events() {
        step("coral fades", "", 140, () -> coral(0), () -> "block=" + block(0, 1, 0).getType());
        step("coral kept", "fade", 140, () -> coral(0), () -> "block=" + block(0, 1, 0).getType());
        step("leaf decays", "", 100, () -> leaf(0), () -> "block=" + block(0, 4, 0).getType());
        step("leaf kept", "decay", 100, () -> leaf(0), () -> "block=" + block(0, 4, 0).getType());
        step("wheat grows", "", WHEAT_TICKS, () -> wheat(0), () -> "grown=" + grown(0));
        step("wheat kept", "grow", WHEAT_TICKS, () -> wheat(0), () -> "grown=" + grown(0));
        String[][] trees = {
            {"tree grows", ""}, {"tree refused", "structure"}, {"tree unfertilized", "fertilize"}
        };
        for (String[] tree : trees) {
            step(tree[0], tree[1], 420, () -> sapling(0), () -> "root=" + block(0, 1, 0).getType());
        }
        for (String[] meadow :
                new String[][] {{"grass fertilized", ""}, {"grass refused", "fertilize"}}) {
            step(
                    meadow[0],
                    meadow[1],
                    120,
                    () -> grass(0),
                    () -> "plants=" + any(-1, 6, type -> type == Material.SHORT_GRASS));
        }
        step(
                "arrow breaks chorus",
                "",
                60,
                () -> chorus(0),
                () -> "flower=" + block(0, 2, 0).getType());
        step("chorus kept", "hit", 60, () -> chorus(0), () -> "flower=" + block(0, 2, 0).getType());
        step(
                "tree unprotected",
                "",
                420,
                () -> sapling(-2),
                () ->
                        "root="
                                + block(-2, 1, 0).getType()
                                + " crossed="
                                + any(0, 4, type -> type == Material.SPRUCE_LEAVES));
        playerMeals();
        arrowCowStep("arrow hurts", "", 0);
        arrowCowStep("arrow passes", "hit", 0);
        for (String[] shot :
                new String[][] {{"skeleton shoots", ""}, {"skeleton refused", "bow"}}) {
            step(
                    shot[0],
                    shot[1],
                    160,
                    this::skeleton,
                    () -> {
                        watch();
                        return "done";
                    });
        }
        splashStep("splash poisons", "", 0);
        splashStep("splash refused", "splash", 0);
        splashStep("splash weakened", "intensity", 0);
        lingeringStep("lingering cloud", "", 0);
        lingeringStep("lingering refused", "lingering", 0);
        portals();
    }

    /** A skeleton that shoots the bot, which stands still in survival for that long. */
    private void skeleton() {
        for (int x = -2; x <= 8; x++) {
            for (int z = -2; z <= 2; z++) {
                set(x, 6, z, "stone");
            }
        }
        bot.setGameMode(GameMode.SURVIVAL);
        bot.teleport(new Location(world, x0 + 6.5, Y + 1, z0 + 0.5));
        command("effect give ErisBot resistance 30 4 true");
        command(
                "summon skeleton "
                        + pos(0, 1, 0)
                        + " {PersistenceRequired:1b,HandItems:[{id:\"minecraft:bow\",count:1},{}]}");
    }

    private void frame() {
        command("fill " + pos(-2, 1, 0) + " " + pos(1, 5, 0) + " obsidian");
        command("fill " + pos(-1, 2, 0) + " " + pos(0, 4, 0) + " air");
    }

    private void light() {
        set(-1, 2, 0, "fire");
    }

    private void item(int x, int y, int z) {
        command(
                "summon item "
                        + (x0 + x + 0.5)
                        + " "
                        + (Y + y + 0.2)
                        + " "
                        + (z0 + z + 0.5)
                        + " {Item:{id:\"minecraft:stick\",count:1},PickupDelay:32767}");
    }

    private void portals() {
        ReportLine portal = () -> "portal=" + block(-1, 2, 0).getType();
        step(
                "portal refused",
                "create",
                40,
                () -> {
                    frame();
                    after(5, this::light);
                },
                portal);
        step(
                "portal lit",
                "",
                40,
                () -> {
                    frame();
                    after(5, this::light);
                },
                portal);
        for (String[] travel :
                new String[][] {
                    {"item stays", "travel"}, {"item without a pair", "pair"}, {"item travels", ""}
                }) {
            step(
                    travel[0],
                    travel[1],
                    80,
                    () -> {
                        frame();
                        light();
                        after(5, () -> item(-1, 2, 0));
                    },
                    () -> "items=" + count(EntityType.ITEM));
        }
        step(
                "player stays",
                "travel",
                80,
                () -> {
                    frame();
                    light();
                    after(5, () -> bot.teleport(new Location(world, x0, Y + 2, z0 + 0.5)));
                    after(40, this::watch);
                },
                () -> "world=" + bot.getWorld().getEnvironment());
        step(
                "item stays out of the End",
                "travel",
                60,
                () -> {
                    set(0, 1, 0, "end_portal");
                    after(5, () -> item(0, 2, 0));
                },
                () -> "items=" + count(EntityType.ITEM));
    }

    private void claims() {
        at(
                20,
                () -> {
                    PermissionAttachment attachment = bot.addAttachment(this);
                    attachment.setPermission("griefprevention.adminclaims", true);
                    attachment.setPermission("griefprevention.claims", true);
                    clear();
                    bot.performCommand("adminclaims");
                    shovel(0, -5);
                    after(5, () -> shovel(12, 5));
                    after(
                            10,
                            () -> {
                                bot.removeAttachment(attachment);
                                bot.performCommand("basicclaims");
                            });
                });
        across();
        for (String[] side : new String[][] {{"inside", "4"}, {"outside", "-8"}}) {
            int x = Integer.parseInt(side[1]);
            step(
                    "chorus " + side[0],
                    "",
                    60,
                    () -> chorus(x),
                    () -> "flower=" + block(x, 2, 0).getType());
            splashStep("splash " + side[0], "", x);
            bottleSteps(side[0], x);
        }
    }

    private void shovel(int x, int z) {
        ItemStack tool = new ItemStack(Material.GOLDEN_SHOVEL);
        bot.getInventory().setItemInMainHand(tool);
        Bukkit.getPluginManager()
                .callEvent(
                        new PlayerInteractEvent(
                                bot,
                                Action.RIGHT_CLICK_BLOCK,
                                bot.getInventory().getItemInMainHand(),
                                block(x, 0, z),
                                BlockFace.UP,
                                EquipmentSlot.HAND));
    }

    private void asBot(String line) {
        at(
                15,
                () -> {
                    bot.setOp(true);
                    bot.performCommand(line);
                    bot.setOp(false);
                });
    }

    private void regions() {
        at(20, this::clear);
        asBot("/pos1 " + x0 + "," + Y + "," + (z0 - 5));
        asBot("/pos2 " + (x0 + 12) + "," + (Y + 14) + "," + (z0 + 5));
        asBot("rg define test");
        for (String flag :
                new String[] {"coral-fade", "leaf-decay", "crop-growth", "potion-splash"}) {
            asBot("rg flag test " + flag + " deny");
        }
        clock += 60;
        across();
        for (String[] side : new String[][] {{"inside", "4"}, {"outside", "-8"}}) {
            int x = Integer.parseInt(side[1]);
            step(
                    "coral " + side[0],
                    "",
                    140,
                    () -> coral(x),
                    () -> "block=" + block(x, 1, 0).getType());
            step(
                    "leaf " + side[0],
                    "",
                    100,
                    () -> leaf(x),
                    () -> "block=" + block(x, 4, 0).getType());
            step("wheat " + side[0], "", WHEAT_TICKS, () -> wheat(x), () -> "grown=" + grown(x));
            splashStep("splash " + side[0], "", x);
            lingeringStep("lingering " + side[0], "", x);
            bottleSteps(side[0], x);
        }
    }

    /** A tree and bone meal just west of the border: what they would put east of it. */
    private void across() {
        for (String[] side :
                new String[][] {{"at the border", "-2"}, {"far from the border", "-9"}}) {
            int x = Integer.parseInt(side[1]);
            step(
                    "tree " + side[0],
                    "",
                    420,
                    () -> sapling(x),
                    () ->
                            "root="
                                    + block(x, 1, 0).getType()
                                    + " crossed="
                                    + any(0, 4, type -> type == Material.SPRUCE_LEAVES));
        }
        step(
                "grass at the border",
                "",
                120,
                () -> grass(-2),
                () ->
                        "west="
                                + any(-3, -1, type -> type == Material.SHORT_GRASS)
                                + " east="
                                + any(0, 4, type -> type == Material.SHORT_GRASS));
    }

    // --- the events ----------------------------------------------------------------------------

    // All at MONITOR, so that they run after the protection plugins whatever the load order.

    private boolean note(Location at, String what) {
        if (world == null || !onStage(at)) {
            return false;
        }
        events.add(what);
        return true;
    }

    private boolean refusing(String what) {
        return scenario.equals("events") && refused.equals(what);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlace(BlockPlaceEvent event) {
        note(event.getBlock().getLocation(), "place " + event.getBlock().getType());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onFade(BlockFadeEvent event) {
        if (note(
                        event.getBlock().getLocation(),
                        "fade " + event.getBlock().getType() + "->" + event.getNewState().getType())
                && refusing("fade")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDecay(LeavesDecayEvent event) {
        if (note(event.getBlock().getLocation(), "decay " + event.getBlock().getType())
                && refusing("decay")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onGrow(BlockGrowEvent event) {
        if (note(event.getBlock().getLocation(), "grow " + event.getNewState().getType())
                && refusing("grow")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onStructure(StructureGrowEvent event) {
        if (note(
                        event.getLocation(),
                        "structure "
                                + event.getSpecies()
                                + " bonemeal="
                                + event.isFromBonemeal()
                                + " player="
                                + (event.getPlayer() != null))
                && refusing("structure")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onFertilize(BlockFertilizeEvent event) {
        if (note(
                        event.getBlock().getLocation(),
                        "fertilize "
                                + event.getBlock().getType()
                                + " player="
                                + (event.getPlayer() != null))
                && refusing("fertilize")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onHit(ProjectileHitEvent event) {
        if (event instanceof PotionSplashEvent || event instanceof LingeringPotionSplashEvent) {
            return;
        }
        String target =
                event.getHitEntity() != null
                        ? event.getHitEntity().getType().name()
                        : event.getHitBlock().getType() + " " + event.getHitBlockFace();
        // Only the targets of the stage: where a stray arrow lands differs from run to run.
        boolean staged =
                event.getHitEntity() != null && event.getHitEntity().getType() == EntityType.COW
                        || event.getHitBlock() != null
                                && event.getHitBlock().getType() == Material.CHORUS_FLOWER;
        if (staged
                && note(
                        event.getEntity().getLocation(),
                        "hit " + event.getEntityType() + " on " + target)
                && refusing("hit")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBow(EntityShootBowEvent event) {
        if (note(
                        event.getEntity().getLocation(),
                        "bow "
                                + event.getEntityType()
                                + " "
                                + event.getProjectile().getType()
                                + " bow="
                                + event.getBow().getType()
                                + " consumable="
                                + event.getConsumable().getType()
                                + " hand="
                                + event.getHand())
                && refusing("bow")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLaunch(ProjectileLaunchEvent event) {
        if (event.getEntity().getShooter() instanceof LivingEntity shooter
                && shooter.getType() == EntityType.SKELETON) {
            note(event.getEntity().getLocation(), "launch from a skeleton");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSplash(PotionSplashEvent event) {
        Set<String> affected = new TreeSet<>();
        for (LivingEntity each : event.getAffectedEntities()) {
            if (!(each instanceof Player)) {
                affected.add(each.getType().name());
            }
        }
        List<String> effects = new ArrayList<>();
        event.getPotion()
                .getEffects()
                .forEach(e ->
                        effects.add(
                                e.getType().getKey().getKey()
                                        + " "
                                        + e.getDuration()
                                        + " "
                                        + e.getAmplifier()));
        if (!note(
                event.getEntity().getLocation(),
                "splash affected="
                        + affected
                        + " effects="
                        + effects
                        + " item="
                        + event.getPotion().getItem().getType())) {
            return;
        }
        if (refusing("splash")) {
            event.setCancelled(true);
        } else if (refusing("intensity")) {
            event.getAffectedEntities().forEach(each -> event.setIntensity(each, 0));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLingering(LingeringPotionSplashEvent event) {
        AreaEffectCloud cloud = event.getAreaEffectCloud();
        if (note(
                        event.getEntity().getLocation(),
                        "lingering radius="
                                + cloud.getRadius()
                                + " duration="
                                + cloud.getDuration()
                                + " base="
                                + cloud.getBasePotionType())
                && refusing("lingering")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPortalCreate(PortalCreateEvent event) {
        String what =
                "create "
                        + event.getReason()
                        + " blocks="
                        + !event.getBlocks().isEmpty()
                        + " entity="
                        + (event.getEntity() == null ? "none" : event.getEntity().getType());
        events.add(what);
        if (event.getReason() == PortalCreateEvent.CreateReason.FIRE && refusing("create")
                || event.getReason() == PortalCreateEvent.CreateReason.NETHER_PAIR
                        && refusing("pair")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityPortal(EntityPortalEvent event) {
        if (note(
                        event.getFrom(),
                        "entity portal "
                                + event.getEntityType()
                                + " "
                                + event.getPortalType()
                                + " to="
                                + event.getTo().getWorld().getEnvironment()
                                + " search="
                                + event.getSearchRadius()
                                + " creation="
                                + event.getCreationRadius())
                && refusing("travel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerPortal(PlayerPortalEvent event) {
        events.add(
                "player portal "
                        + event.getCause()
                        + " to="
                        + event.getTo().getWorld().getEnvironment()
                        + " search="
                        + event.getSearchRadius()
                        + " create="
                        + event.getCanCreatePortal()
                        + " creation="
                        + event.getCreationRadius());
        if (refusing("travel")) {
            event.setCancelled(true);
        }
    }
}
