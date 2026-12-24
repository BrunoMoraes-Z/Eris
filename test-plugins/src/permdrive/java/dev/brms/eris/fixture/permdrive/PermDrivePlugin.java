// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.permdrive;

import java.util.Arrays;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * {@code /permdrive report} tells the player the declared default and {@code hasPermission} of
 * every vanilla command permission; {@code deny} and {@code grant} add an attachment to the player;
 * {@code console <command>} runs a command as the console. Every command is open to everybody.
 */
public final class PermDrivePlugin extends JavaPlugin {

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player) || args.length == 0) {
            return false;
        }
        switch (args[0]) {
            case "report" -> report(player);
            case "deny", "grant" -> {
                player.addAttachment(this, args[1], args[0].equals("grant"));
                player.updateCommands();
                player.sendMessage("permdrive: " + args[0] + " " + args[1]);
            }
            case "console" -> {
                String line = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                boolean found = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line);
                player.sendMessage("permdrive: console " + line + " " + found);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private void report(Player player) {
        Bukkit.getPluginManager().getPermissions().stream()
                .map(Permission::getName)
                .filter(name ->
                        name.equals("minecraft.command") || name.startsWith("minecraft.command."))
                .sorted()
                // With slashes: Paper turns a dotted name in a chat string into a link.
                .forEach(name ->
                        player.sendMessage(
                                "permdrive: "
                                        + name.replace('.', '/')
                                        + " def="
                                        + Bukkit.getPluginManager().getPermission(name).getDefault()
                                        + " has="
                                        + player.hasPermission(name)));
        player.sendMessage("permdrive: report done");
    }
}
