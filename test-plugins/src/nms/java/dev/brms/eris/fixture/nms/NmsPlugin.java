// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.nms;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (N1): on join, casts the player to {@code CraftPlayer}, reads Minecraft state through
 * {@code getHandle()} and reports the outcome as one chat line to the player. The same code is
 * built into two jars, "NmsGranted" and "NmsUngranted"; the server admin grants only the first, so
 * tests see the grant working and the clear failure without it.
 *
 * <p>This class names no Minecraft or CraftBukkit type: it must load and enable for a plugin
 * without the grant. Everything that needs them is in {@link NmsProbe}, which fails to link there,
 * and the failure is reported, never thrown out of the listener.
 */
public final class NmsPlugin extends JavaPlugin implements Listener {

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
            report = NmsProbe.report(player);
        } catch (Throwable t) {
            report = "error " + t.getClass().getName() + " | " + causes(t);
        }
        player.sendMessage("nms[" + getName() + "] " + report);
    }

    private static String causes(Throwable t) {
        StringBuilder out = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            out.append(c.getMessage()).append(" | ");
        }
        return out.toString();
    }
}
