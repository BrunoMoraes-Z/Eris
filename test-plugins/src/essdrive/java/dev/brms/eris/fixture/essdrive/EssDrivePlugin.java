// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.essdrive;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (M3): when {@code ErisBot} joins it runs the EssentialsX commands of the M3 acceptance
 * list as that player (an operator) and reports, after each, what the commands did to the player
 * and the world as a console line {@code drive: ...}. A command that fails to run, or leaves the
 * player somewhere else than on Paper, shows up as a difference in the line. Only the first command
 * of a step depends on the previous one through the player's place, which is deterministic: the
 * world seed is fixed by the harness. Nothing printed depends on a UUID, a time or a hash code.
 */
public final class EssDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final long GAP = 20L;

    private Player bot;
    private long clock;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getCommand("essprobe").setExecutor(new EssProbe());
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("drive: " + text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        bot = event.getPlayer();
        bot.sendMessage("drive: welcome");
        clock = 20L;
        at(() -> {
            bot.setOp(true);
            say("ready op=" + bot.isOp() + " " + state());
        });
        command("sethome", "sethome base");
        command("tppos", () -> "tppos 120 " + (top(120, 120) + 2) + " 120");
        command("home", "home base");
        command("tppos far", () -> "tppos -90 " + (top(-90, 70) + 2) + " 70");
        command("back", "back");
        command("tppos to spawn site", () -> "tppos 60 " + (top(60, -60) + 2) + " -60");
        command("setspawn", "setspawn");
        command("tppos away", () -> "tppos -30 " + (top(-30, 30) + 2) + " 30");
        command("spawn", "spawn");
        at(() -> {
            bot.setHealth(5);
            bot.setFoodLevel(3);
            bot.setFireTicks(100);
        });
        command("heal", "heal");
        at(() -> bot.setFoodLevel(2));
        command("feed", "feed");
        command("fly", "fly");
        command("fly off", "fly");
        command("gamemode creative", "gamemode creative");
        command("gamemode survival", "gamemode survival");
        command("time", "time 12000");
        command("weather storm", "weather storm");
        command("weather sun", "weather sun");
        command("kit", "kit tools");
        command("msg", "msg ErisBot hi there");
        command("tp coordinates", () -> "tp 40 " + (top(40, 40) + 2) + " 40");
        command("home again", "home base");
        at(() -> bot.sendMessage("drive: scenario done"));
        say("scheduled until tick " + clock);
    }

    private int top(int x, int z) {
        return bot.getWorld().getHighestBlockYAt(x, z);
    }

    private void at(Runnable action) {
        Bukkit.getScheduler().runTaskLater(this, action, clock);
        clock += GAP;
    }

    private void command(String label, String line) {
        command(label, () -> line);
    }

    private void command(String label, Supplier<String> line) {
        long start = clock;
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            String text = line.get();
                            boolean ok;
                            try {
                                ok = Bukkit.dispatchCommand(bot, text);
                            } catch (Throwable t) {
                                ok = false;
                                say(label + " threw " + t.getClass().getSimpleName());
                            }
                            boolean ran = ok;
                            Bukkit.getScheduler()
                                    .runTaskLater(
                                            this,
                                            () -> say(label + " ran=" + ran + " " + state()),
                                            GAP / 2);
                        },
                        start);
        clock += GAP + GAP / 2;
    }

    private String state() {
        Location where = bot.getLocation();
        List<String> items = new ArrayList<>();
        for (ItemStack stack : bot.getInventory().getContents()) {
            if (stack != null && !stack.getType().isAir()) {
                items.add(stack.getType() + "x" + stack.getAmount());
            }
        }
        Collections.sort(items);
        return "at="
                + where.getBlockX()
                + ","
                + where.getBlockY()
                + ","
                + where.getBlockZ()
                + " mode="
                + bot.getGameMode()
                + " hp="
                + bot.getHealth()
                + " food="
                + bot.getFoodLevel()
                + " fire="
                + (bot.getFireTicks() > 0)
                + " fly="
                + bot.getAllowFlight()
                + " day="
                + (bot.getWorld().getTime() / 1000)
                + " storm="
                + bot.getWorld().hasStorm()
                + " spawn="
                + bot.getWorld().getSpawnLocation().getBlockX()
                + ","
                + bot.getWorld().getSpawnLocation().getBlockZ()
                + " items="
                + items;
    }
}
