// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandSenderBridge;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.permissions.Permission;

/** Behaviour shared by the player and console wrappers: text delivery and permissions. */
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
}
