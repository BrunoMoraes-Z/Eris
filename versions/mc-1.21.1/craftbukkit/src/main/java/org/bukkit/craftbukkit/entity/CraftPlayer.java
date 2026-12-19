// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.PlayerBridge;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Player;

/**
 * The {@code Player} of a server with the CraftBukkit facade (ADR-012). Plugins cast a {@code
 * Player} to this class and call {@link #getHandle()}, which returns the live {@code ServerPlayer}
 * (Paper 1.21.1: {@code public ServerPlayer getHandle()}). The class is not final, as in Paper.
 *
 * <p>The object is the one the Paper binding created for the player, so identity holds: one wrapper
 * per live player.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftPlayer extends CraftHumanEntity implements Player {

    private final PlayerBridge player;
    private volatile ServerPlayer lastHandle;

    public CraftPlayer(CraftServer server, PlayerBridge player) {
        super(server, player);
        this.player = player;
    }

    /**
     * The live game object. The game replaces it on respawn and dimension change, so it is read
     * from the game each time; after the player left, the last one is returned, as Paper does.
     *
     * @throws IllegalStateException when the player has no handle yet and the game has none
     */
    @Override
    public ServerPlayer getHandle() {
        ServerPlayer current = (ServerPlayer) player.nativeHandle();
        if (current != null) {
            lastHandle = current;
            return current;
        }
        ServerPlayer last = lastHandle;
        if (last == null) {
            throw new IllegalStateException("Player " + getName() + " has no ServerPlayer");
        }
        return last;
    }
}
