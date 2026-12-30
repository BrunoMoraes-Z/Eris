// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.statedrive;

import com.destroystokyo.paper.event.entity.EntityZapEvent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreeperPowerEvent;
import org.bukkit.event.entity.EntityCombustByBlockEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-050): when {@code ErisBot} joins it stages the entity state changes and records the
 * events. It calls no event. Where a row refuses, it cancels only the event under test. The
 * scenario is read from {@code plugins/StateDrive/scenario.txt}: {@code events} runs every row,
 * {@code zaps} only the lightning rows (the test turns WorldGuard's settings on for it), {@code
 * targets} the mob target rows and {@code lure} the GriefPrevention one (ADR-052).
 *
 * <p>Events are recorded once each: bolts hit a random number of times and sunlight tries to ignite
 * again and again. For the same reason a row never reports how much damage a bolt did, only whether
 * the mob lost any health.
 */
public final class StateDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    private final Deque<Runnable> steps = new ArrayDeque<>();
    private final Deque<Integer> waits = new ArrayDeque<>();
    private final Set<String> events = new LinkedHashSet<>();
    private org.bukkit.entity.Player bot;
    private World world;

    /** What the row in progress refuses or changes. */
    private boolean refuse;

    private boolean shorten;
    private boolean noPlain;
    private int longest;
    private int asks;

    /** Set in the target rows only: elsewhere a mob may pick a target at any moment. */
    private boolean targeting;

    // Sorted and without repeats: how often and in which order goals ask is up to chance.
    private final Set<String> targets = new TreeSet<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("state: " + text);
    }

    // ---- the record -----------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void on(EntityCombustEvent event) {
        // A flame arrow lights itself when shot; Paper knows its shooter there, the game not yet.
        // Chance decides whether a plain ignition follows a bolt (how often it hits) or precedes
        // a cure (the sun), so those rows keep the subclass events only.
        if (event.getEntity() instanceof Projectile
                || noPlain && event.getClass() == EntityCombustEvent.class) {
            return;
        }
        String detail = "";
        if (event instanceof EntityCombustByBlockEvent byBlock) {
            detail =
                    " block="
                            + (byBlock.getCombuster() == null
                                    ? "-"
                                    : byBlock.getCombuster().getType().name());
        } else if (event instanceof EntityCombustByEntityEvent byEntity) {
            Entity by = byEntity.getCombuster();
            detail = " by=" + by.getType().name();
            if (by instanceof Projectile projectile
                    && projectile.getShooter() instanceof org.bukkit.entity.Player shooter) {
                detail += " shooter=" + shooter.getName();
            }
        }
        events.add(
                event.getClass().getSimpleName()
                        + " "
                        + event.getEntity().getType().name()
                        + detail);
        if (refuse) {
            event.setCancelled(true);
        } else if (shorten) {
            event.setDuration(3f);
        }
        // The sun ignites at a random tick: the burn is read right after each ignition.
        Entity burning = event.getEntity();
        Bukkit.getScheduler()
                .runTaskLater(this, () -> longest = Math.max(longest, burning.getFireTicks()), 1);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void on(EntityTameEvent event) {
        events.add(
                "EntityTameEvent "
                        + event.getEntity().getType().name()
                        + " owner="
                        + event.getOwner().getName());
        if (refuse) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(EntityZapEvent event) {
        events.add(
                event.getClass().getSimpleName()
                        + " "
                        + event.getEntity().getType().name()
                        + " to="
                        + event.getReplacementEntity().getType().name()
                        + " cancelled="
                        + event.isCancelled());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void on(EntityTransformEvent event) {
        asks++;
        String text =
                "EntityTransformEvent "
                        + event.getEntity().getType().name()
                        + " to="
                        + event.getTransformedEntity().getType().name()
                        + " reason="
                        + event.getTransformReason();
        if (refuse) {
            event.setCancelled(true);
        }
        events.add(text + " cancelled=" + event.isCancelled());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void on(CreeperPowerEvent event) {
        events.add(
                "CreeperPowerEvent cause="
                        + event.getCause()
                        + " cancelled="
                        + event.isCancelled());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void on(EntityTargetEvent event) {
        if (!targeting) {
            return;
        }
        if (refuse) {
            event.setCancelled(true);
        }
        targets.add(
                event.getClass().getSimpleName()
                        + " "
                        + event.getEntity().getType().name()
                        + " "
                        + event.getReason()
                        + " target="
                        + (event.getTarget() == null ? "-" : event.getTarget().getType().name())
                        + " cancelled="
                        + event.isCancelled());
    }

    // ---- the stage ------------------------------------------------------------------------

    private void then(int ticksAfter, Runnable action) {
        steps.add(action);
        waits.add(ticksAfter);
    }

    private void run() {
        Runnable step = steps.poll();
        if (step == null) {
            return;
        }
        int wait = waits.poll();
        try {
            step.run();
        } catch (Throwable t) {
            say("step threw " + t);
        }
        Bukkit.getScheduler().runTaskLater(this, this::run, wait);
    }

    private void console(String command) {
        then(10, () -> bot.sendMessage("wg: console " + command));
    }

    private void block(int x, int y, int z, Material material) {
        world.getBlockAt(x, y, z).setType(material);
    }

    /** A one block shaft, two high, so that a mob with AI stays where it is. */
    private void pit(int x, int z, Material content, int depth) {
        then(
                2,
                () -> {
                    for (int h = 1; h <= 2; h++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            for (int dz = -1; dz <= 1; dz++) {
                                if (dx != 0 || dz != 0) {
                                    block(x + dx, Y + h, z + dz, Material.GLASS);
                                }
                            }
                        }
                    }
                    for (int h = 1; h <= depth; h++) {
                        block(x, Y + h, z, content);
                    }
                });
    }

    private void summon(String type, int x, int z, String nbt) {
        console("summon " + type + " " + (x + 0.5) + " " + (Y + 1) + " " + (z + 0.5) + " " + nbt);
    }

    private Entity near(int x, int z) {
        return near(x, z, 1.5);
    }

    private Entity near(int x, int z, double squared) {
        Location at = new Location(world, x + 0.5, Y + 1, z + 0.5);
        for (Entity entity : world.getEntities()) {
            if (entity instanceof LivingEntity
                    && entity != bot
                    && !entity.getName().equals(BOT)
                    && entity.getLocation().distanceSquared(at) < squared) {
                return entity;
            }
        }
        return null;
    }

    private String type(int x, int z) {
        Entity entity = near(x, z);
        return entity == null ? "-" : entity.getType().name();
    }

    private void begin(boolean refused) {
        then(
                1,
                () -> {
                    events.clear();
                    asks = 0;
                    refuse = refused;
                });
    }

    private void report(String label, java.util.function.Supplier<String> state) {
        then(
                1,
                () -> {
                    say(label + ": " + state.get() + " events=" + events);
                    events.clear();
                    refuse = false;
                    shorten = false;
                    noPlain = false;
                });
    }

    private void clearMobs() {
        console("kill @e[type=!minecraft:player]");
    }

    // ---- the rows -------------------------------------------------------------------------

    private void burning(String label, Material content, int x, boolean refused) {
        pit(x, 200, content, 1);
        begin(refused);
        // A summon with NBT starts at 0 fire ticks, which skips the ignition; -1 is natural.
        summon("minecraft:cow", x, 200, "{PersistenceRequired:1b,Fire:-1s}");
        then(5, () -> {});
        report(
                label,
                () -> {
                    Entity cow = near(x, 200);
                    return "alight=" + (cow == null ? "-" : String.valueOf(cow.getFireTicks() > 0));
                });
        clearMobs();
        then(2, () -> block(x, Y + 1, 200, Material.AIR));
    }

    private void sun(String label, int x, boolean shortened) {
        pit(x, 204, Material.AIR, 1);
        begin(false);
        then(
                1,
                () -> {
                    shorten = shortened;
                    longest = 0;
                });
        summon("minecraft:zombie", x, 204, "{PersistenceRequired:1b}");
        then(160, () -> {});
        report(label, () -> "alight=" + (longest > 0) + " short=" + (longest <= 60));
        clearMobs();
    }

    private void tame(String label, int z, boolean refused) {
        console("clear " + BOT);
        console("give " + BOT + " minecraft:bone 64");
        summon("minecraft:wolf", 321, z, "{NoAI:1b,PersistenceRequired:1b}");
        begin(refused);
        // Slow enough for the client to keep up, so that no click lands in the next row.
        for (int i = 0; i < 20; i++) {
            then(
                    10,
                    () -> {
                        Entity wolf = near(321, z);
                        if (wolf != null) {
                            bot.sendMessage("wg: click " + wolf.getEntityId());
                        }
                    });
        }
        then(60, () -> {});
        report(label, () -> "tamed=" + (near(321, z) instanceof Tameable wolf && wolf.isTamed()));
        clearMobs();
    }

    private void arrow(String label, int x, int yaw, boolean refused) {
        console("clear " + BOT);
        console("give " + BOT + " minecraft:bow");
        console("enchant " + BOT + " minecraft:flame");
        console("give " + BOT + " minecraft:arrow 8");
        // A full draw can kill a cow: the golem survives it.
        summon("minecraft:iron_golem", x, 216, "{NoAI:1b,PersistenceRequired:1b}");
        begin(refused);
        then(60, () -> bot.sendMessage("wg: shoot " + yaw + " 5"));
        report(
                label,
                () -> {
                    // The arrow may knock the cow back; it is the only mob of the row.
                    LivingEntity cow = (LivingEntity) near(x, 216, 9);
                    return "hurt="
                            + (cow != null && cow.getHealth() < 100)
                            + " alight="
                            + (cow != null && cow.getFireTicks() > 0);
                });
        clearMobs();
    }

    /**
     * Holds the rows back until the stage chunks tick entities: before that a bolt waits for its
     * chunk and strikes during a later row. An armor stand falls only in a chunk that ticks.
     */
    private void awaitTicking() {
        List<Entity> probes = new java.util.ArrayList<>();
        then(
                1,
                () -> {
                    for (int x : new int[] {300, 312, 324}) {
                        for (int z : new int[] {200, 216}) {
                            Location above = new Location(world, x + 0.5, Y + 5, z + 0.5);
                            probes.add(world.spawnEntity(above, EntityType.ARMOR_STAND));
                        }
                    }
                });
        then(1, () -> removeOnceFallen(probes));
    }

    private void removeOnceFallen(List<Entity> probes) {
        if (probes.stream().anyMatch(probe -> probe.getLocation().getY() >= Y + 5)) {
            steps.addFirst(() -> removeOnceFallen(probes));
            waits.addFirst(1);
            return;
        }
        probes.forEach(Entity::remove);
    }

    // ---- potion effects (ADR-071 track B2) ------------------------------------------------

    private boolean refuseCloud;
    private boolean glowOnExpiry;
    private boolean keepExpired;

    private final class Effects implements Listener {

        @EventHandler
        public void on(org.bukkit.event.entity.EntityPotionEffectEvent event) {
            var effect = event.getOldEffect() == null ? event.getNewEffect() : event.getOldEffect();
            events.add(
                    event.getEntityType().name()
                            + " "
                            + event.getAction()
                            + " "
                            + event.getCause()
                            + " "
                            + effect.getType().getKey().getKey()
                            + " override="
                            + event.isOverride());
            if (glowOnExpiry
                    && event.getCause()
                            == org.bukkit.event.entity.EntityPotionEffectEvent.Cause.EXPIRATION) {
                glowOnExpiry = false;
                LivingEntity entity = (LivingEntity) event.getEntity();
                entity.removePotionEffect(effect.getType());
                entity.addPotionEffect(
                        new org.bukkit.potion.PotionEffect(
                                org.bukkit.potion.PotionEffectType.GLOWING, 600, 0));
            }
            if (refuse
                    || keepExpired
                            && event.getCause()
                                    == org.bukkit.event.entity.EntityPotionEffectEvent.Cause
                                            .EXPIRATION) {
                event.setCancelled(true);
            }
        }

        @EventHandler
        public void on(org.bukkit.event.entity.AreaEffectCloudApplyEvent event) {
            events.add(
                    "AreaEffectCloudApplyEvent "
                            + event.getAffectedEntities().stream()
                                    .map(entity -> entity.getType().name())
                                    .sorted()
                                    .toList());
            if (refuseCloud) {
                event.setCancelled(true);
            }
        }
    }

    private String effects(LivingEntity entity) {
        return entity == null
                ? "-"
                : entity.getActivePotionEffects().stream()
                        .map(e -> e.getType().getKey().getKey() + ":" + e.getAmplifier())
                        .sorted()
                        .toList()
                        .toString();
    }

    private void botRow(String label, boolean refused, int settle, String... commands) {
        begin(refused);
        for (String command : commands) {
            console(command);
        }
        then(settle, () -> {});
        report(label, () -> effects(bot));
    }

    private void effectRows() {
        botRow("give", false, 5, "effect give ErisBot minecraft:speed 60 1");
        botRow("weaker", false, 5, "effect give ErisBot minecraft:speed 30 0");
        botRow("stronger", false, 5, "effect give ErisBot minecraft:speed 90 2");
        botRow("clear refused", true, 5, "effect clear ErisBot");
        botRow("remove refused", true, 5, "effect clear ErisBot minecraft:speed");
        botRow("clear", false, 5, "effect clear ErisBot");
        botRow("give refused", true, 5, "effect give ErisBot minecraft:speed 60");
        botRow("expiry", false, 60, "effect give ErisBot minecraft:haste 2");
        begin(false);
        then(1, () -> keepExpired = true);
        console("effect give ErisBot minecraft:resistance 2");
        then(60, () -> {});
        report("expiry refused", () -> effects(bot));
        then(1, () -> keepExpired = false);
        botRow("clear all", false, 5, "effect clear ErisBot");
        then(1, () -> glowOnExpiry = true);
        botRow("expiry reentry", false, 60, "effect give ErisBot minecraft:haste 2");
        botRow("clear glow", false, 5, "effect clear ErisBot");
        begin(false);
        then(
                1,
                () -> {
                    bot.addPotionEffect(
                            new org.bukkit.potion.PotionEffect(
                                    org.bukkit.potion.PotionEffectType.SPEED, 600, 1));
                    bot.addPotionEffect(
                            new org.bukkit.potion.PotionEffect(
                                    org.bukkit.potion.PotionEffectType.SPEED, 100, 0));
                    bot.removePotionEffect(org.bukkit.potion.PotionEffectType.SPEED);
                });
        report("plugin write", () -> effects(bot));
        cloudRow("cloud refused", 303, true);
        cloudRow("cloud", 309, false);
        pit(315, 210, Material.AIR, 1);
        summon("minecraft:cow", 315, 210, "{NoAI:1b,PersistenceRequired:1b}");
        begin(false);
        console(
                "summon minecraft:potion 315.5 "
                        + (Y + 3)
                        + " 210.5 {Item:{id:\"minecraft:splash_potion\",count:1,components:"
                        + "{\"minecraft:potion_contents\":{potion:\"minecraft:poison\"}}}}");
        then(20, () -> {});
        report("splash", () -> effects((LivingEntity) near(315, 210)));
        clearMobs();
    }

    private void cloudRow(String label, int x, boolean refused) {
        pit(x, 210, Material.AIR, 1);
        summon("minecraft:cow", x, 210, "{NoAI:1b,PersistenceRequired:1b}");
        begin(false);
        then(1, () -> refuseCloud = refused);
        console(
                "summon minecraft:area_effect_cloud "
                        + (x + 0.5)
                        + " "
                        + (Y + 1)
                        + " 210.5 {Radius:0.8f,Duration:30,WaitTime:0,potion_contents:"
                        + "{potion:\"minecraft:swiftness\"}}");
        then(40, () -> {});
        report(label, () -> effects((LivingEntity) near(x, 210)));
        then(1, () -> refuseCloud = false);
        clearMobs();
    }

    @SuppressWarnings("deprecation") // getMaxHealth: the attribute API says the same
    private void zap(String label, String mob, int x) {
        then(1, () -> noPlain = true);
        pit(x, 210, Material.AIR, 1);
        summon("minecraft:" + mob, x, 210, "{NoAI:1b,PersistenceRequired:1b}");
        begin(false);
        console("summon minecraft:lightning_bolt " + (x + 0.5) + " " + (Y + 1) + " 210.5");
        then(20, () -> {});
        if (mob.equals("creeper")) {
            console(
                    "execute if entity @e[type=minecraft:creeper,nbt={powered:1b}] run setblock "
                            + x
                            + " "
                            + (Y - 1)
                            + " 210 minecraft:gold_block");
        }
        report(
                label,
                () -> {
                    Entity now = near(x, 210);
                    // Against the max health of the mob that is there now: a witch has more than
                    // the villager it was.
                    boolean hurt =
                            now instanceof LivingEntity live
                                    && live.getHealth() < live.getMaxHealth();
                    // Paper spares fire immune mobs the damage of a bolt, the game does not, and
                    // Eris keeps the game's rule: the zombified piglin is not compared.
                    boolean immune = now != null && now.getType() == EntityType.ZOMBIFIED_PIGLIN;
                    return "now="
                            + type(x, 210)
                            + (immune ? "" : " hurt=" + hurt)
                            + " powered="
                            + (world.getBlockAt(x, Y - 1, 210).getType() == Material.GOLD_BLOCK);
                });
        clearMobs();
        then(2, () -> block(x, Y - 1, 210, Material.AIR));
    }

    private void conversion(
            String label, String mob, String nbt, Material content, int x, boolean refused) {
        pit(x, 220, content, content == Material.AIR ? 1 : 2);
        begin(refused);
        summon("minecraft:" + mob, x, 220, nbt);
        then(200, () -> {});
        report(label, () -> "now=" + type(x, 220) + " asks=" + asks);
        clearMobs();
        then(
                2,
                () -> {
                    block(x, Y + 1, 220, Material.AIR);
                    block(x, Y + 2, 220, Material.AIR);
                });
    }

    private void zaps() {
        zap("zap pig", "pig", 300);
        zap("zap villager", "villager", 306);
        zap("zap creeper", "creeper", 312);
    }

    private void all() {
        zaps();
        burning("fire refused", Material.FIRE, 300, true);
        burning("fire control", Material.FIRE, 306, false);
        burning("lava refused", Material.LAVA, 312, true);
        burning("lava control", Material.LAVA, 318, false);
        sun("sun shortened", 300, true);
        sun("sun control", 306, false);
        tame("tame refused", 214, true);
        tame("tame control", 218, false);
        arrow("arrow refused", 323, -90, true);
        arrow("arrow control", 315, 90, false);
        String zombie = "{PersistenceRequired:1b,DrownedConversionTime:40}";
        conversion("drown refused", "zombie", zombie, Material.WATER, 300, true);
        conversion("drown control", "zombie", zombie, Material.WATER, 306, false);
        then(1, () -> noPlain = true);
        conversion(
                "cure",
                "zombie_villager",
                "{PersistenceRequired:1b,ConversionTime:40}",
                Material.AIR,
                312,
                false);
    }

    // ---- the mob target rows (ADR-052) ----------------------------------------------------

    private static final int TARGET_X = 311;
    private static final int TARGET_Z = 216;

    private void beginTargets(boolean refused) {
        then(
                1,
                () -> {
                    targets.clear();
                    refuse = refused;
                    targeting = true;
                });
    }

    private void reportTargets(String label, java.util.function.Supplier<String> state) {
        then(
                1,
                () -> {
                    say(label + ": " + state.get() + " events=" + targets);
                    targeting = false;
                    refuse = false;
                });
    }

    private static String targetOf(Entity entity) {
        if (!(entity instanceof Mob mob)) {
            return "?";
        }
        return mob.getTarget() == null ? "-" : mob.getTarget().getType().name();
    }

    private void survivalBot() {
        then(1, () -> bot.setGameMode(GameMode.SURVIVAL));
        console("effect give " + BOT + " minecraft:resistance 1000 4 true");
        console("effect give " + BOT + " minecraft:regeneration 1000 4 true");
    }

    private void tempt(String label, boolean refused) {
        console("clear " + BOT);
        console("give " + BOT + " minecraft:wheat 1");
        beginTargets(refused);
        summon("minecraft:cow", TARGET_X, TARGET_Z, "{PersistenceRequired:1b}");
        then(120, () -> {});
        reportTargets(
                label,
                () -> {
                    Entity cow = near(TARGET_X, TARGET_Z, 100);
                    return "follows="
                            + (cow != null
                                    && cow.getLocation().distanceSquared(bot.getLocation()) < 16);
                });
        console("clear " + BOT);
        clearMobs();
    }

    private void zombie(String label, boolean refused) {
        beginTargets(refused);
        summon(
                "minecraft:zombie",
                TARGET_X,
                TARGET_Z,
                "{PersistenceRequired:1b,ArmorItems:[{},{},{},{id:\"minecraft:iron_helmet\",count:1}]}");
        then(80, () -> {});
        reportTargets(label, () -> "target=" + targetOf(near(TARGET_X, TARGET_Z, 100)));
        clearMobs();
    }

    private void wolfPack() {
        for (int dz = -2; dz <= 2; dz += 2) {
            summon("minecraft:wolf", TARGET_X, TARGET_Z + dz, "{PersistenceRequired:1b}");
        }
        beginTargets(false);
        then(
                40,
                () -> {
                    Entity wolf = near(TARGET_X, TARGET_Z, 100);
                    if (wolf instanceof LivingEntity victim) {
                        victim.damage(1, bot);
                    }
                });
        reportTargets("wolf pack", () -> "wolves=" + count(EntityType.WOLF));
        clearMobs();
    }

    private long count(EntityType type) {
        return world.getEntities().stream().filter(entity -> entity.getType() == type).count();
    }

    private void pluginWrite() {
        summon("minecraft:zombie", TARGET_X, TARGET_Z, "{NoAI:1b,PersistenceRequired:1b}");
        summon("minecraft:pig", TARGET_X + 2, TARGET_Z, "{NoAI:1b,PersistenceRequired:1b}");
        beginTargets(false);
        then(
                5,
                () -> {
                    if (near(TARGET_X, TARGET_Z) instanceof Mob mob
                            && near(TARGET_X + 2, TARGET_Z) instanceof LivingEntity pig) {
                        mob.setTarget(pig);
                    }
                });
        reportTargets("plugin write", () -> "target=" + targetOf(near(TARGET_X, TARGET_Z)));
        clearMobs();
    }

    private void targetRows() {
        tempt("tempt refused", true);
        tempt("tempt allowed", false);
        survivalBot();
        zombie("zombie refused", true);
        zombie("zombie allowed", false);
        wolfPack();
        pluginWrite();
    }

    private String mark(Entity entity) {
        return entity == null
                ? "?"
                : entity.getPersistentDataContainer().getKeys().stream()
                        .map(Object::toString)
                        .filter(key -> key.startsWith("griefprevention:"))
                        .sorted()
                        .toList()
                        .toString();
    }

    /** GriefPrevention marks a lured animal on {@code TEMPT} and unmarks it on any other reason. */
    private void lure() {
        int x = TARGET_X + 4;
        survivalBot();
        console("clear " + BOT);
        console("give " + BOT + " minecraft:bamboo 1");
        beginTargets(false);
        summon(
                "minecraft:panda",
                x,
                TARGET_Z,
                "{PersistenceRequired:1b,MainGene:\"normal\",HiddenGene:\"normal\"}");
        then(60, () -> {});
        reportTargets("lured", () -> "mark=" + mark(near(x, TARGET_Z, 100)));
        console("clear " + BOT);
        then(20, () -> {});
        then(1, () -> say("bamboo gone: mark=" + mark(near(x, TARGET_Z, 100))));
        beginTargets(false);
        then(
                40,
                () -> {
                    if (near(x, TARGET_Z, 100) instanceof LivingEntity panda) {
                        panda.damage(1, bot);
                    }
                });
        reportTargets("attacked", () -> "mark=" + mark(near(x, TARGET_Z, 100)));
        clearMobs();
    }

    // ---- the drive ------------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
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
                    bot.setGameMode(GameMode.CREATIVE);
                    for (int x = 296; x <= 330; x++) {
                        for (int z = 196; z <= 224; z++) {
                            block(x, Y, z, Material.STONE);
                        }
                    }
                    bot.teleport(new Location(world, 318.5, Y + 1, 216.5));
                });
        // The game moves the chunk tickets on a movement packet; the test client sends one only
        // when it walks.
        then(40, () -> bot.sendMessage("wg: walk 319.5 216.5 statedone"));
        for (String command :
                List.of(
                        "gamerule logAdminCommands false",
                        "gamerule doWeatherCycle false",
                        "gamerule doDaylightCycle false",
                        "gamerule doMobSpawning false",
                        "gamerule doFireTick false",
                        "gamerule doMobLoot false",
                        "difficulty normal",
                        "weather clear",
                        "time set noon")) {
            console(command);
        }
        clearMobs();
        then(40, () -> bot.teleport(new Location(world, 319.5, Y + 1, 216.5)));
        awaitTicking();
        if (scenario.equals("events")) {
            all();
        } else if (scenario.equals("targets")) {
            targetRows();
        } else if (scenario.equals("effects")) {
            getServer().getPluginManager().registerEvents(new Effects(), this);
            effectRows();
        } else if (scenario.equals("lure")) {
            lure();
        } else {
            zaps();
        }
        then(1, () -> bot.sendMessage("wg: scenario done"));
        Bukkit.getScheduler().runTaskLater(this, this::run, 40);
    }

    @Override
    public boolean onCommand(
            org.bukkit.command.CommandSender sender,
            org.bukkit.command.Command command,
            String label,
            String[] args) {
        return true;
    }
}
