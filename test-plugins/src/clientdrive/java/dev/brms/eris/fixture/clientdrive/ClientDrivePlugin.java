// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.clientdrive;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerLocaleChangeEvent;
import org.bukkit.event.server.TabCompleteEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Logs {@code PlayerLocaleChangeEvent}, answers or cancels some completion requests before the game
 * sees them, and prints what {@code Server#selectEntities} returns.
 */
@SuppressWarnings("deprecation") // the legacy getLocale forms are what plugins call
public final class ClientDrivePlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("clientdrive: enabled");
    }

    @EventHandler
    public void onLocale(PlayerLocaleChangeEvent event) {
        log(
                "locale "
                        + event.getPlayer().getName()
                        + " new="
                        + event.getLocale()
                        + " parsed="
                        + event.locale()
                        + " player="
                        + event.getPlayer().getLocale()
                        + " primary="
                        + Bukkit.isPrimaryThread());
    }

    @EventHandler
    public void onAsync(AsyncTabCompleteEvent event) {
        String line = event.getBuffer();
        if (!line.startsWith("/cd ")) {
            return;
        }
        log(
                "async '"
                        + line
                        + "' async="
                        + event.isAsynchronous()
                        + " primary="
                        + Bukkit.isPrimaryThread()
                        + " command="
                        + event.isCommand()
                        + " location="
                        + event.getLocation()
                        + " sender="
                        + event.getSender().getName()
                        + " op="
                        + event.getSender().isOp()
                        + " permitted="
                        + event.getSender().hasPermission("clientdrive.nobody"));
        switch (line) {
            case "/cd answer " -> {
                event.completions(
                        List.of(
                                AsyncTabCompleteEvent.Completion.completion("beta"),
                                AsyncTabCompleteEvent.Completion.completion("10"),
                                AsyncTabCompleteEvent.Completion.completion("2"),
                                AsyncTabCompleteEvent.Completion.completion(
                                        "alpha",
                                        Component.text("a tooltip", NamedTextColor.GOLD))));
                event.setHandled(true);
            }
            case "/cd strings al" -> {
                event.setCompletions(List.of("alpha", "also", "alpha"));
                event.setHandled(true);
            }
            case "/cd empty " -> event.setHandled(true);
            case "/cd cancel " -> {
                event.setCompletions(List.of("never"));
                event.setCancelled(true);
            }
            case "/cd both " -> {
                event.setCompletions(List.of("never"));
                event.setCancelled(true);
                event.setHandled(true);
            }
            // Not marked handled: Paper counts an event with completions as handled.
            case "/cd later " -> event.setCompletions(List.of("implied"));
            default -> {}
        }
    }

    @EventHandler
    public void onSync(TabCompleteEvent event) {
        if (event.getBuffer().startsWith("/cd ")) {
            log("sync '" + event.getBuffer() + "' " + event.getCompletions());
        }
    }

    @Override
    public List<String> onTabComplete(
            CommandSender sender, Command command, String alias, String[] args) {
        return command.getName().equals("cd") ? List.of("from-completer") : List.of();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equals("sel")) {
            String selector = String.join(" ", Arrays.asList(args));
            String result;
            try {
                List<Entity> found = Bukkit.selectEntities(sender, selector);
                List<String> names = new ArrayList<>(found.size());
                for (Entity entity : found) {
                    names.add(entity.getType().name() + ":" + entity.getName());
                }
                // @e and @a give no order of their own.
                if (!selector.contains("sort=")) {
                    names.sort(String::compareTo);
                }
                result = names.toString();
            } catch (IllegalArgumentException e) {
                result = "IAE " + e.getMessage();
            }
            log("sel " + sender.getName() + " '" + selector + "' " + result);
        }
        return true;
    }

    private void log(String line) {
        getLogger().info("clientdrive: " + line);
    }
}
