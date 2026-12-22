// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.msgprobe;

import java.util.HexFormat;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerUnregisterChannelEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

/**
 * Fixture (ADR-037 D1): the plugin side of a proxy conversation. It listens on and sends on {@code
 * BungeeCord}, logs every message with its channel name and bytes, answers each one with the same
 * bytes reversed, and logs the register and unregister events. The test client plays the proxy.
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
