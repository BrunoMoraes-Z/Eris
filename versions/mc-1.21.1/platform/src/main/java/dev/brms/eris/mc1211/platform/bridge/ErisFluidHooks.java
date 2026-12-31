// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockFlow;
import dev.brms.eris.bridge.BlockForm;
import dev.brms.eris.bridge.BlockIgnite;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.PlayerBucket;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.FluidMixinSupport;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The fluid and bucket hooks of ADR-039, decided at the action site by the fluid Mixins after every
 * mod had its say, so a cancel is final. Each site's switch ({@link FluidMixinSupport}) is on only
 * while a plugin listens to an event that site can fire.
 */
final class ErisFluidHooks
        implements FluidMixinSupport.Place, FluidMixinSupport.Flow, FluidMixinSupport.Bucket {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final ErisFireHooks fire;
    private final SimpleHookPoint<BlockFlow> flowHook;
    private final SimpleHookPoint<BlockForm> formHook;
    private final SimpleHookPoint<PlayerBucket> bucketHook;
    private final ActivatingHookPoint<BlockFlow> flowActive;
    private final ActivatingHookPoint<BlockForm> formActive;
    private final ActivatingHookPoint<PlayerBucket> bucketActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // A level's key text: the game builds a new String on every ResourceLocation#toString.
    private final Map<ResourceKey<Level>, String> worldKeys = new ConcurrentHashMap<>();
    // Guarded by this.
    private boolean closed;

    ErisFluidHooks(ErisGameBridge bridge, System.Logger logger, ErisFireHooks fire) {
        this.bridge = bridge;
        this.logger = logger;
        this.fire = fire;
        this.flowHook = new SimpleHookPoint<>("block.flow", logger);
        this.formHook = new SimpleHookPoint<>("block.form", logger);
        this.bucketHook = new SimpleHookPoint<>("player.bucket", logger);
        this.flowActive = new ActivatingHookPoint<>(flowHook, this::sync);
        this.formActive = new ActivatingHookPoint<>(formHook, this::sync);
        this.bucketActive = new ActivatingHookPoint<>(bucketHook, this::sync);
    }

    HookPoint<BlockFlow> flow() {
        return flowActive;
    }

    HookPoint<BlockForm> form() {
        return formActive;
    }

    HookPoint<PlayerBucket> bucket() {
        return bucketActive;
    }

    /**
     * Sets the switches from the subscribers. The placement site serves two events, form and the
     * ignite of a fire result, so the fire hooks call this when their ignite subscribers change.
     */
    synchronized void sync() {
        if (closed) {
            return;
        }
        FluidMixinSupport.set(
                formHook.hasSubscribers() || fire.hasIgniteSubscribers() ? this : null,
                flowHook.hasSubscribers() ? this : null,
                bucketHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        FluidMixinSupport.clear(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris fluid hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    private String worldKey(Level level) {
        return worldKeys.computeIfAbsent(level.dimension(), key -> key.location().toString());
    }

    private static BlockCoord coord(BlockPos pos) {
        return new BlockCoord(pos.getX(), pos.getY(), pos.getZ());
    }

    private static BlockSide side(Direction direction) {
        return switch (direction) {
            case DOWN -> BlockSide.DOWN;
            case UP -> BlockSide.UP;
            case NORTH -> BlockSide.NORTH;
            case SOUTH -> BlockSide.SOUTH;
            case WEST -> BlockSide.WEST;
            case EAST -> BlockSide.EAST;
        };
    }

    @Override
    public boolean flowRefused(ServerLevel level, BlockPos source, Direction direction) {
        try {
            if (!flowHook.hasSubscribers()) {
                return false;
            }
            BlockFlow payload = new BlockFlow(worldKey(level), coord(source), side(direction));
            PromotionGuard.fire(flowHook, payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("flow", t);
            return false;
        }
    }

    @Override
    public BlockState placed(
            ServerLevel level, BlockPos pos, BlockPos liquidPos, BlockState placed) {
        try {
            boolean burns = placed.getBlock() instanceof BaseFireBlock;
            if (burns ? !fire.hasIgniteSubscribers() : !formHook.hasSubscribers()) {
                return placed;
            }
            // A result equal to what is there changes nothing: a mod reverted it.
            if (level.getBlockState(pos) == placed) {
                return placed;
            }
            if (burns) {
                return fire.igniteRefused(level, pos, BlockIgnite.Cause.LAVA, liquidPos, null)
                        ? level.getBlockState(pos)
                        : placed;
            }
            return formed(level, pos, placed);
        } catch (Throwable t) {
            failed("place", t);
            return placed;
        }
    }

    private BlockState formed(ServerLevel level, BlockPos pos, BlockState placed) {
        BlockForm payload =
                new BlockForm(worldKey(level), coord(pos), () -> McBlocks.format(placed));
        PromotionGuard.fire(formHook, payload);
        if (payload.cancelled()) {
            // What is there now: the caller writes it, which changes nothing.
            return level.getBlockState(pos);
        }
        if (!payload.edited()) {
            return placed;
        }
        Optional<BlockState> edited = McBlocks.parse(payload.newState());
        if (edited.isPresent()) {
            return edited.get();
        }
        if (failures.add("form.state")) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "A plugin set a block state on BlockFormEvent that does not parse; the game's"
                            + " own state is used: "
                            + payload.newState());
        }
        return placed;
    }

    @Override
    public boolean bucketRefused(
            ServerPlayer player,
            Level level,
            InteractionHand hand,
            BlockHitResult hit,
            boolean clickedHoldsIt) {
        try {
            if (!bucketHook.hasSubscribers()) {
                return false;
            }
            ItemStack held = player.getItemInHand(hand);
            if (!(held.getItem() instanceof BucketItem item)) {
                return false;
            }
            BlockPos clicked = hit.getBlockPos();
            BlockPos target = clicked;
            PlayerBucket.Kind kind;
            Item result;
            if (item.content == Fluids.EMPTY) {
                BlockState state = level.getBlockState(clicked);
                if (!mayFill(player, state)) {
                    return false;
                }
                kind = PlayerBucket.Kind.FILL;
                // A prediction: pickupBlock would change the world.
                result =
                        state.is(Blocks.POWDER_SNOW)
                                ? net.minecraft.world.item.Items.POWDER_SNOW_BUCKET
                                : state.getFluidState().getType().getBucket();
            } else {
                BlockPos beside = clicked.relative(hit.getDirection());
                target = clickedHoldsIt ? clicked : beside;
                if (!takes(player, level, target, item.content)) {
                    // BucketItem#emptyContents tries the block beside the clicked face next.
                    target = beside;
                    if (!takes(player, level, target, item.content)) {
                        return false;
                    }
                }
                kind = PlayerBucket.Kind.EMPTY;
                // As Paper 1.21.1 build 133: the empty bucket, also in creative mode, where
                // the player keeps the full one.
                result = net.minecraft.world.item.Items.BUCKET;
            }
            PlayerBucket payload =
                    new PlayerBucket(
                            bridge.wrap(player),
                            kind,
                            worldKey(level),
                            coord(target),
                            coord(clicked),
                            side(hit.getDirection()),
                            key(held.getItem()),
                            key(result),
                            hand == InteractionHand.OFF_HAND);
            bucketHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("bucket", t);
            return false;
        }
    }

    @Override
    public boolean cauldronRefused(
            ServerPlayer player,
            Level level,
            InteractionHand hand,
            BlockPos pos,
            Direction face,
            Item result,
            boolean fill) {
        try {
            if (!bucketHook.hasSubscribers()) {
                return false;
            }
            PlayerBucket payload =
                    new PlayerBucket(
                            bridge.wrap(player),
                            fill ? PlayerBucket.Kind.FILL : PlayerBucket.Kind.EMPTY,
                            worldKey(level),
                            coord(pos),
                            coord(pos),
                            side(face),
                            key(player.getItemInHand(hand).getItem()),
                            key(result),
                            hand == InteractionHand.OFF_HAND);
            bucketHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("bucket", t);
            return false;
        }
    }

    private static String key(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    /**
     * Whether an empty bucket may get something from {@code state}. A source may; a flowing liquid
     * block and a dry block of the game that only holds water may not. Any other pickup block of a
     * mod is asked about, although it may give nothing.
     */
    private static boolean mayFill(ServerPlayer player, BlockState state) {
        Block block = state.getBlock();
        if (!(block instanceof BucketPickup)) {
            return false;
        }
        // The one block of the game whose pickup depends on the player.
        if (block == Blocks.BARRIER && !player.isCreative()) {
            return false;
        }
        if (state.getFluidState().isSource()) {
            return true;
        }
        if (block instanceof LiquidBlock) {
            return false;
        }
        return !(block instanceof SimpleWaterloggedBlock
                && state.hasProperty(BlockStateProperties.WATERLOGGED)
                && !state.getValue(BlockStateProperties.WATERLOGGED)
                && BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft"));
    }

    /** Whether {@code BucketItem#emptyContents} would use the block at {@code pos}. */
    private static boolean takes(ServerPlayer player, Level level, BlockPos pos, Fluid content) {
        BlockState state = level.getBlockState(pos);
        return state.isAir()
                || state.canBeReplaced(content)
                || state.getBlock() instanceof LiquidBlockContainer container
                        && container.canPlaceLiquid(player, level, pos, state, content);
    }
}
