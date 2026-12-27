// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedRconSender;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Server;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.Plugin;

/** The RCON console as a {@code RemoteConsoleCommandSender} (ADR-034 Amendment A). */
@SuppressWarnings("unchecked") // inherited stubs use erased signatures
final class ErisRconSender extends UnsupportedRconSender {

    private final ErisServer server;
    private final CommandSenderBridge bridge;
    private final ConsoleLikePermissions permissions;

    ErisRconSender(ErisServer server, CommandSenderBridge bridge) {
        this.server = server;
        this.bridge = bridge;
        this.permissions = new ConsoleLikePermissions(bridge);
    }

    CommandSenderBridge bridge() {
        return bridge;
    }

    /** Paper's name for every RCON connection (CraftRemoteConsoleCommandSender, build 133). */
    @Override
    public String getName() {
        return "Rcon";
    }

    /** The bridge does not carry the remote address; plugins get null. */
    @Override
    public java.net.SocketAddress getAddress() {
        return null;
    }

    @Override
    public Server getServer() {
        return server;
    }

    @Override
    public org.bukkit.command.CommandSender.Spigot spigot() {
        return SenderSupport.spigot(this);
    }

    @Override
    public Component name() {
        return Component.text(getName());
    }

    /**
     * Paper's {@code CraftRemoteConsoleCommandSender} answers with the text as it is, colour codes
     * included, and a line break after each message (build 133). Parsed into styles, the codes
     * would be lost: the game's remote console keeps only the plain string.
     */
    @Override
    public void sendMessage(String message) {
        bridge.sendComponent(
                GsonComponentSerializer.gson().serialize(Component.text(message + "\n")));
    }

    @Override
    public void sendMessage(String... messages) {
        for (String message : messages) {
            sendMessage(message);
        }
    }

    @Override
    public void sendMessage(UUID sender, String message) {
        sendMessage(message);
    }

    @Override
    public void sendMessage(UUID sender, String... messages) {
        sendMessage(messages);
    }

    /**
     * As legacy text, like Paper. A component with a translation keeps the game's way instead,
     * which resolves it (colours are then lost): the serializer here would answer with the key.
     */
    @Override
    public void sendMessage(Component message) {
        if (translates(message)) {
            bridge.sendComponent(
                    GsonComponentSerializer.gson().serialize(message.append(Component.text("\n"))));
        } else {
            sendMessage(LegacyComponentSerializer.legacySection().serialize(message));
        }
    }

    private static boolean translates(Component message) {
        return message instanceof TranslatableComponent
                || message.children().stream().anyMatch(ErisRconSender::translates);
    }

    @Override
    public boolean hasPermission(String name) {
        return permissions.has(name);
    }

    @Override
    public boolean hasPermission(Permission perm) {
        return permissions.has(perm.getName());
    }

    @Override
    public boolean isPermissionSet(String name) {
        return true;
    }

    @Override
    public boolean isPermissionSet(Permission perm) {
        return true;
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin) {
        return permissions.base().addAttachment(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, String name, boolean value) {
        return permissions.base().addAttachment(plugin, name, value);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, int ticks) {
        return permissions.base().addAttachment(plugin, ticks);
    }

    @Override
    public PermissionAttachment addAttachment(
            Plugin plugin, String name, boolean value, int ticks) {
        return permissions.base().addAttachment(plugin, name, value, ticks);
    }

    @Override
    public void removeAttachment(PermissionAttachment attachment) {
        permissions.base().removeAttachment(attachment);
    }

    @Override
    public void recalculatePermissions() {
        permissions.base().recalculatePermissions();
    }

    @Override
    public Set<PermissionAttachmentInfo> getEffectivePermissions() {
        return permissions.effective();
    }

    @Override
    public boolean isOp() {
        return true;
    }

    @Override
    public void setOp(boolean value) {
        throw new UnsupportedOperationException("Cannot change operator status of a server sender");
    }
}
