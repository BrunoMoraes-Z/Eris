// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** Which tick of a block a plugin asks for (ADR-072). */
public enum BlockTick {
    /** The one a block schedules for itself. */
    SCHEDULED,
    /** The one growth and decay come from. */
    RANDOM,
    /** That of the fluid in the block. */
    FLUID
}
