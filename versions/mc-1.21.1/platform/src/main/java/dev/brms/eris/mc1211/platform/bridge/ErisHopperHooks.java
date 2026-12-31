// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.InventoryMove;
import dev.brms.eris.bridge.InventoryPickup;
import dev.brms.eris.bridge.ItemEndpoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import dev.brms.eris.mc1211.platform.HopperMixinSupport;
import java.util.AbstractList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.DropperBlockEntity;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * The hopper hooks of ADR-039 ({@code InventoryMoveItemEvent}, {@code InventoryPickupItemEvent}),
 * decided at the action site after the target accepted the item and before it receives it.
 *
 * <p>Eris holds no item: a refusal takes the game's own branch for a target that does not take it,
 * which puts the item back. The one exception is a block that was removed while a plugin was asked:
 * it takes nothing more, and an item in transit that would go back into it is dropped where it was.
 * A plugin may change either inventory while it is asked, and the game then goes on with what it
 * read before, so after an allow the destination (and, for a handler pull, the source) is read
 * again and any difference refuses the move. A plugin's change of the slot a push takes from is
 * overwritten when the game puts the item back, as with every server that asks with the item
 * already taken.
 */
final class ErisHopperHooks implements HopperMixinSupport.Move, HopperMixinSupport.Pickup {

    /** The hopper's wait after a refused move, the game's own cooldown after a move. */
    private static final int REFUSED_COOLDOWN = 8;

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<InventoryMove> moveHook;
    private final SimpleHookPoint<InventoryPickup> pickupHook;
    private final ActivatingHookPoint<InventoryMove> moveActive;
    private final ActivatingHookPoint<InventoryPickup> pickupActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    private final Map<ResourceKey<Level>, String> worldKeys = new ConcurrentHashMap<>();
    // Guarded by this.
    private boolean closed;

    // Server thread only: the last refused attempt. While it matches, further slots and the
    // vanilla fallback are refused without asking again, so a plugin sees one event per attempt.
    private Object refusedInitiator;
    private boolean refusedPush;
    private long refusedAt;

    ErisHopperHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.moveHook = new SimpleHookPoint<>("inventory.move", logger);
        this.pickupHook = new SimpleHookPoint<>("inventory.pickup", logger);
        this.moveActive = new ActivatingHookPoint<>(moveHook, this::sync);
        this.pickupActive = new ActivatingHookPoint<>(pickupHook, this::sync);
    }

    HookPoint<InventoryMove> moveItem() {
        return moveActive;
    }

    HookPoint<InventoryPickup> pickupItem() {
        return pickupActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        refusedInitiator = null;
        HopperMixinSupport.set(
                moveHook.hasSubscribers() ? this : null, pickupHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        refusedInitiator = null;
        HopperMixinSupport.clear(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris hopper hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    // --- moves ---------------------------------------------------------------------------

    @Override
    public boolean pushRefused(
            BlockEntity source,
            Object destination,
            IItemHandler handler,
            ItemStack stack,
            int slot) {
        try {
            ServerLevel level = serverLevel(source.getLevel());
            if (level == null) {
                return false;
            }
            if (source.isRemoved()) {
                return refusedFromRemoved(source, stack);
            }
            if (refusedBefore(level, source, true)) {
                return true;
            }
            // The game inserts only into an empty slot or onto the same item.
            ItemStack before = handler.getStackInSlot(slot);
            boolean wasEmpty = before.isEmpty();
            if (!wasEmpty && !ItemStack.isSameItemSameComponents(before, stack)) {
                return false;
            }
            Entity entity = destination instanceof Entity e ? e : null;
            BlockPos at = null;
            if (destination instanceof BlockEntity block) {
                at = block.getBlockPos();
            } else if (entity == null) {
                Direction facing = facing(source.getBlockState());
                if (facing == null) {
                    return false;
                }
                at = source.getBlockPos().relative(facing);
            }
            BlockState state = at == null ? null : level.getBlockState(at);
            BlockEntity there = destination instanceof BlockEntity block ? block : null;
            ItemEndpoint from = block(level, source.getBlockPos(), container(source));
            ItemEndpoint to =
                    entity != null
                            ? entity(entity)
                            : block(level, at, container(level, at, state, there));
            boolean refused =
                    ask(from, to, true, stack)
                            || (entity != null
                                    ? !entity.isAlive()
                                    : changed(level, at, state, there))
                            || (wasEmpty && !handler.getStackInSlot(slot).isEmpty())
                            || !handler.insertItem(slot, stack, true).isEmpty();
            if (source.isRemoved()) {
                return sourceRemoved(level, source, stack, refused);
            }
            return refused && refuse(level, source, true);
        } catch (Throwable t) {
            failed("push", t);
            return false;
        }
    }

    @Override
    public boolean pullRefused(
            Hopper hopper,
            Object sourceOwner,
            IItemHandler handler,
            int handlerSlot,
            int hopperSlot,
            ItemStack simulated) {
        try {
            ServerLevel level = serverLevel(levelOf(hopper));
            if (level == null) {
                return false;
            }
            if (refusedBefore(level, hopper, false)) {
                return true;
            }
            ItemStack before = hopper.getItem(hopperSlot);
            boolean wasEmpty = before.isEmpty();
            if (!wasEmpty && !hopperSlotTakes(hopper, before, simulated)) {
                return false;
            }
            Entity entity = sourceOwner instanceof Entity e ? e : null;
            BlockEntity there = sourceOwner instanceof BlockEntity block ? block : null;
            BlockPos at = null;
            if (entity == null) {
                at =
                        there != null
                                ? there.getBlockPos()
                                : BlockPos.containing(
                                        hopper.getLevelX(),
                                        hopper.getLevelY() + 1.0,
                                        hopper.getLevelZ());
            }
            BlockState state = at == null ? null : level.getBlockState(at);
            ItemEndpoint from =
                    entity != null
                            ? entity(entity)
                            : block(level, at, container(level, at, state, there));
            ItemStack item = simulated.copy();
            boolean refused = ask(from, hopperEnd(level, hopper), false, item);
            if (!refused) {
                ItemStack again = handler.extractItem(handlerSlot, 1, true);
                ItemStack now = hopper.getItem(hopperSlot);
                refused =
                        (entity != null ? !entity.isAlive() : changed(level, at, state, there))
                                || gone(hopper)
                                || !ItemStack.isSameItemSameComponents(again, item)
                                || (wasEmpty
                                        ? !now.isEmpty()
                                        : now != before || !hopperSlotTakes(hopper, now, item))
                                || !hopper.canPlaceItem(hopperSlot, again);
            }
            return refused && refuse(level, hopper, false);
        } catch (Throwable t) {
            failed("pull", t);
            return false;
        }
    }

    @Override
    public boolean containerRefused(
            Container source,
            Container destination,
            ItemStack stack,
            int slot,
            Direction direction) {
        try {
            boolean push = direction != null;
            Object initiator = push ? source : destination;
            // A mod may call the game's transfer with containers of its own: an end that has no
            // place in a world is not asked about.
            if (!push && !(destination instanceof Hopper)) {
                return false;
            }
            ServerLevel level = serverLevel(levelOf(initiator));
            if (level == null) {
                return false;
            }
            if (push && source instanceof BlockEntity block && block.isRemoved()) {
                return refusedFromRemoved(block, stack);
            }
            if (refusedBefore(level, initiator, push)) {
                return true;
            }
            ItemStack before = destination.getItem(slot);
            boolean wasEmpty = before.isEmpty();
            if (!wasEmpty && !containerSlotTakes(before, stack)) {
                return false;
            }
            Container other = push ? destination : source;
            Entity entity = other instanceof Entity e ? e : null;
            BlockPos at = null;
            if (entity == null) {
                if (other instanceof BlockEntity block) {
                    at = block.getBlockPos();
                } else if (push) {
                    at = posOf(source).relative(direction.getOpposite());
                } else {
                    Hopper hopper = (Hopper) destination;
                    at =
                            BlockPos.containing(
                                    hopper.getLevelX(),
                                    hopper.getLevelY() + 1.0,
                                    hopper.getLevelZ());
                }
            }
            BlockState state = at == null ? null : level.getBlockState(at);
            BlockEntity there = at == null ? null : level.getBlockEntity(at);
            ItemEndpoint otherEnd =
                    entity != null ? entity(entity) : block(level, at, Optional.of(wrap(other)));
            ItemEndpoint from;
            ItemEndpoint to;
            if (push) {
                from = end(level, source);
                to = otherEnd;
            } else {
                from = otherEnd;
                to = hopperEnd(level, (Hopper) destination);
            }
            boolean refused = ask(from, to, push, stack);
            if (!refused) {
                ItemStack now = destination.getItem(slot);
                // The item has already left the source, so a refusal puts it back there: only
                // the destination may turn an allow into one. For a push that is the other end,
                // for a pull the hopper itself.
                boolean destinationGone =
                        push
                                ? (entity != null
                                        ? !entity.isAlive()
                                        : changed(level, at, state, there))
                                : gone(initiator);
                refused =
                        destinationGone
                                || (wasEmpty
                                        ? !now.isEmpty()
                                        : now != before || !containerSlotTakes(now, stack))
                                || !destination.canPlaceItem(slot, stack)
                                || (destination instanceof WorldlyContainer sided
                                        && !sided.canPlaceItemThroughFace(slot, stack, direction));
            }
            if (push && source instanceof BlockEntity block && block.isRemoved()) {
                return sourceRemoved(level, block, stack, refused);
            }
            // A pull puts a refused item back into its source; a removed one cannot take it.
            if (refused
                    && !push
                    && (entity != null ? !entity.isAlive() : there != null && there.isRemoved())) {
                drop(level, entity != null ? entity.blockPosition() : at, stack);
            }
            return refused && refuse(level, initiator, push);
        } catch (Throwable t) {
            failed("move", t);
            return false;
        }
    }

    /**
     * A plugin removed the block that pushes while it was asked, and the block dropped what it
     * held. A hopper's item in transit was not in it: an allowed move goes on, a refused one drops
     * the item, which the game would put back into the removed block. A dropper's item and a
     * crafter's ingredients were still in them, so their move is refused whatever the answer, and
     * the crafter's result, which the game would otherwise throw out, is emptied. Results already
     * moved by earlier questions of the same craft stay moved.
     */
    private boolean sourceRemoved(
            ServerLevel level, BlockEntity source, ItemStack stack, boolean refused) {
        if (source instanceof DropperBlockEntity || source instanceof CrafterBlockEntity) {
            refusedFromRemoved(source, stack);
        } else if (!refused) {
            return false;
        } else if (source instanceof HopperBlockEntity) {
            drop(level, source.getBlockPos(), stack);
        }
        return refuse(level, source, true);
    }

    /** The answer for any further move of a removed block in the same attempt. Returns true. */
    private static boolean refusedFromRemoved(BlockEntity source, ItemStack stack) {
        if (source instanceof CrafterBlockEntity) {
            stack.setCount(0);
        }
        return true;
    }

    private static void drop(ServerLevel level, BlockPos at, ItemStack stack) {
        Containers.dropItemStack(level, at.getX(), at.getY(), at.getZ(), stack.copy());
    }

    private boolean ask(ItemEndpoint from, ItemEndpoint to, boolean push, ItemStack stack) {
        InventoryMove payload =
                new InventoryMove(from, to, push, () -> bridge.itemCodec().snapshot(stack));
        moveHook.fire(payload);
        return payload.cancelled();
    }

    private boolean refusedBefore(ServerLevel level, Object initiator, boolean push) {
        return initiator == refusedInitiator
                && push == refusedPush
                && level.getGameTime() == refusedAt;
    }

    /** Records the refusal and makes a refused hopper wait, as after a move. Returns true. */
    private boolean refuse(ServerLevel level, Object initiator, boolean push) {
        refusedInitiator = initiator;
        refusedPush = push;
        refusedAt = level.getGameTime();
        if (initiator instanceof HopperBlockEntity hopper) {
            hopper.setCooldown(REFUSED_COOLDOWN);
        }
        return true;
    }

    /** Whether the hopper's own condition of {@code extractHook} lets one more item on. */
    private static boolean hopperSlotTakes(Hopper hopper, ItemStack there, ItemStack moved) {
        return there.getCount() < there.getMaxStackSize()
                && there.getCount() < hopper.getMaxStackSize()
                && ItemStack.isSameItemSameComponents(moved, there);
    }

    /** Whether {@code tryMoveInItem} would merge anything onto {@code there}. */
    private static boolean containerSlotTakes(ItemStack there, ItemStack moved) {
        return there.getCount() < moved.getMaxStackSize()
                && ItemStack.isSameItemSameComponents(there, moved);
    }

    /** Whether the block of an end is no longer the one that was asked about. */
    private static boolean changed(
            ServerLevel level, BlockPos at, BlockState state, BlockEntity there) {
        return level.getBlockState(at) != state
                || (there != null && level.getBlockEntity(at) != there);
    }

    private static boolean gone(Object initiator) {
        return initiator instanceof BlockEntity block
                ? block.isRemoved()
                : initiator instanceof Entity entity && !entity.isAlive();
    }

    // --- pickups -------------------------------------------------------------------------

    @Override
    public boolean pickupRefused(Hopper hopper, ItemEntity item) {
        try {
            ServerLevel level = serverLevel(levelOf(hopper));
            if (level == null || !pickupHook.hasSubscribers()) {
                return false;
            }
            if (gone(hopper) || !item.isAlive() || item.getItem().isEmpty()) {
                return true;
            }
            InventoryPickup payload =
                    new InventoryPickup(hopperEnd(level, hopper), bridge.entity(item));
            pickupHook.fire(payload);
            // A plugin may have removed the item it was asked about (taking it would copy it) or
            // the hopper (taking it would lose it).
            return payload.cancelled()
                    || gone(hopper)
                    || !item.isAlive()
                    || item.getItem().isEmpty();
        } catch (Throwable t) {
            failed("pickup", t);
            return false;
        }
    }

    @Override
    public List<ItemEntity> asked(Hopper hopper, List<ItemEntity> found) {
        return new Asked(hopper, found);
    }

    /** The found items; iterating asks about each one as it is reached. */
    private final class Asked extends AbstractList<ItemEntity> {
        private final Hopper hopper;
        private final List<ItemEntity> found;

        Asked(Hopper hopper, List<ItemEntity> found) {
            this.hopper = hopper;
            this.found = found;
        }

        @Override
        public ItemEntity get(int index) {
            return found.get(index);
        }

        @Override
        public int size() {
            return found.size();
        }

        @Override
        public Iterator<ItemEntity> iterator() {
            Iterator<ItemEntity> all = found.iterator();
            return new Iterator<>() {
                private ItemEntity next;

                @Override
                public boolean hasNext() {
                    while (next == null && all.hasNext()) {
                        ItemEntity item = all.next();
                        if (!pickupRefused(hopper, item)) {
                            next = item;
                        }
                    }
                    return next != null;
                }

                @Override
                public ItemEntity next() {
                    if (!hasNext()) {
                        throw new NoSuchElementException();
                    }
                    ItemEntity item = next;
                    next = null;
                    return item;
                }
            };
        }
    }

    // --- endpoints -----------------------------------------------------------------------

    private static ServerLevel serverLevel(Level level) {
        // Nothing is asked inside a chunk promotion (PromotionGuard).
        return level == null || PromotionGuard.active()
                ? null
                : FireMixinSupport.serverLevel(level);
    }

    private static Level levelOf(Object end) {
        if (end instanceof BlockEntity block) {
            return block.getLevel();
        }
        return end instanceof Entity entity ? entity.level() : null;
    }

    private static BlockPos posOf(Object end) {
        return end instanceof BlockEntity block
                ? block.getBlockPos()
                : ((Entity) end).blockPosition();
    }

    private static Direction facing(BlockState state) {
        if (state.hasProperty(HopperBlock.FACING)) {
            return state.getValue(HopperBlock.FACING);
        }
        if (state.hasProperty(DispenserBlock.FACING)) {
            return state.getValue(DispenserBlock.FACING);
        }
        return state.hasProperty(BlockStateProperties.ORIENTATION)
                ? state.getValue(BlockStateProperties.ORIENTATION).front()
                : null;
    }

    private InventoryBridge wrap(Container container) {
        return McInventory.ofContainer(bridge, container, null);
    }

    private Optional<InventoryBridge> container(Object owner) {
        return owner instanceof Container container
                ? Optional.of(wrap(container))
                : Optional.empty();
    }

    /**
     * The container of a block end; a double chest is one inventory, as on the path without a
     * handler.
     */
    private Optional<InventoryBridge> container(
            ServerLevel level, BlockPos at, BlockState state, BlockEntity there) {
        if (there instanceof ChestBlockEntity && state.getBlock() instanceof ChestBlock chest) {
            Container both = ChestBlock.getContainer(chest, state, level, at, true);
            return container(both != null ? both : there);
        }
        return container(there);
    }

    private ItemEndpoint block(
            ServerLevel level, BlockPos at, Optional<InventoryBridge> container) {
        String world =
                worldKeys.computeIfAbsent(level.dimension(), key -> key.location().toString());
        return new ItemEndpoint.Block(
                new BlockRef(world, new BlockCoord(at.getX(), at.getY(), at.getZ())), container);
    }

    private ItemEndpoint entity(Entity entity) {
        return new ItemEndpoint.Entity(bridge.entity(entity), container(entity));
    }

    private ItemEndpoint end(ServerLevel level, Container container) {
        return container instanceof Entity entity
                ? entity(entity)
                : block(level, posOf(container), Optional.of(wrap(container)));
    }

    private ItemEndpoint hopperEnd(ServerLevel level, Hopper hopper) {
        if (hopper instanceof Entity entity) {
            return entity(entity);
        }
        return block(level, posOf(hopper), Optional.of(wrap(hopper)));
    }
}
