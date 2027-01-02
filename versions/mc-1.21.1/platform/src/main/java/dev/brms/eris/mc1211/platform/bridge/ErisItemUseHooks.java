// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockHarvest;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.BlockShear;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.BucketEntity;
import dev.brms.eris.bridge.EntityDropItem;
import dev.brms.eris.bridge.EntityNaming;
import dev.brms.eris.bridge.EntityPlacement;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.ItemUseHooks;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The hooks of entities and blocks turned into items (ADR-071 I4): {@code PlayerBucketEntityEvent}
 * and {@code PlayerBucketFishEvent}, {@code PlayerHarvestBlockEvent}, {@code
 * PlayerShearBlockEvent}, {@code PlayerNameEntityEvent}, {@code EntityPlaceEvent} and {@code
 * EntityDropItemEvent}. Every question comes before a stack moves, and a handler that removed or
 * changed what was asked about counts as a refusal. A hook that fails answers as if no plugin
 * listened.
 */
final class ErisItemUseHooks implements ItemUseHooks, ItemUseMixinSupport.Handler {

    // A handler that makes the same entity drop again is not asked forever.
    private static final int DROP_DEPTH = 8;

    private final ErisGameBridge bridge;
    private final SimpleHookPoint<BucketEntity> bucketHook;
    private final SimpleHookPoint<BlockHarvest> harvestHook;
    private final SimpleHookPoint<BlockShear> shearHook;
    private final SimpleHookPoint<EntityNaming> nameHook;
    private final SimpleHookPoint<EntityPlacement> placeHook;
    private final SimpleHookPoint<EntityDropItem> dropHook;
    private final ActivatingHookPoint<BucketEntity> bucketActive;
    private final ActivatingHookPoint<BlockHarvest> harvestActive;
    private final ActivatingHookPoint<BlockShear> shearActive;
    private final ActivatingHookPoint<EntityNaming> nameActive;
    private final ActivatingHookPoint<EntityPlacement> placeActive;
    private final ActivatingHookPoint<EntityDropItem> dropActive;
    private final System.Logger logger;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Server thread only: what is being asked about (ADR-070 rule 6).
    private final Set<Object> asking = new HashSet<>();
    private int drops;
    // The name tag a handler took out of the hand: the game offers that stack once more.
    private ItemStack taken;
    // Guarded by this.
    private boolean closed;

    ErisItemUseHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.bucketHook = new SimpleHookPoint<>("player.bucketEntity", logger);
        this.harvestHook = new SimpleHookPoint<>("player.harvest", logger);
        this.shearHook = new SimpleHookPoint<>("player.shearBlock", logger);
        this.nameHook = new SimpleHookPoint<>("player.nameEntity", logger);
        this.placeHook = new SimpleHookPoint<>("player.placeEntity", logger);
        this.dropHook = new SimpleHookPoint<>("entity.dropItem", logger);
        this.bucketActive = new ActivatingHookPoint<>(bucketHook, this::sync);
        this.harvestActive = new ActivatingHookPoint<>(harvestHook, this::sync);
        this.shearActive = new ActivatingHookPoint<>(shearHook, this::sync);
        this.nameActive = new ActivatingHookPoint<>(nameHook, this::sync);
        this.placeActive = new ActivatingHookPoint<>(placeHook, this::sync);
        this.dropActive = new ActivatingHookPoint<>(dropHook, this::sync);
    }

    @Override
    public HookPoint<BucketEntity> bucketEntity() {
        return bucketActive;
    }

    @Override
    public HookPoint<BlockHarvest> harvest() {
        return harvestActive;
    }

    @Override
    public HookPoint<BlockShear> shearBlock() {
        return shearActive;
    }

    @Override
    public HookPoint<EntityNaming> nameEntity() {
        return nameActive;
    }

    @Override
    public HookPoint<EntityPlacement> placeEntity() {
        return placeActive;
    }

    HookPoint<EntityDropItem> dropItem() {
        return dropActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        ItemUseMixinSupport.set(
                bucketHook.hasSubscribers() ? this : null,
                harvestHook.hasSubscribers() ? this : null,
                shearHook.hasSubscribers() ? this : null,
                nameHook.hasSubscribers() ? this : null,
                placeHook.hasSubscribers() ? this : null,
                dropHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        ItemUseMixinSupport.clear(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris item hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    private static BlockRef ref(ServerLevel level, BlockPos pos) {
        return new BlockRef(
                level.dimension().location().toString(),
                new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
    }

    private ItemSnapshot snapshot(ItemStack stack) {
        return bridge.itemCodec().snapshot(stack);
    }

    private static boolean gone(ServerPlayer player) {
        return ItemUseMixinSupport.left(player);
    }

    private static boolean offHand(InteractionHand hand) {
        return hand == InteractionHand.OFF_HAND;
    }

    /** Whether the hand still holds the same stack object with the same count. */
    private static boolean holds(
            ServerPlayer player, InteractionHand hand, ItemStack stack, int count) {
        return player.getItemInHand(hand) == stack && stack.getCount() == count;
    }

    @Override
    public ItemStack bucket(
            ServerPlayer player, InteractionHand hand, LivingEntity entity, ItemStack filled) {
        if (PromotionGuard.active()) {
            return filled;
        }
        if (!asking.add(entity)) {
            return null;
        }
        try {
            ItemStack held = player.getItemInHand(hand);
            int count = held.getCount();
            ItemSnapshot result = snapshot(filled);
            BucketEntity payload =
                    new BucketEntity(
                            bridge.wrap(player),
                            bridge.entity(entity),
                            snapshot(held),
                            result,
                            offHand(hand));
            bucketHook.fire(payload);
            if (payload.cancelled()
                    || !entity.isAlive()
                    || entity.isRemoved()
                    || gone(player)
                    || !holds(player, hand, held, count)) {
                return null;
            }
            if (payload.result() == result) {
                return filled;
            }
            // An empty bucket would take the water bucket and the entity for nothing.
            ItemStack edited = bridge.itemCodec().toStack(payload.result());
            // A stack over 99 cannot be saved, and the player with it.
            edited.limitSize(Item.ABSOLUTE_MAX_STACK_SIZE);
            return edited.isEmpty() ? null : edited;
        } catch (Throwable t) {
            failed("bucketEntity", t);
            return filled;
        } finally {
            asking.remove(entity);
        }
    }

    /** The stacks a plugin wrote, or {@code game} itself when the list is untouched. */
    private List<ItemStack> stacks(
            List<ItemSnapshot> before, List<ItemSnapshot> after, ItemStack game) {
        if (after.equals(before)) {
            return List.of(game);
        }
        List<ItemStack> edited = new ArrayList<>(after.size());
        for (ItemSnapshot item : after) {
            ItemStack stack = bridge.itemCodec().toStack(item);
            // A stack over what can be saved is split.
            while (!stack.isEmpty() && edited.size() < 256) {
                edited.add(stack.split(Math.min(stack.getCount(), 99)));
            }
        }
        return edited;
    }

    @Override
    public List<ItemStack> harvest(ServerPlayer player, Level world, BlockPos pos, ItemStack drop) {
        if (PromotionGuard.active()) {
            return List.of(drop);
        }
        if (!(world instanceof ServerLevel level)) {
            return List.of(drop);
        }
        BlockRef at = ref(level, pos);
        if (!asking.add(at)) {
            return null;
        }
        try {
            BlockState state = level.getBlockState(pos);
            List<ItemSnapshot> items = List.of(snapshot(drop));
            // The game picks berries with a use of the block, always reported as the main hand,
            // as Paper does.
            BlockHarvest payload = new BlockHarvest(bridge.wrap(player), at, false, items);
            harvestHook.fire(payload);
            if (payload.cancelled() || gone(player) || level.getBlockState(pos) != state) {
                return null;
            }
            return stacks(items, payload.items(), drop);
        } catch (Throwable t) {
            failed("harvest", t);
            return List.of(drop);
        } finally {
            asking.remove(at);
        }
    }

    @Override
    public List<ItemStack> shearBlock(
            ServerPlayer player, InteractionHand hand, Level world, BlockPos pos, ItemStack drop) {
        if (PromotionGuard.active()) {
            return List.of(drop);
        }
        if (!(world instanceof ServerLevel level)) {
            return List.of(drop);
        }
        BlockRef at = ref(level, pos);
        if (!asking.add(at)) {
            return null;
        }
        try {
            BlockState state = level.getBlockState(pos);
            ItemStack tool = player.getItemInHand(hand);
            int count = tool.getCount();
            int slot = offHand(hand) ? 40 : player.getInventory().selected;
            List<ItemSnapshot> items = List.of(snapshot(drop));
            BlockShear payload =
                    new BlockShear(
                            bridge.wrap(player),
                            at,
                            bridge.wrap(player).inventory().live(slot),
                            offHand(hand),
                            items);
            shearHook.fire(payload);
            if (payload.cancelled()
                    || gone(player)
                    || level.getBlockState(pos) != state
                    || !holds(player, hand, tool, count)) {
                return null;
            }
            return stacks(items, payload.drops(), drop);
        } catch (Throwable t) {
            failed("shearBlock", t);
            return List.of(drop);
        } finally {
            asking.remove(at);
        }
    }

    @Override
    public ItemUseMixinSupport.Naming name(
            ServerPlayer player,
            InteractionHand hand,
            ItemStack tag,
            LivingEntity target,
            Component name) {
        if (PromotionGuard.active()) {
            return ItemUseMixinSupport.Naming.UNEDITED;
        }
        // Nobody is asked for a player who left in an earlier offer of the same use.
        if (gone(player) || tag == taken && player.getItemInHand(hand) != tag) {
            return ItemUseMixinSupport.Naming.REFUSED;
        }
        if (!asking.add(target)) {
            return ItemUseMixinSupport.Naming.REFUSED;
        }
        try {
            // In creative the game passes a copy of the stack on, so the hand is read here.
            ItemStack held = player.getItemInHand(hand);
            int count = held.getCount();
            LivingEntityBridge wrapped = bridge.living(target);
            Optional<String> json =
                    Optional.of(Texts.toJson(name, bridge.server().registryAccess()));
            EntityNaming payload = new EntityNaming(bridge.wrap(player), wrapped, json, true);
            nameHook.fire(payload);
            if (player.getItemInHand(hand) != held) {
                taken = held;
            }
            if (payload.cancelled() || gone(player) || !holds(player, hand, held, count)) {
                return ItemUseMixinSupport.Naming.REFUSED;
            }
            LivingEntity chosen = target;
            if (payload.entity() != wrapped) {
                chosen =
                        payload.entity() instanceof McEntity other
                                        && other.handle() instanceof LivingEntity living
                                ? living
                                : null;
            }
            if (chosen == null || !chosen.isAlive() || chosen.isRemoved()) {
                return ItemUseMixinSupport.Naming.REFUSED;
            }
            if (chosen == target && payload.nameJson() == json && payload.persistent()) {
                return ItemUseMixinSupport.Naming.UNEDITED;
            }
            Component written =
                    payload.nameJson() == json
                            ? name
                            : payload.nameJson()
                                    .map(t -> Texts.json(t, bridge.server().registryAccess()))
                                    .orElse(null);
            return new ItemUseMixinSupport.Naming(
                    false, true, chosen, written, payload.persistent());
        } catch (Throwable t) {
            failed("nameEntity", t);
            return ItemUseMixinSupport.Naming.UNEDITED;
        } finally {
            asking.remove(target);
        }
    }

    @Override
    public boolean place(
            ServerPlayer player,
            InteractionHand hand,
            Entity placed,
            BlockPos clicked,
            Direction face) {
        if (PromotionGuard.active()) {
            return true;
        }
        if (!(placed.level() instanceof ServerLevel level)) {
            return true;
        }
        BlockRef at = ref(level, clicked);
        if (!asking.add(at)) {
            return false;
        }
        try {
            BlockState state = level.getBlockState(clicked);
            ItemStack held = player.getItemInHand(hand);
            int count = held.getCount();
            EntityPlacement payload =
                    new EntityPlacement(
                            bridge.wrap(player),
                            bridge.entity(placed),
                            at,
                            BlockSide.valueOf(face.name()),
                            offHand(hand));
            placeHook.fire(payload);
            return !payload.cancelled()
                    && !gone(player)
                    && !placed.isRemoved()
                    && level.getBlockState(clicked) == state
                    && holds(player, hand, held, count);
        } catch (Throwable t) {
            failed("placeEntity", t);
            return true;
        } finally {
            asking.remove(at);
        }
    }

    @Override
    public boolean drop(Entity dropper, ItemEntity item) {
        if (PromotionGuard.active()) {
            return true;
        }
        if (!(dropper.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread()
                || drops >= DROP_DEPTH) {
            return true;
        }
        drops++;
        try {
            EntityDropItem payload =
                    new EntityDropItem(bridge.entity(dropper), bridge.entity(item));
            dropHook.fire(payload);
            // A handler that removed the item entity has refused it.
            return !payload.cancelled() && !item.isRemoved();
        } catch (Throwable t) {
            failed("dropItem", t);
            return true;
        } finally {
            drops--;
        }
    }
}
