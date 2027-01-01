// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.momentdrive;

import com.destroystokyo.paper.event.player.PlayerAttackEntityCooldownResetEvent;
import com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent;
import com.destroystokyo.paper.event.player.PlayerSetSpawnEvent;
import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent;
import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import io.papermc.paper.event.player.PlayerBedFailEnterEvent;
import io.papermc.paper.event.player.PlayerDeepSleepEvent;
import io.papermc.paper.event.player.PlayerStopUsingItemEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRecipeDiscoverEvent;
import org.bukkit.event.player.PlayerSpawnChangeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 track B5): when {@code ErisBot} joins, it sets spawn points, sleeps, attacks,
 * shoots and spectates, and the plugin records the events and what they left. The last row comes
 * from the connection the client closes itself.
 */
@SuppressWarnings({"deprecation", "removal"}) // PlayerSpawnChangeEvent
public final class MomentDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    private final List<String> seen = new ArrayList<>();
    private final Deque<Runnable> steps = new ArrayDeque<>();
    private final Deque<Integer> waits = new ArrayDeque<>();

    private String answer = "";

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return true;
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("moment: " + text);
    }

    private static String block(Location at) {
        return at == null ? "none" : at.getBlockX() + "," + at.getBlockY() + "," + at.getBlockZ();
    }

    private static String plain(Component text) {
        return text == null ? "none" : PlainTextComponentSerializer.plainText().serialize(text);
    }

    @EventHandler
    public void on(PlayerSpawnChangeEvent event) {
        seen.add(
                "change "
                        + event.getCause()
                        + " "
                        + block(event.getNewSpawn())
                        + " forced="
                        + event.isForced());
        if (answer.equals("spawn-edit")) {
            event.setNewSpawn(event.getNewSpawn().clone().add(0, 0, 1));
        }
    }

    @EventHandler
    public void on(PlayerSetSpawnEvent event) {
        seen.add(
                "set "
                        + event.getCause()
                        + " "
                        + block(event.getLocation())
                        + " notify="
                        + event.willNotifyPlayer());
        if (answer.equals("spawn-cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerBedFailEnterEvent event) {
        seen.add(
                "bedfail "
                        + event.getFailReason()
                        + " explode="
                        + event.getWillExplode()
                        + " message="
                        + (event.getMessage() != null));
        if (answer.equals("bed-cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerDeepSleepEvent event) {
        seen.add("deepsleep");
        if (answer.equals("sleep-cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PrePlayerAttackEntityEvent event) {
        seen.add("attack " + event.getAttacked().getType() + " will=" + event.willAttack());
        if (answer.equals("attack-cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerAttackEntityCooldownResetEvent event) {
        seen.add("cooldown " + event.getAttackedEntity().getType());
        if (answer.equals("cooldown-cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerStopUsingItemEvent event) {
        seen.add(
                "stopusing "
                        + event.getItem().getType()
                        + " long="
                        + (event.getTicksHeldFor() >= 10));
    }

    @EventHandler
    public void on(PlayerStartSpectatingEntityEvent event) {
        seen.add(
                "start "
                        + event.getCurrentSpectatorTarget().getType()
                        + ">"
                        + event.getNewSpectatorTarget().getType());
        if (answer.equals("spectate-cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerStopSpectatingEntityEvent event) {
        seen.add("stop " + event.getSpectatorTarget().getType());
        if (answer.equals("spectate-cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerRecipeDiscoverEvent event) {
        if (!event.getRecipe().getKey().equals("crafting_table")) {
            return;
        }
        seen.add("recipe " + event.getRecipe());
        if (answer.equals("recipe-cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerConnectionCloseEvent event) {
        say("closed " + event.getPlayerName() + " async=" + event.isAsynchronous());
    }

    private void then(int ticks, Runnable step) {
        waits.add(ticks);
        steps.add(step);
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
                            step.run();
                            run();
                        },
                        waits.poll());
    }

    private void command(String line) {
        Bukkit.dispatchCommand(getServer().getConsoleSender(), line);
    }

    private void start(String mode) {
        seen.clear();
        answer = mode;
    }

    private void report(String label, String extra) {
        say(label + ": " + seen + extra);
        answer = "";
    }

    /** One {@code /spawnpoint} with the point at {@code dx} from home. */
    private void spawn(Player player, Location home, String label, String mode, int dx) {
        then(
                10,
                () -> {
                    start(mode);
                    command(
                            "spawnpoint "
                                    + BOT
                                    + " "
                                    + (home.getBlockX() + dx)
                                    + " "
                                    + home.getBlockY()
                                    + " "
                                    + home.getBlockZ());
                });
        then(5, () -> report(label, " point=" + block(player.getBedSpawnLocation())));
    }

    private void bed(
            Player player, Location home, String label, String mode, String time, int ticks) {
        int x = home.getBlockX() + 1;
        int y = home.getBlockY();
        int z = home.getBlockZ();
        then(
                10,
                () -> {
                    command("time set " + time);
                    command(
                            "setblock "
                                    + (x + 1)
                                    + " "
                                    + y
                                    + " "
                                    + z
                                    + " minecraft:red_bed[facing=east,part=head]");
                    command(
                            "setblock "
                                    + x
                                    + " "
                                    + y
                                    + " "
                                    + z
                                    + " minecraft:red_bed[facing=east,part=foot]");
                    player.teleport(home);
                });
        then(
                10,
                () -> {
                    start(mode);
                    player.sendMessage("wg: use " + x + " " + y + " " + z + " 1");
                });
        then(
                ticks,
                () -> {
                    report(label, " sleeping=" + player.isSleeping());
                    command("time set day");
                });
    }

    private void attack(Player player, Location home, String label, String mode) {
        Location spot = home.clone().add(0, 0, 2);
        then(
                10,
                () -> {
                    command("kill @e[type=cow]");
                    command(
                            "summon minecraft:cow "
                                    + spot.getX()
                                    + " "
                                    + spot.getY()
                                    + " "
                                    + spot.getZ()
                                    + " {NoAI:1b,Silent:1b,Tags:[\"moment\"]}");
                    player.teleport(home);
                });
        then(
                20,
                () -> {
                    start(mode);
                    for (Entity entity : player.getWorld().getEntities()) {
                        if (entity.getScoreboardTags().contains("moment")) {
                            player.sendMessage("wg: attack " + entity.getEntityId() + " 1");
                        }
                    }
                });
        then(
                20,
                () -> {
                    String health = "";
                    for (Entity entity : player.getWorld().getEntities()) {
                        if (entity.getScoreboardTags().contains("moment")
                                && entity instanceof LivingEntity living) {
                            health = " hurt=" + (living.getHealth() < 10);
                        }
                    }
                    report(label, health);
                    command("kill @e[type=cow]");
                });
    }

    private void spectate(Player player, String label, String mode, String line) {
        then(
                10,
                () -> {
                    start(mode);
                    command(line);
                });
        then(5, () -> report(label, ""));
    }

    private void script(Player player) {
        Location home = new Location(player.getWorld(), 8.5, Y + 1, 8.5);
        then(
                5,
                () -> {
                    command("gamerule doMobSpawning false");
                    player.setGameMode(GameMode.CREATIVE);
                    player.teleport(home);
                });
        // The server moves the player's chunks, and so ticks them, only on a movement packet.
        then(5, () -> player.sendMessage("wg: walk 8.5 8.6 momentwalked"));
        then(
                60,
                () -> {
                    command("fill 0 208 0 16 208 16 minecraft:stone");
                    command("fill 0 209 0 16 212 16 minecraft:air");
                    player.setGameMode(GameMode.SURVIVAL);
                    player.teleport(home);
                });
        spawn(player, home, "spawn command", "", 3);
        spawn(player, home, "spawn cancel", "spawn-cancel", 4);
        spawn(player, home, "spawn edit", "spawn-edit", 5);
        then(
                10,
                () -> {
                    start("");
                    player.setBedSpawnLocation(home.clone().add(6, 0, 0), true);
                });
        then(5, () -> report("spawn plugin", " point=" + block(player.getBedSpawnLocation())));
        bed(player, home, "bed day", "", "day", 20);
        bed(player, home, "bed day cancel", "bed-cancel", "day", 20);
        bed(player, home, "bed night", "", "midnight", 60);
        then(10, () -> start(""));
        bed(player, home, "bed deep refused", "sleep-cancel", "midnight", 130);
        attack(player, home, "attack", "");
        attack(player, home, "attack cancel", "attack-cancel");
        attack(player, home, "attack cooldown cancel", "cooldown-cancel");
        then(
                10,
                () -> {
                    player.teleport(home);
                    player.getInventory().clear();
                    player.getInventory().setItemInMainHand(new ItemStack(Material.BOW));
                    player.getInventory().setItem(9, new ItemStack(Material.ARROW, 8));
                });
        then(
                10,
                () -> {
                    start("");
                    player.sendMessage("wg: shoot 0 -30");
                });
        then(60, () -> report("shoot", ""));
        then(
                10,
                () -> {
                    command("recipe take " + BOT + " minecraft:crafting_table");
                });
        then(
                10,
                () -> {
                    start("recipe-cancel");
                    command("recipe give " + BOT + " minecraft:crafting_table");
                });
        then(5, () -> report("recipe cancel", ""));
        then(
                10,
                () -> {
                    start("");
                    command("recipe give " + BOT + " minecraft:crafting_table");
                });
        then(5, () -> report("recipe", ""));
        then(
                10,
                () -> {
                    command(
                            "summon minecraft:armor_stand 10.5 209 10.5"
                                    + " {NoGravity:1b,Tags:[\"watched\"]}");
                    command("gamemode spectator " + BOT);
                });
        String watch = "spectate @e[tag=watched,limit=1] " + BOT;
        String stop = "execute as " + BOT + " run spectate";
        spectate(player, "spectate cancel", "spectate-cancel", watch);
        spectate(player, "spectate start", "", watch);
        spectate(player, "spectate stop cancel", "spectate-cancel", stop);
        spectate(player, "spectate stop", "", stop);
        then(
                10,
                () -> {
                    say("done");
                    player.sendMessage("wg: scenario done");
                });
        run();
    }

    @EventHandler
    public void on(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!player.getName().equals(BOT)) {
            return;
        }
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            player.sendMessage("wg: welcome");
                            script(player);
                        },
                        40);
    }
}
