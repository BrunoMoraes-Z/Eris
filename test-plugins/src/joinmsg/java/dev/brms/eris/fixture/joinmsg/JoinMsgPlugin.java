// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.joinmsg;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-034 B): a player named {@code Custom} gets a custom join line and no quit line at
 * all; a player named {@code Plain} is listened to but left untouched, so the line each server
 * delivers on its own stays visible. Any other name is not touched either.
 */
public final class JoinMsgPlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getConsoleSender().sendMessage("joinmsg: enabled");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        String name = event.getPlayer().getName();
        if (name.equals("Custom")) {
            event.joinMessage(Component.text("CustomJoin " + name, NamedTextColor.GREEN));
        }
        getServer().getConsoleSender().sendMessage("joinmsg: join " + name);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        String name = event.getPlayer().getName();
        if (name.equals("Custom")) {
            event.quitMessage(null);
        }
        getServer().getConsoleSender().sendMessage("joinmsg: quit " + name);
    }
}
