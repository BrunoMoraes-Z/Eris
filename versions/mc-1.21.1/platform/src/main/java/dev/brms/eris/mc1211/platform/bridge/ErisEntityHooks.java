// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.EntityHooks;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.TeleportReason;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * Entity hooks from NeoForge events, no Mixin (roadmap M2). Each listener checks {@code
 * hasSubscribers()} first and builds no payload otherwise. They run on the server thread; an event
 * that arrives on another thread is dropped when it is cancellable or carries an outcome (spawn,
 * teleport) and re-posted to the server thread when it is a notification (death), as ADR-009
 * decision 7 says; drops are counted and warned about once per event class.
 *
 * <ul>
 *   <li>spawn: {@code EntityJoinLevelEvent} at {@code LOW} (after mods at NORMAL), not for players;
 *       cancelling in the hook cancels the event. Registered with {@code receiveCanceled=true}
 *       (ADR-028): a mod-cancelled event reaches plugins that asked for it, as a {@code vetoed}
 *       payload whose outcome is never applied;
 *   <li>death: {@code LivingDeathEvent} at {@code LOWEST} with {@code receiveCanceled=false}, so a
 *       death a mod cancelled is never reported;
 *   <li>teleport: the {@code EntityTeleportEvent} subclasses (command, spread players, ender pearl,
 *       chorus fruit, ender entity) at {@code LOW}. The event carries no destination level and no
 *       rotation (verified in 21.1.268), so {@code to} is expressed in the entity's current world
 *       with its current rotation: a command that crosses dimensions shows the destination
 *       coordinates in the source world. A hook that changes {@code to}'s world or rotation cannot
 *       be honoured through the event; only x, y and z are written back and one WARN is logged.
 *       Suppressed while {@link McEntity#teleport} runs.
 * </ul>
 */
final class ErisEntityHooks implements EntityHooks {

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final System.Logger logger;
    private final SimpleHookPoint<EntitySpawn> spawn;
    private final SimpleHookPoint<EntityDeath> death;
    private final SimpleHookPoint<EntityTeleport> teleport;
    private final Consumer<EntityJoinLevelEvent> joinListener = this::onJoin;
    private final Consumer<LivingDeathEvent> deathListener = this::onDeath;
    private final Consumer<EntityTeleportEvent> teleportListener = this::onTeleport;
    private final AtomicInteger dropped = new AtomicInteger();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    // Main-thread only.
    private int suppressed;

    ErisEntityHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.logger = logger;
        this.spawn = new SimpleHookPoint<>("entity.spawn", logger);
        this.death = new SimpleHookPoint<>("entity.death", logger);
        this.teleport = new SimpleHookPoint<>("entity.teleport", logger);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOW, true, EntityJoinLevelEvent.class, joinListener);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, false, LivingDeathEvent.class, deathListener);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOW, true, EntityTeleportEvent.class, teleportListener);
    }

    void close() {
        NeoForge.EVENT_BUS.unregister(joinListener);
        NeoForge.EVENT_BUS.unregister(deathListener);
        NeoForge.EVENT_BUS.unregister(teleportListener);
    }

    /** Events dropped because they arrived off the server thread. */
    int droppedOffThread() {
        return dropped.get();
    }

    void suppress(boolean on) {
        suppressed += on ? 1 : -1;
    }

    @Override
    public HookPoint<EntitySpawn> spawn() {
        return spawn;
    }

    @Override
    public HookPoint<EntityDeath> death() {
        return death;
    }

    @Override
    public HookPoint<EntityTeleport> teleport() {
        return teleport;
    }

    private void drop(Object event) {
        dropped.incrementAndGet();
        if (warned.add(event.getClass().getName())) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Dropped {0} fired off the server thread; plugins do not see it (ADR-009)",
                    event.getClass().getSimpleName());
        }
    }

    private void onJoin(EntityJoinLevelEvent event) {
        // ADR-028: a mod-cancelled spawn reaches plugins only while one asked for it.
        boolean mod = event.isCanceled();
        if (mod ? !spawn.wantsCancelled() : !spawn.hasSubscribers()) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel)
                || event.getEntity() instanceof ServerPlayer) {
            return;
        }
        if (!server.isSameThread()) {
            drop(event);
            return;
        }
        EntitySpawn payload =
                new EntitySpawn(bridge.entity(event.getEntity()), event.loadedFromDisk(), mod);
        spawn.fire(payload);
        if (!mod && payload.cancelled()) {
            event.setCanceled(true);
        }
    }

    private void onDeath(LivingDeathEvent event) {
        if (!death.hasSubscribers()) {
            return;
        }
        if (!server.isSameThread()) {
            server.execute(() -> onDeath(event));
            return;
        }
        LivingEntity entity = event.getEntity();
        DamageSource source = event.getSource();
        String damageType =
                source.typeHolder().unwrapKey().map(k -> k.location().toString()).orElse("unknown");
        Entity killer = source.getEntity();
        Optional<EntityBridge> killerBridge =
                killer == null ? Optional.empty() : Optional.of(bridge.entity(killer));
        death.fire(new EntityDeath(bridge.living(entity), damageType, killerBridge));
    }

    private void onTeleport(EntityTeleportEvent event) {
        // ADR-028: a mod-cancelled teleport reaches plugins only while one asked for it.
        boolean mod = event.isCanceled();
        if (mod ? !teleport.wantsCancelled() : !teleport.hasSubscribers()) {
            return;
        }
        if (suppressed > 0) {
            return;
        }
        Entity entity = event.getEntity();
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        if (!server.isSameThread()) {
            drop(event);
            return;
        }
        String worldKey = level.dimension().location().toString();
        LocationRecord from;
        LocationRecord to;
        try {
            from =
                    new LocationRecord(
                            worldKey,
                            entity.getX(),
                            entity.getY(),
                            entity.getZ(),
                            entity.getYRot(),
                            entity.getXRot());
            to =
                    new LocationRecord(
                            worldKey,
                            event.getTargetX(),
                            event.getTargetY(),
                            event.getTargetZ(),
                            entity.getYRot(),
                            entity.getXRot());
        } catch (IllegalArgumentException notFinite) {
            return;
        }
        EntityTeleport payload =
                new EntityTeleport(bridge.entity(entity), from, to, reasonOf(event), mod);
        teleport.fire(payload);
        if (mod) {
            // Sticky veto: nothing the plugins wrote is applied.
            return;
        }
        if (payload.cancelled()) {
            event.setCanceled(true);
            return;
        }
        LocationRecord result = payload.to();
        event.setTargetX(result.x());
        event.setTargetY(result.y());
        event.setTargetZ(result.z());
        if (!result.worldKey().equals(worldKey)
                || result.yaw() != to.yaw()
                || result.pitch() != to.pitch()) {
            if (warned.add("teleport-destination")) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "A plugin changed the world or rotation of a game-originated teleport; the"
                                + " NeoForge event can only take x, y and z, so only those apply");
            }
        }
    }

    static TeleportReason reasonOf(EntityTeleportEvent event) {
        if (event instanceof EntityTeleportEvent.TeleportCommand
                || event instanceof EntityTeleportEvent.SpreadPlayersCommand) {
            return TeleportReason.COMMAND;
        }
        if (event instanceof EntityTeleportEvent.EnderPearl) {
            return TeleportReason.ENDER_PEARL;
        }
        if (event instanceof EntityTeleportEvent.ChorusFruit) {
            return TeleportReason.CHORUS_FRUIT;
        }
        return TeleportReason.UNKNOWN;
    }
}
