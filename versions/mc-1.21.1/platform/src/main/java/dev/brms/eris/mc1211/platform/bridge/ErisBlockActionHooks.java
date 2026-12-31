// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BellAction;
import dev.brms.eris.bridge.BlockCanBuild;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.BreakProgress;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.NotePlay;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.TntPrime;
import dev.brms.eris.mc1211.platform.BlockActionMixinSupport;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.NoteBlockEvent;

/**
 * The TNT, bell, note block, placement check and break progress hooks (ADR-071 B6), decided at the
 * action site by the Mixins, after every mod. A site's switch ({@link BlockActionMixinSupport}) is
 * on only while a plugin listens to its event.
 */
final class ErisBlockActionHooks
        implements BlockActionMixinSupport.Tnt,
                BlockActionMixinSupport.Bell,
                BlockActionMixinSupport.Note,
                BlockActionMixinSupport.CanBuild,
                BlockActionMixinSupport.Progress {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<TntPrime> tntHook;
    private final SimpleHookPoint<BellAction> bellHook;
    private final SimpleHookPoint<NotePlay> noteHook;
    private final SimpleHookPoint<BlockCanBuild> canBuildHook;
    private final SimpleHookPoint<BreakProgress> progressHook;
    private final ActivatingHookPoint<TntPrime> tntActive;
    private final ActivatingHookPoint<BellAction> bellActive;
    private final ActivatingHookPoint<NotePlay> noteActive;
    private final ActivatingHookPoint<BlockCanBuild> canBuildActive;
    private final ActivatingHookPoint<BreakProgress> progressActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Server thread only: what is being asked about, so a change made from inside an event at the
    // same place does not ask again (ADR-070 rule 6).
    private final Set<BlockRef> priming = new HashSet<>();
    private final Set<BlockRef> ringing = new HashSet<>();
    private boolean reportingProgress;
    // Guarded by this.
    private boolean closed;

    ErisBlockActionHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.tntHook = new SimpleHookPoint<>("block.tntPrime", logger);
        this.bellHook = new SimpleHookPoint<>("block.bell", logger);
        this.noteHook = new SimpleHookPoint<>("block.note", logger);
        this.canBuildHook = new SimpleHookPoint<>("block.canBuild", logger);
        this.progressHook = new SimpleHookPoint<>("block.breakProgress", logger);
        this.tntActive = new ActivatingHookPoint<>(tntHook, this::sync);
        this.bellActive = new ActivatingHookPoint<>(bellHook, this::sync);
        this.noteActive = new ActivatingHookPoint<>(noteHook, this::sync);
        this.canBuildActive = new ActivatingHookPoint<>(canBuildHook, this::sync);
        this.progressActive = new ActivatingHookPoint<>(progressHook, this::sync);
    }

    HookPoint<TntPrime> tntPrime() {
        return tntActive;
    }

    HookPoint<BellAction> bell() {
        return bellActive;
    }

    HookPoint<NotePlay> note() {
        return noteActive;
    }

    HookPoint<BlockCanBuild> canBuild() {
        return canBuildActive;
    }

    HookPoint<BreakProgress> breakProgress() {
        return progressActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        BlockActionMixinSupport.set(
                tntHook.hasSubscribers() ? this : null,
                bellHook.hasSubscribers() ? this : null,
                noteHook.hasSubscribers() ? this : null,
                canBuildHook.hasSubscribers() ? this : null,
                progressHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        BlockActionMixinSupport.clear(this);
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

    private static BlockRef ref(ServerLevel level, BlockPos pos) {
        return new BlockRef(
                level.dimension().location().toString(),
                new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
    }

    /** A machine's player is no player for plugins (ADR-016). */
    private Optional<EntityBridge> actor(Entity entity) {
        return entity == null || entity instanceof FakePlayer
                ? Optional.empty()
                : Optional.of(bridge.entity(entity));
    }

    /** A handler's own writes are not part of a capture of a mod or the game around this site. */
    private <E> void fire(ServerLevel level, SimpleHookPoint<E> hook, E payload) {
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            hook.fire(payload);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }

    @Override
    public boolean refused(
            ServerLevel level,
            BlockPos pos,
            TntPrime.Cause cause,
            TntPrime.Reason reason,
            Entity entity,
            BlockPos source) {
        try {
            if (!tntHook.hasSubscribers()) {
                return false;
            }
            BlockRef at = ref(level, pos);
            // A prime asked for from inside the event of the same TNT is left to that event's
            // answer: priming here too would make two entities of one block.
            if (!priming.add(at)) {
                return true;
            }
            try {
                BlockState current = level.getBlockState(pos);
                TntPrime payload =
                        new TntPrime(
                                at,
                                Optional.ofNullable(cause),
                                Optional.ofNullable(reason),
                                actor(entity),
                                source == null
                                        ? Optional.empty()
                                        : Optional.of(ref(level, source)));
                if (!PromotionGuard.active()) {
                    fire(level, tntHook, payload);
                }
                return payload.cancelled() || level.getBlockState(pos) != current;
            } finally {
                priming.remove(at);
            }
        } catch (Throwable t) {
            failed("tntPrime", t);
            return false;
        }
    }

    @Override
    public boolean ringRefused(ServerLevel level, BlockPos pos, Direction side, Entity entity) {
        try {
            if (!bellHook.hasSubscribers()) {
                return false;
            }
            BlockRef at = ref(level, pos);
            // A ring started from inside the ring event happens without another question.
            if (!ringing.add(at)) {
                return false;
            }
            try {
                var blockEntity = level.getBlockEntity(pos);
                BellAction payload =
                        new BellAction(
                                at,
                                BellAction.Kind.RING,
                                Optional.of(BlockSide.valueOf(side.name())),
                                actor(entity),
                                List.of());
                if (!PromotionGuard.active()) {
                    fire(level, bellHook, payload);
                }
                return payload.cancelled() || level.getBlockEntity(pos) != blockEntity;
            } finally {
                ringing.remove(at);
            }
        } catch (Throwable t) {
            failed("bell", t);
            return false;
        }
    }

    @Override
    public Stream<LivingEntity> resonate(
            ServerLevel level, BlockPos pos, Stream<LivingEntity> raiders) {
        // A snapshot: a handler may ring again or remove entities.
        List<LivingEntity> heard = raiders.toList();
        try {
            if (!bellHook.hasSubscribers()) {
                return heard.stream();
            }
            List<EntityBridge> wrapped = new ArrayList<>(heard.size());
            for (LivingEntity raider : heard) {
                wrapped.add(bridge.entity(raider));
            }
            BellAction payload =
                    new BellAction(
                            ref(level, pos),
                            BellAction.Kind.RESONATE,
                            Optional.empty(),
                            Optional.empty(),
                            wrapped);
            if (!PromotionGuard.active()) {
                fire(level, bellHook, payload);
            }
            if (payload.entities().equals(wrapped)) {
                return heard.stream();
            }
            List<LivingEntity> edited = new ArrayList<>();
            for (EntityBridge entry : payload.entities()) {
                if (entry instanceof McEntity mapped
                        && mapped.live() instanceof LivingEntity living) {
                    edited.add(living);
                }
            }
            return edited.stream();
        } catch (Throwable t) {
            failed("bell", t);
            return heard.stream();
        }
    }

    @Override
    public boolean revealRefused(ServerLevel level, BlockPos pos, LivingEntity raider) {
        try {
            if (!bellHook.hasSubscribers()) {
                return false;
            }
            BellAction payload =
                    new BellAction(
                            ref(level, pos),
                            BellAction.Kind.REVEAL,
                            Optional.empty(),
                            Optional.of(bridge.entity(raider)),
                            List.of());
            if (!PromotionGuard.active()) {
                fire(level, bellHook, payload);
            }
            return payload.cancelled() || raider.isRemoved();
        } catch (Throwable t) {
            failed("bell", t);
            return false;
        }
    }

    @Override
    public boolean refused(ServerLevel level, BlockPos pos, NoteBlockEvent.Play event) {
        try {
            if (!noteHook.hasSubscribers() || PromotionGuard.active()) {
                return false;
            }
            NoteBlockInstrument instrument = event.getInstrument();
            int note = event.getVanillaNoteId();
            NotePlay payload = new NotePlay(ref(level, pos), instrument.getSerializedName(), note);
            fire(level, noteHook, payload);
            if (payload.cancelled()) {
                return true;
            }
            // Only what a plugin changed is written back, so a mod's own value stays the object it
            // is. A head's own sound is not replaced, as on Paper.
            if (!payload.instrument().equals(instrument.getSerializedName())
                    && !instrument.hasCustomSound()) {
                for (NoteBlockInstrument value : NoteBlockInstrument.values()) {
                    if (value.getSerializedName().equals(payload.instrument())) {
                        event.setInstrument(value);
                        break;
                    }
                }
            }
            if (payload.note() != note) {
                int id = Mth.clamp(payload.note(), 0, 24);
                event.setNote(
                        NoteBlockEvent.Note.values()[id % 12],
                        id == 24
                                ? NoteBlockEvent.Octave.HIGH
                                : id < 12 ? NoteBlockEvent.Octave.LOW : NoteBlockEvent.Octave.MID);
            }
            return false;
        } catch (Throwable t) {
            failed("note", t);
            return false;
        }
    }

    @Override
    public boolean buildable(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            Player player,
            InteractionHand hand,
            boolean buildable) {
        try {
            if (!canBuildHook.hasSubscribers() || PromotionGuard.active()) {
                return buildable;
            }
            BlockCanBuild payload =
                    new BlockCanBuild(
                            player instanceof ServerPlayer real && !(real instanceof FakePlayer)
                                    ? Optional.of(bridge.wrap(real))
                                    : Optional.empty(),
                            ref(level, pos),
                            McBlocks.format(state),
                            hand == InteractionHand.OFF_HAND,
                            buildable);
            fire(level, canBuildHook, payload);
            return payload.buildable();
        } catch (Throwable t) {
            failed("canBuild", t);
            return buildable;
        }
    }

    @Override
    public void progress(ServerLevel level, int breakerId, BlockPos pos, int progress) {
        // A handler that shows progress of its own would ask about itself without end.
        if (reportingProgress) {
            return;
        }
        reportingProgress = true;
        try {
            Entity breaker = level.getEntity(breakerId);
            // The game also uses ids of no entity (machines); Paper stays silent for those.
            if (!progressHook.hasSubscribers()
                    || PromotionGuard.active()
                    || breaker == null
                    || breaker instanceof FakePlayer) {
                return;
            }
            progressHook.fire(
                    new BreakProgress(
                            ref(level, pos),
                            Optional.of(bridge.entity(breaker)),
                            Mth.clamp(progress, 0, 10) / 10.0F));
        } catch (Throwable t) {
            failed("breakProgress", t);
        } finally {
            reportingProgress = false;
        }
    }
}
