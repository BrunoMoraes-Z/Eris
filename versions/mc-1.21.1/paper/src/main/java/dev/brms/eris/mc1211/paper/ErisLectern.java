// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedLectern;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * The lectern state a {@code PlayerTakeLecternBookEvent} carries (ADR-062), with the book
 * read-only; the page is not implemented. {@code Block#getState} of a lectern stays a plain tile
 * state: an inventory holder that cannot answer for its contents would break plugins that read any
 * holder.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisLectern extends UnsupportedLectern {

    private ItemStack book;
    private Integer page;

    ErisLectern(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }

    /** Sets the book the event saw. */
    ErisLectern holding(ItemStack seen) {
        this.book = seen;
        return this;
    }

    /** Sets the page the lectern showed when the event was raised. */
    void turnedTo(int shown) {
        this.page = shown;
    }

    @Override
    public int getPage() {
        return page == null ? super.getPage() : page;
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
