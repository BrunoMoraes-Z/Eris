// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.mobmovedrive;

import com.destroystokyo.paper.event.entity.CreeperIgniteEvent;
import com.destroystokyo.paper.event.entity.EndermanAttackPlayerEvent;
import com.destroystokyo.paper.event.entity.EndermanEscapeEvent;
import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.PigZombie;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPoseChangeEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.EntityToggleSwimEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.HorseJumpEvent;
import org.bukkit.event.entity.PigZombieAngerEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

/**
 * Fixture (ADR-071 track E2): when {@code ErisBot} joins, it glides, sneaks, rides and lights with
 * real client packets while mobs are angered, stared at and shot; the plugin answers the events and
 * records what came of it. A row lists each event once, in the order first seen.
 */
@SuppressWarnings({"deprecation", "removal"}) // the events and calls plugins still use
public final class MobMoveDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 200;

    // Serverbound play packet ids of 1.21.1.
    private static final int MOVE_STATUS = 0x1D;
    private static final int PLAYER_COMMAND = 0x25;
    private static final int SHIFT = 0;
    private static final int UNSHIFT = 1;
    private static final int RIDING_JUMP = 5;
    private static final int FALL_FLYING = 8;

    private final Deque<Runnable> steps = new ArrayDeque<>();
    private final Deque<Integer> waits = new ArrayDeque<>();
    private final Set<String> seen = new LinkedHashSet<>();

    private String answer = "";
    private Entity subject;
    private Location home;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("move: " + text);
    }

    private boolean watched(Entity entity) {
        return subject != null && entity.getUniqueId().equals(subject.getUniqueId());
    }

    private void record(String text) {
        seen.add(text);
    }

    @EventHandler
    public void on(EntityToggleGlideEvent event) {
        if (watched(event.getEntity())) {
            record("glide " + event.isGliding());
            if (answer.equals("cancel") || answer.equals("cancel-stop") && !event.isGliding()) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void on(EntityToggleSwimEvent event) {
        if (watched(event.getEntity())) {
            record("swim " + event.isSwimming());
            if (answer.equals("cancel")) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void on(EntityPoseChangeEvent event) {
        Pose pose = event.getPose();
        if (watched(event.getEntity())
                && (pose == Pose.DYING || pose == Pose.SNEAKING || pose == Pose.STANDING)) {
            record("pose " + pose);
        }
    }

    @EventHandler
    public void on(HorseJumpEvent event) {
        if (watched(event.getEntity())) {
            record("jump " + event.getPower());
            if (answer.equals("cancel")) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void on(CreeperIgniteEvent event) {
        if (watched(event.getEntity())) {
            record("ignite " + event.isIgnited());
            if (answer.equals("cancel")) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void on(ExplosionPrimeEvent event) {
        if (watched(event.getEntity())) {
            record("prime");
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PigZombieAngerEvent event) {
        if (watched(event.getEntity())) {
            Entity target = event.getTarget();
            record(
                    "anger "
                            + (target == null ? "none" : target.getType())
                            + " inRange="
                            + (event.getNewAnger() >= 400 && event.getNewAnger() <= 780));
            if (answer.equals("cancel")) {
                event.setCancelled(true);
            } else if (answer.equals("edit")) {
                event.setNewAnger(600);
            }
        }
    }

    @EventHandler
    public void on(EndermanAttackPlayerEvent event) {
        if (watched(event.getEntity())) {
            record("stare cancelled=" + event.isCancelled());
            if (answer.equals("cancel")) {
                event.setCancelled(true);
            } else if (answer.equals("make")) {
                event.setCancelled(false);
            }
        }
    }

    @EventHandler
    public void on(EndermanEscapeEvent event) {
        if (watched(event.getEntity())) {
            record("escape " + event.getReason());
            if (answer.equals("cancel") || answer.equals("cancel-escape")) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void on(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.getName().equals(BOT)) {
            Bukkit.getScheduler().runTaskLater(this, () -> drive(player), 60);
        }
    }

    private void then(int ticks, Runnable step) {
        waits.add(ticks);
        steps.add(step);
    }

    /** Waits until {@code row} was seen, 300 ticks at most. */
    private void thenHeard(String row) {
        int[] left = {300};
        Runnable[] wait = new Runnable[1];
        wait[0] =
                () -> {
                    if (!seen.contains(row) && --left[0] > 0) {
                        // Before the steps that follow.
                        steps.addFirst(wait[0]);
                        waits.addFirst(1);
                    }
                };
        then(1, wait[0]);
    }

    private void run() {
        Runnable step = steps.poll();
        if (step == null) {
            return;
        }
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            try {
                                step.run();
                            } catch (RuntimeException e) {
                                // Named, so that one run shows every step that fails.
                                say("step failed: " + e);
                            }
                            run();
                        },
                        waits.poll());
    }

    private void packet(Player bot, int id, byte... body) {
        bot.sendMessage("wg: packet " + id + " " + HexFormat.of().formatHex(body));
    }

    private void onGround(Player bot, boolean ground) {
        packet(bot, MOVE_STATUS, (byte) (ground ? 1 : 0));
    }

    private void command(Player bot, int action, int data) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        varInt(body, bot.getEntityId());
        varInt(body, action);
        varInt(body, data);
        packet(bot, PLAYER_COMMAND, body.toByteArray());
    }

    private static void varInt(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7F) != 0) {
            out.write(value & 0x7F | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    private <T extends LivingEntity> T spawn(Class<T> type, EntityType entity, Location at) {
        T mob = type.cast(home.getWorld().spawnEntity(at, entity));
        mob.setRemoveWhenFarAway(false);
        return mob;
    }

    /** One case: a clean bot and a fresh subject, some ticks, and a row. */
    private void end(String label, java.util.function.Supplier<String> state) {
        then(
                1,
                () -> {
                    say(label + ": " + state.get() + " " + seen);
                    answer = "";
                    if (subject != null && !(subject instanceof Player)) {
                        subject.remove();
                    }
                    subject = null;
                    seen.clear();
                });
    }

    private void begin(Player bot, String mode, Runnable prepare) {
        then(
                10,
                () -> {
                    answer = "";
                    bot.leaveVehicle();
                    bot.getInventory().clear();
                    bot.setHealth(20);
                    bot.teleport(home);
                    prepare.run();
                    seen.clear();
                    answer = mode;
                });
    }

    private void drive(Player bot) {
        bot.sendMessage("wg: welcome");
        home = new Location(bot.getWorld(), 0.5, Y, 0.5, 0, 0);
        for (int x = -12; x <= 12; x++) {
            for (int z = -12; z <= 12; z++) {
                home.getWorld().getBlockAt(x, Y - 1, z).setType(Material.STONE);
            }
        }
        players(bot);
        mobs(bot);
        endermen(bot);
        then(
                10,
                () -> {
                    say("done");
                    bot.sendMessage("wg: scenario done");
                });
        run();
    }

    private void players(Player bot) {
        for (String mode : new String[] {"accept", "cancel", "cancel-stop"}) {
            begin(
                    bot,
                    mode,
                    () -> {
                        bot.getInventory().setChestplate(new ItemStack(Material.ELYTRA));
                        // In the air, as a client that stands cannot start a glide; allowed to
                        // fly so that it is not kicked for floating.
                        bot.setAllowFlight(true);
                        bot.teleport(home.clone().add(0, 20, 0));
                        subject = bot;
                    });
            then(
                    5,
                    () -> {
                        seen.clear();
                        onGround(bot, false);
                        command(bot, FALL_FLYING, 0);
                    });
            // The client sends a cued packet when it gets to it, the first one late: wait for the
            // event itself, then let the ticks after it settle.
            thenHeard("glide true");
            then(10, () -> say("start " + mode + ": gliding=" + bot.isGliding()));
            then(1, () -> onGround(bot, true));
            then(
                    40,
                    () -> {
                        say("land " + mode + ": gliding=" + bot.isGliding() + " " + seen);
                        answer = "";
                    });
            then(
                    10,
                    () -> {
                        seen.clear();
                        bot.setGliding(false);
                        bot.setAllowFlight(false);
                        bot.teleport(home);
                        subject = null;
                    });
        }
        begin(bot, "", () -> subject = bot);
        then(5, () -> command(bot, SHIFT, 0));
        then(40, () -> command(bot, UNSHIFT, 0));
        then(40, () -> {});
        end("sneak", () -> "sneaking=" + bot.isSneaking());
        for (String mode : new String[] {"accept", "cancel"}) {
            AbstractHorse[] horse = new AbstractHorse[1];
            begin(
                    bot,
                    mode,
                    () -> {
                        horse[0] = spawn(AbstractHorse.class, EntityType.HORSE, home);
                        horse[0].setAdult();
                        horse[0].setTamed(true);
                        horse[0].getInventory().setItem(0, new ItemStack(Material.SADDLE));
                        horse[0].addPassenger(bot);
                        subject = horse[0];
                    });
            then(20, () -> command(bot, RIDING_JUMP, 45));
            then(40, () -> command(bot, RIDING_JUMP, 100));
            then(40, () -> {});
            end("horse " + mode, () -> "riding=" + (bot.getVehicle() instanceof AbstractHorse));
        }
    }

    private void mobs(Player bot) {
        Location beside = new Location(null, 0.5, Y, 3.5);
        for (String mode : new String[] {"accept", "cancel"}) {
            LivingEntity[] husk = new LivingEntity[1];
            begin(
                    bot,
                    mode,
                    () -> {
                        husk[0] = husk(beside);
                        subject = husk[0];
                    });
            then(
                    5,
                    () -> {
                        seen.clear();
                        husk[0].setSwimming(true);
                        say("swim " + mode + " set: swimming=" + husk[0].isSwimming());
                    });
            then(10, () -> {});
            end("swim " + mode, () -> "swimming=" + husk[0].isSwimming());

            begin(
                    bot,
                    mode,
                    () -> {
                        husk[0] = husk(beside);
                        subject = husk[0];
                    });
            then(
                    5,
                    () -> {
                        seen.clear();
                        husk[0].setGliding(true);
                    });
            then(10, () -> {});
            end("mob glide " + mode, () -> "gliding=" + husk[0].isGliding());

            Creeper[] creeper = new Creeper[1];
            begin(
                    bot,
                    mode,
                    () -> {
                        creeper[0] = spawn(Creeper.class, EntityType.CREEPER, at(beside));
                        creeper[0].setAI(false);
                        subject = creeper[0];
                        bot.getInventory()
                                .setItemInMainHand(new ItemStack(Material.FLINT_AND_STEEL));
                    });
            then(10, () -> bot.sendMessage("wg: click " + creeper[0].getEntityId()));
            then(60, () -> {});
            end("creeper " + mode, () -> "valid=" + creeper[0].isValid());
        }
        begin(bot, "", () -> subject = husk(beside));
        then(5, () -> ((LivingEntity) subject).setHealth(0));
        then(5, () -> {});
        end("death pose", () -> "dead");
        for (String mode : new String[] {"accept", "cancel", "edit"}) {
            PigZombie[] piglin = new PigZombie[1];
            begin(
                    bot,
                    mode,
                    () -> {
                        piglin[0] =
                                spawn(
                                        PigZombie.class,
                                        EntityType.ZOMBIFIED_PIGLIN,
                                        at(new Location(null, 0.5, Y, 8.5)));
                        subject = piglin[0];
                        bot.setNoDamageTicks(2000);
                    });
            then(10, () -> piglin[0].damage(1, bot));
            then(40, () -> {});
            end("anger " + mode, () -> "target=" + target(piglin[0]));
        }
    }

    private LivingEntity husk(Location at) {
        LivingEntity husk = (LivingEntity) home.getWorld().spawnEntity(at(at), EntityType.HUSK);
        husk.setAI(false);
        return husk;
    }

    private Location at(Location offset) {
        return new Location(home.getWorld(), offset.getX(), offset.getY(), offset.getZ());
    }

    private static String target(org.bukkit.entity.Mob mob) {
        return mob.getTarget() == null ? "none" : mob.getTarget().getType().toString();
    }

    private Location facing(double z, float yaw) {
        // Level eyes: an enderman's are about one block above a player's.
        double pitch = -Math.toDegrees(Math.atan2(2.55 - 1.62, z - 0.5));
        return new Location(home.getWorld(), 0.5, Y, 0.5, yaw, (float) pitch);
    }

    private void endermen(Player bot) {
        for (String mode : new String[] {"accept", "cancel", "make"}) {
            Enderman[] enderman = new Enderman[1];
            begin(
                    bot,
                    mode,
                    () -> {
                        bot.setNoDamageTicks(2000);
                        bot.teleport(facing(9.5, mode.equals("make") ? 180 : 0));
                        enderman[0] =
                                spawn(
                                        Enderman.class,
                                        EntityType.ENDERMAN,
                                        at(new Location(null, 0.5, Y, 9.5)));
                        subject = enderman[0];
                    });
            then(40, () -> {});
            end("stare " + mode, () -> "target=" + target(enderman[0]));
        }
        for (String mode : new String[] {"accept", "cancel"}) {
            Enderman[] enderman = new Enderman[1];
            Location[] from = new Location[1];
            begin(
                    bot,
                    mode,
                    () -> {
                        enderman[0] =
                                spawn(
                                        Enderman.class,
                                        EntityType.ENDERMAN,
                                        at(new Location(null, 6.5, Y, 6.5)));
                        enderman[0].setAI(false);
                        from[0] = enderman[0].getLocation();
                        subject = enderman[0];
                    });
            then(
                    10,
                    () -> {
                        seen.clear();
                        home.getWorld()
                                .spawnEntity(from[0].clone().add(0, 1.5, -3), EntityType.ARROW)
                                .setVelocity(new Vector(0, 0, 2));
                    });
            then(10, () -> {});
            end("shot " + mode, () -> "moved=" + (enderman[0].getLocation().distance(from[0]) > 2));
        }
        Enderman[] close = new Enderman[1];
        begin(
                bot,
                "cancel-escape",
                () -> {
                    bot.setNoDamageTicks(2000);
                    bot.teleport(facing(3.5, 0));
                    close[0] =
                            spawn(
                                    Enderman.class,
                                    EntityType.ENDERMAN,
                                    at(new Location(null, 0.5, Y, 3.5)));
                    subject = close[0];
                });
        then(40, () -> {});
        end("close stare", () -> "near=" + (close[0].getLocation().distance(home) < 6));
    }
}
