// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.blastdrive;

import com.destroystokyo.paper.event.entity.EntityKnockbackByEntityEvent;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.FireworkExplodeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

/**
 * Fixture (ADR-071 track B3): when {@code ErisBot} joins, the game explodes entities, knocks them
 * back and pushes them (console commands, clicks of the client), and the plugin records the events
 * and what is left. It calls no event.
 */
@SuppressWarnings("removal") // Bukkit's knockback events are deprecated; plugins still use them.
public final class BlastDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    private final Deque<Consumer<Runnable>> steps = new ArrayDeque<>();
    private final List<String> seen = new ArrayList<>();
    private org.bukkit.entity.Player player;
    private World world;
    private Consumer<ExplosionPrimeEvent> onPrime = event -> {};
    private Consumer<FireworkExplodeEvent> onFirework = event -> {};
    private Consumer<org.bukkit.event.entity.EntityKnockbackEvent> onKnock = event -> {};
    private Consumer<EntityKnockbackEvent> onPaperKnock = event -> {};
    private Consumer<PlayerVelocityEvent> onVelocity = event -> {};

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("blast: " + text);
    }

    private static String vector(Vector v) {
        return String.format(Locale.ROOT, "(%.3f,%.3f,%.3f)", v.getX(), v.getY(), v.getZ());
    }

    private static String name(Entity entity) {
        return entity == null ? "null" : entity.getType().name();
    }

    @EventHandler
    public void on(ExplosionPrimeEvent event) {
        String type = name(event.getEntity());
        // A cart's radius is random.
        seen.add(
                "prime "
                        + type
                        + (type.equals("TNT_MINECART") ? "" : " radius=" + event.getRadius())
                        + " fire="
                        + event.getFire());
        onPrime.accept(event);
    }

    @EventHandler
    public void on(FireworkExplodeEvent event) {
        seen.add("firework " + name(event.getEntity()));
        onFirework.accept(event);
    }

    @EventHandler
    public void on(org.bukkit.event.entity.EntityKnockbackEvent event) {
        seen.add(
                event.getClass().getSimpleName()
                        + " "
                        + name(event.getEntity())
                        + " cause="
                        + event.getCause()
                        + " by="
                        + (event instanceof org.bukkit.event.entity.EntityKnockbackByEntityEvent by
                                ? name(by.getSourceEntity())
                                : "null")
                        + " knockback="
                        + vector(event.getKnockback())
                        + " final="
                        + vector(event.getFinalKnockback()));
        onKnock.accept(event);
    }

    @EventHandler
    public void on(EntityKnockbackEvent event) {
        String hitBy =
                event instanceof EntityKnockbackByEntityEvent by
                        ? name(by.getHitBy())
                        : event instanceof EntityPushedByEntityAttackEvent push
                                ? name(push.getPushedBy())
                                : "null";
        seen.add(
                "paper "
                        + event.getClass().getSimpleName()
                        + " "
                        + name(event.getEntity())
                        + " cause="
                        + event.getCause()
                        + " by="
                        + hitBy
                        + " knockback="
                        + vector(event.getKnockback())
                        + " cancelled="
                        + event.isCancelled());
        onPaperKnock.accept(event);
    }

    @EventHandler
    public void on(PlayerVelocityEvent event) {
        seen.add("velocity " + event.getPlayer().getName() + " " + vector(event.getVelocity()));
        onVelocity.accept(event);
    }

    // ---- the drive ------------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        player = event.getPlayer();
        world = player.getWorld();
        player.sendMessage("wg: welcome");
        then(
                20,
                () -> {
                    for (int x = 290; x <= 350; x++) {
                        for (int z = 190; z <= 250; z++) {
                            world.getBlockAt(x, Y, z).setType(Material.OBSIDIAN);
                        }
                    }
                    player.teleport(new Location(world, 300.5, Y + 1, 220.5, -90f, 0f));
                    player.setOp(true);
                });
        // A walk, so that the server follows the client to where it was teleported.
        then(40, () -> player.sendMessage("wg: walk 301.5 220.5 blastdone"));
        then(20, () -> {});
        for (String command :
                new String[] {
                    "gamerule logAdminCommands false",
                    "gamerule doMobSpawning false",
                    "gamerule mobGriefing false",
                    "gamerule randomTickSpeed 0",
                    "gamemode creative ErisBot",
                    "weather clear"
                }) {
            console(command);
        }
        explosions();
        fireworks();
        knockbacks();
        explosionPush();
        players();
        then(1, () -> player.sendMessage("wg: scenario done"));
        later(40, this::run);
    }

    private void reset() {
        console("kill @e[type=!player]");
        then(
                10,
                () -> {
                    seen.clear();
                    onPrime = event -> {};
                    onFirework = event -> {};
                    onKnock = event -> {};
                    onPaperKnock = event -> {};
                    onVelocity = event -> {};
                });
    }

    private long left(String type) {
        return world.getEntities().stream().filter(e -> e.getType().name().equals(type)).count();
    }

    /** One explosion of the game, allowed, refused or with its radius edited to zero. */
    private void explosion(String label, String type, String... commands) {
        for (String act : new String[] {"allowed", "refused", "edited"}) {
            reset();
            then(
                    1,
                    () ->
                            onPrime =
                                    event -> {
                                        if (act.equals("refused")) {
                                            event.setCancelled(true);
                                        } else if (act.equals("edited")) {
                                            event.setRadius(0f);
                                        }
                                    });
            for (String command : commands) {
                console(command);
            }
            then(40, () -> {});
            then(
                    1,
                    () ->
                            say(
                                    label
                                            + " "
                                            + act
                                            + ": left="
                                            + left(type)
                                            + " events="
                                            + prime(type, act)));
        }
    }

    /** A refused creeper keeps swelling and is asked again, how often is a matter of timing. */
    private List<String> prime(String type, String act) {
        java.util.stream.Stream<String> own =
                seen.stream().filter(s -> s.startsWith("prime " + type + " "));
        return act.equals("refused") ? own.distinct().toList() : own.toList();
    }

    private void explosions() {
        explosion(
                "creeper",
                "CREEPER",
                "summon creeper 320.5 209 200.5 {NoAI:1b,ignited:1b,Fuse:2s,ExplosionRadius:1b}");
        explosion("tnt", "TNT", "summon tnt 320.5 209 200.5 {fuse:5}");
        explosion(
                "crystal",
                "END_CRYSTAL",
                "summon end_crystal 320.5 209 200.5 {Tags:[\"b\"]}",
                "damage @e[tag=b,limit=1] 1 minecraft:generic");
        explosion("cart", "TNT_MINECART", "summon tnt_minecart 320.5 222 200.5");
        explosion("wither", "WITHER", "summon wither 320.5 215 200.5 {NoAI:0b,Invul:3}");
    }

    private void fireworks() {
        String rocket =
                "summon firework_rocket 320.5 212 200.5 {LifeTime:10,FireworksItem:{id:"
                        + "\"minecraft:firework_rocket\",count:1,components:{\"minecraft:fireworks\":"
                        + "{explosions:[{shape:\"small_ball\"}]}}}}";
        for (String act : new String[] {"allowed", "refused"}) {
            reset();
            then(1, () -> onFirework = event -> event.setCancelled(act.equals("refused")));
            console(rocket);
            then(30, () -> {});
            then(
                    1,
                    () ->
                            say(
                                    "firework "
                                            + act
                                            + ": left="
                                            + left("FIREWORK_ROCKET")
                                            + " asked="
                                            + (seen.size() > 1 ? "again" : seen)));
        }
    }

    private Entity tagged(String tag) {
        return world.getEntities().stream()
                .filter(e -> e.getScoreboardTags().contains(tag))
                .findFirst()
                .orElse(null);
    }

    private void cow() {
        console("summon cow 320.5 209 200.5 {NoAI:1b,Tags:[\"c\"]}");
        console("summon zombie 318.5 209 200.5 {NoAI:1b,Tags:[\"z\"],ArmorItems:[{},{},{},{}]}");
    }

    private void knockbacks() {
        for (String act : new String[] {"allowed", "refused", "restored", "edited"}) {
            reset();
            cow();
            then(
                    5,
                    () -> {
                        seen.clear();
                        onKnock =
                                event -> {
                                    if (act.equals("refused") || act.equals("restored")) {
                                        event.setCancelled(true);
                                    } else if (act.equals("edited")) {
                                        event.setFinalKnockback(new Vector(0, 0.5, 0));
                                    }
                                };
                        if (act.equals("restored")) {
                            onPaperKnock = event -> event.setCancelled(false);
                        }
                    });
            console("damage @e[tag=c,limit=1] 1 minecraft:mob_attack by @e[tag=z,limit=1]");
            then(1, () -> say("knockback " + act + ": events=" + seen));
        }
    }

    private void explosionPush() {
        for (String act : new String[] {"allowed", "refused"}) {
            reset();
            cow();
            then(
                    5,
                    () -> {
                        seen.clear();
                        onKnock = event -> event.setCancelled(act.equals("refused"));
                    });
            console("summon tnt 320.5 209 202.5 {fuse:2}");
            then(
                    10,
                    () ->
                            say(
                                    "blastpush "
                                            + act
                                            + ": events="
                                            + seen.stream()
                                                    .filter(s -> s.contains(" COW "))
                                                    .toList()));
        }
    }

    private void players() {
        reset();
        console("gamemode survival ErisBot");
        console("attribute ErisBot minecraft:generic.attack_knockback base set 1");
        // A player hurt by a mob: knocked back, then the velocity is sent.
        for (String act : new String[] {"allowed", "refused"}) {
            reset();
            console("effect clear ErisBot");
            console("summon zombie 298.5 209 220.5 {NoAI:1b,Tags:[\"z\"]}");
            then(
                    70,
                    () -> {
                        seen.clear();
                        onVelocity = event -> event.setCancelled(act.equals("refused"));
                    });
            console("damage ErisBot 1 minecraft:mob_attack by @e[tag=z,limit=1]");
            then(10, () -> {});
            then(
                    1,
                    () -> {
                        List<String> knock =
                                seen.stream().filter(s -> !s.startsWith("velocity")).toList();
                        long velocity = seen.size() - knock.size();
                        say(
                                "player "
                                        + act
                                        + ": asked="
                                        + (velocity > 1 ? "again" : String.valueOf(velocity))
                                        + " first="
                                        + seen.stream()
                                                .filter(s -> s.startsWith("velocity"))
                                                .findFirst()
                                                .orElse("none")
                                        + " events="
                                        + knock);
                        onVelocity = event -> {};
                    });
            then(10, () -> player.teleport(new Location(world, 300.5, Y + 1, 220.5, -90f, 0f)));
        }
        // The client hits a boat and a cow.
        for (String target : new String[] {"boat", "cow"}) {
            reset();
            console("summon " + target + " 302.5 209 220.5 {NoAI:1b,Tags:[\"t\"]}");
            then(
                    20,
                    () -> {
                        seen.clear();
                        player.sendMessage("wg: attack " + tagged("t").getEntityId() + " 1");
                    });
            then(20, () -> say("attack " + target + ": events=" + seen));
        }
        reset();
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
            }
            later(ticksAfter, next);
        });
    }

    private void console(String command) {
        // Dispatched here, not through the client: the steps count ticks, so the command
        // must run in its own tick on both servers.
        then(5, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command));
    }
}
