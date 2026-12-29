// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.msgprobe;

import java.util.HexFormat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerHideEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerShowEntityEvent;
import org.bukkit.event.player.PlayerUnregisterChannelEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

/**
 * Fixture (ADR-037 D1): the plugin side of a proxy conversation. It listens on and sends on {@code
 * BungeeCord}, logs every message with its channel name and bytes, answers each one with the same
 * bytes reversed, and logs the register and unregister events. The test client plays the proxy.
 * With a second client it also logs the hide and show events (ADR-071).
 */
public final class MsgProbePlugin extends JavaPlugin implements Listener, PluginMessageListener {

    @Override
    public void onEnable() {
        getServer().getMessenger().registerOutgoingPluginChannel(this, "BungeeCord");
        getServer().getMessenger().registerIncomingPluginChannel(this, "BungeeCord", this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getConsoleSender().sendMessage("msgprobe: enabled");
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        getServer()
                .getConsoleSender()
                .sendMessage(
                        "msgprobe: received "
                                + channel
                                + " from "
                                + player.getName()
                                + " "
                                + HexFormat.of().formatHex(message));
        byte[] reply = new byte[message.length];
        for (int i = 0; i < reply.length; i++) {
            reply[i] = message[message.length - 1 - i];
        }
        player.sendPluginMessage(this, "BungeeCord", reply);
    }

    /**
     * ADR-071 track A0: once {@code SeenBot} is in, the proxy's player hides it and shows it, each
     * twice, which is one event each.
     */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals("SeenBot")) {
            return;
        }
        getServer()
                .getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            Player viewer = getServer().getPlayerExact("ProxyBot");
                            Player seen = getServer().getPlayerExact("SeenBot");
                            viewer.hidePlayer(this, seen);
                            viewer.hidePlayer(this, seen);
                            viewer.showPlayer(this, seen);
                            viewer.showPlayer(this, seen);
                            getServer().getConsoleSender().sendMessage("msgprobe: visibility done");
                        },
                        10L);
    }

    @EventHandler
    public void onHide(PlayerHideEntityEvent event) {
        visibility("hide", event.getPlayer(), event.getEntity());
    }

    @EventHandler
    public void onShow(PlayerShowEntityEvent event) {
        visibility("show", event.getPlayer(), event.getEntity());
    }

    private void visibility(String what, Player viewer, Entity entity) {
        getServer()
                .getConsoleSender()
                .sendMessage(
                        "msgprobe: "
                                + what
                                + " "
                                + viewer.getName()
                                + " "
                                + entity.getName()
                                + " canSee="
                                + viewer.canSee((Player) entity)
                                // The wrappers a plugin holds, not others that are equal to them.
                                + " same="
                                + (viewer == getServer().getPlayerExact(viewer.getName()))
                                + "/"
                                + (entity == getServer().getPlayerExact(entity.getName())));
    }

    @EventHandler
    public void onRegister(PlayerRegisterChannelEvent event) {
        getServer()
                .getConsoleSender()
                .sendMessage(
                        "msgprobe: register "
                                + event.getPlayer().getName()
                                + " "
                                + event.getChannel());
    }

    @EventHandler
    public void onUnregister(PlayerUnregisterChannelEvent event) {
        getServer()
                .getConsoleSender()
                .sendMessage(
                        "msgprobe: unregister "
                                + event.getPlayer().getName()
                                + " "
                                + event.getChannel());
    }
}
