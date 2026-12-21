// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

/**
 * The one CraftBukkit name every plugin can load, whether or not it holds the NMS grant (ADR-012
 * amendment). EssentialsX tells Paper's unversioned CraftBukkit apart from a Spigot-versioned one
 * by loading {@code org.bukkit.craftbukkit.CraftServer} by name, and treats the server as
 * unsupported when that fails; it never calls a member. A plugin without the grant gets this stub
 * (the plugin loader defines it from the {@code eris-gate-stubs} resource); a granted plugin gets
 * the real facade class. The stub has no link to Minecraft, so anything that would reach it throws
 * a clear error instead of a {@code ClassNotFoundException} in the middle of a plugin.
 */
public final class CraftServer {

    private CraftServer() {}

    private static IllegalStateException denied(String member) {
        return new IllegalStateException(
                "CraftServer#"
                        + member
                        + " reaches Minecraft: the plugin has no NMS access. Eris exposes only the"
                        + " class name to plugins without it; the server admin lists the plugin in"
                        + " nms-plugins in the [plugins] table of eris.toml to grant the CraftBukkit facade");
    }

    /** What a cast plugin would call first; always fails without the grant. */
    public Object getHandle() {
        throw denied("getHandle()");
    }

    /** Fails without the grant, like {@link #getHandle()}. */
    public Object getServer() {
        throw denied("getServer()");
    }
}
