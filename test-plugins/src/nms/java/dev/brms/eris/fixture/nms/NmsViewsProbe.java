// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.nms;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import net.minecraft.world.item.Items;
import org.bukkit.Material;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/**
 * ADR-049: the facade's {@code CraftItemStack} over the live stacks of a real player inventory, and
 * what reading it allocates. A class of its own for the reason {@link NmsItemsProbe} has one.
 */
final class NmsViewsProbe {

    private static final int SLOTS = 41;
    private static final int WARMUP = 20_000;
    private static final int ROUNDS = 10_000;

    // Read results escape here, or the compiler could drop the allocations that are measured.
    private static volatile Object sink;

    private NmsViewsProbe() {}

    /** Each part is {@code true} when the view and the game's stack object agree. */
    @SuppressWarnings("deprecation")
    static String views(Player player) {
        PlayerInventory inventory = player.getInventory();
        net.minecraft.world.entity.player.Inventory handle =
                ((CraftPlayer) player).getHandle().getInventory();
        inventory.clear();
        try {
            handle.setItem(0, new net.minecraft.world.item.ItemStack(Items.DIAMOND, 5));
            net.minecraft.world.item.ItemStack object = handle.getItem(0);
            ItemStack view = inventory.getItem(0);
            boolean craft = view instanceof CraftItemStack;

            view.setAmount(3);
            boolean writes = handle.getItem(0) == object && object.getCount() == 3;
            object.setCount(7);
            boolean reads = view.getAmount() == 7;

            view.setAmount(0);
            boolean zero = handle.getItem(0).isEmpty() && view.getType() == Material.AIR;
            view.setAmount(5);
            boolean back = handle.getItem(0) == object && object.getCount() == 5;

            net.minecraft.world.item.ItemStack copy = CraftItemStack.asNMSCopy(view);
            boolean copies =
                    copy != object
                            && net.minecraft.world.item.ItemStack.matches(copy, object)
                            && CraftItemStack.asCraftCopy(view).equals(view)
                            && view.clone() instanceof CraftItemStack;

            // The game puts another stack into the slot: the view keeps the old object.
            handle.setItem(0, new net.minecraft.world.item.ItemStack(Items.IRON_INGOT, 2));
            view.setAmount(9);
            boolean replaced =
                    handle.getItem(0).is(Items.IRON_INGOT)
                            && handle.getItem(0).getCount() == 2
                            && view.getType() == Material.DIAMOND
                            && view.getAmount() == 9;

            ItemStack typed = inventory.getItem(0);
            typed.setType(Material.STONE);
            boolean type =
                    handle.getItem(0).is(Items.STONE)
                            && handle.getItem(0).getCount() == 2
                            && typed.getType() == Material.STONE;

            typed.setType(Material.AIR);
            boolean air = handle.getItem(0).is(Items.STONE) && typed.getType() == Material.AIR;

            return craft + "/" + writes + "/" + reads + "/" + zero + "/" + back + "/" + copies + "/"
                    + replaced + "/" + type + "/" + air;
        } finally {
            inventory.clear();
        }
    }

    /**
     * Bytes allocated by {@code getContents()} of 41 full slots, plain stacks and then named ones,
     * by {@code getType()} and {@code getAmount()} on a view, and by those two with {@code
     * setAmount()}.
     */
    @SuppressWarnings("deprecation")
    static String budget(Player player) {
        PlayerInventory inventory = player.getInventory();
        inventory.clear();
        try {
            for (int i = 0; i < SLOTS; i++) {
                inventory.setItem(i, new ItemStack(Material.DIAMOND, 1 + i));
            }
            long plain = allocated(() -> sink = inventory.getContents());
            for (int i = 0; i < SLOTS; i++) {
                ItemStack named = new ItemStack(Material.DIAMOND_SWORD);
                named.editMeta(meta -> meta.setDisplayName("Sting"));
                inventory.setItem(i, named);
            }
            long named = allocated(() -> sink = inventory.getContents());
            inventory.setItem(0, new ItemStack(Material.DIAMOND, 5));
            ItemStack view = inventory.getItem(0);
            long read =
                    allocated(() -> {
                        sink = view.getType();
                        sink = view.getAmount();
                    });
            long access =
                    allocated(() -> {
                        sink = view.getType();
                        view.setAmount(view.getAmount() == 4 ? 5 : 4);
                    });
            return plain + "," + named + "," + read + "," + access;
        } finally {
            inventory.clear();
        }
    }

    private static long allocated(Runnable work) {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().threadId();
        for (int i = 0; i < WARMUP; i++) {
            work.run();
        }
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < ROUNDS; i++) {
            work.run();
        }
        return (threads.getThreadAllocatedBytes(id) - before) / ROUNDS;
    }
}
