// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockBreak;
import dev.brms.eris.bridge.BlockHooks;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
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
final class ErisBlockHooks implements BlockHooks {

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
    private record PendingDrops(String worldKey, long pos, long tick, int exp, boolean dropItems) {}

    ErisBlockHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.breakHook = new SimpleHookPoint<>("block.break", logger);
        this.placeHook = new SimpleHookPoint<>("block.place", logger);
        this.breakActive = new ActivatingHookPoint<>(breakHook, this::sync);
        this.placeActive = new ActivatingHookPoint<>(placeHook, this::sync);
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        boolean wantBreak = breakHook.hasSubscribers();
        if (wantBreak && !breakOn) {
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOW, false, BlockEvent.BreakEvent.class, breakListener);
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOW, false, BlockDropsEvent.class, dropsListener);
        } else if (!wantBreak && breakOn) {
            NeoForge.EVENT_BUS.unregister(breakListener);
            NeoForge.EVENT_BUS.unregister(dropsListener);
        }
        breakOn = wantBreak;
        boolean wantPlace = placeHook.hasSubscribers();
        if (wantPlace && !placeOn) {
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOW, false, BlockEvent.EntityPlaceEvent.class, placeListener);
        } else if (!wantPlace && placeOn) {
            NeoForge.EVENT_BUS.unregister(placeListener);
        }
        placeOn = wantPlace;
    }

    synchronized void close() {
        closed = true;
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

    // ADR-027 track 2: fired from the dispenser Mixin; no subscriber can exist yet.
    private final SimpleHookPoint<dev.brms.eris.bridge.BlockDispense> dispenseHook =
            new SimpleHookPoint<>("block.dispense", System.getLogger("eris.block.dispense"));

    @Override
    public HookPoint<dev.brms.eris.bridge.BlockDispense> dispense() {
        return dispenseHook;
    }

    private static boolean realPlayer(Object actor) {
        return actor instanceof ServerPlayer && !(actor instanceof FakePlayer);
    }

    private static String worldKey(Level level) {
        return level.dimension().location().toString();
    }

    private void onBreak(BlockEvent.BreakEvent event) {
        try {
            if (!breakHook.hasSubscribers()
                    || event.isCanceled()
                    || !realPlayer(event.getPlayer())
                    || !(event.getLevel() instanceof ServerLevel level)
                    || !level.getServer().isSameThread()) {
                return;
            }
            ServerPlayer player = (ServerPlayer) event.getPlayer();
            var pos = event.getPos();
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
                            exp);
            breakHook.fire(payload);
            if (payload.cancelled()) {
                event.setCanceled(true);
                pending = null;
            } else {
                // Always set: the plugin saw this amount, so exactly it drops (NeoForge would roll
                // an ore's amount again).
                pending =
                        new PendingDrops(
                                worldKey(level),
                                pos.asLong(),
                                level.getServer().getTickCount(),
                                payload.exp(),
                                payload.dropItems());
            }
        } catch (Throwable t) {
            failed("onBreak", t);
        }
    }

    private void onDrops(BlockDropsEvent event) {
        PendingDrops outcome = pending;
        if (outcome == null) {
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
            }
            event.setDroppedExperience(outcome.exp());
        } catch (Throwable t) {
            failed("onDrops", t);
        }
    }

    private void onPlace(BlockEvent.EntityPlaceEvent event) {
        try {
            if (!placeHook.hasSubscribers()
                    || event.isCanceled()
                    || !realPlayer(event.getEntity())
                    || !(event.getLevel() instanceof ServerLevel level)
                    || !level.getServer().isSameThread()) {
                return;
            }
            ServerPlayer player = (ServerPlayer) event.getEntity();
            var pos = event.getPos();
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
                            offHand);
            placeHook.fire(payload);
            if (payload.cancelled()) {
                event.setCanceled(true);
            }
        } catch (Throwable t) {
            failed("onPlace", t);
        }
    }
}
