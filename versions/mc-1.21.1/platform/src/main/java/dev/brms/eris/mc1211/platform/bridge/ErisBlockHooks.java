// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockDispense;
import dev.brms.eris.bridge.BlockHooks;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Vec3d;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * Block break and place hooks (ADR-022). Both come from NeoForge events at {@code LOW} priority
 * (after mods), installed only while a plugin listens ({@link ActivatingHookPoint}); each listener
 * returns at once when its hook has no subscriber, when a mod already cancelled, off the server
 * thread, or when the actor is not a real player (fake players and entities are skipped until
 * ADR-016's policy API, the safe default).
 *
 * <p>Cancel is NeoForge's: {@code BreakEvent} cancel resends the block ({@code
 * CommonHooks.fireBlockBreak}); {@code EntityPlaceEvent} cancel makes {@code
 * CommonHooks.onPlaceItemIntoWorld} restore every captured block snapshot (block and block entity)
 * and the stack size (verified in 21.1.268). A changed experience amount or a switched-off item
 * drop of a break is handed to {@code BlockDropsEvent}, which fires inside the same break.
 */
final class ErisBlockHooks
        implements BlockHooks, dev.brms.eris.mc1211.platform.DispenserMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<BlockBreak> breakHook;
    private final SimpleHookPoint<BlockPlace> placeHook;
    private final ActivatingHookPoint<BlockBreak> breakActive;
    private final ActivatingHookPoint<BlockPlace> placeActive;
    private final Consumer<BlockEvent.BreakEvent> breakListener = this::onBreak;
    private final Consumer<BlockEvent.EntityPlaceEvent> placeListener = this::onPlace;
    private final Consumer<BlockDropsEvent> dropsListener = this::onDrops;
    private final java.util.Set<String> failures = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean breakOn;
    private boolean placeOn;
    private boolean closed;
    // Main thread only: the outcome of the break being processed, for BlockDropsEvent.
    private PendingDrops pending;

    /** The outcome of a plugin break, valid for the position and the tick of that break only. */
    private record PendingDrops(
            String worldKey, long pos, long tick, int exp, boolean dropItems, boolean expEdited) {}

    ErisBlockHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.breakHook = new SimpleHookPoint<>("block.break", logger);
        this.placeHook = new SimpleHookPoint<>("block.place", logger);
        this.breakActive = new ActivatingHookPoint<>(breakHook, this::sync);
        this.placeActive = new ActivatingHookPoint<>(placeHook, this::sync);
    }

    /**
     * Installs the dispenser handler (ADR-027): the Mixins record projectile sources while a
     * bridge, so a plugin runtime, is open, and post the event only while a plugin listens. Called
     * last in the bridge constructor, so a bridge that fails to build leaves nothing installed.
     */
    void install() {
        dev.brms.eris.mc1211.platform.DispenserMixinSupport.handler(this);
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        boolean wantBreak = breakHook.hasSubscribers();
        if (wantBreak && !breakOn) {
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOW, true, BlockEvent.BreakEvent.class, breakListener);
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOW, true, BlockDropsEvent.class, dropsListener);
        } else if (!wantBreak && breakOn) {
            NeoForge.EVENT_BUS.unregister(breakListener);
            NeoForge.EVENT_BUS.unregister(dropsListener);
        }
        breakOn = wantBreak;
        boolean wantPlace = placeHook.hasSubscribers();
        if (wantPlace && !placeOn) {
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOW, true, BlockEvent.EntityPlaceEvent.class, placeListener);
        } else if (!wantPlace && placeOn) {
            NeoForge.EVENT_BUS.unregister(placeListener);
        }
        placeOn = wantPlace;
    }

    synchronized void close() {
        closed = true;
        dev.brms.eris.mc1211.platform.DispenserMixinSupport.clear(this);
        if (breakOn) {
            NeoForge.EVENT_BUS.unregister(breakListener);
            NeoForge.EVENT_BUS.unregister(dropsListener);
        }
        if (placeOn) {
            NeoForge.EVENT_BUS.unregister(placeListener);
        }
        breakOn = placeOn = false;
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris block hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    @Override
    public HookPoint<BlockBreak> breakBlock() {
        return breakActive;
    }

    @Override
    public HookPoint<BlockPlace> placeBlock() {
        return placeActive;
    }

    // ADR-027 section 6: fired from the dispenser Mixin, which asks Handler#fire first.
    private final SimpleHookPoint<BlockDispense> dispenseHook =
            new SimpleHookPoint<>("block.dispense", System.getLogger("eris.block.dispense"));

    @Override
    public HookPoint<BlockDispense> dispense() {
        return dispenseHook;
    }

    @Override
    public dev.brms.eris.mc1211.platform.DispenserMixinSupport.Verdict fire(
            BlockSource source, ItemStack stack) {
        if (!dispenseHook.hasSubscribers()) {
            return null;
        }
        try {
            if (!source.level().getServer().isSameThread()) {
                return null;
            }
            Direction facing = source.state().getValue(DispenserBlock.FACING);
            BlockPos at = source.pos();
            Vec3d facingVector = new Vec3d(facing.getStepX(), facing.getStepY(), facing.getStepZ());
            ItemSnapshot before = bridge.itemCodec().snapshot(stack.copyWithCount(1));
            BlockDispense payload =
                    new BlockDispense(
                            worldKey(source.level()),
                            new BlockCoord(at.getX(), at.getY(), at.getZ()),
                            before,
                            facingVector);
            dispenseHook.fire(payload);
            if (payload.cancelled()) {
                return new dev.brms.eris.mc1211.platform.DispenserMixinSupport.Verdict(
                        true, null, null);
            }
            ItemStack edited = null;
            if (!before.equals(payload.item())) {
                ItemStack converted = bridge.itemCodec().toStack(payload.item());
                edited = converted.isEmpty() ? null : converted;
            }
            Vec3d velocity = payload.velocity();
            Vec3 editedVelocity =
                    velocity == null || velocity.equals(facingVector)
                            ? null
                            : new Vec3(velocity.x(), velocity.y(), velocity.z());
            return new dev.brms.eris.mc1211.platform.DispenserMixinSupport.Verdict(
                    false, edited, editedVelocity);
        } catch (Throwable t) {
            failed("dispense", t);
            return null;
        }
    }

    @Override
    public void projectileSource(BlockSource source, Entity projectile) {
        try {
            if (!(projectile instanceof Projectile) || !source.level().getServer().isSameThread()) {
                return;
            }
            BlockPos at = source.pos();
            dev.brms.eris.mc1211.platform.DispenserSources.put(
                    projectile,
                    new BlockRef(
                            worldKey(source.level()),
                            new BlockCoord(at.getX(), at.getY(), at.getZ())));
        } catch (Throwable t) {
            failed("dispenseSource", t);
        }
    }

    private static boolean realPlayer(Object actor) {
        return actor instanceof ServerPlayer && !(actor instanceof FakePlayer);
    }

    private static String worldKey(Level level) {
        return level.dimension().location().toString();
    }

    private void onBreak(BlockEvent.BreakEvent event) {
        boolean entered = false;
        try {
            // ADR-028: a mod-cancelled break reaches plugins only while one asked for it.
            boolean mod = event.isCanceled();
            if (mod ? !breakHook.wantsCancelled() : !breakHook.hasSubscribers()) {
                return;
            }
            if (!realPlayer(event.getPlayer())
                    || !(event.getLevel() instanceof ServerLevel level)
                    || !level.getServer().isSameThread()) {
                return;
            }
            ServerPlayer player = (ServerPlayer) event.getPlayer();
            var pos = event.getPos();
            if (!(entered =
                    BridgeReentry.enter(BridgeReentry.Kind.BLOCK_BREAK, level, pos.asLong()))) {
                return;
            }
            // The game's own amount for this tool (an ore drops none under silk touch) and none in
            // creative mode, where no drops happen at all.
            int exp =
                    player.isCreative()
                            ? 0
                            : event.getState()
                                    .getExpDrop(
                                            level,
                                            pos,
                                            level.getBlockEntity(pos),
                                            player,
                                            player.getMainHandItem());
            BlockBreak payload =
                    new BlockBreak(
                            bridge.wrap(player),
                            worldKey(level),
                            pos.getX(),
                            pos.getY(),
                            pos.getZ(),
                            McBlocks.format(event.getState()),
                            exp,
                            mod);
            breakHook.fire(payload);
            if (mod) {
                // Sticky veto: nothing the plugins wrote is applied.
                pending = null;
            } else if (payload.cancelled()) {
                event.setCanceled(true);
                pending = null;
                if (VetoSettings.blocks) {
                    FinalVerdicts.record(event, FinalVerdicts.CANCEL);
                }
            } else {
                // Always set: the plugin saw this amount, so exactly it drops (NeoForge would roll
                // an ore's amount again).
                pending =
                        new PendingDrops(
                                worldKey(level),
                                pos.asLong(),
                                level.getServer().getTickCount(),
                                payload.exp(),
                                payload.dropItems(),
                                payload.exp() != exp);
            }
        } catch (Throwable t) {
            failed("onBreak", t);
        } finally {
            if (entered) {
                BridgeReentry.exit();
            }
        }
    }

    private void onDrops(BlockDropsEvent event) {
        PendingDrops outcome = pending;
        if (outcome == null) {
            return;
        }
        if (event.isCanceled()) {
            // A mod cancelled the drops: its veto stands, the plugin outcome has nothing to apply
            // to (ADR-028 row 2).
            pending = null;
            return;
        }
        try {
            // A creative break fires no drops event and a mod may cancel the break after this
            // hook: the outcome then stays set, so it applies only to the same position in the
            // same tick and never to a later machine or explosion break.
            if (outcome.tick() != event.getLevel().getServer().getTickCount()) {
                pending = null;
                return;
            }
            if (outcome.pos() != event.getPos().asLong()
                    || !outcome.worldKey().equals(worldKey(event.getLevel()))) {
                return;
            }
            pending = null;
            if (!outcome.dropItems()) {
                event.setCanceled(true);
                if (VetoSettings.blocks) {
                    FinalVerdicts.record(event, FinalVerdicts.CANCEL | FinalVerdicts.CLEAR_DROPS);
                }
            }
            event.setDroppedExperience(outcome.exp());
            // ADR-031 A.1 (V7): only an experience amount the plugin changed is final.
            if (outcome.expEdited() && outcome.dropItems() && VetoSettings.valueBlocks) {
                FinalVerdicts.recordInt(event, FinalVerdicts.SET_XP, outcome.exp());
            }
        } catch (Throwable t) {
            failed("onDrops", t);
        }
    }

    private void onPlace(BlockEvent.EntityPlaceEvent event) {
        boolean entered = false;
        try {
            // ADR-028: a mod-cancelled placement reaches plugins only while one asked for it.
            boolean mod = event.isCanceled();
            if (mod ? !placeHook.wantsCancelled() : !placeHook.hasSubscribers()) {
                return;
            }
            if (!realPlayer(event.getEntity())
                    || !(event.getLevel() instanceof ServerLevel level)
                    || !level.getServer().isSameThread()) {
                return;
            }
            ServerPlayer player = (ServerPlayer) event.getEntity();
            var pos = event.getPos();
            if (!(entered =
                    BridgeReentry.enter(BridgeReentry.Kind.BLOCK_PLACE, level, pos.asLong()))) {
                return;
            }
            // NeoForge reports the state placed against, not where: find it among the neighbours.
            net.minecraft.core.BlockPos against = pos.below();
            for (net.minecraft.core.Direction side : net.minecraft.core.Direction.values()) {
                if (level.getBlockState(pos.relative(side)) == event.getPlacedAgainst()) {
                    against = pos.relative(side);
                    break;
                }
            }
            net.minecraft.world.item.ItemStack held = player.getMainHandItem();
            boolean offHand =
                    !(held.getItem() instanceof net.minecraft.world.item.BlockItem block
                            && block.getBlock() == event.getPlacedBlock().getBlock());
            if (offHand) {
                held = player.getOffhandItem();
            }
            BlockPlace payload =
                    new BlockPlace(
                            bridge.wrap(player),
                            worldKey(level),
                            pos.getX(),
                            pos.getY(),
                            pos.getZ(),
                            McBlocks.format(event.getPlacedBlock()),
                            McBlocks.format(event.getBlockSnapshot().getState()),
                            against.getX(),
                            against.getY(),
                            against.getZ(),
                            bridge.itemCodec().snapshot(held),
                            offHand,
                            mod);
            placeHook.fire(payload);
            if (!mod && payload.cancelled()) {
                event.setCanceled(true);
                if (VetoSettings.blocks) {
                    FinalVerdicts.record(event, FinalVerdicts.CANCEL);
                }
            }
        } catch (Throwable t) {
            failed("onPlace", t);
        } finally {
            if (entered) {
                BridgeReentry.exit();
            }
        }
    }
}
