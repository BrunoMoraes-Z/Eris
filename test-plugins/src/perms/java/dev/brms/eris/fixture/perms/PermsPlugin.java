// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.perms;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.event.server.ServiceRegisterEvent;
import org.bukkit.event.server.ServiceUnregisterEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: declares permissions in {@code plugin.yml} and reports server-level events through the
 * console, so tests can assert that they fired and in which order.
 */
public final class PermsPlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    @EventHandler
    public void onPluginEnable(PluginEnableEvent event) {
        say("PluginEnableEvent " + event.getPlugin().getName());
    }

    @EventHandler
    public void onPluginDisable(PluginDisableEvent event) {
        say("PluginDisableEvent " + event.getPlugin().getName());
    }

    @EventHandler
    public void onServerLoad(ServerLoadEvent event) {
        say("ServerLoadEvent " + event.getType());
    }

    @EventHandler
    public void onServiceRegister(ServiceRegisterEvent event) {
        say("ServiceRegisterEvent " + event.getProvider().getService().getSimpleName());
    }

    @EventHandler
    public void onServiceUnregister(ServiceUnregisterEvent event) {
        say("ServiceUnregisterEvent " + event.getProvider().getService().getSimpleName());
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("perms: " + text);
    }
}
