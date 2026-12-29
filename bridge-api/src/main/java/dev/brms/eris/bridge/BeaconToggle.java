// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A beacon switched on or off. Main thread; a handler must not retain the instance. */
public record BeaconToggle(BlockRef block, Kind kind) {

    /** The new state. */
    public enum Kind {
        ON,
        OFF
    }

    public BeaconToggle {
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(kind, "kind");
    }
}
