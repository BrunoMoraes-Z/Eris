// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;

/**
 * The enchanting table side of an open view (ADR-070).
 *
 * <p>After the menu closes the reads answer the last values and the writes do nothing.
 */
@MainThread
public interface EnchantState {

    /** The player's enchantment seed. */
    int seed();

    void seed(int seed);

    /** The three places, {@code null} for none. A copy. */
    List<EnchantOffers.Offer> offers();

    /**
     * Replaces the offers.
     *
     * @throws IllegalArgumentException unless there are three places
     */
    void offers(List<EnchantOffers.Offer> offers);
}
