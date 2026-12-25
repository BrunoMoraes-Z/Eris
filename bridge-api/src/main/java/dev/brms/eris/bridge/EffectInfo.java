// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A mob effect on a living entity or of a potion, by registry key so modded effects are first-class
 * (ADR-015).
 *
 * @param key the effect's registry key, for example {@code minecraft:speed}
 * @param durationTicks remaining ticks (for a potion, its full duration), or -1 for infinite
 * @param amplifier level minus one, 0 or more
 * @param ambient whether the effect came from a beacon-like source
 * @param particles whether the effect shows particles
 * @param icon whether the effect shows its icon
 */
public record EffectInfo(
        String key,
        int durationTicks,
        int amplifier,
        boolean ambient,
        boolean particles,
        boolean icon) {}
