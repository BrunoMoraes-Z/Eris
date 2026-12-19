// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** Why a player respawned, mirroring {@code PlayerRespawnEvent.RespawnReason} of Paper 1.21.1. */
public enum RespawnCause {
    DEATH,
    END_PORTAL,
    PLUGIN
}
