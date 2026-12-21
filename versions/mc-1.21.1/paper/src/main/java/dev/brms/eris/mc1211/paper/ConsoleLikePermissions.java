// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandSenderBridge;
import java.util.Set;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.permissions.ServerOperator;
import org.bukkit.plugin.Plugin;

/**
 * The permission side of the RCON and command-block senders (ADR-034 Amendment A): the game's
 * answer through the bridge unless a plugin attached an explicit value; operator, as Paper's {@code
 * ServerCommandSender} for these two.
 */
final class ConsoleLikePermissions {

    private final CommandSenderBridge bridge;
    // Created on first use: a PermissibleBase reads Bukkit.getServer() when it is built.
    private volatile PermissibleBase base;

    ConsoleLikePermissions(CommandSenderBridge bridge) {
        this.bridge = bridge;
    }

    boolean has(String name) {
        PermissibleBase current = base;
        Boolean explicit = current == null ? null : ErisPermissions.explicitValue(current, name);
        return explicit != null ? explicit : bridge.hasPermission(name);
    }

    synchronized PermissibleBase base() {
        if (base == null) {
            base =
                    new PermissibleBase(
                            new ServerOperator() {
                                @Override
                                public boolean isOp() {
                                    return true;
                                }

                                @Override
                                public void setOp(boolean value) {
                                    throw new UnsupportedOperationException(
                                            "Cannot change operator status of a server sender");
                                }
                            });
        }
        return base;
    }

    PermissionAttachment add(Plugin plugin) {
        return base().addAttachment(plugin);
    }

    Set<PermissionAttachmentInfo> effective() {
        return base().getEffectivePermissions();
    }
}
