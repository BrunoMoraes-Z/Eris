// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * The biome at a position (ADR-072).
 *
 * @param biome the key of the biome players see there, with the game's blending at the edges;
 *     {@link WorldBridge#biome} is the stored one
 * @param temperature its base temperature
 * @param temperatureHere the temperature with the height taken in, which decides over snow
 * @param humidity its downfall
 */
public record BlockClimate(
        String biome, float temperature, float temperatureHere, float humidity) {
    public BlockClimate {
        Objects.requireNonNull(biome, "biome");
    }
}
