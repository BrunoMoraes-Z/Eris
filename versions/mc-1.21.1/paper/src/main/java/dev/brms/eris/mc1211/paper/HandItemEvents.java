// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.player.PlayerArmorChangeEvent;
import dev.brms.eris.bridge.ArmorChange;
import dev.brms.eris.bridge.ArmorStandManipulate;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.BookEdit;
import dev.brms.eris.bridge.EquipmentSlotKind;
import dev.brms.eris.bridge.FlowerPot;
import dev.brms.eris.bridge.ItemFrameChange;
import dev.brms.eris.bridge.LecternInsert;
import dev.brms.eris.bridge.LecternPage;
import dev.brms.eris.bridge.PickItem;
import dev.brms.eris.bridge.SwapHands;
import io.papermc.paper.event.player.PlayerFlowerPotManipulateEvent;
import io.papermc.paper.event.player.PlayerInsertLecternBookEvent;
import io.papermc.paper.event.player.PlayerItemFrameChangeEvent;
import io.papermc.paper.event.player.PlayerLecternPageChangeEvent;
import io.papermc.paper.event.player.PlayerPickItemEvent;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.ItemFrame;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

/**
 * The Bukkit and Paper events of ADR-071 track I1: hands, armour, block picking, armour stands,
 * item frames, flower pots, lecterns and books. Each handler checks for a listener before it builds
 * anything. The stacks an event carries are copies: a change reaches the game only through a
 * setter.
 */
final class HandItemEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    HandItemEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onSwapHands(SwapHands swap) {
        if (!manager.hasListeners(PlayerSwapHandItemsEvent.class)) {
            return;
        }
        ItemStack main = server.items().stack(swap.mainHand());
        ItemStack off = server.items().stack(swap.offHand());
        PlayerSwapHandItemsEvent event =
                new PlayerSwapHandItemsEvent(
                        server.objects().player(swap.player()), main.clone(), off.clone());
        manager.callEvent(event);
        swap.cancelled(event.isCancelled());
        if (!main.equals(event.getMainHandItem())) {
            swap.mainHand(server.items().snapshotOf(event.getMainHandItem()));
        }
        if (!off.equals(event.getOffHandItem())) {
            swap.offHand(server.items().snapshotOf(event.getOffHandItem()));
        }
    }

    void onPickItem(PickItem pick) {
        if (!manager.hasListeners(PlayerPickItemEvent.class)) {
            return;
        }
        PlayerPickItemEvent event =
                new PlayerPickItemEvent(
                        server.objects().player(pick.player()),
                        pick.targetSlot(),
                        pick.sourceSlot());
        manager.callEvent(event);
        pick.cancelled(event.isCancelled());
        pick.targetSlot(event.getTargetSlot());
        pick.sourceSlot(event.getSourceSlot());
    }

    void onArmorChange(ArmorChange change) {
        if (!manager.hasListeners(PlayerArmorChangeEvent.class)) {
            return;
        }
        manager.callEvent(
                new PlayerArmorChangeEvent(
                        server.objects().player(change.player()),
                        PlayerArmorChangeEvent.SlotType.valueOf(change.slot().name()),
                        server.items().stack(change.previous()),
                        server.items().stack(change.current())));
    }

    void onArmorStand(ArmorStandManipulate manipulate) {
        if (!manager.hasListeners(PlayerArmorStandManipulateEvent.class)
                || !(server.objects().entity(manipulate.stand()) instanceof ArmorStand stand)) {
            return;
        }
        PlayerArmorStandManipulateEvent event =
                new PlayerArmorStandManipulateEvent(
                        server.objects().player(manipulate.player()),
                        stand,
                        server.items().stack(manipulate.playerItem()),
                        server.items().stack(manipulate.standItem()),
                        slot(manipulate.slot()),
                        manipulate.offHand() ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND);
        manager.callEvent(event);
        manipulate.cancelled(event.isCancelled());
    }

    void onFrame(ItemFrameChange change) {
        if (!manager.hasListeners(PlayerItemFrameChangeEvent.class)
                || !(server.objects().hanging(change.frame()) instanceof ItemFrame frame)) {
            return;
        }
        ItemStack item = server.items().stack(change.item());
        PlayerItemFrameChangeEvent event =
                new PlayerItemFrameChangeEvent(
                        server.objects().player(change.player()),
                        frame,
                        item.clone(),
                        PlayerItemFrameChangeEvent.ItemFrameChangeAction.valueOf(
                                change.action().name()));
        manager.callEvent(event);
        change.cancelled(event.isCancelled());
        if (!item.equals(event.getItemStack())) {
            change.item(server.items().snapshotOf(event.getItemStack()));
        }
    }

    void onFlowerPot(FlowerPot pot) {
        if (!manager.hasListeners(PlayerFlowerPotManipulateEvent.class)) {
            return;
        }
        Block block = block(pot.block());
        if (block == null) {
            return;
        }
        PlayerFlowerPotManipulateEvent event =
                new PlayerFlowerPotManipulateEvent(
                        server.objects().player(pot.player()),
                        block,
                        server.items().stack(pot.item()),
                        pot.placing());
        manager.callEvent(event);
        pot.cancelled(event.isCancelled());
    }

    void onLecternInsert(LecternInsert insert) {
        if (!manager.hasListeners(PlayerInsertLecternBookEvent.class)) {
            return;
        }
        Block block = block(insert.block());
        if (block == null) {
            return;
        }
        ItemStack book = server.items().stack(insert.book());
        PlayerInsertLecternBookEvent event =
                new PlayerInsertLecternBookEvent(
                        server.objects().player(insert.player()), block, book.clone());
        manager.callEvent(event);
        insert.cancelled(event.isCancelled());
        if (!book.equals(event.getBook())) {
            insert.book(server.items().snapshotOf(event.getBook()));
        }
    }

    void onLecternPage(LecternPage page) {
        if (!manager.hasListeners(PlayerLecternPageChangeEvent.class)) {
            return;
        }
        Block block = block(page.block());
        if (!(block instanceof ErisBlock at)) {
            return;
        }
        // A lectern has no state class of its own from getState: one for the event, as the take.
        ErisBlockData data = (ErisBlockData) at.getBlockData();
        ItemStack book = server.items().stack(page.book());
        ErisLectern lectern =
                new ErisLectern(at, data, true, StateData.capture(at, data.blockKey(), true))
                        .holding(book);
        lectern.turnedTo(page.oldPage());
        PlayerLecternPageChangeEvent event =
                new PlayerLecternPageChangeEvent(
                        server.objects().player(page.player()),
                        lectern,
                        book,
                        page.newPage() < page.oldPage()
                                ? PlayerLecternPageChangeEvent.PageChangeDirection.LEFT
                                : PlayerLecternPageChangeEvent.PageChangeDirection.RIGHT,
                        page.oldPage(),
                        page.newPage());
        manager.callEvent(event);
        page.cancelled(event.isCancelled());
        page.newPage(event.getNewPage());
    }

    @SuppressWarnings("deprecation") // ItemStack#setType: keeps the data the snapshot carries
    void onEditBook(BookEdit edit) {
        if (!manager.hasListeners(PlayerEditBookEvent.class)) {
            return;
        }
        ItemStack previous = server.items().stack(edit.previous());
        ItemStack written = server.items().stack(edit.current());
        if (!(previous.getItemMeta() instanceof BookMeta before)
                || !(written.getItemMeta() instanceof BookMeta after)) {
            return;
        }
        boolean signing = edit.signing();
        PlayerEditBookEvent event =
                new PlayerEditBookEvent(
                        server.objects().player(edit.player()),
                        edit.slot(),
                        before,
                        after,
                        signing);
        BookMeta given = event.getNewBookMeta();
        manager.callEvent(event);
        edit.cancelled(event.isCancelled());
        BookMeta chosen = event.getNewBookMeta();
        if (event.isSigning() == signing && chosen.equals(given)) {
            return;
        }
        // The meta is put on the kind of book the handler asks for, which converts its content.
        Material type = event.isSigning() ? Material.WRITTEN_BOOK : Material.WRITABLE_BOOK;
        written.setType(type);
        written.setItemMeta(server.getItemFactory().asMetaFor(chosen, type));
        edit.current(server.items().snapshotOf(written));
        edit.signing(event.isSigning());
    }

    private Block block(BlockRef at) {
        ErisWorld world = server.objects().worldByKey(at.worldKey());
        return world == null ? null : world.getBlockAt(at.pos().x(), at.pos().y(), at.pos().z());
    }

    private static EquipmentSlot slot(EquipmentSlotKind slot) {
        return switch (slot) {
            case MAIN_HAND -> EquipmentSlot.HAND;
            case OFF_HAND -> EquipmentSlot.OFF_HAND;
            case FEET -> EquipmentSlot.FEET;
            case LEGS -> EquipmentSlot.LEGS;
            case CHEST -> EquipmentSlot.CHEST;
            case HEAD -> EquipmentSlot.HEAD;
        };
    }
}
