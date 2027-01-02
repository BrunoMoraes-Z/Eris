// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.EntityHooks;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.EntityStateHooks;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.EntityWorldHooks;
import dev.brms.eris.bridge.HangingBreak;
import dev.brms.eris.bridge.HangingPlace;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemDespawn;
import dev.brms.eris.bridge.ItemMerge;
import dev.brms.eris.bridge.LightningStrike;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.ObjectDamage;
import dev.brms.eris.bridge.PlayerDeath;
import dev.brms.eris.bridge.ProjectileHooks;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.SpawnSource;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.bridge.VehicleHooks;
import dev.brms.eris.mc1211.platform.LightningMixinSupport;
import dev.brms.eris.mc1211.platform.MoveSupport;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import dev.brms.eris.mc1211.platform.PortalMixinSupport;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import dev.brms.eris.mc1211.platform.SpawnTypeCarrier;
import dev.brms.eris.mc1211.platform.SpawnerSupport;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PortalProcessor;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;

/**
 * Entity hooks. Spawn, death and teleport come from NeoForge events, no Mixin (roadmap M2); the
 * hanging and object damage hooks of ADR-039 are {@link ErisHangingHooks}, the vehicle hooks of
 * ADR-062 are {@link ErisVehicleHooks}, the entity state hooks of ADR-050 are {@link
 * ErisEntityStateHooks} and the entities that change blocks of ADR-045 are {@link
 * ErisEntityWorldHooks}. Each listener checks {@code hasSubscribers()} first and builds no payload
 * otherwise. They run on the server thread; an event that arrives on another thread is dropped when
 * it is cancellable or carries an outcome (spawn, teleport), as ADR-009 decision 7 says (a death is
 * a notification and is delivered later, see {@link ErisDeathHooks}); drops are counted and warned
 * about once per event class.
 *
 * <ul>
 *   <li>spawn: {@code EntityJoinLevelEvent} at {@code LOW} (after mods at NORMAL), not for players,
 *       loaded entities, what a loading chunk brings, travellers between dimensions, empty item
 *       entities or item entities that NeoForge replaced (ADR-044); merge and despawn are {@link
 *       ErisItemHooks}; cancelling in the hook cancels the event. Registered with {@code
 *       receiveCanceled=true} (ADR-028): a mod-cancelled event reaches plugins that asked for it,
 *       as a {@code vetoed} payload whose outcome is never applied;
 *   <li>lightning (ADR-050): the same listener, instead of spawn, for every lightning bolt; the
 *       cause comes from the notes of {@link LightningMixinSupport};
 *   <li>death: {@link ErisDeathHooks}, and {@link ErisPlayerDeathHook} for a real player (ADR-044);
 *   <li>teleport: the {@code EntityTeleportEvent} subclasses (command, spread players, ender pearl,
 *       chorus fruit, ender entity) at {@code LOW}. The event carries no destination level and no
 *       rotation (verified in 21.1.268), so {@code to} is expressed in the entity's current world
 *       with its current rotation: a command that crosses dimensions shows the destination
 *       coordinates in the source world. A hook that changes {@code to}'s world or rotation cannot
 *       be honoured through the event; only x, y and z are written back and one WARN is logged.
 *       Suppressed while {@link McEntity#teleport} runs.
 * </ul>
 */
final class ErisEntityHooks implements EntityHooks, PortalMixinSupport.Causes {

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final System.Logger logger;
    private final SimpleHookPoint<EntitySpawn> spawn;
    private final SimpleHookPoint<LightningStrike> lightningHook;
    private final SimpleHookPoint<EntityTeleport> teleport;
    private final ActivatingHookPoint<EntityTeleport> teleportActive;
    private final ErisHangingHooks hanging;
    private final ErisProjectileHooks projectiles;
    private final ErisVehicleHooks vehicles;
    private final ErisEntityWorldHooks entityWorld;
    private final ErisEntityStateHooks entityState;
    private final ErisItemHooks items;
    private final ErisLeashHooks leashes;
    private final ErisDeathHooks deaths;
    private final ErisPlayerDeathHook playerDeaths;
    private final ErisCombatHooks combat;
    private final ErisMobHooks mobs;
    private final ErisEntityLifeHooks life;
    private final ErisAnimalHooks animals;
    private final Consumer<EntityJoinLevelEvent> joinListener = this::onJoin;
    private final Consumer<EntityTeleportEvent> teleportListener = this::onTeleport;
    private final AtomicInteger dropped = new AtomicInteger();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    // Main-thread only.
    private int suppressed;
    // ADR-030: the cause the LOW listener recorded for the next gated move of a player.
    // The player's id, not the player: nothing here keeps a logged-out player alive.
    private java.util.UUID pendingPlayer;
    // A chorus fruit's trial teleport may be reverted by the game; the revert goes to this origin.
    private java.util.UUID chorusPlayer;
    private int chorusTick;
    private double chorusX;
    private double chorusY;
    private double chorusZ;
    private TeleportReason pendingReason;
    // ADR-071: the End gateway behind the pending cause, and the one the last consumed cause had.
    private BlockRef pendingGateway;
    private BlockRef consumedGateway;
    // Kept so that close() can take back exactly the handler this instance installed.
    private final PortalMixinSupport.Transit gatewayTransit = this::gateway;
    private int pendingTick;
    private double pendingX;
    private double pendingY;
    private double pendingZ;

    ErisEntityHooks(
            ErisGameBridge bridge,
            SimpleHookPoint<LightningStrike> lightningHook,
            System.Logger logger) {
        this.lightningHook = lightningHook;
        this.bridge = bridge;
        this.server = bridge.server();
        this.logger = logger;
        this.spawn = new SimpleHookPoint<>("entity.spawn", logger);
        this.teleport = new SimpleHookPoint<>("entity.teleport", logger);
        this.teleportActive =
                new ActivatingHookPoint<>(
                        teleport,
                        () -> {
                            boolean wanted = teleport.hasSubscribers();
                            if (wanted) {
                                bridge.useMoveGate();
                            }
                            PlatformHooks.TELEPORT.setActive(wanted);
                            // ADR-064: why a portal moves a player is noted only while asked for.
                            PortalMixinSupport.setCauses(wanted ? this : null);
                            PortalMixinSupport.setGateway(wanted ? gatewayTransit : null);
                        });
        this.hanging = new ErisHangingHooks(bridge, logger);
        this.projectiles = new ErisProjectileHooks(bridge, logger);
        this.vehicles = new ErisVehicleHooks(bridge, logger);
        this.entityWorld = new ErisEntityWorldHooks(bridge, logger);
        this.entityState = new ErisEntityStateHooks(bridge, logger);
        this.leashes = new ErisLeashHooks(bridge, logger);
        this.items = new ErisItemHooks(bridge, logger, spawn);
        this.deaths = new ErisDeathHooks(bridge, logger);
        this.combat = new ErisCombatHooks(bridge, logger);
        this.mobs = new ErisMobHooks(bridge, logger);
        this.life = new ErisEntityLifeHooks(bridge, logger);
        this.animals = new ErisAnimalHooks(bridge, logger);
        this.playerDeaths = new ErisPlayerDeathHook(bridge, logger, () -> drop("player death"));
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOW, true, EntityJoinLevelEvent.class, joinListener);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOW, true, EntityTeleportEvent.class, teleportListener);
    }

    void close() {
        PortalMixinSupport.clear(this);
        PortalMixinSupport.clear(gatewayTransit);
        hanging.close();
        projectiles.close();
        vehicles.close();
        entityWorld.close();
        entityState.close();
        leashes.close();
        items.close();
        deaths.close();
        combat.close();
        mobs.close();
        life.close();
        animals.close();
        playerDeaths.close();
        NeoForge.EVENT_BUS.unregister(joinListener);
        NeoForge.EVENT_BUS.unregister(teleportListener);
    }

    @Override
    public dev.brms.eris.bridge.HookPoint<dev.brms.eris.bridge.EntityDropItem> dropItem() {
        return bridge.itemUse().dropItem();
    }

    @Override
    public dev.brms.eris.bridge.HookPoint<dev.brms.eris.bridge.EntityLeash> leash() {
        return leashes.leash();
    }

    @Override
    public dev.brms.eris.bridge.HookPoint<dev.brms.eris.bridge.EntityUnleash> unleash() {
        return leashes.unleash();
    }

    @Override
    public dev.brms.eris.bridge.AnimalHooks animals() {
        return animals;
    }

    @Override
    public dev.brms.eris.bridge.CombatHooks combat() {
        return combat;
    }

    @Override
    public dev.brms.eris.bridge.MobHooks mobs() {
        return mobs;
    }

    /** The hooks of ADR-071 track A3; the player ones are answered by {@code ErisHooks}. */
    ErisEntityLifeHooks life() {
        return life;
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.EntityAdded> added() {
        return life.added();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.EntityRemovedFromWorld> removed() {
        return life.removed();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.EntityDiscard> discarded() {
        return life.discarded();
    }

    /** Events dropped because they arrived off the server thread. */
    int droppedOffThread() {
        return dropped.get();
    }

    /**
     * Marks a bridge-requested teleport. It is also exempt from the player gates (ADR-030 D3): it
     * already went through the Bukkit event.
     */
    void suppress(boolean on, Entity entity) {
        suppressed += on ? 1 : -1;
        if (entity instanceof ServerPlayer player) {
            if (on) {
                MoveSupport.beginExempt(player);
            } else {
                MoveSupport.endExempt(true);
            }
        }
    }

    /** Whether the bridge itself is moving an entity, which raises no event of a travel. */
    boolean suppressed() {
        return suppressed > 0;
    }

    /** The plain hook point the player gates fire. */
    SimpleHookPoint<EntityTeleport> teleportHook() {
        return teleport;
    }

    /**
     * Remembers why a player is about to move, from the NeoForge event the game posted just before.
     * The gate at the move site consumes it; it never leaks to another tick or another destination.
     */
    void recordCause(ServerPlayer player, TeleportReason reason, double x, double y, double z) {
        pendingPlayer = player.getUUID();
        pendingReason = reason;
        pendingGateway = null;
        if (reason == TeleportReason.CHORUS_FRUIT) {
            chorusPlayer = player.getUUID();
            chorusTick = server.getTickCount();
            chorusX = player.getX();
            chorusY = player.getY();
            chorusZ = player.getZ();
        }
        pendingTick = server.getTickCount();
        pendingX = x;
        pendingY = y;
        pendingZ = z;
    }

    @Override
    public void leaving(Entity entity, Portal portal, DimensionTransition transition) {
        if (!(entity instanceof ServerPlayer player) || !server.isSameThread()) {
            return;
        }
        TeleportReason reason;
        if (portal instanceof NetherPortalBlock) {
            reason = TeleportReason.NETHER_PORTAL;
        } else if (portal instanceof EndPortalBlock) {
            reason = TeleportReason.END_PORTAL;
        } else if (portal instanceof EndGatewayBlock) {
            reason = TeleportReason.END_GATEWAY;
        } else {
            return;
        }
        Vec3 to = transition.pos();
        recordCause(player, reason, to.x, to.y, to.z);
        if (reason == TeleportReason.END_GATEWAY) {
            pendingGateway = gatewayOf(player);
        }
    }

    /** The End gateway the entity is leaving through, or null. */
    private static BlockRef gatewayOf(Entity entity) {
        PortalProcessor portal = entity.portalProcess;
        if (portal == null
                || !portal.isSamePortal((Portal) Blocks.END_GATEWAY)
                || !(entity.level().getBlockEntity(portal.getEntryPosition())
                        instanceof TheEndGatewayBlockEntity)) {
            return null;
        }
        BlockPos pos = portal.getEntryPosition();
        return new BlockRef(
                entity.level().dimension().location().toString(),
                new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
    }

    /** The gateway of the cause {@link #consumeCause} answered last, or null. */
    BlockRef consumedGateway() {
        return consumedGateway;
    }

    /**
     * {@code EntityTeleportEndGatewayEvent} (ADR-071): an entity that is no player, whom the move
     * gate does not see.
     *
     * @return {@code transition} when nothing changes; null keeps the entity where it is
     */
    private DimensionTransition gateway(Entity entity, DimensionTransition transition) {
        try {
            BlockRef block = !suppressed() && teleport.hasSubscribers() ? gatewayOf(entity) : null;
            if (block == null) {
                return transition;
            }
            Vec3 pos = transition.pos();
            LocationRecord from =
                    new LocationRecord(
                            entity.level().dimension().location().toString(),
                            entity.getX(),
                            entity.getY(),
                            entity.getZ(),
                            entity.getYRot(),
                            entity.getXRot());
            LocationRecord to =
                    new LocationRecord(
                            transition.newLevel().dimension().location().toString(),
                            pos.x,
                            pos.y,
                            pos.z,
                            transition.yRot(),
                            entity.getXRot());
            EntityTeleport payload =
                    new EntityTeleport(
                            bridge.entity(entity),
                            from,
                            to,
                            TeleportReason.END_GATEWAY,
                            false,
                            block);
            PromotionGuard.fire(teleport, payload);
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
            bridge.logFailure("end gateway teleport", t);
            return transition;
        }
    }

    /** The recorded cause when it matches this player, tick and destination, else UNKNOWN. */
    TeleportReason consumeCause(ServerPlayer player, double x, double y, double z) {
        TeleportReason reason = TeleportReason.UNKNOWN;
        if (player.getUUID().equals(pendingPlayer) && pendingTick == server.getTickCount()) {
            double dx = pendingX - x;
            double dy = pendingY - y;
            double dz = pendingZ - z;
            // A chorus fruit lowers the target to the ground before it teleports, so only x and z
            // identify it; every other cause moves to the event's exact target.
            if (pendingReason == TeleportReason.CHORUS_FRUIT) {
                dy = 0;
            }
            if (dx * dx + dy * dy + dz * dz < 1.0E-4) {
                reason = pendingReason;
            }
        }
        consumedGateway = reason == TeleportReason.END_GATEWAY ? pendingGateway : null;
        pendingPlayer = null;
        pendingReason = null;
        pendingGateway = null;
        return reason;
    }

    /**
     * Whether this teleport is the game restoring the position a chorus fruit started from: {@code
     * LivingEntity#randomTeleport} teleports to a trial spot and, when it collides, back to the
     * origin. Paper reverts it without an event, and a plugin that vetoed the way out must not
     * leave the player inside a block, so the gate lets it through.
     */
    boolean isChorusRevert(ServerPlayer player, double x, double y, double z) {
        if (!player.getUUID().equals(chorusPlayer) || chorusTick != server.getTickCount()) {
            return false;
        }
        double dx = chorusX - x;
        double dy = chorusY - y;
        double dz = chorusZ - z;
        return dx * dx + dy * dy + dz * dz < 1.0E-8;
    }

    @Override
    public HookPoint<EntitySpawn> spawn() {
        return items.spawn();
    }

    @Override
    public HookPoint<ItemMerge> itemMerge() {
        return items.merge();
    }

    @Override
    public HookPoint<ItemDespawn> itemDespawn() {
        return items.despawn();
    }

    @Override
    public HookPoint<EntityDeath> death() {
        return deaths.death();
    }

    @Override
    public HookPoint<PlayerDeath> playerDeath() {
        return playerDeaths.playerDeath();
    }

    @Override
    public HookPoint<EntityTeleport> teleport() {
        return teleportActive;
    }

    @Override
    public ProjectileHooks projectiles() {
        return projectiles;
    }

    @Override
    public EntityWorldHooks entityWorld() {
        return entityWorld;
    }

    @Override
    public EntityStateHooks entityState() {
        return entityState;
    }

    @Override
    public VehicleHooks vehicles() {
        return vehicles;
    }

    @Override
    public HookPoint<HangingPlace> hangingPlace() {
        return hanging.place();
    }

    @Override
    public HookPoint<HangingBreak> hangingBreak() {
        return hanging.breaking();
    }

    @Override
    public HookPoint<ObjectDamage> objectDamage() {
        return hanging.damage();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.HealthRegain> regainHealth() {
        return bridge.playerStates().regainHealth();
    }

    @Override
    public HookPoint<dev.brms.eris.bridge.EntityShear> shear() {
        return bridge.shearFish().shear();
    }

    private void drop(Object event) {
        drop(event.getClass().getSimpleName());
    }

    private void drop(String what) {
        dropped.incrementAndGet();
        if (warned.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Dropped {0} fired off the server thread; plugins do not see it (ADR-009)",
                    what);
        }
    }

    private void onJoin(EntityJoinLevelEvent event) {
        // ADR-050: a bolt is a lightning strike, never a spawn.
        if (event.getEntity() instanceof LightningBolt bolt) {
            onLightning(event, bolt);
            return;
        }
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
        // What a loading chunk brings is no spawn, as on Paper, and a handler run here that loads a
        // chunk would hang the server (ADR-044).
        if (RidingMixinSupport.chunkLoading()) {
            return;
        }
        Entity entity = event.getEntity();
        // Loaded entities and travellers between dimensions are no spawn (ADR-044).
        if (event.loadedFromDisk() || items.consumeTraveller(entity)) {
            return;
        }
        boolean item = entity instanceof ItemEntity;
        // An item entity without a stack leaves at its first tick. One that is cancelled and
        // removed was replaced by the item's own entity, which has a join of its own.
        if (item && (((ItemEntity) entity).getItem().isEmpty() || mod && entity.isRemoved())) {
            return;
        }
        // ADR-071: a spawner that was refused takes its riders with it, as Paper's event does.
        SpawnerSupport.Note spawner = SpawnerSupport.current();
        if (spawner != null && spawner.refused() && spawner.covers(entity) && !mod) {
            event.setCanceled(true);
            PluginSpawnRefusal.mark(entity);
            if (VetoSettings.entities) {
                FinalVerdicts.record(event, FinalVerdicts.CANCEL);
            }
            return;
        }
        EntitySpawn payload =
                new EntitySpawn(bridge.entity(entity), false, mod, item, origin(entity, spawner));
        // The saved ride of a joining player: the game would destroy a refused part, contents
        // included, so the plugin is told and its refusal is not honoured.
        int saved = RidingMixinSupport.suspendSavedRide();
        int restoring = RidingMixinSupport.suspendRestoring();
        boolean removedBefore = entity.isRemoved();
        try {
            spawn.fire(payload);
        } finally {
            RidingMixinSupport.loadingSavedRide(saved);
            RidingMixinSupport.restoring(restoring);
        }
        // A handler that removes the entity refuses it too, as Paper's add does. Not one it sent
        // to another dimension: that removes the old object while a copy lives on.
        boolean removed =
                !removedBefore
                        && entity.getRemovalReason() != null
                        && entity.getRemovalReason().shouldDestroy();
        if (!mod && (payload.cancelled() || removed) && saved == 0) {
            event.setCanceled(true);
            if (spawner != null && spawner.pos() != null && entity == spawner.root()) {
                spawner.refuse();
            }
            if (payload.cancelled()) {
                PluginSpawnRefusal.mark(entity);
            } else {
                PluginSpawnRefusal.markRemoved(entity);
            }
            if (VetoSettings.entities) {
                FinalVerdicts.record(event, FinalVerdicts.CANCEL);
            }
        }
    }

    /** One per spawn type, so that no spawn allocates its name. */
    private static final SpawnSource[] ORIGINS =
            java.util.Arrays.stream(MobSpawnType.values())
                    .map(type ->
                            new SpawnSource(
                                    type.name().toLowerCase(java.util.Locale.ROOT),
                                    java.util.Optional.empty()))
                    .toArray(SpawnSource[]::new);

    /** Why the entity spawns (ADR-071), or null when the game does not say. */
    private static SpawnSource origin(Entity entity, SpawnerSupport.Note spawner) {
        if (spawner != null && spawner.covers(entity)) {
            if (spawner.pos() == null) {
                return ORIGINS[MobSpawnType.COMMAND.ordinal()];
            }
            MobSpawnType type = spawner.trial() ? MobSpawnType.TRIAL_SPAWNER : MobSpawnType.SPAWNER;
            if (entity != spawner.root()) {
                return ORIGINS[type.ordinal()];
            }
            return new SpawnSource(
                    ORIGINS[type.ordinal()].reason(),
                    java.util.Optional.of(ErisEntityLifeHooks.ref(spawner.level(), spawner.pos())));
        }
        if (entity instanceof SpawnTypeCarrier carrier && carrier.eris$spawnedNow() != null) {
            return ORIGINS[carrier.eris$spawnedNow().ordinal()];
        }
        return null;
    }

    private void onLightning(EntityJoinLevelEvent event, LightningBolt bolt) {
        SimpleHookPoint<LightningStrike> lightning = lightningHook;
        boolean mod = event.isCanceled();
        boolean wanted = mod ? lightning.wantsCancelled() : lightning.hasSubscribers();
        if (!wanted && !LightningMixinSupport.active()) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel)) {
            return;
        }
        if (!server.isSameThread()) {
            if (wanted) {
                drop(event);
            }
            return;
        }
        // Taken before any other exit: a note never outlives the decision it was made for.
        LightningMixinSupport.Source source = LightningMixinSupport.take(bolt);
        if (!wanted
                || RidingMixinSupport.chunkLoading()
                || event.loadedFromDisk()
                || items.consumeTraveller(bolt)) {
            return;
        }
        // The enchantment effect credits its player only after the bolt is added.
        if (source.owner() != null) {
            bolt.setCause(source.owner());
        }
        // ADR-016: a fake player never fires.
        if (bolt.getCause() instanceof FakePlayer) {
            return;
        }
        LightningStrike payload = new LightningStrike(bridge.entity(bolt), source.cause(), mod);
        lightning.fire(payload);
        // A listener may also have removed the bolt: it must not be added then.
        if (!mod && (payload.cancelled() || bolt.isRemoved())) {
            event.setCanceled(true);
            if (VetoSettings.entities) {
                FinalVerdicts.record(event, FinalVerdicts.CANCEL);
            }
        }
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
        if (!mod && entity instanceof ServerPlayer player) {
            // ADR-030: for players the plugin decides at the move site, after every mod event
            // (so no mod can undo a cancel). This listener only records why the move happens.
            recordCause(
                    player,
                    reasonOf(event),
                    event.getTargetX(),
                    event.getTargetY(),
                    event.getTargetZ());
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
        PromotionGuard.fire(teleport, payload);
        if (mod) {
            // Sticky veto: nothing the plugins wrote is applied.
            return;
        }
        if (payload.cancelled()) {
            event.setCanceled(true);
            if (VetoSettings.entities) {
                FinalVerdicts.record(event, FinalVerdicts.CANCEL);
            }
            return;
        }
        LocationRecord result = payload.to();
        event.setTargetX(result.x());
        event.setTargetY(result.y());
        event.setTargetZ(result.z());
        // ADR-031 A.1 (V6): recorded only when the plugin moved the destination.
        if (VetoSettings.valueEntities
                && (result.x() != to.x() || result.y() != to.y() || result.z() != to.z())) {
            FinalVerdicts.recordTarget(event, result.x(), result.y(), result.z());
        }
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
