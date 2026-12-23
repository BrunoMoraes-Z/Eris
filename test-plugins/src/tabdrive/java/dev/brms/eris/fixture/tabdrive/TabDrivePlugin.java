// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.tabdrive;

import java.util.List;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.TabCompleteEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Commands that complete their arguments in the ways a protocol client compares. */
public final class TabDrivePlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getCommand("tabcompleter")
                .setTabCompleter((sender, command, label, args) ->
                        List.of(
                                "beta-" + args.length,
                                "alpha-" + args.length,
                                "alpha-" + args.length));
        getCommand("tabexec").setExecutor(completingExecutor("exec"));
        getCommand("random").setExecutor(completingExecutor("shadowed"));
        getCommand("tabempty").setTabCompleter((sender, command, label, args) -> List.of());
        getCommand("tabsecret").setTabCompleter((sender, command, label, args) -> List.of("hush"));
        getCommand("tabevent").setTabCompleter((sender, command, label, args) -> List.of("keep"));
        getCommand("tabboom")
                .setTabCompleter((sender, command, label, args) -> {
                    throw new IllegalStateException("tabdrive: completer broke");
                });
        getLogger().info("tabdrive: enabled");
    }

    private static TabExecutor completingExecutor(String answer) {
        return new TabExecutor() {
            @Override
            public boolean onCommand(
                    CommandSender sender, Command command, String label, String[] args) {
                return true;
            }

            @Override
            public List<String> onTabComplete(
                    CommandSender sender, Command command, String label, String[] args) {
                return List.of(answer);
            }
        };
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equals("tabgrant") && sender instanceof Player player) {
            player.addAttachment(this, "tabdrive.secret", true);
            player.addAttachment(this, "essentials.essentials", true);
            player.addAttachment(this, "minecraft.command.random", true);
            player.updateCommands();
            player.sendMessage("tabdrive: granted");
        }
        return true;
    }

    @EventHandler
    public void onTabComplete(TabCompleteEvent event) {
        if (event.getBuffer().startsWith("/tabevent add ")) {
            List<String> completions = new java.util.ArrayList<>(event.getCompletions());
            completions.add("added");
            event.setCompletions(completions);
        } else if (event.getBuffer().startsWith("/tabevent cancel ")) {
            event.setCancelled(true);
        }
    }
}
