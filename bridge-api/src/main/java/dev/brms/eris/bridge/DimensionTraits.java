// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * The fixed facts of a dimension type (ADR-066), a mod's or a data pack's included.
 *
 * @param natural compasses work and zombified piglins come out of portals
 * @param bedWorks a bed can be slept in instead of exploding
 * @param respawnAnchorWorks a respawn anchor can be used instead of exploding
 * @param piglinSafe piglins do not turn into zombified ones
 * @param ultraWarm water evaporates and lava flows as in the nether
 * @param hasCeiling the dimension has a bedrock ceiling
 * @param hasRaids raids can start
 * @param fixedTime the time of day never changes
 */
public record DimensionTraits(
        boolean natural,
        boolean bedWorks,
        boolean respawnAnchorWorks,
        boolean piglinSafe,
        boolean ultraWarm,
        boolean hasCeiling,
        boolean hasRaids,
        boolean fixedTime) {}
