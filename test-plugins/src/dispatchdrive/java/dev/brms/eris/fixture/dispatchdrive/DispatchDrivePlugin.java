// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.dispatchdrive;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture for ADR-034: when the bot joins it runs {@code tp}, {@code give} and an unknown label
 * through {@code Bukkit#dispatchCommand} as the console, reports the three results, then reports
 * what the commands did to the player a few ticks later. Paper build 133 and Eris must print the
 * same lines.
 */
public final class DispatchDrivePlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("dispatch: " + text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player bot = event.getPlayer();
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            var console = Bukkit.getConsoleSender();
                            boolean tp =
                                    Bukkit.dispatchCommand(
                                            console, "tp " + bot.getName() + " 100 90 100");
                            boolean give =
                                    Bukkit.dispatchCommand(
                                            console,
                                            "give " + bot.getName() + " minecraft:diamond 3");
                            boolean unknown =
                                    Bukkit.dispatchCommand(console, "erisnosuchcommand 1 2");
                            // Paper's own handling of the line: case, repeated spaces, no slash.
                            boolean spaced =
                                    Bukkit.dispatchCommand(
                                            console,
                                            "  GIVE   "
                                                    + bot.getName()
                                                    + "  minecraft:diamond   1");
                            boolean slash =
                                    Bukkit.dispatchCommand(
                                            console,
                                            "/give " + bot.getName() + " minecraft:diamond 1");
                            String empty;
                            try {
                                empty = String.valueOf(Bukkit.dispatchCommand(console, ""));
                            } catch (RuntimeException e) {
                                empty = e.getClass().getSimpleName();
                            }
                            say("ran=" + tp + "/" + give + "/" + unknown);
                            say("shape spaced=" + spaced + " slash=" + slash + " empty=" + empty);
                            Bukkit.getScheduler()
                                    .runTaskLater(
                                            this,
                                            () -> {
                                                int diamonds = 0;
                                                for (var stack : bot.getInventory().getContents()) {
                                                    if (stack != null
                                                            && stack.getType()
                                                                    == Material.DIAMOND) {
                                                        diamonds += stack.getAmount();
                                                    }
                                                }
                                                var at = bot.getLocation();
                                                say(
                                                        "effect x="
                                                                + at.getBlockX()
                                                                + " z="
                                                                + at.getBlockZ()
                                                                + " diamonds="
                                                                + diamonds);
                                                bot.sendMessage("dispatch: done");
                                            },
                                            2L);
                        },
                        40L);
    }
}
