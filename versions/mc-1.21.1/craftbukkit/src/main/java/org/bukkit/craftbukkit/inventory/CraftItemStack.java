// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.inventory;

import dev.brms.eris.bridge.ItemBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.mc1211.paper.ErisItemStack;
import org.bukkit.Bukkit;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.inventory.ItemStack;

/**
 * The facade's item stack (ADR-020, ADR-012, N2): a Bukkit stack that is also the bridge between
 * Bukkit and game stacks for plugins that use NMS. {@link #asNMSCopy} makes a game stack from a
 * Bukkit one, {@link #asBukkitCopy} the reverse, {@link #asCraftMirror} a Bukkit view of a live
 * game stack. All three go through the bridge's lossless snapshot, so a game stack with components
 * the plugin cannot read comes back unchanged.
 *
 * <p>Known differences from CraftBukkit: there is no {@code handle} field; a mirror of a game stack
 * cannot change the item type (the game stack's item is final), it throws instead.
 */
@DelegateDeserialization(ItemStack.class)
public final class CraftItemStack extends ErisItemStack {

    public CraftItemStack(CraftServer server, ItemSnapshot snapshot) {
        super(server, snapshot);
    }

    /** Eris only: a view of a game stack object the bridge holds (ADR-049). */
    public CraftItemStack(CraftServer server, LiveStack stack) {
        super(server, stack);
    }

    /** Eris only: a stack whose data lives in a cell of the binding. */
    public CraftItemStack(CraftServer server, Cell cell) {
        super(server, cell);
    }

    private static CraftServer server() {
        return (CraftServer) Bukkit.getServer();
    }

    private static ItemBridge bridge() {
        return server().items().bridge();
    }

    /** A game stack with the data of a Bukkit stack; {@code null} gives the empty game stack. */
    public static net.minecraft.world.item.ItemStack asNMSCopy(ItemStack original) {
        return (net.minecraft.world.item.ItemStack)
                bridge().nativeHandle(server().items().snapshotOf(original));
    }

    /** A detached Bukkit stack with the data of a game stack. */
    public static ItemStack asBukkitCopy(net.minecraft.world.item.ItemStack original) {
        return server().items().stack(bridge().snapshotOfHandle(original));
    }

    /** A detached craft stack with the data of any Bukkit stack. */
    public static CraftItemStack asCraftCopy(ItemStack original) {
        if (original instanceof CraftItemStack craft) {
            return (CraftItemStack) craft.clone();
        }
        return new CraftItemStack(server(), server().items().snapshotOf(original));
    }

    /** A craft stack of a type and amount. */
    public static CraftItemStack asCraftCopy(org.bukkit.Material type, int amount) {
        return asCraftCopy(new ItemStack(type, amount));
    }

    /** A Bukkit stack that reads and writes the live game stack. */
    public static CraftItemStack asCraftMirror(net.minecraft.world.item.ItemStack original) {
        CraftServer server = server();
        ItemBridge bridge = bridge();
        return new CraftItemStack(
                server,
                new Cell() {
                    @Override
                    public ItemSnapshot get() {
                        return bridge.snapshotOfHandle(original);
                    }

                    @Override
                    public void set(ItemSnapshot snapshot) {
                        if (!bridge.applyToHandle(original, snapshot)) {
                            throw new UnsupportedOperationException(
                                    "A mirror of a game stack cannot change the item type or become empty");
                        }
                    }
                });
    }

    /** The empty-safe copy used by NMS-aware plugins for {@code null}. */
    public static net.minecraft.world.item.ItemStack copyNMSStack(
            net.minecraft.world.item.ItemStack original, int amount) {
        net.minecraft.world.item.ItemStack copy = original.copy();
        copy.setCount(amount);
        return copy;
    }
}
