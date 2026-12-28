// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * The anvil side of an open view (ADR-070).
 *
 * <p>After the menu closes the reads answer the last values and the writes do nothing.
 */
@MainThread
public interface AnvilState {

    /** The level cost. */
    int cost();

    void cost(int levels);

    /** The number of items of the second slot the repair uses. */
    int itemCost();

    void itemCost(int count);

    /** The text typed in the name field, empty when none. */
    Optional<String> renameText();
}
