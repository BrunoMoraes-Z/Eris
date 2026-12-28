// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.world;

import dev.brms.eris.bridge.WorldCreation;

/** Why a plugin world cannot be opened (ADR-068). Nothing in its folder was changed. */
public final class WorldRefusal extends Exception {

    private static final long serialVersionUID = 1L;

    private final WorldCreation.Reason reason;

    WorldRefusal(WorldCreation.Reason reason, String detail) {
        super(detail);
        this.reason = reason;
    }

    WorldRefusal(WorldCreation.Reason reason, String detail, Throwable cause) {
        super(detail, cause);
        this.reason = reason;
    }

    public WorldCreation.Reason reason() {
        return reason;
    }

    /** The answer for the bridge. */
    public WorldCreation.Refused asCreation() {
        return new WorldCreation.Refused(reason, getMessage());
    }
}
