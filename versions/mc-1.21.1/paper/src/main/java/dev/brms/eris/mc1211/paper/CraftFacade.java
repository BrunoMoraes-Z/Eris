// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.PlayerBridge;

/**
 * The seam between the Minecraft-free Paper binding and the CraftBukkit facade (ADR-012). The
 * binding finds an implementation with {@code ServiceLoader} on the facade loader, only when the
 * platform activated the facade (at least one plugin holds the NMS grant); otherwise {@link
 * ErisObjects} creates the plain {@code Eris*} classes and this type is never loaded.
 *
 * <p>Every Bukkit object the facade replaces is created here, through the single factory of roadmap
 * guard-rail G2, so there is still exactly one wrapper per live player.
 */
public interface CraftFacade {

    /**
     * Creates the server singleton. Called once, before any plugin loads.
     *
     * @param bridge the game contract
     * @param serverHandle the live {@code MinecraftServer}, opaque to this module
     * @return the server; its class must extend {@link ErisServer} and be public
     */
    ErisServer newServer(GameBridge bridge, Object serverHandle);

    /**
     * Creates the wrapper of a player who joined.
     *
     * @param server the server returned by {@link #newServer}
     * @param player the bridge player
     * @return the wrapper; its class must extend {@link ErisPlayer} and be public
     */
    ErisPlayer newPlayer(ErisServer server, PlayerBridge player);
}
