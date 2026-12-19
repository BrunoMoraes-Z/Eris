// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.login;

import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture for the login events. It reports every event on the console and steers the outcome by the
 * player's name, so one script can drive every case on Paper and on Eris:
 *
 * <ul>
 *   <li>{@code Deny*}: refused at pre-login (KICK_OTHER);
 *   <li>{@code Slow*}: pre-login sleeps 300 ms first (the login must not block the server);
 *   <li>{@code Late*}: refused at login;
 *   <li>{@code Vip*}: login is allowed even when the game would refuse it;
 *   <li>{@code Stay*}: a kick is cancelled;
 *   <li>{@code Msg*}: a kick gets another reason and another leave message.
 * </ul>
 */
public final class LoginPlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    @EventHandler
    public void onPre(AsyncPlayerPreLoginEvent event) throws InterruptedException {
        String name = event.getName();
        say(
                "pre "
                        + name
                        + " main="
                        + Bukkit.isPrimaryThread()
                        + " result="
                        + event.getLoginResult()
                        + " addr="
                        + (event.getAddress() != null)
                        + " uuid="
                        + (event.getUniqueId() != null));
        if (name.startsWith("Slow")) {
            Thread.sleep(300);
        }
        if (name.startsWith("Deny")) {
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text("denied at pre-login"));
        }
    }

    @EventHandler
    public void onLogin(PlayerLoginEvent event) {
        Player player = event.getPlayer();
        say(
                "login "
                        + player.getName()
                        + " main="
                        + Bukkit.isPrimaryThread()
                        + " result="
                        + event.getResult()
                        + " online="
                        + Bukkit.getOnlinePlayers().size()
                        + " known="
                        + (Bukkit.getPlayer(player.getUniqueId()) != null));
        if (player.getName().startsWith("Late")) {
            event.disallow(PlayerLoginEvent.Result.KICK_OTHER, Component.text("late refusal"));
        } else if (player.getName().startsWith("Vip")
                && event.getResult() != PlayerLoginEvent.Result.ALLOWED) {
            event.allow();
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onKick(PlayerKickEvent event) {
        String name = event.getPlayer().getName();
        say(
                "kick "
                        + name
                        + " main="
                        + Bukkit.isPrimaryThread()
                        + " cause="
                        + event.getCause()
                        + " reason="
                        + plain(event.reason())
                        + " leave="
                        + plain(event.leaveMessage()));
        if (name.startsWith("Stay")) {
            event.setCancelled(true);
        } else if (name.startsWith("Msg")) {
            event.reason(Component.text("custom reason"));
            event.leaveMessage(Component.text("bye " + name));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        say("quit " + event.getPlayer().getName());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().toLowerCase(Locale.ROOT).equals("lpkick") && args.length == 1) {
            Player target = Bukkit.getPlayerExact(args[0]);
            say("lpkick " + args[0] + " found=" + (target != null));
            if (target != null) {
                target.kick(Component.text("plugin kick"));
            }
            return true;
        }
        return false;
    }

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("login: " + text);
    }
}
