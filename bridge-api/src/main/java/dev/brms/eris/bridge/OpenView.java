// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * What a player has open (ADR-020). The player's own inventory is always the bottom of a view;
 * {@link #top()} is the container above it, empty when only the player's own inventory (and
 * crafting grid) is open.
 *
 * @param top the container above the player inventory, if any
 * @param legacyTitle the title as legacy-formatted text
 * @param menuTypeKey the menu type key, or {@code null} for the player's own screen
 * @param anvil the anvil side of the view, empty for any other menu (ADR-070)
 * @param merchant the merchant side of the view, empty for any other menu (ADR-070)
 */
public record OpenView(
        Optional<InventoryBridge> top,
        String legacyTitle,
        String menuTypeKey,
        Optional<AnvilState> anvil,
        Optional<MerchantBridge> merchant) {

    public OpenView {
        Objects.requireNonNull(anvil, "anvil");
        Objects.requireNonNull(merchant, "merchant");
    }

    /** A view that is neither an anvil nor a merchant. */
    public OpenView(Optional<InventoryBridge> top, String legacyTitle, String menuTypeKey) {
        this(top, legacyTitle, menuTypeKey, Optional.empty(), Optional.empty());
    }
}
