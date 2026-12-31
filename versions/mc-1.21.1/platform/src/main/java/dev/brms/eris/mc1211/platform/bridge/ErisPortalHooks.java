// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockChanges;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PortalCreate;
import dev.brms.eris.bridge.PortalEnter;
import dev.brms.eris.bridge.PortalExit;
import dev.brms.eris.bridge.PortalHooks;
import dev.brms.eris.bridge.PortalReady;
import dev.brms.eris.bridge.PortalTravel;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.PortalMixinSupport;
import dev.brms.eris.mc1211.platform.mixin.PortalShapeAccess;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.portal.PortalShape;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The portal hooks of ADR-064. The switch of {@link PortalMixinSupport} is on while either hook has
 * a listener: protection plugins listen to the creation alone and decide by its traveller.
 */
final class ErisPortalHooks
        implements PortalHooks,
                PortalMixinSupport.Portals,
                PortalMixinSupport.Entering,
                PortalMixinSupport.Ready,
                PortalMixinSupport.Transit {

    // The radii of the game, as PortalForcer has them.
    private static final int SEARCH_NETHER = 16;
    private static final int SEARCH = 128;
    private static final int CREATION = 16;

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<PortalTravel> travel;
    private final SimpleHookPoint<PortalCreate> create;
    private final ActivatingHookPoint<PortalTravel> travelActive;
    private final ActivatingHookPoint<PortalCreate> createActive;
    // ADR-071: switches of their own, so that the listener of one wakes no other site.
    private final SimpleHookPoint<PortalEnter> enter;
    private final SimpleHookPoint<PortalReady> ready;
    private final SimpleHookPoint<PortalExit> exit;
    private final ActivatingHookPoint<PortalEnter> enterActive;
    private final ActivatingHookPoint<PortalReady> readyActive;
    private final ActivatingHookPoint<PortalExit> exitActive;
    private final Set<String> failed = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean closed;

    ErisPortalHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.travel = new SimpleHookPoint<>("world.portalTravel", logger);
        this.create = new SimpleHookPoint<>("world.portalCreate", logger);
        this.travelActive = new ActivatingHookPoint<>(travel, this::sync);
        this.createActive = new ActivatingHookPoint<>(create, this::sync);
        this.enter = new SimpleHookPoint<>("world.portalEnter", logger);
        this.ready = new SimpleHookPoint<>("world.portalReady", logger);
        this.exit = new SimpleHookPoint<>("world.portalExit", logger);
        this.enterActive = new ActivatingHookPoint<>(enter, this::sync);
        this.readyActive = new ActivatingHookPoint<>(ready, this::sync);
        this.exitActive = new ActivatingHookPoint<>(exit, this::sync);
    }

    @Override
    public HookPoint<PortalEnter> enter() {
        return enterActive;
    }

    @Override
    public HookPoint<PortalReady> ready() {
        return readyActive;
    }

    @Override
    public HookPoint<PortalExit> exit() {
        return exitActive;
    }

    @Override
    public HookPoint<PortalTravel> travel() {
        return travelActive;
    }

    @Override
    public HookPoint<PortalCreate> create() {
        return createActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        PortalMixinSupport.set(travel.hasSubscribers() || create.hasSubscribers() ? this : null);
        PortalMixinSupport.setEntering(enter.hasSubscribers() ? this : null);
        PortalMixinSupport.setReady(ready.hasSubscribers() ? this : null);
        PortalMixinSupport.setExit(exit.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        PortalMixinSupport.clear(this);
    }

    @Override
    public PortalMixinSupport.Search nether(
            Entity entity, ServerLevel level, BlockPos exit, boolean toNether, WorldBorder border) {
        // The radii stay unset, so that a mod's own reach the game, unless a plugin needs others.
        PortalMixinSupport.Search unchanged =
                new PortalMixinSupport.Search(
                        level,
                        exit,
                        toNether,
                        border,
                        new PortalMixinSupport.Scope(
                                entity,
                                PortalMixinSupport.Scope.UNSET,
                                PortalMixinSupport.Scope.UNSET,
                                true));
        try {
            // ADR-016: a fake player never travels for plugins.
            if (entity instanceof FakePlayer || !travel.hasSubscribers()) {
                return unchanged;
            }
            int searchRadius = toNether ? SEARCH_NETHER : SEARCH;
            LocationRecord to =
                    new LocationRecord(
                            key(level),
                            exit.getX(),
                            exit.getY(),
                            exit.getZ(),
                            entity.getYRot(),
                            entity.getXRot());
            PortalTravel payload =
                    new PortalTravel(
                            bridge.entity(entity),
                            location(entity),
                            to,
                            TeleportReason.NETHER_PORTAL,
                            searchRadius,
                            CREATION);
            PortalMixinSupport.asked(true);
            travel.fire(payload);
            if (payload.cancelled()) {
                return new PortalMixinSupport.Search(level, exit, toNether, border, null);
            }
            ServerLevel destination = level;
            BlockPos center = exit;
            LocationRecord wanted = payload.to();
            ServerLevel named = bridge.levelOf(wanted.worldKey()).orElse(null);
            // A world that is gone changes nothing.
            if (!wanted.equals(to) && named != null) {
                destination = named;
                center =
                        destination
                                .getWorldBorder()
                                .clampToBounds(wanted.x(), wanted.y(), wanted.z());
            }
            // In another world the radii the plugin saw hold, not those of the new direction.
            boolean moved = destination != level;
            return new PortalMixinSupport.Search(
                    destination,
                    center,
                    destination.dimension() == Level.NETHER,
                    destination.getWorldBorder(),
                    new PortalMixinSupport.Scope(
                            entity,
                            moved || payload.searchRadius() != searchRadius
                                    ? payload.searchRadius()
                                    : PortalMixinSupport.Scope.UNSET,
                            moved || payload.creationRadius() != CREATION
                                    ? payload.creationRadius()
                                    : PortalMixinSupport.Scope.UNSET,
                            payload.canCreatePortal()));
        } catch (Throwable t) {
            failed("portal travel", t);
            return unchanged;
        }
    }

    @Override
    public DimensionTransition end(Entity entity, DimensionTransition transition) {
        try {
            if (entity instanceof FakePlayer || !travel.hasSubscribers()) {
                return transition;
            }
            Vec3 pos = transition.pos();
            LocationRecord to =
                    new LocationRecord(
                            key(transition.newLevel()),
                            pos.x,
                            pos.y,
                            pos.z,
                            transition.yRot(),
                            transition.xRot());
            PortalTravel payload =
                    new PortalTravel(
                            bridge.entity(entity),
                            location(entity),
                            to,
                            TeleportReason.END_PORTAL,
                            0,
                            0);
            PortalMixinSupport.asked(true);
            travel.fire(payload);
            if (payload.cancelled()) {
                return null;
            }
            LocationRecord wanted = payload.to();
            ServerLevel level = bridge.levelOf(wanted.worldKey()).orElse(null);
            if (wanted.equals(to) || level == null) {
                return transition;
            }
            return new DimensionTransition(
                    level,
                    new Vec3(wanted.x(), wanted.y(), wanted.z()),
                    transition.speed(),
                    wanted.yaw(),
                    wanted.pitch(),
                    transition.missingRespawnBlock(),
                    transition.postDimensionTransition());
        } catch (Throwable t) {
            failed("end portal travel", t);
            return transition;
        }
    }

    @Override
    public PortalMixinSupport.ModTravel mod(
            Entity entity, ServerLevel from, DimensionTransition transition) {
        try {
            MinecraftServer server = from.getServer();
            ServerLevel arrival = transition.newLevel();
            // Only a change of dimension the game is about to make; ADR-016: no fake player.
            if (entity instanceof FakePlayer
                    || !travel.hasSubscribers()
                    || !server.isSameThread()
                    || arrival.dimension() == from.dimension()
                    || !server.isLevelEnabled(arrival)
                    || !entity.canChangeDimensions(from, arrival)) {
                return null;
            }
            Vec3 pos = transition.pos();
            LocationRecord to =
                    new LocationRecord(
                            key(arrival),
                            pos.x,
                            pos.y,
                            pos.z,
                            transition.yRot(),
                            transition.xRot());
            PortalTravel payload =
                    PortalTravel.throughModPortal(bridge.entity(entity), location(entity), to);
            travel.fire(payload);
            if (payload.cancelled()) {
                return new PortalMixinSupport.ModTravel(null);
            }
            LocationRecord wanted = payload.to();
            ServerLevel level = bridge.levelOf(wanted.worldKey()).orElse(null);
            if (wanted.equals(to) || level == null) {
                return new PortalMixinSupport.ModTravel(transition);
            }
            // The mod's callback after the move was written for another place.
            return new PortalMixinSupport.ModTravel(
                    new DimensionTransition(
                            level,
                            new Vec3(wanted.x(), wanted.y(), wanted.z()),
                            transition.speed(),
                            wanted.yaw(),
                            wanted.pitch(),
                            transition.missingRespawnBlock(),
                            DimensionTransition.PLACE_PORTAL_TICKET));
        } catch (Throwable t) {
            failed("mod portal travel", t);
            return null;
        }
    }

    @Override
    public boolean enter(Entity entity, Level level, BlockPos pos, PortalEnter.Type type) {
        try {
            // ADR-016: a fake player never travels for plugins.
            if (!(level instanceof ServerLevel server)
                    || entity instanceof FakePlayer
                    || !enter.hasSubscribers()
                    || PromotionGuard.active()
                    || !server.getServer().isSameThread()) {
                return true;
            }
            PortalEnter payload =
                    new PortalEnter(
                            bridge.entity(entity),
                            new BlockRef(
                                    key(level), new BlockCoord(pos.getX(), pos.getY(), pos.getZ())),
                            type);
            enter.fire(payload);
            return !payload.cancelled();
        } catch (Throwable t) {
            failed("portal enter", t);
            return true;
        }
    }

    @Override
    public ServerLevel ready(Entity entity, ServerLevel target) {
        try {
            if (entity instanceof FakePlayer
                    || !ready.hasSubscribers()
                    || !(entity.level() instanceof ServerLevel from)
                    || !from.getServer().isSameThread()) {
                return target;
            }
            Optional<WorldBridge> wanted =
                    target == null ? Optional.empty() : bridge.worlds().byKey(key(target));
            PortalReady payload =
                    new PortalReady(bridge.entity(entity), wanted, PortalEnter.Type.NETHER);
            ready.fire(payload);
            if (payload.cancelled()) {
                // As Paper: the wait starts again.
                entity.portalProcess = null;
                return null;
            }
            // No world named: nowhere to go. One that is gone changes nothing.
            return payload.target()
                    .map(world -> bridge.levelOf(world.key()).orElse(target))
                    .orElse(null);
        } catch (Throwable t) {
            failed("portal ready", t);
            return target;
        }
    }

    /** {@code EntityPortalExitEvent}: a cancel only drops the edits, the travel goes on. */
    @Override
    public DimensionTransition transit(Entity entity, DimensionTransition transition) {
        try {
            // A plugin's own teleport is no exit, also from inside this event.
            if (!exit.hasSubscribers()
                    || entity.portalProcess == null
                    || bridge.entityHooksSuppressed()) {
                return transition;
            }
            Vec3 pos = transition.pos();
            Vec3 speed = transition.speed();
            Vec3 before = entity.getDeltaMovement();
            LocationRecord to =
                    new LocationRecord(
                            key(transition.newLevel()),
                            pos.x,
                            pos.y,
                            pos.z,
                            transition.yRot(),
                            entity.getXRot());
            Vec3d after = new Vec3d(speed.x, speed.y, speed.z);
            PortalExit payload =
                    new PortalExit(
                            bridge.entity(entity),
                            location(entity),
                            to,
                            new Vec3d(before.x, before.y, before.z),
                            after);
            exit.fire(payload);
            LocationRecord wanted = payload.to();
            Vec3d moved = payload.velocityAfter();
            ServerLevel level = bridge.levelOf(wanted.worldKey()).orElse(null);
            if (payload.cancelled() || level == null) {
                return transition;
            }
            boolean elsewhere = !wanted.equals(to);
            if (!elsewhere && moved.equals(after)) {
                return transition;
            }
            // The callback of a mod's portal was written for another place.
            boolean modPortal =
                    !entity.portalProcess.isSamePortal((Portal) Blocks.NETHER_PORTAL)
                            && !entity.portalProcess.isSamePortal((Portal) Blocks.END_PORTAL)
                            && !entity.portalProcess.isSamePortal((Portal) Blocks.END_GATEWAY);
            return new DimensionTransition(
                    level,
                    elsewhere ? new Vec3(wanted.x(), wanted.y(), wanted.z()) : pos,
                    new Vec3(moved.x(), moved.y(), moved.z()),
                    elsewhere ? wanted.yaw() : transition.yRot(),
                    elsewhere ? wanted.pitch() : transition.xRot(),
                    transition.missingRespawnBlock(),
                    elsewhere && modPortal
                            ? DimensionTransition.PLACE_PORTAL_TICKET
                            : transition.postDimensionTransition());
        } catch (Throwable t) {
            failed("portal exit", t);
            return transition;
        }
    }

    @Override
    public boolean watchesCreation() {
        return create.hasSubscribers();
    }

    @Override
    public boolean pair(
            ServerLevel level,
            PortalMixinSupport.Scope scope,
            List<PortalMixinSupport.Write> writes) {
        try {
            // Each position once, in the order the game set it first, with its last state.
            Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
            for (PortalMixinSupport.Write write : writes) {
                blocks.put(write.pos(), write.state());
            }
            return ask(
                    PortalCreate.Reason.NETHER_PAIR,
                    level,
                    scope == null ? null : scope.traveller(),
                    blocks);
        } catch (Throwable t) {
            failed("portal create", t);
            return true;
        }
    }

    @Override
    public boolean platform(ServerLevel level, BlockPos origin, Entity entity) {
        try {
            if (!create.hasSubscribers()) {
                return true;
            }
            // What EndPlatformFeature is about to set, in its order.
            Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
            for (int i = -2; i <= 2; i++) {
                for (int j = -2; j <= 2; j++) {
                    for (int k = -1; k < 3; k++) {
                        BlockPos pos = origin.offset(j, k, i);
                        Block block = k == -1 ? Blocks.OBSIDIAN : Blocks.AIR;
                        if (!level.getBlockState(pos).is(block)) {
                            blocks.put(pos, block.defaultBlockState());
                        }
                    }
                }
            }
            return ask(PortalCreate.Reason.END_PLATFORM, level, entity, blocks);
        } catch (Throwable t) {
            failed("end platform", t);
            return true;
        }
    }

    @Override
    public Optional<PortalShape> fire(ServerLevel level, Optional<PortalShape> shape) {
        try {
            if (!create.hasSubscribers()) {
                return shape;
            }
            PortalShapeAccess frame = (PortalShapeAccess) shape.orElseThrow();
            BlockPos corner = frame.eris$bottomLeft();
            Direction right = frame.eris$rightDir();
            int width = frame.eris$width();
            int height = frame.eris$height();
            Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
            // The frame without its corners, as it stands.
            for (int y = 0; y < height; y++) {
                standing(level, blocks, corner.relative(right, -1).above(y));
                standing(level, blocks, corner.relative(right, width).above(y));
            }
            for (int x = 0; x < width; x++) {
                standing(level, blocks, corner.relative(right, x).below());
                standing(level, blocks, corner.relative(right, x).above(height));
            }
            BlockState portal =
                    Blocks.NETHER_PORTAL
                            .defaultBlockState()
                            .setValue(NetherPortalBlock.AXIS, frame.eris$axis());
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    blocks.put(corner.relative(right, x).above(y), portal);
                }
            }
            return ask(PortalCreate.Reason.FIRE, level, null, blocks) ? shape : Optional.empty();
        } catch (Throwable t) {
            failed("portal fire", t);
            return shape;
        }
    }

    private static void standing(
            ServerLevel level, Map<BlockPos, BlockState> blocks, BlockPos pos) {
        blocks.put(pos.immutable(), level.getBlockState(pos));
    }

    private boolean ask(
            PortalCreate.Reason reason,
            ServerLevel level,
            Entity traveller,
            Map<BlockPos, BlockState> blocks) {
        List<BlockCoord> positions = new ArrayList<>(blocks.size());
        List<BlockState> states = new ArrayList<>(blocks.size());
        blocks.forEach((pos, state) -> {
            positions.add(new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
            states.add(state);
        });
        Optional<EntityBridge> entity =
                traveller == null || traveller instanceof FakePlayer
                        ? Optional.empty()
                        : Optional.of(bridge.entity(traveller));
        PortalCreate payload =
                new PortalCreate(
                        reason,
                        key(level),
                        entity,
                        new BlockChanges(positions, index -> McBlocks.format(states.get(index))));
        PromotionGuard.fire(create, payload);
        return !payload.cancelled();
    }

    private static String key(Level level) {
        return level.dimension().location().toString();
    }

    private static LocationRecord location(Entity entity) {
        return new LocationRecord(
                key(entity.level()),
                entity.getX(),
                entity.getY(),
                entity.getZ(),
                entity.getYRot(),
                entity.getXRot());
    }

    private void failed(String what, Throwable t) {
        if (failed.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris " + what + " hook failed and was skipped (the game goes on): " + t);
        }
    }
}
