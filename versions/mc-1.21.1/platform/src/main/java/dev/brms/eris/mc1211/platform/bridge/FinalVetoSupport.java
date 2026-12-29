// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.mc1211.platform.DropSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

/**
 * The slow path of the ADR-031 wraps: what runs after a NeoForge hook method posted its event and
 * {@link FinalVerdicts#pending} was not zero. Each method takes the verdict recorded for that
 * event, and when a mod cleared it re-applies the cancel or deny, notes it ({@link
 * FinalVerdicts#undone}) and sends the client resync of the ADR table, once, on that path only.
 *
 * <p>The wraps call these methods and nothing else, so the Mixin handlers stay small enough for the
 * JIT to inline them. Nothing here throws into the game: a failing resync is logged once per event
 * class and the cancel still stands (ADR-031 section 3).
 */
public final class FinalVetoSupport {

    private static final System.Logger LOGGER = System.getLogger("eris.veto");
    static final java.util.Set<Class<?>> WARNED =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Receives the resync WARN; replaced only by tests. */
    static java.util.function.Consumer<String> warnSink =
            message -> LOGGER.log(System.Logger.Level.WARNING, message);

    private FinalVetoSupport() {}

    /**
     * The rows whose job is to cancel again (spawn, teleport, chat, damage, piston) and, for the
     * three value rows among them (damage amount, chat text, teleport destination), to re-apply the
     * plugin's edit first (ADR-031 Amendment A). The value bits never cancel anything.
     */
    public static void cancel(Event event) {
        int bits = FinalVerdicts.take(event);
        if (bits == 0) {
            return;
        }
        if ((bits & FinalVerdicts.VALUES) != 0) {
            reapplyValue(event, bits);
            // The slot is read once; do not keep the component or array reachable.
            FinalVerdicts.takenValue = null;
        }
        if ((bits & FinalVerdicts.CANCEL) != 0) {
            reassert(event);
        }
    }

    private static void reapplyValue(Event event, int bits) {
        if ((bits & FinalVerdicts.SET_AMOUNT) != 0
                && event instanceof LivingIncomingDamageEvent damage
                && !damage.isCanceled()) {
            float planned = FinalVerdicts.takenAmount;
            float current = damage.getAmount();
            if (current != planned) {
                if (current <= 0.0F) {
                    // A mod that zeroes the amount is vetoing the hit: the plugin cannot revive it.
                    FinalVerdicts.modVeto(event.getClass(), "damage amount set to zero or less");
                } else {
                    damage.setAmount(planned);
                    FinalVerdicts.valueUndone(event.getClass());
                }
            }
        } else if ((bits & FinalVerdicts.SET_TEXT) != 0
                && event instanceof ServerChatEvent chat
                && !chat.isCanceled()
                && FinalVerdicts.takenValue instanceof Component planned
                && chat.getMessage() != planned) {
            chat.setMessage(planned);
            FinalVerdicts.valueUndone(event.getClass());
        } else if ((bits & FinalVerdicts.SET_TARGET) != 0
                && event instanceof EntityTeleportEvent teleport
                && !teleport.isCanceled()
                && (teleport.getTargetX() != FinalVerdicts.takenX
                        || teleport.getTargetY() != FinalVerdicts.takenY
                        || teleport.getTargetZ() != FinalVerdicts.takenZ)) {
            teleport.setTargetX(FinalVerdicts.takenX);
            teleport.setTargetY(FinalVerdicts.takenY);
            teleport.setTargetZ(FinalVerdicts.takenZ);
            FinalVerdicts.valueUndone(event.getClass());
        }
    }

    /** Row 1, block break: the cancel, plus the block entity data the client may have lost. */
    public static void blockBreak(Event event) {
        if (FinalVerdicts.take(event) == 0 || !reassert(event)) {
            return;
        }
        try {
            BlockEvent.BreakEvent breakEvent = (BlockEvent.BreakEvent) event;
            if (breakEvent.getPlayer() instanceof ServerPlayer player) {
                BlockEntity entity = breakEvent.getLevel().getBlockEntity(breakEvent.getPos());
                var packet = entity == null ? null : entity.getUpdatePacket();
                if (packet != null) {
                    player.connection.send(packet);
                }
            }
        } catch (Throwable t) {
            resyncFailed(event, t);
        }
    }

    /**
     * Row 2, block drops: cancelled and, when a plugin cleared them, still empty; the experience a
     * plugin set stays unless a mod cancelled the drops (V7); the removals, replacements and
     * additions of a plugin's {@code BlockDropItemEvent} stay while every other entry, the ones a
     * mod added, is left alone (V3); a break whose drops a plugin switched off still pops its
     * experience, as Paper does.
     */
    public static void blockDrops(Event event) {
        int bits = FinalVerdicts.take(event);
        Object value = FinalVerdicts.takenValue;
        FinalVerdicts.takenValue = null;
        if (bits == 0) {
            return;
        }
        if ((bits & FinalVerdicts.SET_XP) != 0
                && event instanceof BlockDropsEvent drops
                && !drops.isCanceled()
                && drops.getDroppedExperience() != FinalVerdicts.takenInt) {
            drops.setDroppedExperience(FinalVerdicts.takenInt);
            FinalVerdicts.valueUndone(event.getClass());
        }
        if ((bits & FinalVerdicts.CANCEL) != 0) {
            reassert(event);
        }
        if ((bits & FinalVerdicts.SET_DROPS) != 0
                && value instanceof FinalVerdicts.DropEdits edits
                && event instanceof BlockDropsEvent drops
                && !drops.isCanceled()) {
            reapplyDrops(drops, edits);
        }
        if ((bits & FinalVerdicts.CLEAR_DROPS) != 0 && event instanceof BlockDropsEvent drops) {
            drops.getDrops().clear();
        }
        if ((bits & FinalVerdicts.POP_XP) != 0
                && event instanceof BlockDropsEvent drops
                && drops.isCanceled()
                && drops.getDroppedExperience() > 0) {
            // NeoForge skips the experience of a cancelled drops event; Bukkit's
            // setDropItems(false)
            // keeps it (verified in Paper 1.21.1 build 133).
            popExperience(drops);
        }
    }

    private static void popExperience(BlockDropsEvent drops) {
        drops.getState()
                .getBlock()
                .popExperience(drops.getLevel(), drops.getPos(), drops.getDroppedExperience());
    }

    /**
     * Puts a plugin's drop edits back after the mods ran: removed entities leave the list again, a
     * replaced entity gets the plugin's stack again, an added entity that is gone returns. Nothing
     * else is touched, so what a mod added stays.
     */
    private static void reapplyDrops(BlockDropsEvent event, FinalVerdicts.DropEdits edits) {
        var drops = event.getDrops();
        boolean changed = false;
        for (ItemEntity removed : edits.removed()) {
            for (int i = drops.size() - 1; i >= 0; i--) {
                if (drops.get(i) == removed) {
                    drops.remove(i);
                    changed = true;
                }
            }
        }
        for (int i = 0; i < edits.replaced().length; i++) {
            ItemEntity entity = edits.replaced()[i];
            ItemStack planned = edits.replacedStacks()[i];
            if (contains(drops, entity) && !ItemStack.matches(entity.getItem(), planned)) {
                entity.setItem(planned);
                changed = true;
            }
        }
        for (ItemEntity added : edits.added()) {
            if (!contains(drops, added)) {
                drops.add(added);
                changed = true;
            }
        }
        if (changed) {
            FinalVerdicts.valueUndone(event.getClass());
        }
    }

    private static boolean contains(java.util.List<ItemEntity> drops, ItemEntity entity) {
        for (int i = 0; i < drops.size(); i++) {
            if (drops.get(i) == entity) {
                return true;
            }
        }
        return false;
    }

    /** Row 3, block place: the cancel, plus the held stack the client predicted it used. */
    public static void blockPlace(Event event) {
        if (FinalVerdicts.take(event) == 0 || !reassert(event)) {
            return;
        }
        try {
            if (((BlockEvent.EntityPlaceEvent) event).getEntity() instanceof ServerPlayer player) {
                player.containerMenu.sendAllDataToRemote();
            }
        } catch (Throwable t) {
            resyncFailed(event, t);
        }
    }

    /** Rows 9 and 10 for the interactions with a block or an item. */
    public static void interact(Event event) {
        int bits = FinalVerdicts.take(event);
        if (bits == 0) {
            return;
        }
        boolean undone = false;
        if ((bits & FinalVerdicts.CANCEL) != 0
                && event instanceof ICancellableEvent cancellable
                && !cancellable.isCanceled()) {
            cancellable.setCanceled(true);
            undone = true;
        }
        if (event instanceof PlayerInteractEvent.RightClickBlock click) {
            if ((bits & FinalVerdicts.USE_BLOCK_DENIED) != 0
                    && click.getUseBlock() != TriState.FALSE) {
                click.setUseBlock(TriState.FALSE);
                undone = true;
            }
            if ((bits & FinalVerdicts.USE_ITEM_DENIED) != 0
                    && click.getUseItem() != TriState.FALSE) {
                click.setUseItem(TriState.FALSE);
                undone = true;
            }
        } else if (event instanceof PlayerInteractEvent.LeftClickBlock click) {
            if ((bits & FinalVerdicts.USE_BLOCK_DENIED) != 0
                    && click.getUseBlock() != TriState.FALSE) {
                click.setUseBlock(TriState.FALSE);
                undone = true;
            }
            if ((bits & FinalVerdicts.USE_ITEM_DENIED) != 0
                    && click.getUseItem() != TriState.FALSE) {
                click.setUseItem(TriState.FALSE);
                undone = true;
            }
        }
        if (!undone) {
            return;
        }
        FinalVerdicts.undone(event.getClass());
        try {
            PlayerInteractEvent interact = (PlayerInteractEvent) event;
            if (interact.getEntity() instanceof ServerPlayer player) {
                BlockPos pos = interact.getPos();
                // The client predicted a placement or a GUI next to the clicked block, and the
                // break progress on it.
                player.connection.send(new ClientboundBlockUpdatePacket(interact.getLevel(), pos));
                if (interact instanceof PlayerInteractEvent.RightClickBlock right) {
                    player.connection.send(
                            new ClientboundBlockUpdatePacket(
                                    interact.getLevel(), pos.relative(right.getFace())));
                } else if (interact instanceof PlayerInteractEvent.LeftClickBlock left
                        && left.getFace() != null) {
                    player.connection.send(
                            new ClientboundBlockUpdatePacket(
                                    interact.getLevel(), pos.relative(left.getFace())));
                }
                player.containerMenu.sendAllDataToRemote();
            }
        } catch (Throwable t) {
            resyncFailed(event, t);
        }
    }

    /** Row 10, interaction with an entity: the cancel plus the entity and the held stack. */
    public static void interactEntity(Event event) {
        if (FinalVerdicts.take(event) == 0 || !reassert(event)) {
            return;
        }
        try {
            PlayerInteractEvent interact = (PlayerInteractEvent) event;
            if (interact.getEntity() instanceof ServerPlayer player) {
                Entity target = interactTarget(interact);
                if (target != null) {
                    var values = target.getEntityData().getNonDefaultValues();
                    if (values != null) {
                        player.connection.send(
                                new ClientboundSetEntityDataPacket(target.getId(), values));
                    }
                    if (target.isVehicle() || target.isPassenger()) {
                        Entity vehicle = target.isPassenger() ? target.getVehicle() : target;
                        player.connection.send(new ClientboundSetPassengersPacket(vehicle));
                    }
                }
                player.containerMenu.sendAllDataToRemote();
            }
        } catch (Throwable t) {
            resyncFailed(event, t);
        }
    }

    private static Entity interactTarget(PlayerInteractEvent event) {
        if (event instanceof PlayerInteractEvent.EntityInteract e) {
            return e.getTarget();
        }
        if (event instanceof PlayerInteractEvent.EntityInteractSpecific e) {
            return e.getTarget();
        }
        return null;
    }

    /**
     * Row 12, explosion: the blocks a plugin removed stay removed (V4) and the list stays empty
     * when a plugin emptied it.
     */
    public static void explosion(Event event) {
        int bits = FinalVerdicts.take(event);
        Object taken = FinalVerdicts.takenValue;
        FinalVerdicts.takenValue = null;
        if ((bits & FinalVerdicts.SET_BLOCKS) != 0
                && taken instanceof long[] removed
                && event instanceof ExplosionEvent.Detonate detonate) {
            var blocks = detonate.getAffectedBlocks();
            boolean changed = false;
            for (int i = blocks.size() - 1; i >= 0; i--) {
                if (java.util.Arrays.binarySearch(removed, blocks.get(i).asLong()) >= 0) {
                    blocks.remove(i);
                    changed = true;
                }
            }
            if (changed) {
                FinalVerdicts.valueUndone(event.getClass());
            }
        }
        if ((bits & FinalVerdicts.CLEAR_BLOCKS) != 0
                && event instanceof ExplosionEvent.Detonate detonate) {
            var blocks = detonate.getAffectedBlocks();
            if (!blocks.isEmpty()) {
                blocks.clear();
                FinalVerdicts.undone(event.getClass());
            }
        }
    }

    /** Row 17, item toss: the cancel, the inventory resync and the stack back to the player. */
    public static void toss(Event event) {
        int bits = FinalVerdicts.take(event);
        if (bits == 0) {
            return;
        }
        if ((bits & FinalVerdicts.CANCEL) != 0) {
            reassert(event);
        }
        if ((bits & FinalVerdicts.RETURN_STACK) == 0
                || !(event instanceof ItemTossEvent toss)
                || !toss.isCanceled()) {
            return;
        }
        try {
            Player player = toss.getPlayer();
            ItemEntity entity = toss.getEntity();
            ItemStack stack = entity.getItem();
            if (!stack.isEmpty() && player instanceof ServerPlayer owner) {
                giveBack(owner, stack);
                entity.setItem(ItemStack.EMPTY);
            }
            if (player instanceof ServerPlayer serverPlayer) {
                serverPlayer.containerMenu.sendAllDataToRemote();
            }
        } catch (Throwable t) {
            resyncFailed(event, t);
        }
    }

    /**
     * Puts a cancelled drop back without ever dropping it through a cancellable path, which would
     * ask the plugin again, without end: the inventory first, as Paper 1.21.1 build 133 does, then
     * the free cursor of the window whose click threw it. Paper discards what still does not fit;
     * Eris leaves it in the world, for that player only to pick up.
     */
    private static void giveBack(ServerPlayer player, ItemStack stack) {
        ItemStack rest = stack;
        // A handler may have respawned the player: the object that dropped is then a dead copy.
        // A mod's fake player is never removed and may share a real player's id.
        ServerPlayer current =
                player.isRemoved()
                        ? player.server.getPlayerList().getPlayer(player.getUUID())
                        : null;
        ServerPlayer holder = current != null ? current : player;
        // Not isAlive(): that is false too while a healthy player changes dimension.
        boolean keeps =
                !player.hasDisconnected()
                        && (!player.isDeadOrDying()
                                || player.serverLevel()
                                        .getGameRules()
                                        .getBoolean(GameRules.RULE_KEEPINVENTORY));
        if (keeps) {
            rest = toClickCursor(holder, toInventory(holder.getInventory(), rest));
        }
        if (!rest.isEmpty() && rest != DropSupport.conjured()) {
            // The three-argument drop posts no ItemTossEvent.
            // Where the player is now, or where the items were lost by dying or leaving.
            ItemEntity left = (keeps ? holder : player).drop(rest, false, false);
            if (left != null) {
                left.setTarget(player.getUUID());
            }
        }
    }

    /** Returns what did not fit. */
    private static ItemStack toInventory(Inventory inventory, ItemStack stack) {
        // Paper puts it back where it was taken from when the slot is free.
        if (inventory.getSelected().isEmpty()) {
            inventory.setItem(inventory.selected, stack);
            return ItemStack.EMPTY;
        }
        while (!stack.isEmpty()) {
            int slot = inventory.getSlotWithRemainingSpace(stack);
            if (slot == -1) {
                slot = inventory.getFreeSlot();
            }
            if (slot == -1) {
                break;
            }
            inventory.add(
                    slot,
                    stack.split(stack.getMaxStackSize() - inventory.getItem(slot).getCount()));
        }
        return stack;
    }

    /** Returns what did not fit. */
    private static ItemStack toClickCursor(ServerPlayer player, ItemStack stack) {
        AbstractContainerMenu menu = DropSupport.click();
        if (stack.isEmpty() || menu == null || menu != player.containerMenu) {
            return stack;
        }
        ItemStack carried = menu.getCarried();
        if (carried.isEmpty()) {
            menu.setCarried(stack);
            return ItemStack.EMPTY;
        }
        if (ItemStack.isSameItemSameComponents(carried, stack)) {
            int moved =
                    Math.max(
                            0,
                            Math.min(
                                    stack.getCount(),
                                    carried.getMaxStackSize() - carried.getCount()));
            carried.grow(moved);
            stack.shrink(moved);
        }
        return stack;
    }

    /** Row 18, item pickup: the deny, even when a mod answered TRUE. */
    public static void pickup(Event event) {
        int bits = FinalVerdicts.take(event);
        if ((bits & FinalVerdicts.DENY_PICKUP) != 0
                && event instanceof ItemEntityPickupEvent.Pre pre
                && pre.canPickup() != TriState.FALSE) {
            pre.setCanPickup(TriState.FALSE);
            FinalVerdicts.undone(event.getClass());
        }
    }

    /** Cancels again when a mod cleared the cancel; true when it had to. */
    private static boolean reassert(Event event) {
        if (event instanceof ICancellableEvent cancellable && !cancellable.isCanceled()) {
            cancellable.setCanceled(true);
            FinalVerdicts.undone(event.getClass());
            return true;
        }
        return false;
    }

    private static void resyncFailed(Event event, Throwable t) {
        if (WARNED.add(event.getClass())) {
            warnSink.accept(
                    "Eris could not resync the client after re-applying a plugin cancel on "
                            + event.getClass().getSimpleName()
                            + " (the cancel stands): "
                            + t);
        }
    }
}
