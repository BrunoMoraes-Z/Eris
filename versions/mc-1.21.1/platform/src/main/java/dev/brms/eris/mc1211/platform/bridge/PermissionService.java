// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.mc1211.platform.Slf4jSystemLogger;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Owns the {@link McPermissions} of the running server (ADR-014, Amendment A.5). It is created at
 * {@code ServerAboutToStart} with or without plugins, so the provider registry exists for mods that
 * manage permissions and there is one code path; with no providers it changes no answer. The plugin
 * bridge shares it and the Bukkit-side objects still exist only when plugins do.
 */
public final class PermissionService {

    private static volatile McPermissions current;

    private PermissionService() {}

    public static void onAboutToStart(ServerAboutToStartEvent event) {
        of(event.getServer(), new Slf4jSystemLogger("eris"));
    }

    public static void onStopped(ServerStoppedEvent event) {
        McPermissions permissions;
        synchronized (PermissionService.class) {
            permissions = current;
            current = null;
        }
        if (permissions != null) {
            permissions.close();
        }
    }

    /** The permission bridge of the running server, or {@code null} before it starts. */
    public static dev.brms.eris.bridge.PermissionsBridge permissions() {
        return current;
    }

    /**
     * Whether a mod or plugin permission provider exists; read by every Eris command node's {@code
     * canUse}, so it allocates nothing and is a handful of volatile reads.
     */
    public static boolean commandProviders() {
        McPermissions permissions = current;
        return permissions != null && permissions.hasModOrPluginProvider();
    }

    /**
     * The explicit answer of the MOD and PLUGIN providers for a command node, Paper name included.
     */
    public static dev.brms.eris.bridge.Tri commandAnswer(java.util.UUID subject, String node) {
        McPermissions permissions = current;
        return permissions == null
                ? dev.brms.eris.bridge.Tri.UNDEFINED
                : permissions.commandAnswer(subject, node);
    }

    /** Whether vanilla commands follow Paper's defaults (ADR-014, Amendment F.4). */
    public static boolean paperDefaults() {
        McPermissions permissions = current;
        return permissions != null && permissions.paperDefaults();
    }

    /** Paper's default of the root command node {@code paperNode} for this player. */
    public static boolean paperDefault(java.util.UUID subject, String paperNode) {
        McPermissions permissions = current;
        return permissions != null && permissions.paperDefault(subject, paperNode);
    }

    /** Whether the player is in the op list, at any level. */
    public static boolean isOp(java.util.UUID subject) {
        McPermissions permissions = current;
        return permissions != null && permissions.isOp(subject);
    }

    /** The service of {@code server}, created on first use. */
    static synchronized McPermissions of(MinecraftServer server, System.Logger logger) {
        McPermissions permissions = current;
        if (permissions == null || !permissions.isFor(server)) {
            if (permissions != null) {
                permissions.close();
            }
            permissions = new McPermissions(server, logger);
            current = permissions;
        }
        return permissions;
    }
}
