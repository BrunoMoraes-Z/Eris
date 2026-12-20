// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** Which light a {@link WorldBridge#light} read returns. */
public enum LightKind {
    /** The block light (torches, lava), 0 to 15. */
    BLOCK,
    /** The sky light, 0 to 15, not dimmed by the time of day. */
    SKY,
    /**
     * The brightest of both with the sky dimmed by the time of day, what {@code
     * Block#getLightLevel} reads.
     */
    COMBINED
}
