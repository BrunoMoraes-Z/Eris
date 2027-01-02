// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BeaconEffect;
import dev.brms.eris.bridge.BeaconToggle;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EffectInfo;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LockCheck;
import dev.brms.eris.bridge.LockSound;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.BeaconMixinSupport;
import dev.brms.eris.mc1211.platform.ChunkMixinSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.LockCode;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The beacon and container lock hooks (ADR-071 E6), asked at the action site by the Mixins. A
 * site's switch ({@link BeaconMixinSupport}) is on only while a plugin listens to its event, and
 * nothing is asked inside a chunk promotion ({@link PromotionGuard}).
 */
final class ErisBeaconHooks
        implements BeaconMixinSupport.Toggle, BeaconMixinSupport.Effect, BeaconMixinSupport.Lock {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<BeaconToggle> toggleHook;
    private final SimpleHookPoint<BeaconEffect> effectHook;
    private final SimpleHookPoint<LockCheck> lockHook;
    private final ActivatingHookPoint<BeaconToggle> toggleActive;
    private final ActivatingHookPoint<BeaconEffect> effectActive;
    private final ActivatingHookPoint<LockCheck> lockActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean closed;

    ErisBeaconHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.toggleHook = new SimpleHookPoint<>("block.beacon", logger);
        this.effectHook = new SimpleHookPoint<>("block.beaconEffect", logger);
        this.lockHook = new SimpleHookPoint<>("block.lockCheck", logger);
        this.toggleActive = new ActivatingHookPoint<>(toggleHook, this::sync);
        this.effectActive = new ActivatingHookPoint<>(effectHook, this::sync);
        this.lockActive = new ActivatingHookPoint<>(lockHook, this::sync);
    }

    HookPoint<BeaconToggle> beacon() {
        return toggleActive;
    }

    HookPoint<BeaconEffect> beaconEffect() {
        return effectActive;
    }

    HookPoint<LockCheck> lockCheck() {
        return lockActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        BeaconMixinSupport.set(
                toggleHook.hasSubscribers() ? this : null,
                effectHook.hasSubscribers() ? this : null,
                lockHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        BeaconMixinSupport.clear(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris beacon or lock hook '"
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

    @Override
    public List<BeaconMixinSupport.Leaving> unloading(ServerLevel level, ChunkHolder holder) {
        try {
            if (!toggleHook.hasSubscribers()
                    || bridge.isStopping()
                    || level.getServer().isStopped()
                    || !level.getServer().isSameThread()
                    || !(holder.getLatestChunk() instanceof LevelChunk chunk)) {
                return List.of();
            }
            List<BlockPos> beacons = new ArrayList<>(0);
            List<BeaconMixinSupport.Leaving> marked = new ArrayList<>(0);
            // All marked first: a handler that breaks another one must not hear it twice.
            mark(chunk, marked, beacons);
            if (beacons.isEmpty()) {
                return marked;
            }
            McWorld world = bridge.worldOf(level);
            LevelChunk before = ChunkMixinSupport.offer(level, holder, chunk);
            try {
                if (world != null) {
                    world.chunkOffered(chunk);
                }
                for (BlockPos pos : beacons) {
                    toggled(level, pos, false);
                }
            } finally {
                if (world != null) {
                    world.chunkWithdrawn(chunk);
                }
                ChunkMixinSupport.withdraw(holder, before);
                // A beacon the handler placed goes with the chunk too.
                mark(chunk, marked, null);
            }
            return marked;
        } catch (RuntimeException | LinkageError e) {
            failed("beacon.unload", e);
            return List.of();
        }
    }

    /** Marks the beacons of {@code chunk} not in {@code marked} yet, and notes where they are. */
    private static void mark(
            LevelChunk chunk, List<BeaconMixinSupport.Leaving> marked, List<BlockPos> positions) {
        for (BlockEntity entity : chunk.getBlockEntities().values()) {
            if (entity instanceof BeaconBlockEntity
                    && entity instanceof BeaconMixinSupport.Leaving beacon
                    && !marked.contains(beacon)) {
                beacon.eris$leaving();
                marked.add(beacon);
                if (positions != null) {
                    positions.add(entity.getBlockPos());
                }
            }
        }
    }

    @Override
    public void toggled(ServerLevel level, BlockPos pos, boolean on) {
        try {
            // A mod may drop a block entity off the server thread: nothing is asked there.
            if (toggleHook.hasSubscribers()
                    && level.getServer().isSameThread()
                    && !PromotionGuard.active()) {
                toggleHook.fire(
                        new BeaconToggle(
                                ref(level, pos),
                                on ? BeaconToggle.Kind.ON : BeaconToggle.Kind.OFF));
            }
        } catch (RuntimeException | LinkageError e) {
            failed("beacon", e);
        }
    }

    @Override
    public MobEffectInstance give(
            ServerLevel level,
            BlockPos pos,
            ServerPlayer player,
            MobEffectInstance effect,
            boolean primary) {
        try {
            if (!effectHook.hasSubscribers() || PromotionGuard.active()) {
                return effect;
            }
            EffectInfo built = McLivingEntity.info(effect);
            BeaconEffect payload =
                    new BeaconEffect(
                            ref(level, pos), (PlayerBridge) bridge.entity(player), built, primary);
            effectHook.fire(payload);
            if (payload.cancelled()) {
                return null;
            }
            return payload.effect().equals(built) ? effect : instance(payload.effect(), effect);
        } catch (RuntimeException | LinkageError e) {
            failed("beaconEffect", e);
            return effect;
        }
    }

    /** The effect a plugin asked for; the game's own when its type is unknown. */
    private static MobEffectInstance instance(EffectInfo info, MobEffectInstance own) {
        ResourceLocation id = ResourceLocation.tryParse(info.key());
        var holder = id == null ? null : BuiltInRegistries.MOB_EFFECT.getHolder(id).orElse(null);
        if (holder == null) {
            return own;
        }
        return new MobEffectInstance(
                holder,
                info.durationTicks() < 0
                        ? MobEffectInstance.INFINITE_DURATION
                        : info.durationTicks(),
                info.amplifier(),
                info.ambient(),
                info.particles(),
                info.icon());
    }

    @Override
    public LockCode check(
            ServerPlayer player, LockCode lock, Component name, BlockEntity container) {
        try {
            if (!lockHook.hasSubscribers()
                    || PromotionGuard.active()
                    || !(container.getLevel() instanceof ServerLevel level)
                    || !level.getServer().isSameThread()) {
                return lock;
            }
            BlockPos pos = container.getBlockPos();
            // As Paper: only for the block entity that is in the world.
            if (!level.isLoaded(pos) || level.getBlockEntity(pos) != container) {
                return lock;
            }
            String message =
                    Texts.toJson(
                            Component.translatable("container.isLocked", name),
                            level.registryAccess());
            LockSound sound = new LockSound("minecraft:block.chest.locked", "BLOCKS", 1.0F, 1.0F);
            LockCheck payload =
                    new LockCheck(
                            ref(level, pos),
                            (PlayerBridge) bridge.entity(player),
                            Optional.empty(),
                            Tri.UNDEFINED,
                            Optional.of(message),
                            Optional.of(sound));
            lockHook.fire(payload);
            // A handler that killed or removed the player: no menu for it.
            if (player.isRemoved() || !player.isAlive()) {
                return null;
            }
            if (payload.result() == Tri.TRUE) {
                return LockCode.NO_LOCK;
            }
            if (payload.result() != Tri.FALSE) {
                Optional<ItemSnapshot> custom = payload.keyItem();
                boolean untouched =
                        payload.messageJson().equals(Optional.of(message))
                                && payload.sound().equals(Optional.of(sound));
                if (custom.isEmpty() && untouched) {
                    return lock;
                }
                // Paper's test; a plugin's key is a copy, so nothing of the player's is consumed.
                ItemStack key =
                        custom.isPresent()
                                ? bridge.itemCodec().toStack(custom.get())
                                : player.getMainHandItem();
                if (player.isSpectator() || lock.unlocksWith(key)) {
                    return custom.isPresent() ? LockCode.NO_LOCK : lock;
                }
            }
            refused(player, level, payload);
            return null;
        } catch (RuntimeException | LinkageError e) {
            failed("lockCheck", e);
            return lock;
        }
    }

    private void refused(ServerPlayer player, ServerLevel level, LockCheck payload) {
        // A resend that fails must not turn the refusal into an acceptance.
        try {
            payload.messageJson()
                    .ifPresent(json ->
                            player.displayClientMessage(
                                    Texts.json(json, level.registryAccess()), true));
            payload.sound().ifPresent(sound -> play(player, sound));
        } catch (RuntimeException | LinkageError e) {
            failed("lockCheck.refusal", e);
        }
    }

    private static void play(ServerPlayer player, LockSound sound) {
        ResourceLocation id = ResourceLocation.tryParse(sound.key());
        if (id == null) {
            return;
        }
        SoundSource source = SoundSource.BLOCKS;
        for (SoundSource each : SoundSource.values()) {
            if (each.name().equals(sound.source())) {
                source = each;
            }
        }
        player.playNotifySound(
                SoundEvent.createVariableRangeEvent(id), source, sound.volume(), sound.pitch());
    }
}
