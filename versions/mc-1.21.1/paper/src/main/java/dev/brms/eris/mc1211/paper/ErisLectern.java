// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedLectern;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * A lectern state (ADR-062). The book is known only in the state a {@code
 * PlayerTakeLecternBookEvent} carries, read-only; the page, and the inventory of any other lectern
 * state, are not implemented.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisLectern extends UnsupportedLectern {

    private ItemStack book;

    ErisLectern(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }

    /** Sets the book the event saw. */
    ErisLectern holding(ItemStack seen) {
        this.book = seen;
        return this;
    }

    @Override
    public Inventory getInventory() {
        return book == null ? super.getInventory() : new ErisLecternBookView(this, book);
    }

    @Override
    public Inventory getSnapshotInventory() {
        return book == null ? super.getSnapshotInventory() : new ErisLecternBookView(this, book);
    }
}
