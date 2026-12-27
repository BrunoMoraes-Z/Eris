// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.cmddrive;

import net.kyori.adventure.text.Component;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.RemoteConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.RemoteServerCommandEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Cancels and rewrites what a player types, the console, RCON and command blocks send (ADR-067),
 * and says to that player what it saw, so the protocol client can compare it between Paper and
 * Eris. The text of a command is test data here; a real plugin must not repeat it.
 */
public final class CmdDrivePlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("cmddrive: enabled");
    }

    @EventHandler(priority = EventPriority.LOW)
    public void rewrite(PlayerCommandPreprocessEvent event) {
        String message = event.getMessage();
        if (message.startsWith("/cmdrewrite ")) {
            event.setMessage("/cmdecho rewritten " + message.substring("/cmdrewrite ".length()));
        } else if (message.equals("/cmdnoslash")) {
            event.setMessage("xcmdecho noslash");
        } else if (message.startsWith("/cmdtomsg ")) {
            event.setMessage("/msg ErisBot " + message.substring("/cmdtomsg ".length()));
        } else if (message.equals("/cmdcancel") || message.contains("blockme")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void report(PlayerCommandPreprocessEvent event) {
        event.getPlayer()
                .sendMessage("cmd-saw cancelled=" + event.isCancelled() + " " + event.getMessage());
    }

    @EventHandler(priority = EventPriority.LOW)
    public void server(ServerCommandEvent event) {
        decide(event);
    }

    /** RCON has its own handler list: a ServerCommandEvent listener never sees it. */
    @EventHandler(priority = EventPriority.LOW)
    public void remote(RemoteServerCommandEvent event) {
        decide(event);
    }

    private void decide(ServerCommandEvent event) {
        String command = event.getCommand();
        String before = command;
        if (command.startsWith("cmdrewrite ")) {
            event.setCommand("cmdecho rewritten " + command.substring("cmdrewrite ".length()));
        } else if (command.equals("cmdcancel") || command.contains("blockme")) {
            event.setCancelled(true);
        }
        getLogger()
                .info(
                        "cmd-server "
                                + event.getEventName()
                                + " sender="
                                + kind(event.getSender())
                                + " name="
                                + event.getSender().getName()
                                + " cancelled="
                                + event.isCancelled()
                                + " "
                                + before);
    }

    private static String kind(CommandSender sender) {
        if (sender instanceof ConsoleCommandSender) {
            return "console";
        }
        if (sender instanceof RemoteConsoleCommandSender) {
            return "rcon";
        }
        return sender instanceof BlockCommandSender ? "block" : "other";
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equals("cmdchat") && sender instanceof Player player) {
            player.chat("/cmdrewrite viachat");
            player.chat("/cmdcancel");
            player.chat("//cmdslash");
            return true;
        }
        if (!(sender instanceof Player)) {
            getLogger().info("cmd-ran-server " + command.getName() + " " + String.join(" ", args));
        }
        if (args.length == 1 && args[0].equals("translate")) {
            sender.sendMessage(Component.translatable("commands.op.failed"));
            return true;
        }
        sender.sendMessage("cmd-ran " + command.getName() + " " + String.join(" ", args));
        return true;
    }
}
