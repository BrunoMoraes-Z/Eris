// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A raid is about to stop (ADR-070). */
public record RaidStop(RaidBridge raid, Reason reason) {

    /** Why it stops. */
    public enum Reason {
        PEACE,
        TIMEOUT,
        FINISHED,
        UNSPAWNABLE,
        NOT_IN_VILLAGE
    }
}
