// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.util;

import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.bukkit.Location;

/**
 * Static stand-ins for members that CraftBukkit adds to Minecraft's own classes and that a
 * Spigot-mapped plugin calls directly. The Paper binding rewrites those call sites to these methods
 * (see {@code NmsShimRewriter}); the plugin never names this class.
 */
public final class NmsShims {

    private NmsShims() {}

    /**
     * {@code ServerGamePacketListenerImpl#teleport(Location)}. Paper 1.21.1 build 133 ({@code javap
     * -c}): it reads the coordinates and the rotation of the location and calls {@code
     * internalTeleport(x, y, z, yaw, pitch, Set.of())}, which moves the player and sends the
     * position packet without firing {@code PlayerTeleportEvent}. The vanilla {@code
     * teleport(double, double, double, float, float)} does the same through the empty relative set.
     */
    public static void teleport(ServerGamePacketListenerImpl connection, Location location) {
        connection.teleport(
                location.getX(),
                location.getY(),
                location.getZ(),
                location.getYaw(),
                location.getPitch());
    }
}
