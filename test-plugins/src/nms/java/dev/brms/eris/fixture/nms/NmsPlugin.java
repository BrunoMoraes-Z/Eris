// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.nms;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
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

    // The LuckPerms flow (players named Lp*): data is loaded off the main thread at pre-login, the
    // permissible is injected at login and must still be on the same Player object at join.
    private final Map<UUID, String> loaded = new ConcurrentHashMap<>();
    private final Map<UUID, Player> seenAtLogin = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getConsoleSender().sendMessage(getName() + ": enabled");
    }

    @EventHandler
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getName().startsWith("Lp")) {
            loaded.put(event.getUniqueId(), "data@" + Thread.currentThread().getName());
        }
    }

    @EventHandler
    public void onLogin(PlayerLoginEvent event) {
        Player player = event.getPlayer();
        if (!player.getName().startsWith("Lp")) {
            return;
        }
        seenAtLogin.put(player.getUniqueId(), player);
        String result;
        try {
            result = NmsProbe.injectLuckPermsStyle(player, loaded.get(player.getUniqueId()));
        } catch (Throwable t) {
            result = "error " + t.getClass().getSimpleName();
        }
        getServer()
                .getConsoleSender()
                .sendMessage(
                        getName()
                                + ": lp-login "
                                + player.getName()
                                + " data="
                                + (loaded.get(player.getUniqueId()) != null)
                                + " "
                                + result);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.getName().equals("MachineOwner")) {
            // After the join is complete and the chunks around the spawn are loaded.
            getServer().getScheduler().runTaskLater(this, () -> MachineProbe.run(player), 60L);
        }
        if (player.getName().equals("SenderOwner")) {
            getServer()
                    .getScheduler()
                    .runTaskLater(this, () -> MachineSenderProbe.start(this, player), 60L);
        }
        // The permission probe below replaces the permissible: a GameTest that needs the server's
        // own permissions joins under this name.
        if (player.getName().startsWith("Guest")) {
            return;
        }
        // Read before the probe below, which replaces the permissible once more.
        String lp =
                player.getName().startsWith("Lp")
                        ? " lp-join same="
                                + (seenAtLogin.get(player.getUniqueId()) == player)
                                + " perm="
                                + player.hasPermission("lp.fromdb")
                        : "";
        String report;
        try {
            report = NmsProbe.report(player);
        } catch (Throwable t) {
            report = "error " + t.getClass().getName() + " | " + causes(t);
        }
        report += lp;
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
