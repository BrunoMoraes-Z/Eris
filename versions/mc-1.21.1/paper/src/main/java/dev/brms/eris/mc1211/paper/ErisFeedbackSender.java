// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.Plugin;

/**
 * The sender of {@code Bukkit#createCommandSender} (ADR-072), after Paper's {@code
 * FeedbackForwardingSender} (build 133): not a console sender, an operator, and with the console's
 * permissions (Paper shares the console's {@code PermissibleBase}). Every message goes to the
 * plugin's consumer.
 */
@SuppressWarnings({"deprecation", "removal"})
final class ErisFeedbackSender implements CommandSender {

    private static final String NAME = "FeedbackForwardingSender";

    private final ErisServer server;
    private final Consumer<? super Component> feedback;
    private CommandSenderBridge bridge;

    ErisFeedbackSender(ErisServer server, Consumer<? super Component> feedback) {
        this.server = server;
        this.feedback = feedback;
    }

    /**
     * What the platform sends to: a message of the game or a mod reaches the consumer through the
     * boundary of the plugin that owns it, so a failing consumer never unwinds a command.
     */
    void receive(String componentJson) {
        Component message = GsonComponentSerializer.gson().deserialize(componentJson);
        FailureBoundary boundary = boundary();
        if (boundary != null) {
            boundary.guarded("command feedback", () -> feedback.accept(message));
            return;
        }
        try {
            feedback.accept(message);
        } catch (RuntimeException | LinkageError failed) {
            server.getLogger()
                    .log(Level.SEVERE, "[Eris] A command feedback consumer failed", failed);
        }
    }

    private FailureBoundary boundary() {
        for (ClassLoader l = feedback.getClass().getClassLoader(); l != null; l = l.getParent()) {
            if (l instanceof ConfiguredPluginClassLoader plugin && plugin.getPlugin() != null) {
                return server.pluginBoundary(plugin.getPlugin());
            }
        }
        return null;
    }

    void bridge(CommandSenderBridge made) {
        this.bridge = made;
    }

    CommandSenderBridge bridge() {
        return bridge;
    }

    private CommandSender console() {
        return server.getConsoleSender();
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public Component name() {
        return Component.text(NAME);
    }

    @Override
    public Server getServer() {
        return server;
    }

    @Override
    public CommandSender.Spigot spigot() {
        return SenderSupport.spigot(this);
    }

    @Override
    public void sendMessage(String message) {
        feedback.accept(LegacyComponentSerializer.legacySection().deserialize(message));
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

    @Override
    public void sendMessage(Component message) {
        feedback.accept(message);
    }

    @Override
    public void sendMessage(
            net.kyori.adventure.identity.Identity source,
            Component message,
            net.kyori.adventure.audience.MessageType type) {
        feedback.accept(message);
    }

    @Override
    public boolean isOp() {
        return true;
    }

    @Override
    public void setOp(boolean value) {
        throw new UnsupportedOperationException(
                "Cannot change operator status of " + getClass().getName());
    }

    @Override
    public boolean isPermissionSet(String name) {
        return console().isPermissionSet(name);
    }

    @Override
    public boolean isPermissionSet(Permission perm) {
        return console().isPermissionSet(perm);
    }

    @Override
    public boolean hasPermission(String name) {
        return console().hasPermission(name);
    }

    @Override
    public boolean hasPermission(Permission perm) {
        return console().hasPermission(perm);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, String name, boolean value) {
        return console().addAttachment(plugin, name, value);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin) {
        return console().addAttachment(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(
            Plugin plugin, String name, boolean value, int ticks) {
        return console().addAttachment(plugin, name, value, ticks);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, int ticks) {
        return console().addAttachment(plugin, ticks);
    }

    @Override
    public void removeAttachment(PermissionAttachment attachment) {
        console().removeAttachment(attachment);
    }

    @Override
    public void recalculatePermissions() {
        console().recalculatePermissions();
    }

    @Override
    public Set<PermissionAttachmentInfo> getEffectivePermissions() {
        return console().getEffectivePermissions();
    }
}
