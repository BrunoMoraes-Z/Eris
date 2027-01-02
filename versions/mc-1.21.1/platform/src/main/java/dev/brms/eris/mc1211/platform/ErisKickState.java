// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Implemented by {@code ServerCommonPacketListenerImpl} through a Mixin: carries what a {@code
 * PlayerKickEvent} decided from the kick to the "left the game" broadcast that follows when the
 * connection closes. Lives outside the Mixin package because Mixin classes cannot be referenced
 * directly.
 */
public interface ErisKickState {

    /** The message the plugins chose for the other players, or {@code null} for the game's own. */
    Component eris$leaveMessage();

    void eris$leaveMessage(Component message);

    /** Whether a kick of this connection already went through the kick hook and proceeded. */
    boolean eris$kicked();

    void eris$kicked(boolean kicked);

    /** Whether the player was kicked from a handler and is still waiting to be removed. */
    boolean eris$leaving();

    /**
     * Whether a handler kicked {@code player}, who is still waiting to be removed. A hook that
     * takes a kick for a refusal asks this: the player is not yet disconnected.
     */
    static boolean leaving(ServerPlayer player) {
        return player.connection != null
                && (Object) player.connection instanceof ErisKickState state
                && state.eris$leaving();
    }
}
