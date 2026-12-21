// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.command;

import net.minecraft.commands.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.entity.CraftPlayer;

/**
 * The one static member of Paper's {@code VanillaCommandWrapper} that plugins reach: the Cloud
 * command framework (SkinsRestorer, and every plugin that shades it) finds this class by name and
 * calls {@code getListener(CommandSender)} to put a native command source in the context of a
 * command it runs, whenever it sees Brigadier on the class path.
 *
 * <p>Paper 1.21.1 ({@code javap} of the 1.21.1-133 server jar): {@code public static
 * CommandSourceStack getListener(CommandSender)}. It maps a player, a console, a command block, a
 * command minecart and a proxied sender. Here a player and the console map; any other sender throws
 * the {@link IllegalArgumentException} that Paper throws for a sender it cannot map. The class is
 * not a command (the Bukkit command map is Eris's own), so it has no other member.
 */
public final class VanillaCommandWrapper {

    private VanillaCommandWrapper() {}

    /**
     * The native command source of a sender.
     *
     * @throws IllegalArgumentException when the sender is neither a player nor the console
     */
    public static CommandSourceStack getListener(CommandSender sender) {
        if (sender instanceof CraftPlayer player) {
            return player.getHandle().createCommandSourceStack();
        }
        if (sender instanceof ConsoleCommandSender) {
            return ((CraftServer) Bukkit.getServer()).getServer().createCommandSourceStack();
        }
        throw new IllegalArgumentException("Cannot make " + sender + " a vanilla command listener");
    }
}
