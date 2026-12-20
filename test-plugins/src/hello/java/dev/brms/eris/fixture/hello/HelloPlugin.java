// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.hello;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: registers {@code /hello}, schedules a sync task for the next tick and welcomes players
 * on join. Everything observable goes through messages so tests can assert through the bridge.
 */
public final class HelloPlugin extends JavaPlugin implements Listener, CommandExecutor {

    @Override
    public void onEnable() {
        getCommand("hello").setExecutor(this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer()
                .getScheduler()
                .runTask(
                        this,
                        () ->
                                getServer()
                                        .getConsoleSender()
                                        .sendMessage("hello: scheduled task ran"));
        getServer().getConsoleSender().sendMessage("hello: enabled");
    }

    @Override
    public void onDisable() {
        getServer().getConsoleSender().sendMessage("hello: disabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        sender.sendMessage("Hello, " + sender.getName() + "!");
        return true;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        event.getPlayer().sendMessage("Welcome, " + event.getPlayer().getName() + "!");
    }

    /**
     * Only for the in-game tests, whose mock players are named {@code eris-*}: a moment after a
     * quit, ask from an async thread (which reads the binding's wrapper cache) whether the player
     * is still listed, and report it. Real players never match, so nothing else changes.
     */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (!event.getPlayer().getName().startsWith("eris-")) {
            return;
        }
        java.util.UUID id = event.getPlayer().getUniqueId();
        getServer()
                .getScheduler()
                .runTaskLaterAsynchronously(
                        this,
                        () ->
                                getServer()
                                        .getConsoleSender()
                                        .sendMessage(
                                                "hello: quit-check "
                                                        + id
                                                        + " listed="
                                                        + Bukkit.getOnlinePlayers().stream()
                                                                .anyMatch(
                                                                        p ->
                                                                                p.getUniqueId()
                                                                                        .equals(id))),
                        2);
    }
}
