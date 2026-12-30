// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.projectiledrive;

import com.destroystokyo.paper.event.entity.EntityTeleportEndGatewayEvent;
import com.destroystokyo.paper.event.entity.ThrownEggHatchEvent;
import io.papermc.paper.event.block.TargetHitEvent;
import io.papermc.paper.event.entity.EntityPortalReadyEvent;
import io.papermc.paper.event.entity.WaterBottleSplashEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Egg;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityPortalEnterEvent;
import org.bukkit.event.entity.EntityPortalExitEvent;
import org.bukkit.event.entity.ExpBottleEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerEggThrowEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

/**
 * Dispensers that fire projectiles, eggs of a real player and falling sand, each once allowed and
 * once refused, then water and experience bottles, a target block and portals (ADR-071). No driver
 * calls an event: the game does every action.
 */
public final class ProjectileDrivePlugin extends JavaPlugin implements Listener {

    private static final int Y = 200;
    private static final int STEP = 80;

    private final List<String> events = new ArrayList<>();
    private String label = "";
    private boolean refuseLaunch;
    private boolean refuseTakeOff;
    private boolean refuseLanding;
    private boolean catchLanding;
    private String eggPlan = "game";
    // ADR-071: what the handlers of the bottle, target and portal cases do.
    private String plan = "";
    private boolean started;
    private World world;
    private Location base;
    private Player bot;

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("proj: enabled");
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
        Location spawn = world.getSpawnLocation();
        base = new Location(world, spawn.getBlockX(), Y, spawn.getBlockZ());
        later(40, this::run);
    }

    private void later(long ticks, Runnable action) {
        Bukkit.getScheduler().runTaskLater(this, action, ticks);
    }

    private void command(String command) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }

    private void run() {
        command("gamerule doDaylightCycle false");
        command("gamerule doMobSpawning false");
        command(
                "forceload add "
                        + base.getBlockX()
                        + " "
                        + base.getBlockZ()
                        + " "
                        + (base.getBlockX() + 8)
                        + " "
                        + (base.getBlockZ() + 8));
        bot.teleport(new Location(world, base.getX() - 6, Y + 1, base.getZ() - 6));
        List<Runnable> cases = new ArrayList<>();
        for (String item : new String[] {"arrow", "snowball", "egg"}) {
            cases.add(() -> dispenser("dispense " + item, item, false));
            cases.add(() -> dispenser("refused dispense " + item, item, true));
        }
        cases.add(() -> falling("sand falls", false, false));
        cases.add(() -> falling("refused take-off", true, false));
        cases.add(() -> falling("refused landing", false, true));
        cases.add(() -> {
            falling("landing caught", false, true);
            catchLanding = true;
        });
        for (String plan : new String[] {"pigs", "none", "stopped"}) {
            cases.add(() -> egg("egg " + plan, plan));
        }
        for (String kind : new String[] {"", "refused ", "spared "}) {
            cases.add(() -> water(kind + "water splash", kind.trim()));
        }
        for (String kind : new String[] {"", "empty ", "cancelled "}) {
            cases.add(() -> expBottle(kind + "exp bottle", kind.trim()));
        }
        for (String kind : new String[] {"", "refused ", "edited "}) {
            cases.add(() -> target(kind + "target", kind.trim()));
        }
        for (String kind : new String[] {"", "refused "}) {
            cases.add(() -> gateway(kind + "gateway", kind.trim()));
        }
        for (String kind : new String[] {"", "refused "}) {
            cases.add(() -> nether(kind + "nether", kind.trim()));
        }
        int at = 0;
        for (Runnable one : cases) {
            later(at, one);
            at += STEP;
        }
        later(at, () -> bot.sendMessage("wg: scenario done"));
    }

    private void start(String name) {
        label = name;
        events.clear();
        refuseLaunch = false;
        refuseTakeOff = false;
        refuseLanding = false;
        catchLanding = false;
        eggPlan = "game";
        plan = "";
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof Player)) {
                entity.remove();
            }
        }
        for (int x = -2; x <= 8; x++) {
            for (int z = -2; z <= 2; z++) {
                for (int y = 0; y <= 6; y++) {
                    block(x, y, z).setType(y == 0 ? Material.STONE : Material.AIR, false);
                }
            }
        }
    }

    private Block block(int x, int y, int z) {
        return world.getBlockAt(base.getBlockX() + x, Y + y, base.getBlockZ() + z);
    }

    private String at(int x, int y, int z) {
        Block block = block(x, y, z);
        return block.getX() + " " + block.getY() + " " + block.getZ();
    }

    private void report(String state) {
        Map<String, Integer> left = new TreeMap<>();
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof Player) && onStage(entity.getLocation())) {
                left.merge(entity.getType().name(), 1, Integer::sum);
            }
        }
        getLogger()
                .info("proj: " + label + ": " + state + " entities=" + left + " events=" + events);
    }

    /** The world's own animals, drops and falling gravel are left out. */
    private boolean onStage(Location at) {
        return Math.abs(at.getX() - base.getX()) < 16
                && Math.abs(at.getZ() - base.getZ()) < 16
                && at.getY() > Y - 8;
    }

    private void dispenser(String name, String item, boolean refuse) {
        start(name);
        refuseLaunch = refuse;
        command(
                "setblock "
                        + at(0, 2, 0)
                        + " dispenser[facing=east]{Items:[{Slot:0b,id:\""
                        + "minecraft:"
                        + item
                        + "\",count:1}]}");
        later(5, () -> command("setblock " + at(-1, 2, 0) + " redstone_block"));
        // The dispenser fires four ticks after the power; read right after, before anything lands.
        // Whether it kept the item is asked of the game, with a gold block as the answer.
        later(
                10,
                () ->
                        command(
                                "execute if data block "
                                        + at(0, 2, 0)
                                        + " Items[0] run setblock "
                                        + at(0, 1, 2)
                                        + " gold_block"));
        later(11, () -> report("kept=" + (block(0, 1, 2).getType() == Material.GOLD_BLOCK)));
    }

    private void falling(String name, boolean takeOff, boolean landing) {
        start(name);
        refuseTakeOff = takeOff;
        refuseLanding = landing;
        command("setblock " + at(0, 5, 0) + " sand");
        later(
                50,
                () -> {
                    report(
                            "top="
                                    + block(0, 5, 0).getType()
                                    + " bottom="
                                    + block(0, 1, 0).getType());
                    block(0, 5, 0).setType(Material.AIR, false);
                });
    }

    private void egg(String name, String plan) {
        start(name);
        eggPlan = plan;
        Egg egg =
                (Egg)
                        world.spawnEntity(
                                block(2, 3, 0).getLocation().add(0.5, 0, 0.5), EntityType.EGG);
        egg.setShooter(bot);
        later(40, () -> report("hit=" + !egg.isValid()));
    }

    private void shoot(String item) {
        command(
                "setblock "
                        + at(0, 2, 0)
                        + " dispenser[facing=east]{Items:[{Slot:0b,"
                        + item
                        + "}]}");
        later(5, () -> command("setblock " + at(-1, 2, 0) + " redstone_block"));
    }

    private void water(String name, String kind) {
        start(name);
        plan = kind;
        command("summon blaze " + at(3, 1, 0) + " {NoAI:1b,Silent:1b,Tags:[\"proj\"]}");
        later(
                2,
                () ->
                        shoot(
                                "id:\"minecraft:splash_potion\",count:1,components:"
                                        + "{\"minecraft:potion_contents\":{potion:"
                                        + "\"minecraft:water\"}}"));
        later(
                50,
                () -> {
                    boolean hurt = false;
                    for (Entity entity : world.getEntities()) {
                        if (entity instanceof LivingEntity living
                                && entity.getType() == EntityType.BLAZE) {
                            hurt = living.getHealth() < 20;
                        }
                    }
                    report("hurt=" + hurt);
                });
    }

    private void expBottle(String name, String kind) {
        start(name);
        plan = kind;
        // A wall, or the bottle flies off the stage.
        for (int y = 1; y <= 4; y++) {
            for (int z = -2; z <= 2; z++) {
                block(3, y, z).setType(Material.STONE, false);
            }
        }
        shoot("id:\"minecraft:experience_bottle\",count:1");
        later(
                40,
                () -> {
                    boolean orbs = false;
                    for (Entity entity : world.getEntities()) {
                        orbs |=
                                entity.getType() == EntityType.EXPERIENCE_ORB
                                        && onStage(entity.getLocation());
                        if (entity.getType() == EntityType.EXPERIENCE_ORB) {
                            entity.remove();
                        }
                    }
                    report("orbs=" + orbs);
                });
    }

    private void target(String name, String kind) {
        start(name);
        plan = kind;
        block(3, 2, 0).setType(Material.TARGET, false);
        shoot("id:\"minecraft:arrow\",count:1");
        later(
                14,
                () -> {
                    String data = block(3, 2, 0).getBlockData().getAsString();
                    String power = data.replaceAll(".*power=(\\d+).*", "$1");
                    report("powered=" + !power.equals("0") + " three=" + power.equals("3"));
                });
    }

    private void gateway(String name, String kind) {
        start(name);
        plan = kind;
        command(
                "setblock "
                        + at(1, 2, 0)
                        + " end_gateway{exit_portal:[I;"
                        + block(6, 1, 0).getX()
                        + ","
                        + block(6, 1, 0).getY()
                        + ","
                        + block(6, 1, 0).getZ()
                        + "],ExactTeleport:1b}");
        later(
                5,
                () ->
                        world.dropItem(
                                        block(1, 2, 0).getLocation().add(0.5, 0.2, 0.5),
                                        new ItemStack(Material.DIAMOND, 7))
                                .setVelocity(new Vector(0, 0, 0)));
        later(
                30,
                () -> {
                    int far = 0;
                    int near = 0;
                    for (Entity entity : world.getEntities()) {
                        if (entity instanceof Item && onStage(entity.getLocation())) {
                            if (entity.getLocation().getX() > base.getX() + 4) {
                                far++;
                            } else {
                                near++;
                            }
                        }
                    }
                    report("near=" + near + " far=" + far);
                });
    }

    private void nether(String name, String kind) {
        start(name);
        plan = kind;
        block(1, 1, 0).setType(Material.NETHER_PORTAL, false);
        later(
                2,
                () ->
                        world.dropItem(
                                        block(1, 1, 0).getLocation().add(0.5, 0.2, 0.5),
                                        new ItemStack(Material.EMERALD, 3))
                                .setVelocity(new Vector(0, 0, 0)));
        later(
                30,
                () -> {
                    int here = 0;
                    for (Entity entity : world.getEntities()) {
                        if (entity instanceof Item && onStage(entity.getLocation())) {
                            here++;
                        }
                    }
                    report("here=" + here);
                });
    }

    /** Events that come every tick are written once. */
    private void once(String event) {
        if (!events.contains(event)) {
            events.add(event);
        }
    }

    // Both handlers are on one list: the priorities fix their order on either server.
    @EventHandler(priority = EventPriority.LOW)
    public void onWaterSplash(WaterBottleSplashEvent event) {
        events.add(
                "water hurt="
                        + event.getToDamage().size()
                        + " out="
                        + event.getToExtinguish().size());
        if (plan.equals("refused")) {
            event.setCancelled(true);
        } else if (plan.equals("spared")) {
            List.copyOf(event.getToDamage()).forEach(event::doNotDamageAsWaterSensitive);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPotionSplash(PotionSplashEvent event) {
        events.add("splash affected=" + event.getAffectedEntities().size());
    }

    @EventHandler
    public void onExpBottle(ExpBottleEvent event) {
        events.add(
                "bottle block="
                        + (event.getHitBlock() != null)
                        + " usual="
                        + (event.getExperience() >= 3 && event.getExperience() <= 11)
                        + " effect="
                        + event.getShowEffect());
        if (plan.equals("empty")) {
            event.setExperience(0);
        } else if (plan.equals("cancelled")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onTargetHit(TargetHitEvent event) {
        events.add(
                "target " + event.getHitBlock().getType() + " by " + event.getEntity().getType());
        if (plan.equals("refused")) {
            event.setCancelled(true);
        } else if (plan.equals("edited")) {
            event.setSignalStrength(3);
        }
    }

    @EventHandler
    public void onPortalEnter(EntityPortalEnterEvent event) {
        if (event.getEntity() instanceof Item) {
            once("enter " + event.getPortalType());
        }
    }

    @EventHandler
    public void onPortalReady(EntityPortalReadyEvent event) {
        if (event.getEntity() instanceof Item) {
            once(
                    "ready "
                            + event.getPortalType()
                            + " "
                            + (event.getTargetWorld() == null
                                    ? null
                                    : event.getTargetWorld().getEnvironment()));
            if (plan.equals("refused") && label.endsWith("nether")) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onGateway(EntityTeleportEndGatewayEvent event) {
        once("gateway teleport " + event.getGateway().getType());
        if (plan.equals("refused")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPortalExit(EntityPortalExitEvent event) {
        if (event.getEntity() instanceof Item) {
            once("exit " + event.getTo().getWorld().getEnvironment());
        }
    }

    @EventHandler
    public void onLaunch(ProjectileLaunchEvent event) {
        if (base == null || !onStage(event.getEntity().getLocation())) {
            return;
        }
        Entity launched = event.getEntity();
        String kind =
                launched instanceof Arrow
                        ? "Arrow"
                        : launched instanceof Snowball
                                ? "Snowball"
                                : launched instanceof Egg ? "Egg" : "Projectile";
        events.add("launch " + event.getEntityType().name() + " " + kind);
        if (refuseLaunch) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onChange(EntityChangeBlockEvent event) {
        if (base == null
                || !onStage(event.getBlock().getLocation())
                || !(event.getEntity() instanceof FallingBlock falling)) {
            return;
        }
        boolean takeOff = event.getTo() == Material.AIR;
        events.add(
                "change "
                        + event.getBlock().getType()
                        + "->"
                        + event.getTo()
                        + " carrying "
                        + falling.getBlockData().getMaterial());
        if (takeOff ? refuseTakeOff : refuseLanding) {
            event.setCancelled(true);
            if (!takeOff && catchLanding) {
                // As a protection plugin does: take the entity and drop the block itself.
                ItemStack caught = new ItemStack(falling.getBlockData().getMaterial());
                falling.remove();
                world.dropItem(event.getBlock().getLocation().add(0.5, 0.5, 0.5), caught);
            }
        }
    }

    @EventHandler
    public void onEggThrow(PlayerEggThrowEvent event) {
        events.add(
                "throw "
                        + event.getPlayer().getName()
                        + " item="
                        + event.getEgg().getItem().getType());
        // The game's roll is left out of the report: it differs from run to run.
        if (eggPlan.equals("pigs")) {
            event.setHatching(true);
            event.setNumHatches((byte) 2);
            event.setHatchingType(EntityType.PIG);
        } else if (eggPlan.equals("none")) {
            event.setHatching(false);
        } else {
            event.setHatching(true);
            event.setNumHatches((byte) 1);
        }
    }

    @EventHandler
    public void onHatch(ThrownEggHatchEvent event) {
        events.add(
                "hatch "
                        + event.isHatching()
                        + (event.isHatching()
                                ? " " + event.getNumHatches() + " " + event.getHatchingType()
                                : ""));
        if (eggPlan.equals("stopped")) {
            event.setHatching(false);
        }
    }
}
