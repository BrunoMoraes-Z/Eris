// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A station computed its result (ADR-070). Before the hook the platform wrote it into slot {@link
 * #resultSlot()} of {@link #station()}, and it reads that slot again after the hook, so a plugin
 * changes the result there. The station is the top container of {@link #view()}, or the player's
 * {@link PlayerBridge#craftingGrid()} for his own screen, where the view has no top. Not
 * cancellable.
 */
public final class MenuResult {

    /** The station. */
    public enum Kind {
        CRAFTING,
        ANVIL,
        SMITHING,
        GRINDSTONE,
        STONECUTTER,
        LOOM,
        CARTOGRAPHY
    }

    private final PlayerBridge player;
    private final OpenView view;
    private final InventoryBridge station;
    private final Kind kind;
    private final int resultSlot;
    private final Optional<String> recipeKey;
    private final boolean repair;

    public MenuResult(
            PlayerBridge player,
            OpenView view,
            InventoryBridge station,
            Kind kind,
            int resultSlot,
            Optional<String> recipeKey,
            boolean repair) {
        this.player = Objects.requireNonNull(player, "player");
        this.view = Objects.requireNonNull(view, "view");
        this.station = Objects.requireNonNull(station, "station");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.resultSlot = resultSlot;
        this.recipeKey = Objects.requireNonNull(recipeKey, "recipeKey");
        this.repair = repair;
    }

    public PlayerBridge player() {
        return player;
    }

    public OpenView view() {
        return view;
    }

    /** The container that holds the result slot. */
    public InventoryBridge station() {
        return station;
    }

    public Kind kind() {
        return kind;
    }

    public int resultSlot() {
        return resultSlot;
    }

    /** Crafting: the recipe that matched now, never the last one. */
    public Optional<String> recipeKey() {
        return recipeKey;
    }

    public boolean repair() {
        return repair;
    }
}
