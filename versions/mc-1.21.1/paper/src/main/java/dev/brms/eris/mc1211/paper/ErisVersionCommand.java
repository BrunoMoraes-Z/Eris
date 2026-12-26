// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.defaults.VersionCommand;

/**
 * Bukkit's {@code /version} with the server version answered on the calling thread. Paper's {@code
 * VersionCommand#sendVersion} starts a thread for the update lookup and sends the reply from it,
 * but sending to a sender is a main-thread call of the bridge (a command block would be changed off
 * thread, an RCON reply would be lost) and Eris has nothing to look up. {@code /version <plugin>}
 * is Bukkit's own and already synchronous. The message has the layout of Paper's.
 */
final class ErisVersionCommand extends VersionCommand {

    ErisVersionCommand() {
        super("version");
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean execute(CommandSender sender, String label, String[] args) {
        if (args.length != 0) {
            return super.execute(sender, label, args);
        }
        if (!testPermission(sender)) {
            return true;
        }
        Component message =
                Component.textOfChildren(
                        Component.text(Bukkit.getVersionMessage(), NamedTextColor.WHITE),
                        Component.newline(),
                        Bukkit.getUnsafe()
                                .getVersionFetcher()
                                .getVersionMessage(Bukkit.getVersion()));
        sender.sendMessage(
                Component.text()
                        .append(message)
                        .hoverEvent(
                                Component.text("Click to copy to clipboard", NamedTextColor.WHITE))
                        .clickEvent(
                                ClickEvent.copyToClipboard(
                                        PlainTextComponentSerializer.plainText()
                                                .serialize(message)))
                        .build());
        return true;
    }
}
