// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.getterdrive;

import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Pig;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.util.Vector;

/**
 * Makes the game fire the events in which WorldGuard 7.0.12 reads entity members: arrows of a
 * dispenser hurting cows, sand falling into a protected region, and a click on a pig. The region
 * {@code guarded} of the test's {@code regions.yml} covers x 100..120, y 200..206, z 100..120.
 */
public final class GetterDrivePlugin extends JavaPlugin implements Listener {

    private static final int Y = 200;
    private static final int SHOTS = 14;
    private static final String POISON =
            ",components:{\"minecraft:potion_contents\":{potion:\"minecraft:poison\"}}";
    private static final String SLOW =
            ",components:{\"minecraft:potion_contents\":{custom_effects:[{id:"
                    + "\"minecraft:slowness\",duration:200,amplifier:1}]}}";

    private World world;
    private Player bot;
    private boolean started;
    private long clock = 40;
    private String hit = "none";
    private String fall = "";
    private boolean noDrop;

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        Bukkit.getConsoleSender().sendMessage("gd: " + text);
    }

    private static void command(String command) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }

    private void at(long delay, Runnable action) {
        clock += delay;
        Bukkit.getScheduler().runTaskLater(this, action, clock);
    }

    /** A member that is missing shows as the failure's class instead of ending the step. */
    private static String read(Supplier<Object> member) {
        try {
            return String.valueOf(member.get());
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (started) {
            return;
        }
        started = true;
        bot = event.getPlayer();
        world = bot.getWorld();
        bot.sendMessage("wg: welcome");
        at(
                20,
                () -> {
                    command("gamerule doDaylightCycle false");
                    command("gamerule doMobSpawning false");
                    command("forceload add 80 80 140 140");
                    for (int x = 82; x <= 118; x++) {
                        for (int z = 82; z <= 118; z++) {
                            world.getBlockAt(x, Y, z).setType(Material.STONE, false);
                        }
                    }
                    bot.teleport(new Location(world, 85.5, Y + 1, 85.5));
                });
        clock += 60;
        for (int i = 0; i < SHOTS; i++) {
            int shot = i;
            String kind = i % 3 == 0 ? "plain" : i % 3 == 1 ? "poison" : "slowness";
            at(20, () -> shoot(shot, kind));
        }
        at(20, () -> shootAs("player shot", bot));
        at(20, () -> shootAs("skeleton shot", skeleton()));
        at(20, this::edit);
        at(40, () -> fall("sand falls outside", 90, 90, false));
        at(80, () -> fall("sand refused inside", 110, 110, false));
        at(80, () -> fall("sand without drop inside", 114, 114, true));
        at(80, () -> pig("plain pig inside", 105, false, false));
        at(30, () -> pig("saddled pig inside", 107, true, false));
        at(30, () -> pig("saddle set inside", 109, false, true));
        at(30, () -> pig("saddled pig outside", 95, true, false));
        at(20, () -> bot.sendMessage("wg: scenario done"));
    }

    private void clear() {
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof Player)) {
                entity.remove();
            }
        }
    }

    /**
     * WorldGuard also tells the target of a shooting mob about a blocked arrow. The target is set
     * by hand and the AI is off, or chance decides whether the skeleton has noticed the bot by the
     * time the arrow lands. Eris has no {@code Skeleton} interface on the wrapper.
     */
    private LivingEntity skeleton() {
        Mob skeleton =
                (Mob)
                        world.spawnEntity(
                                new Location(world, 86.5, Y + 1, 95.5), EntityType.SKELETON);
        skeleton.setAI(false);
        skeleton.setTarget(bot);
        return skeleton;
    }

    /** A slowness arrow with a shooter, which WorldGuard asks for a player and its permission. */
    private void shootAs(String label, LivingEntity shooter) {
        hit = "none";
        world.getEntities().stream()
                .filter(e -> e instanceof Cow || e instanceof Arrow)
                .forEach(Entity::remove);
        command("summon cow 92.5 " + (Y + 1) + " 95.5 {NoAI:1b,Silent:1b}");
        Arrow arrow =
                (Arrow)
                        world.spawnEntity(
                                new Location(world, 90.5, Y + 1.7, 95.5), EntityType.ARROW);
        arrow.setShooter(shooter);
        arrow.addCustomEffect(new PotionEffect(PotionEffectType.SLOWNESS, 200, 1), true);
        arrow.setVelocity(new Vector(1.5, 0.0, 0.0));
        Bukkit.getScheduler().runTaskLater(this, () -> say(label + ": " + hit), 16);
    }

    /** The writers of the same family, on an arrow the plugin spawns itself. */
    private void edit() {
        clear();
        Arrow arrow =
                (Arrow)
                        world.spawnEntity(
                                new Location(world, 92.5, Y + 20, 95.5), EntityType.ARROW);
        say("arrow edit: none color=" + read(arrow::getColor));
        arrow.setBasePotionType(PotionType.POISON);
        PotionEffect slow = new PotionEffect(PotionEffectType.SLOWNESS, 200, 1);
        say(
                "arrow edit: added="
                        + arrow.addCustomEffect(slow, false)
                        + " again="
                        + arrow.addCustomEffect(slow, false)
                        + " has="
                        + arrow.hasCustomEffect(PotionEffectType.SLOWNESS)
                        + " color="
                        + read(arrow::getColor));
        arrow.setColor(Color.RED);
        arrow.setBasePotionType(null);
        say(
                "arrow edit: color="
                        + read(arrow::getColor)
                        + " type="
                        + read(arrow::getBasePotionType)
                        + " removed="
                        + arrow.removeCustomEffect(PotionEffectType.SLOWNESS)
                        + " left="
                        + arrow.getCustomEffects().size());
        arrow.setColor(null);
        say("arrow edit: cleared color=" + read(arrow::getColor));
        arrow.remove();
    }

    private void shoot(int shot, String kind) {
        clear();
        hit = "none";
        String components = kind.equals("poison") ? POISON : kind.equals("slowness") ? SLOW : "";
        command("summon cow 92.5 " + (Y + 1) + " 95.5 {NoAI:1b,Silent:1b}");
        command("setblock 90 " + (Y + 2) + " 95 air");
        command(
                "setblock 90 "
                        + (Y + 2)
                        + " 95 dispenser[facing=east]{Items:[{Slot:0b,id:\"minecraft:"
                        + (kind.equals("plain") ? "arrow" : "tipped_arrow")
                        + "\",count:1"
                        + components
                        + "}]}");
        command("setblock 89 " + (Y + 2) + " 95 air");
        Bukkit.getScheduler()
                .runTaskLater(
                        this, () -> command("setblock 89 " + (Y + 2) + " 95 redstone_block"), 2);
        Bukkit.getScheduler()
                .runTaskLater(this, () -> say("shot " + shot + " " + kind + ": " + hit), 16);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Arrow arrow) {
            hit =
                    "cancelled="
                            + event.isCancelled()
                            + " color="
                            + read(arrow::getColor)
                            + " type="
                            + read(arrow::getBasePotionType)
                            + " custom="
                            + read(() ->
                                    arrow.getCustomEffects().stream()
                                            .map(e ->
                                                    e.getType().getKey().getKey()
                                                            + ":"
                                                            + e.getDuration()
                                                            + ":"
                                                            + e.getAmplifier())
                                            .toList())
                            + " has="
                            + read(arrow::hasCustomEffects);
        }
    }

    private void fall(String label, int x, int z, boolean disableDrop) {
        clear();
        fall = "";
        noDrop = disableDrop;
        command("setblock " + x + " " + (Y + 12) + " " + z + " sand");
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            long items =
                                    world.getEntities().stream()
                                            .filter(e -> e instanceof Item)
                                            .count();
                            say(
                                    label
                                            + ": top="
                                            + world.getBlockAt(x, Y + 12, z).getType()
                                            + " bottom="
                                            + world.getBlockAt(x, Y + 1, z).getType()
                                            + " items="
                                            + items
                                            + " falling="
                                            + world.getEntities().stream()
                                                    .filter(e ->
                                                            e.getType() == EntityType.FALLING_BLOCK)
                                                    .count()
                                            + fall);
                        },
                        60);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void beforeChange(EntityChangeBlockEvent event) {
        if (noDrop && event.getEntity() instanceof FallingBlock falling) {
            fall +=
                    " set="
                            + read(() -> {
                                falling.setDropItem(false);
                                return "ok";
                            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChange(EntityChangeBlockEvent event) {
        if (event.getEntity() instanceof FallingBlock falling) {
            fall +=
                    " [to="
                            + event.getTo()
                            + " cancelled="
                            + event.isCancelled()
                            + " drop="
                            + read(falling::getDropItem)
                            + "]";
        }
    }

    private void pig(String label, int x, boolean saddled, boolean set) {
        clear();
        command(
                "summon pig "
                        + x
                        + ".5 "
                        + (Y + 1)
                        + " 105.5 {NoAI:1b,Silent:1b"
                        + (saddled ? ",Saddle:1b" : "")
                        + "}");
        Pig pig =
                world.getEntities().stream()
                        .filter(e -> e instanceof Pig)
                        .map(e -> (Pig) e)
                        .findFirst()
                        .orElseThrow();
        String written =
                set
                        ? " set="
                                + read(() -> {
                                    pig.setSaddle(true);
                                    return "ok";
                                })
                        : "";
        PlayerInteractEntityEvent click =
                new PlayerInteractEntityEvent(bot, pig, EquipmentSlot.HAND);
        Bukkit.getPluginManager().callEvent(click);
        say(
                label
                        + ": cancelled="
                        + click.isCancelled()
                        + " saddle="
                        + read(pig::hasSaddle)
                        + written);
    }
}
