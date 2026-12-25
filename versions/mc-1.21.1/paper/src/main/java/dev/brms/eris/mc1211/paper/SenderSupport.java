// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandSenderBridge;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.permissions.Permission;

/** Behaviour shared by the player and console wrappers: text delivery and permissions. */
@SuppressWarnings("deprecation") // CommandSender.Spigot is what plugins call
final class SenderSupport {

    private SenderSupport() {}

    static void send(CommandSenderBridge bridge, String message) {
        bridge.sendMessage(message);
    }

    static void send(CommandSenderBridge bridge, String... messages) {
        for (String message : messages) {
            bridge.sendMessage(message);
        }
    }

    static void send(CommandSenderBridge bridge, Component message) {
        bridge.sendComponent(GsonComponentSerializer.gson().serialize(message));
    }

    static boolean has(CommandSenderBridge bridge, String permission) {
        return bridge.hasPermission(permission);
    }

    static boolean has(CommandSenderBridge bridge, Permission permission) {
        return bridge.hasPermission(permission.getName());
    }

    static void send(CommandSenderBridge bridge, UUID ignoredSender, String message) {
        bridge.sendMessage(message);
    }

    /**
     * `spigot()` of a console-like sender. As Paper's `ServerCommandSender`, components arrive as
     * legacy text through `sendMessage(String)`.
     */
    static CommandSender.Spigot spigot(CommandSender sender) {
        return new CommandSender.Spigot() {
            @Override
            public void sendMessage(BaseComponent component) {
                sender.sendMessage(TextComponent.toLegacyText(component));
            }

            @Override
            public void sendMessage(BaseComponent... components) {
                sender.sendMessage(TextComponent.toLegacyText(components));
            }

            @Override
            public void sendMessage(UUID from, BaseComponent component) {
                sendMessage(component);
            }

            @Override
            public void sendMessage(UUID from, BaseComponent... components) {
                sendMessage(components);
            }
        };
    }

    /** `spigot()` of a non-player entity: Paper's `CraftEntity` drops these messages. */
    static final Entity.Spigot ENTITY_SPIGOT =
            new Entity.Spigot() {
                @Override
                public void sendMessage(BaseComponent component) {}

                @Override
                public void sendMessage(BaseComponent... components) {}

                @Override
                public void sendMessage(UUID from, BaseComponent component) {}

                @Override
                public void sendMessage(UUID from, BaseComponent... components) {}
            };
}
