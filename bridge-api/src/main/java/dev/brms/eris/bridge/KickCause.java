// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Why the game disconnects a player. The constant names equal those of Paper's {@code
 * PlayerKickEvent.Cause}, so the binding maps by name; a reason the platform cannot tell is {@link
 * #UNKNOWN}.
 */
public enum KickCause {
    PLUGIN,
    KICK_COMMAND,
    FLYING_PLAYER,
    FLYING_VEHICLE,
    TIMEOUT,
    IDLING,
    INVALID_VEHICLE_MOVEMENT,
    INVALID_PLAYER_MOVEMENT,
    INVALID_ENTITY_ATTACKED,
    SPAM,
    ILLEGAL_CHARACTERS,
    CHAT_VALIDATION_FAILED,
    EXPIRED_PROFILE_PUBLIC_KEY,
    INVALID_PUBLIC_KEY_SIGNATURE,
    TOO_MANY_PENDING_CHATS,
    DUPLICATE_LOGIN,
    RESOURCE_PACK_REJECTION,
    UNKNOWN
}
