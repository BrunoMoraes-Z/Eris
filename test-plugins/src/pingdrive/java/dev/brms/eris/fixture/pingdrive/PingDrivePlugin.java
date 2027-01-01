// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.pingdrive;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerListPingEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Reports the server list ping and changes it as the host the client sent asks. */
@SuppressWarnings({"deprecation", "removal"}) // what plugins still call
public final class PingDrivePlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("pingdrive-enabled");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBukkitPing(ServerListPingEvent event) {
        getLogger().info("pingdrive-bukkit paper=" + (event instanceof PaperServerListPingEvent));
    }

    @EventHandler
    public void onPing(PaperServerListPingEvent event) {
        String host = event.getClient().getVirtualHost().getHostString();
        String mode = host.substring(0, host.indexOf('.'));
        report(mode, event);
        switch (mode) {
            case "vanish" -> vanish(event);
            case "edit" -> edit(event);
            case "hide" -> {
                event.setHidePlayers(true);
                log(mode, "hidden counts " + event.getNumPlayers() + " " + event.getMaxPlayers());
            }
            case "cancel" -> event.setCancelled(true);
            default -> {
                // Only reports.
            }
        }
    }

    private void report(String mode, PaperServerListPingEvent event) {
        log(
                mode,
                "async="
                        + event.isAsynchronous()
                        + " hostname='"
                        + event.getHostname()
                        + "'"
                        + " address="
                        + event.getAddress().getHostAddress()
                        + " virtual="
                        + event.getClient().getVirtualHost().getHostString()
                        + " protocol="
                        + event.getClient().getProtocolVersion()
                        + "/"
                        + event.getProtocolVersion()
                        + " version="
                        + event.getVersion().replace("Paper ", "")
                        + " motd='"
                        + event.getMotd()
                        + "'"
                        + " players="
                        + event.getNumPlayers()
                        + "/"
                        + event.getMaxPlayers()
                        + " sample="
                        + event.getListedPlayers().stream()
                                .map(PaperServerListPingEvent.ListedPlayerInfo::name)
                                .sorted()
                                .toList()
                        + " profiles="
                        + event.getPlayerSample().size()
                        + " hidden="
                        + event.shouldHidePlayers()
                        + " icon="
                        + (event.getServerIcon() != null)
                        + " serverIcon="
                        + (Bukkit.getServerIcon().getData() != null));
    }

    private void vanish(PaperServerListPingEvent event) {
        Iterator<Player> players = event.iterator();
        while (players.hasNext()) {
            Player player = players.next();
            if (player.getName().equals("ErisBot")) {
                players.remove();
                log("vanish", "removed " + player.getName());
            }
        }
        log("vanish", "left " + event.getNumPlayers());
    }

    private void edit(PaperServerListPingEvent event) {
        event.motd(Component.text("edited", NamedTextColor.RED));
        event.setMaxPlayers(77);
        event.setNumPlayers(5);
        event.setVersion("Custom");
        event.setProtocolVersion(1);
        event.getListedPlayers().clear();
        event.getListedPlayers()
                .add(new PaperServerListPingEvent.ListedPlayerInfo("Extra", new UUID(0, 7)));
        BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.RED);
        graphics.fillRect(0, 0, 64, 64);
        graphics.dispose();
        try {
            event.setServerIcon(Bukkit.loadServerIcon(image));
        } catch (Exception e) {
            log("edit", "icon failed " + e);
        }
        for (BufferedImage wrong :
                List.of(
                        new BufferedImage(32, 64, BufferedImage.TYPE_INT_ARGB),
                        new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB))) {
            try {
                Bukkit.loadServerIcon(wrong);
            } catch (Exception e) {
                log("edit", e.getClass().getSimpleName() + " " + e.getMessage());
            }
        }
    }

    private void log(String mode, String text) {
        getLogger().info("pingdrive-" + mode + " " + text);
    }
}
