// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.nettyspike;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-018, T0): on join, runs the access steps ProtocolLib 5.3.0 depends on from a
 * plugin loader that holds the NMS grant and reports each outcome as one chat line. This class
 * names no Minecraft type; everything that does is in {@link NettySpikeProbe}.
 */
public final class NettySpikePlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getConsoleSender().sendMessage(getName() + ": enabled");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        String report;
        try {
            report = NettySpikeProbe.report(player);
        } catch (Throwable t) {
            report = "error " + t.getClass().getName() + " | " + t.getMessage();
        }
        getServer().getConsoleSender().sendMessage(getName() + ": " + report);
        player.sendMessage("spike[" + getName() + "] " + report);
    }
}
