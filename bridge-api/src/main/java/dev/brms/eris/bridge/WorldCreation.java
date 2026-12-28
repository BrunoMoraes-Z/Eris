// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** The answer of {@link WorldLifecycle#create} (ADR-068). */
public sealed interface WorldCreation {

    record Ready(WorldBridge world) implements WorldCreation {}

    record Refused(Reason reason, String detail) implements WorldCreation {}

    /** Why a world was not created. */
    enum Reason {
        SWITCHED_OFF,
        NO_WORLDS_YET,
        SAVING,
        NAME,
        NOT_A_FOLDER,
        NAME_OR_KEY_TAKEN,
        DUPLICATE_UID,
        LOCKED,
        UNREADABLE,
        FAILED
    }
}
