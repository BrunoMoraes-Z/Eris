// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The potion of an area effect cloud (ADR-065) or of an arrow, the game's {@code PotionContents}.
 *
 * @param potionKey the registry key of the base potion, for example {@code minecraft:long_poison}
 *     or a mod's own; empty when it has none
 * @param color the game's custom colour, unchanged in both directions; empty when the colour
 *     follows from the effects. Paper writes {@code 0xRRGGBB} to a cloud and ARGB, or -1 for no
 *     colour, to an arrow; a value read may carry alpha bits in either case, so the reader masks
 * @param customEffects the effects besides those of the base potion, immutable
 */
public record CloudPotion(
        Optional<String> potionKey, OptionalInt color, List<EffectInfo> customEffects) {

    /** No base potion, no colour, no effects. */
    public static final CloudPotion EMPTY =
            new CloudPotion(Optional.empty(), OptionalInt.empty(), List.of());

    public CloudPotion {
        Objects.requireNonNull(potionKey, "potionKey");
        Objects.requireNonNull(color, "color");
        customEffects = List.copyOf(customEffects);
    }
}
