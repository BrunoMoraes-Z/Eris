// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.AttackCooldownReset;
import dev.brms.eris.bridge.BedFail;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.ConnectionClosed;
import dev.brms.eris.bridge.DeepSleep;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerAttack;
import dev.brms.eris.bridge.RecipeDiscover;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.SpawnPointSet;
import dev.brms.eris.bridge.Spectate;
import dev.brms.eris.bridge.StopUsing;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import dev.brms.eris.mc1211.platform.RespawnChanges;
import dev.brms.eris.mc1211.platform.mixin.LoginProfileAccess;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;

/**
 * The player state hooks (ADR-071 track B5), on the server thread and for real players (ADR-016).
 * Nothing is asked while a chunk is promoted ({@link PromotionGuard}), and a handler that causes
 * the same change again is not asked again. Stopping to use an item is a NeoForge event, listened
 * to only while a plugin listens; the rest come from Mixins.
 */
final class ErisPlayerMomentHooks implements PlayerMomentMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<SpawnPointSet> spawnPoint;
    private final SimpleHookPoint<PlayerAttack> attack;
    private final SimpleHookPoint<StopUsing> stopUsing;
    private final SimpleHookPoint<BedFail> bedFail;
    private final SimpleHookPoint<DeepSleep> deepSleep;
    private final SimpleHookPoint<Spectate> spectate;
    private final SimpleHookPoint<AttackCooldownReset> cooldown;
    private final SimpleHookPoint<ConnectionClosed> disconnected;
    private final SimpleHookPoint<RecipeDiscover> recipe;
    private final ActivatingHookPoint<SpawnPointSet> spawnPointActive;
    private final ActivatingHookPoint<PlayerAttack> attackActive;
    private final ActivatingHookPoint<StopUsing> stopUsingActive;
    private final ActivatingHookPoint<BedFail> bedFailActive;
    private final ActivatingHookPoint<DeepSleep> deepSleepActive;
    private final ActivatingHookPoint<Spectate> spectateActive;
    private final ActivatingHookPoint<AttackCooldownReset> cooldownActive;
    private final ActivatingHookPoint<ConnectionClosed> disconnectedActive;
    private final ActivatingHookPoint<RecipeDiscover> recipeActive;
    // At LOWEST and also when a mod cancelled: the player stops using the item either way.
    private final Consumer<LivingEntityUseItemEvent.Stop> stopListener = this::onStopUsing;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Server thread: the hooks whose handlers are running, and for whom.
    private final Set<Asking> asking = new java.util.HashSet<>();
    // Guarded by this.
    private boolean stopListening;
    private boolean closed;

    // By id: a respawned player is the same one, and equal to it by entity id only.
    private record Asking(SimpleHookPoint<?> hook, UUID player) {}

    ErisPlayerMomentHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.spawnPoint = new SimpleHookPoint<>("player.spawnPoint", logger);
        this.attack = new SimpleHookPoint<>("player.attack", logger);
        this.stopUsing = new SimpleHookPoint<>("player.stopUsing", logger);
        this.bedFail = new SimpleHookPoint<>("player.bedFail", logger);
        this.deepSleep = new SimpleHookPoint<>("player.deepSleep", logger);
        this.spectate = new SimpleHookPoint<>("player.spectate", logger);
        this.cooldown = new SimpleHookPoint<>("player.attackCooldown", logger);
        this.disconnected = new SimpleHookPoint<>("player.disconnected", logger);
        this.recipe = new SimpleHookPoint<>("player.recipeDiscover", logger);
        this.spawnPointActive = new ActivatingHookPoint<>(spawnPoint, this::sync);
        this.attackActive = new ActivatingHookPoint<>(attack, this::sync);
        this.stopUsingActive = new ActivatingHookPoint<>(stopUsing, this::sync);
        this.bedFailActive = new ActivatingHookPoint<>(bedFail, this::sync);
        this.deepSleepActive = new ActivatingHookPoint<>(deepSleep, this::sync);
        this.spectateActive = new ActivatingHookPoint<>(spectate, this::sync);
        this.cooldownActive = new ActivatingHookPoint<>(cooldown, this::sync);
        this.disconnectedActive = new ActivatingHookPoint<>(disconnected, this::sync);
        this.recipeActive = new ActivatingHookPoint<>(recipe, this::sync);
    }

    HookPoint<SpawnPointSet> spawnPoint() {
        return spawnPointActive;
    }

    HookPoint<PlayerAttack> attack() {
        return attackActive;
    }

    HookPoint<StopUsing> stopUsing() {
        return stopUsingActive;
    }

    HookPoint<BedFail> bedFail() {
        return bedFailActive;
    }

    HookPoint<DeepSleep> deepSleep() {
        return deepSleepActive;
    }

    HookPoint<Spectate> spectate() {
        return spectateActive;
    }

    HookPoint<AttackCooldownReset> attackCooldown() {
        return cooldownActive;
    }

    HookPoint<ConnectionClosed> disconnected() {
        return disconnectedActive;
    }

    HookPoint<RecipeDiscover> recipeDiscover() {
        return recipeActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        boolean any =
                spawnPoint.hasSubscribers()
                        || attack.hasSubscribers()
                        || bedFail.hasSubscribers()
                        || deepSleep.hasSubscribers()
                        || spectate.hasSubscribers()
                        || cooldown.hasSubscribers()
                        || disconnected.hasSubscribers()
                        || recipe.hasSubscribers();
        PlayerMomentMixinSupport.set(any ? this : null);
        listenToStop(stopUsing.hasSubscribers());
    }

    private void listenToStop(boolean wanted) {
        if (wanted == stopListening) {
            return;
        }
        stopListening = wanted;
        if (wanted) {
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOWEST, true, LivingEntityUseItemEvent.Stop.class, stopListener);
        } else {
            NeoForge.EVENT_BUS.unregister(stopListener);
        }
    }

    synchronized void close() {
        closed = true;
        PlayerMomentMixinSupport.clear(this);
        listenToStop(false);
    }

    /** Whether {@code hook} may be fired now for {@code player}. */
    private boolean open(SimpleHookPoint<?> hook, ServerPlayer player) {
        return hook.hasSubscribers()
                && !PromotionGuard.active()
                && !asking.contains(new Asking(hook, player.getUUID()));
    }

    private <E> void fire(SimpleHookPoint<E> hook, ServerPlayer player, E payload) {
        Asking entry = new Asking(hook, player.getUUID());
        asking.add(entry);
        try {
            hook.fire(payload);
        } finally {
            asking.remove(entry);
        }
    }

    private void onStopUsing(LivingEntityUseItemEvent.Stop event) {
        try {
            if (!(event.getEntity() instanceof ServerPlayer player)
                    || !PlayerMomentMixinSupport.real(player)
                    || !open(stopUsing, player)) {
                return;
            }
            fire(
                    stopUsing,
                    player,
                    new StopUsing(
                            bridge.wrap(player),
                            bridge.itemCodec().snapshot(event.getItem().copy()),
                            Math.max(0, player.getTicksUsingItem())));
            // A handler that killed has had the items dropped, and a removed player has been saved:
            // nothing may be used up after that. A handler's kick is neither, the release goes on
            // (ADR-009 amendment I).
            if (player.isRemoved() || !player.isAlive()) {
                event.setCanceled(true);
            }
        } catch (Throwable t) {
            failed("stop using item", t);
        }
    }

    @Override
    public boolean spawnPoint(
            ServerPlayer player, SpawnPointSet.Cause cause, PlayerMomentMixinSupport.Spawn change) {
        try {
            if (!open(spawnPoint, player)) {
                return true;
            }
            BlockPos at = change.position;
            Optional<LocationRecord> location =
                    at == null
                            ? Optional.empty()
                            : Optional.of(
                                    new LocationRecord(
                                            change.dimension.location().toString(),
                                            at.getX(),
                                            at.getY(),
                                            at.getZ(),
                                            Float.isFinite(change.angle) ? change.angle : 0.0F,
                                            0.0F));
            // The game's rule: told only about a point that is not already the player's.
            boolean told =
                    change.notify
                            && at != null
                            && !(at.equals(player.getRespawnPosition())
                                    && change.dimension.equals(player.getRespawnDimension()));
            var registries = player.server.registryAccess();
            Optional<String> message =
                    told
                            ? Optional.of(
                                    Texts.toJson(
                                            Component.translatable("block.minecraft.set_spawn"),
                                            registries))
                            : Optional.empty();
            SpawnPointSet payload =
                    new SpawnPointSet(
                            bridge.wrap(player), cause, location, change.forced, told, message);
            if (cause == SpawnPointSet.Cause.PLAYER_RESPAWN) {
                RespawnChanges.watch(player);
            }
            fire(spawnPoint, player, payload);
            if (payload.cancelled()) {
                return false;
            }
            Component answer =
                    payload.notifyPlayer()
                            ? payload.messageJson()
                                    .map(json -> Texts.json(json, registries))
                                    .orElse(null)
                            : null;
            if (!payload.location().equals(location)) {
                move(change, payload.location());
            }
            change.forced = payload.forced();
            change.notify = false;
            if (answer != null) {
                player.sendSystemMessage(answer);
            }
            return true;
        } catch (Throwable t) {
            failed("spawn point", t);
            return true;
        }
    }

    private void move(PlayerMomentMixinSupport.Spawn change, Optional<LocationRecord> to) {
        if (to.isEmpty()) {
            change.position = null;
            return;
        }
        LocationRecord at = to.get();
        Optional<ServerLevel> level = bridge.levelOf(at.worldKey());
        if (level.isEmpty()) {
            return;
        }
        change.dimension = level.get().dimension();
        change.position = BlockPos.containing(at.x(), at.y(), at.z());
        change.angle = at.yaw();
    }

    @Override
    public boolean refuseAttack(ServerPlayer player, Entity target, boolean willAttack) {
        try {
            if (!open(attack, player)) {
                return false;
            }
            PlayerAttack payload = new PlayerAttack(bridge.wrap(player), whole(target), willAttack);
            fire(attack, player, payload);
            return willAttack && payload.cancelled();
        } catch (Throwable t) {
            failed("attack", t);
            return false;
        }
    }

    @Override
    public boolean refuseCooldownReset(ServerPlayer player, Entity target) {
        try {
            Entity hit = target;
            while (hit instanceof PartEntity<?> part) {
                hit = part.getParent();
            }
            if (!(hit instanceof net.minecraft.world.entity.LivingEntity)
                    || !open(cooldown, player)) {
                return false;
            }
            AttackCooldownReset payload =
                    new AttackCooldownReset(
                            bridge.wrap(player),
                            bridge.entity(hit),
                            player.getAttackStrengthScale(0.0F));
            fire(cooldown, player, payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("attack cooldown", t);
            return false;
        }
    }

    private EntityBridge whole(Entity entity) {
        Entity whole = entity;
        while (whole instanceof PartEntity<?> part) {
            whole = part.getParent();
        }
        return bridge.entity(whole);
    }

    @Override
    public boolean bedFailed(ServerPlayer player, BlockPos bed, Player.BedSleepingProblem problem) {
        try {
            if (!open(bedFail, player)) {
                return false;
            }
            var registries = player.server.registryAccess();
            Component own = problem.getMessage();
            Optional<String> message =
                    Optional.ofNullable(own).map(text -> Texts.toJson(text, registries));
            // From before the handlers, which may move the player.
            ServerLevel level = player.serverLevel();
            BlockRef at = ref(player, bed);
            boolean explode = !BedBlock.canSetSpawn(level);
            BedFail payload =
                    new BedFail(bridge.wrap(player), reason(problem), at, explode, message);
            fire(bedFail, player, payload);
            if (payload.cancelled()) {
                return true;
            }
            if (payload.explode()) {
                explode(level, bed);
                return true;
            }
            // As Paper: a message is shown only where the game had one.
            if (own == null || Objects.equals(payload.messageJson(), message)) {
                return false;
            }
            Component text =
                    payload.messageJson().map(json -> Texts.json(json, registries)).orElse(null);
            if (text != null) {
                player.displayClientMessage(text, true);
            }
            return true;
        } catch (Throwable t) {
            failed("bed fail", t);
            return false;
        }
    }

    @Override
    public boolean keepBed(ServerPlayer player, BlockPos bed) {
        try {
            if (!open(bedFail, player)) {
                return false;
            }
            ServerLevel level = player.serverLevel();
            BedFail payload =
                    new BedFail(
                            bridge.wrap(player),
                            BedFail.Reason.NOT_POSSIBLE_HERE,
                            ref(player, bed),
                            true,
                            Optional.empty());
            fire(bedFail, player, payload);
            // A handler may have taken the bed away.
            return payload.cancelled()
                    || !payload.explode()
                    || !(level.getBlockState(bed).getBlock() instanceof BedBlock);
        } catch (Throwable t) {
            failed("bed fail", t);
            return false;
        }
    }

    /** What {@code BedBlock#useWithoutItem} does where beds do not work. */
    private static void explode(ServerLevel level, BlockPos head) {
        BlockState state = level.getBlockState(head);
        if (!(state.getBlock() instanceof BedBlock)) {
            return;
        }
        level.removeBlock(head, false);
        BlockPos foot =
                head.relative(state.getValue(HorizontalDirectionalBlock.FACING).getOpposite());
        if (level.getBlockState(foot).is(state.getBlock())) {
            level.removeBlock(foot, false);
        }
        Vec3 center = head.getCenter();
        level.explode(
                null,
                level.damageSources().badRespawnPointExplosion(center),
                null,
                center,
                5.0F,
                true,
                Level.ExplosionInteraction.BLOCK);
    }

    private static BedFail.Reason reason(Player.BedSleepingProblem problem) {
        return switch (problem) {
            case NOT_POSSIBLE_HERE -> BedFail.Reason.NOT_POSSIBLE_HERE;
            case NOT_POSSIBLE_NOW -> BedFail.Reason.NOT_POSSIBLE_NOW;
            case TOO_FAR_AWAY -> BedFail.Reason.TOO_FAR_AWAY;
            case OBSTRUCTED -> BedFail.Reason.OBSTRUCTED;
            case NOT_SAFE -> BedFail.Reason.NOT_SAFE;
            // Mods may add values to the enum.
            default -> BedFail.Reason.OTHER_PROBLEM;
        };
    }

    private static BlockRef ref(ServerPlayer player, BlockPos at) {
        return new BlockRef(
                player.level().dimension().location().toString(),
                new BlockCoord(at.getX(), at.getY(), at.getZ()));
    }

    @Override
    public boolean refuseDeepSleep(ServerPlayer player) {
        try {
            if (!open(deepSleep, player)) {
                return false;
            }
            DeepSleep payload = new DeepSleep(bridge.wrap(player));
            fire(deepSleep, player, payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("deep sleep", t);
            return false;
        }
    }

    @Override
    public boolean refuseSpectate(ServerPlayer player, Entity previous, Entity next) {
        try {
            if (!open(spectate, player)) {
                return false;
            }
            Spectate payload =
                    new Spectate(
                            bridge.wrap(player), watched(player, previous), watched(player, next));
            fire(spectate, player, payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("spectate", t);
            return false;
        }
    }

    private Optional<EntityBridge> watched(ServerPlayer player, Entity camera) {
        return camera == player ? Optional.empty() : Optional.of(bridge.entity(camera));
    }

    @Override
    public void disconnected(Connection connection) {
        try {
            if (!disconnected.hasSubscribers()) {
                return;
            }
            PacketListener listener = connection.getPacketListener();
            GameProfile profile = null;
            if (listener instanceof ServerCommonPacketListenerImpl common) {
                profile = common.getOwner();
            } else if (listener instanceof ServerLoginPacketListenerImpl) {
                profile = ((LoginProfileAccess) listener).eris$authenticatedProfile();
            }
            if (profile == null || profile.getId() == null) {
                return;
            }
            ConnectionClosed payload =
                    new ConnectionClosed(profile.getId(), profile.getName(), address(connection));
            if (bridge.server().isSameThread() && !PromotionGuard.active()) {
                disconnected.fire(payload);
            } else {
                // Never dropped: plugins free what they held for the login.
                // tell, not execute: execute would run it at once on this thread.
                MinecraftServer server = bridge.server();
                server.tell(new TickTask(server.getTickCount(), () -> disconnected.fire(payload)));
            }
        } catch (Throwable t) {
            failed("connection close", t);
        }
    }

    private static InetAddress address(Connection connection) {
        // A connection inside the process has no internet address.
        return connection.getRemoteAddress() instanceof InetSocketAddress remote
                        && remote.getAddress() != null
                ? remote.getAddress()
                : InetAddress.getLoopbackAddress();
    }

    @Override
    public boolean refuseRecipe(ServerPlayer player, ResourceLocation key) {
        try {
            if (!open(recipe, player)) {
                return false;
            }
            RecipeDiscover payload = new RecipeDiscover(bridge.wrap(player), key.toString());
            fire(recipe, player, payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("recipe discover", t);
            return false;
        }
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris " + what + " hook failed and was skipped (the game goes on): " + t);
        }
    }
}
