// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Why an entity moved, mirroring {@code PlayerTeleportEvent.TeleportCause} of Paper 1.21.1
 * (verified against the API jar).
 *
 * <p>NeoForge 21.1.268 mapping used by the platform (verified in the sources jar; the Mixin points
 * are to be confirmed per hook): {@code EntityTeleportEvent.TeleportCommand} and {@code
 * SpreadPlayersCommand} map to {@link #COMMAND}; {@code EnderPearl} to {@link #ENDER_PEARL}; {@code
 * ChorusFruit} to {@link #CHORUS_FRUIT}; {@code EnderEntity} to {@link #UNKNOWN}. Portal travel has
 * no NeoForge teleport event (only the cancellable {@code EntityTravelToDimensionEvent}, which
 * knows the dimension but not the destination). {@link #NETHER_PORTAL}, {@link #END_PORTAL} and
 * {@link #END_GATEWAY} are noted where the game computes the arrival place (ADR-064 section 1);
 * until that is implemented such a move is {@link #UNKNOWN}.
 */
public enum TeleportReason {
    PLUGIN,
    COMMAND,
    ENDER_PEARL,
    NETHER_PORTAL,
    END_PORTAL,
    SPECTATE,
    END_GATEWAY,
    CHORUS_FRUIT,
    DISMOUNT,
    EXIT_BED,
    UNKNOWN
}
