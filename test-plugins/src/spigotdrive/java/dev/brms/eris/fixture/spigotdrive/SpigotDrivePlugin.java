// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.spigotdrive;

import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.spigotmc.CustomTimingsHandler;
import org.spigotmc.event.player.PlayerSpawnLocationEvent;

/**
 * Fixture: calls the {@code spigot()} members and the {@code org.spigotmc} classes once {@code
 * ErisBot} has joined, and reports what they answer.
 */
@SuppressWarnings({"deprecation", "removal"})
public final class SpigotDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("sg: " + text);
    }

    @EventHandler
    public void on(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.getName().equals(BOT)) {
            Bukkit.getScheduler().runTaskLater(this, () -> drive(player), 20);
        }
    }

    private void drive(Player player) {
        Bukkit.spigot().broadcast(new TextComponent("sg: broadcast one"));
        Bukkit.spigot()
                .broadcast(
                        new BaseComponent[] {
                            new TextComponent("sg: broadcast "), new TextComponent("two")
                        });

        say("hidden=" + player.spigot().getHiddenPlayers().size());
        say("hidden read only=" + outcome(() -> player.spigot().getHiddenPlayers().clear()));

        World world = player.getWorld();
        // High above the ground, so the real strike sets nothing on fire and hurts nobody.
        Location at = player.getLocation().add(0, 60, 0);
        for (boolean silent : new boolean[] {true, false}) {
            report("strike " + silent, world.spigot().strikeLightning(at, silent));
            report("effect " + silent, world.spigot().strikeLightningEffect(at, silent));
        }

        say(
                "timings="
                        + outcome(() -> {
                            CustomTimingsHandler handler = new CustomTimingsHandler("sg");
                            handler.startTiming();
                            handler.stopTiming();
                        }));
        say("spawn location event=" + PlayerSpawnLocationEvent.class.getName());
        player.sendMessage("sg: done");
        say("done");
    }

    private void report(String label, LightningStrike bolt) {
        say(
                label
                        + ": effect="
                        + bolt.isEffect()
                        + " silent="
                        + bolt.spigot().isSilent()
                        + " message="
                        + outcome(() -> bolt.spigot().sendMessage(new TextComponent("x"))));
    }

    private static String outcome(Runnable call) {
        try {
            call.run();
            return "ok";
        } catch (RuntimeException failed) {
            return failed.getClass().getSimpleName();
        }
    }
}
