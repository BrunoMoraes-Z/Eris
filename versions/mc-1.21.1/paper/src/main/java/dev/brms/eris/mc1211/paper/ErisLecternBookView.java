// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedInventory;
import org.bukkit.Location;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.LecternInventory;

/** The one-slot inventory of a lectern event: a copy of the book, which cannot be written. */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
final class ErisLecternBookView extends UnsupportedInventory implements LecternInventory {

    private final ErisLectern holder;
    private final ItemStack book;

    ErisLecternBookView(ErisLectern holder, ItemStack book) {
        this.holder = holder;
        this.book = book;
    }

    @Override
    public ErisLectern getHolder() {
        return holder;
    }

    @Override
    public ItemStack getBook() {
        return getItem(0);
    }

    @Override
    public int getSize() {
        return 1;
    }

    @Override
    public ItemStack getItem(int index) {
        if (index != 0) {
            throw new IndexOutOfBoundsException("A lectern has one slot: " + index);
        }
        return book.isEmpty() ? null : book.clone();
    }

    @Override
    public ItemStack[] getContents() {
        return new ItemStack[] {getItem(0)};
    }

    @Override
    public ItemStack[] getStorageContents() {
        return getContents();
    }

    @Override
    public boolean isEmpty() {
        return book.isEmpty();
    }

    @Override
    public InventoryType getType() {
        return InventoryType.LECTERN;
    }

    @Override
    public Location getLocation() {
        return holder.getLocation();
    }
}
