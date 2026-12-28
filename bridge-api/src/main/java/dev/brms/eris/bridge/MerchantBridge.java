// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;

/**
 * The merchant side of an open view (ADR-070); the trades are read only.
 *
 * <p>After the menu closes the reads answer the last values.
 */
@MainThread
public interface MerchantBridge {

    List<MerchantTrade> trades();

    /** The trading entity, empty for a merchant a plugin or a mod made without one. */
    Optional<EntityBridge> entity();

    /** The selected trade. */
    int selectedIndex();
}
