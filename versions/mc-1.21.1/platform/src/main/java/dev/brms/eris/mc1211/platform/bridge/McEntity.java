// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.AreaEffectCloudBridge;
import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.BoatBridge;
import dev.brms.eris.bridge.Box3d;
import dev.brms.eris.bridge.ChunkCoord;
import dev.brms.eris.bridge.CloudPotion;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityCategory;
import dev.brms.eris.bridge.EntityDiscard;
import dev.brms.eris.bridge.EntityFlag;
import dev.brms.eris.bridge.EntityKind;
import dev.brms.eris.bridge.EntityOrigin;
import dev.brms.eris.bridge.ExperienceOrbBridge;
import dev.brms.eris.bridge.HorseBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.LightningInfo;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.MinecartBridge;
import dev.brms.eris.bridge.RaiderBridge;
import dev.brms.eris.bridge.TeleportRequest;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.platform.DispenserSources;
import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import dev.brms.eris.mc1211.platform.EntityOriginData;
import dev.brms.eris.mc1211.platform.EntityPluginData;
import dev.brms.eris.mc1211.platform.EntityPluginDataCarrier;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import dev.brms.eris.mc1211.platform.mixin.ArrowAccess;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * An entity by UUID (ADR-009 decision 8). It holds a weak reference to the game object it last saw
 * and a last-known world key. On the server thread a removed or missing object is looked up again
 * by UUID (the game builds a new object when a non-player entity changes dimension); off the server
 * thread the weak reference is all there is, because the game's UUID index is a plain map. A
 * removed object reads as gone until the next server-thread call resolves it again.
 *
 * <p>{@code @AnyThread} reads touch only fields the game itself reads from other threads (position,
 * rotation, motion, entity data items): racy but never throwing. Every {@code @MainThread} mutator
 * starts with {@link ErisGameBridge#requireMainThread(String)}.
 */
class McEntity implements EntityBridge {

    // Printing a registry key allocates a new String each time, and wrappers are built for every
    // spawned or merged item (ADR-044): one String per type and per dimension.
    private static final Map<EntityType<?>, String> TYPE_KEYS = new ConcurrentHashMap<>();
    private static final Map<ResourceKey<Level>, String> WORLD_KEYS = new ConcurrentHashMap<>();

    final ErisGameBridge bridge;
    final MinecraftServer server;
    private final UUID uuid;
    private final String typeKey;
    final EntityTraits.Traits traits;
    private final boolean areaEffectCloud;
    private volatile WeakReference<Entity> ref;
    private volatile String lastWorldKey;
    private volatile int lastEntityId;
    // Only for an entity of WorldBridge#createEntity, until it is added: no world holds it yet.
    private Entity unadded;
    // A mod's fake player (ADR-040): its UUID may be a player's, so it is never looked up or
    // compared by it, and plugins change nothing of it.
    private final boolean machine;

    McEntity(ErisGameBridge bridge, Entity entity) {
        this(bridge, entity, entity.getUUID(), false);
    }

    /** As the other constructor, for a machine whose identity is not the game object's UUID. */
    McEntity(ErisGameBridge bridge, Entity entity, UUID uuid) {
        this(bridge, entity, uuid, true);
    }

    private McEntity(ErisGameBridge bridge, Entity entity, UUID uuid, boolean machine) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.uuid = uuid;
        this.machine = machine;
        this.typeKey = typeKeyOf(entity.getType());
        this.traits = EntityTraits.of(entity.getClass());
        this.areaEffectCloud = entity instanceof AreaEffectCloud;
        this.ref = new WeakReference<>(entity);
        this.lastWorldKey = worldKeyOf(entity);
        this.lastEntityId = entity.getId();
    }

    private static String typeKeyOf(EntityType<?> type) {
        String known = TYPE_KEYS.get(type);
        return known != null
                ? known
                : TYPE_KEYS.computeIfAbsent(
                        type, t -> BuiltInRegistries.ENTITY_TYPE.getKey(t).toString());
    }

    private static String worldKeyOf(Entity entity) {
        ResourceKey<Level> dimension = entity.level().dimension();
        String known = WORLD_KEYS.get(dimension);
        return known != null
                ? known
                : WORLD_KEYS.computeIfAbsent(dimension, key -> key.location().toString());
    }

    /** Holds the entity strongly until {@link #release}. */
    final void hold(Entity entity) {
        this.unadded = entity;
    }

    final void release() {
        this.unadded = null;
    }

    /** Points this wrapper at a new game object with the same identity (respawn, dimension). */
    final void refresh(Entity entity) {
        this.ref = new WeakReference<>(entity);
        this.lastWorldKey = worldKeyOf(entity);
        this.lastEntityId = entity.getId();
        refreshed(entity);
    }

    /** After {@link #refresh}: a player's bridge tells its wrapper here (ADR-009 Amendment J). */
    void refreshed(Entity entity) {}

    /**
     * The live game object, or {@code null} when gone (or, off the server thread, when the cached
     * object was replaced).
     */
    final Entity live() {
        Entity cached = ref.get();
        if (cached != null && !cached.isRemoved()) {
            return cached;
        }
        if (machine || !server.isSameThread()) {
            // By UUID a machine would turn into its owner.
            return null;
        }
        Entity found = bridge.findEntity(uuid, lastWorldKey);
        if (found != null) {
            refresh(found);
        }
        return found;
    }

    /** The object a change goes to: none for a machine (ADR-040 section 3). */
    final Entity writable() {
        return machine ? null : live();
    }

    /** As {@link #writable}, over {@link #handle}. */
    final Entity writableHandle() {
        return machine ? null : handle();
    }

    /** The cached object even if removed: for last-known values only. */
    final Entity lastSeen() {
        return ref.get();
    }

    @Override
    public final UUID uuid() {
        return uuid;
    }

    @Override
    public void retainWrapper(Object wrapper) {
        Entity entity = writable();
        if (entity != null) {
            EntityPluginDataCarrier carrier = (EntityPluginDataCarrier) entity;
            // Looked up far more often than it changes: no write for a slot that is right.
            if (carrier.eris$wrapper() != wrapper) {
                carrier.eris$wrapper(wrapper);
            }
        }
    }

    @Override
    public final int entityId() {
        Entity entity = live();
        return entity != null ? entity.getId() : lastEntityId;
    }

    @Override
    public final String typeKey() {
        return typeKey;
    }

    @Override
    public final LocationRecord location() {
        Entity entity = live();
        if (entity == null) {
            entity = lastSeen();
        }
        if (entity == null) {
            return new LocationRecord(lastWorldKey, 0, 0, 0, 0, 0);
        }
        return new LocationRecord(
                worldKeyOf(entity),
                finite(entity.getX()),
                finite(entity.getY()),
                finite(entity.getZ()),
                entity.getYRot(),
                entity.getXRot());
    }

    private static double finite(double value) {
        return Double.isFinite(value) ? value : 0;
    }

    @Override
    public final Vec3d velocity() {
        Entity entity = live();
        if (entity == null) {
            return Vec3d.ZERO;
        }
        Vec3 motion = entity.getDeltaMovement();
        return new Vec3d(finite(motion.x), finite(motion.y), finite(motion.z));
    }

    @Override
    public final void setVelocity(Vec3d velocity) {
        bridge.requireMainThread("entity velocity");
        Entity entity = writable();
        if (entity != null) {
            // The block collision scan covers the whole movement, so a huge Y would freeze the
            // server. Paper clamps that scan to the world height; here the velocity is held to it.
            double height = entity.level().getHeight();
            entity.setDeltaMovement(
                    velocity.x(), Mth.clamp(velocity.y(), -height, height), velocity.z());
            // The flag the game uses to send the new motion to the client (knockback does the
            // same).
            entity.hurtMarked = true;
        }
    }

    @Override
    public final String worldKey() {
        Entity entity = live();
        return entity != null ? worldKeyOf(entity) : lastWorldKey;
    }

    @Override
    public final Optional<WorldBridge> world() {
        Entity entity = live();
        return entity == null ? Optional.empty() : bridge.worlds().byKey(worldKey());
    }

    @Override
    public final boolean isAlive() {
        Entity entity = live();
        return entity != null && entity.isAlive();
    }

    @Override
    public final Optional<String> customName() {
        Entity entity = live();
        if (entity == null || entity.getCustomName() == null) {
            return Optional.empty();
        }
        return Optional.of(Texts.toLegacy(entity.getCustomName()));
    }

    @Override
    public final void setCustomName(String legacyText) {
        bridge.requireMainThread("entity custom name");
        Entity entity = writable();
        if (entity != null) {
            entity.setCustomName(
                    legacyText == null || legacyText.isEmpty() ? null : Texts.legacy(legacyText));
        }
    }

    @Override
    public final void remove() {
        bridge.requireMainThread("entity remove");
        Entity entity = live();
        if (entity != null && !(entity instanceof ServerPlayer)) {
            Object[] outer = EntityLifeSupport.note(entity, EntityDiscard.Cause.PLUGIN);
            try {
                entity.discard();
            } finally {
                EntityLifeSupport.endNote(outer);
            }
        }
    }

    @Override
    public final List<EntityBridge> passengers() {
        Entity entity = live();
        if (entity == null) {
            return List.of();
        }
        List<Entity> riding = entity.getPassengers();
        List<EntityBridge> result = new ArrayList<>(riding.size());
        for (Entity passenger : riding) {
            result.add(bridge.entity(passenger));
        }
        return result;
    }

    @Override
    public final Optional<EntityBridge> vehicle() {
        Entity entity = live();
        Entity vehicle = entity == null ? null : entity.getVehicle();
        return vehicle == null ? Optional.empty() : Optional.of(bridge.entity(vehicle));
    }

    @Override
    public final boolean teleport(TeleportRequest request) {
        bridge.requireMainThread("teleport");
        Entity entity = writable();
        if (entity == null || !entity.isAlive()) {
            return false;
        }
        // A player that is not in the world yet (the login place event) cannot be moved, as on
        // Paper.
        if (entity instanceof ServerPlayer player && player.connection == null) {
            return false;
        }
        Optional<ServerLevel> destination = bridge.levelOf(request.to().worldKey());
        if (destination.isEmpty()) {
            return false;
        }
        ServerLevel level = destination.get();
        LocationRecord to = request.to();
        float pitch = Mth.clamp(to.pitch(), -90.0F, 90.0F);
        boolean sameWorld = entity.level() == level;
        // Paper's CraftEntity#teleport rules: a vehicle or passengers only travel along inside one
        // world; otherwise the entity dismounts and its passengers stay behind. A refused move
        // (a mod vetoed the dimension travel, the entity type cannot be rebuilt) puts them back.
        Entity vehicle = entity.getVehicle();
        List<Entity> passengers = List.copyOf(entity.getPassengers());
        boolean dismount = !sameWorld || !request.retainVehicle();
        boolean eject = !sameWorld || !request.retainPassengers();
        if (!sameWorld) {
            // ADR-062: nobody can refuse to get off on the way to another world.
            entity.unRide();
        } else {
            if (dismount) {
                entity.stopRiding();
                if (entity.getVehicle() != null) {
                    return false; // a plugin or a mod refused the exit
                }
            }
            if (eject) {
                entity.ejectPassengers();
            }
        }
        boolean moved;
        bridge.entityHooksSuppressed(true, entity);
        try {
            moved = move(entity, level, to, pitch, sameWorld);
        } finally {
            bridge.entityHooksSuppressed(false, entity);
        }
        if (!moved && entity.isAlive() && !entity.isRemoved()) {
            if (dismount && vehicle != null && !vehicle.isRemoved()) {
                entity.startRiding(vehicle, true);
            }
            if (eject) {
                for (Entity passenger : passengers) {
                    if (!passenger.isRemoved()) {
                        passenger.startRiding(entity, true);
                    }
                }
            }
        }
        return moved;
    }

    private boolean move(
            Entity entity, ServerLevel level, LocationRecord to, float pitch, boolean sameWorld) {
        if (entity instanceof ServerPlayer player) {
            if (sameWorld) {
                return player.teleportTo(level, to.x(), to.y(), to.z(), Set.of(), to.yaw(), pitch);
            }
            // ServerPlayer.teleportTo dismounts before changeDimension; nothing to undo for a
            // player the caller already dismounted.
            player.teleportTo(level, to.x(), to.y(), to.z(), to.yaw(), pitch);
            // changeDimension returns early when a mod vetoes the travel event.
            return player.serverLevel() == level;
        }
        if (sameWorld) {
            return entity.teleportTo(level, to.x(), to.y(), to.z(), Set.of(), to.yaw(), pitch);
        }
        Entity moved =
                entity.changeDimension(
                        new DimensionTransition(
                                level,
                                new Vec3(to.x(), to.y(), to.z()),
                                Vec3.ZERO,
                                to.yaw(),
                                pitch,
                                DimensionTransition.DO_NOTHING));
        if (moved == null) {
            return false;
        }
        refresh(moved);
        return true;
    }

    @Override
    public final CompletableFuture<Boolean> teleportAsync(TeleportRequest request) {
        LocationRecord to = request.to();
        ChunkCoord chunk = to.chunk();
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        if (machine) {
            result.complete(false);
            return result;
        }
        Optional<McWorld> world = bridge.mcWorlds().find(to.worldKey());
        if (world.isEmpty() || bridge.isStopping()) {
            result.complete(false);
            return result;
        }
        world.get()
                .chunkAsync(chunk.x(), chunk.z(), true, this instanceof McPlayer)
                .thenApplyAsync(
                        loaded -> {
                            if (loaded.isEmpty() || bridge.isStopping() || !server.isSameThread()) {
                                return false;
                            }
                            return teleport(request);
                        },
                        server)
                .whenComplete((done, failure) -> {
                    if (failure != null) {
                        bridge.logFailure("teleportAsync", failure);
                        result.complete(false);
                    } else {
                        result.complete(done);
                    }
                });
        return result;
    }

    @Override
    public final int fireTicks() {
        Entity entity = live();
        return entity == null ? 0 : entity.getRemainingFireTicks();
    }

    @Override
    public final void setFireTicks(int ticks) {
        bridge.requireMainThread("entity fire ticks");
        Entity entity = writable();
        if (entity != null) {
            entity.setRemainingFireTicks(ticks);
        }
    }

    @Override
    public final int freezeTicks() {
        Entity entity = live();
        return entity == null ? 0 : entity.getTicksFrozen();
    }

    @Override
    public final void setFreezeTicks(int ticks) {
        bridge.requireMainThread("entity freeze ticks");
        Entity entity = writable();
        if (entity != null) {
            entity.setTicksFrozen(ticks);
        }
    }

    @Override
    public final int portalCooldown() {
        Entity entity = live();
        return entity == null ? 0 : entity.getPortalCooldown();
    }

    @Override
    public final void setPortalCooldown(int ticks) {
        bridge.requireMainThread("entity portal cooldown");
        Entity entity = writable();
        if (entity != null) {
            entity.setPortalCooldown(ticks);
        }
    }

    @Override
    public final int maxFreezeTicks() {
        Entity entity = live();
        return entity == null ? 140 : entity.getTicksRequiredToFreeze();
    }

    @Override
    public final float fallDistance() {
        Entity entity = live();
        return entity == null ? 0 : entity.fallDistance;
    }

    @Override
    public final void setFallDistance(float distance) {
        bridge.requireMainThread("entity fall distance");
        Entity entity = writable();
        if (entity != null) {
            entity.fallDistance = distance;
        }
    }

    @Override
    public final double eyeHeight() {
        Entity entity = live();
        return entity == null ? 0 : entity.getEyeHeight();
    }

    @Override
    public final boolean isSneaking() {
        Entity entity = live();
        return entity != null && entity.isShiftKeyDown();
    }

    @Override
    public final boolean ejectPassengers() {
        bridge.requireMainThread("entity eject");
        Entity entity = writable();
        if (entity == null || !entity.isVehicle()) {
            return false;
        }
        entity.ejectPassengers();
        return true;
    }

    // --- owner, tamed state, shooter, category (ADR-025) ---------------------------------------

    @Override
    public final Optional<UUID> ownerUuid() {
        return live() instanceof OwnableEntity ownable
                ? Optional.ofNullable(ownable.getOwnerUUID())
                : Optional.empty();
    }

    @Override
    public final boolean tamed() {
        Entity entity = live();
        if (entity == null || !traits.tameable()) {
            return false;
        }
        if (entity instanceof TamableAnimal animal) {
            return animal.isTame();
        }
        if (entity instanceof AbstractHorse horse) {
            return horse.isTamed();
        }
        return entity instanceof OwnableEntity ownable && ownable.getOwnerUUID() != null;
    }

    @Override
    public final Optional<UUID> shooterUuid() {
        // A machine's UUID may be a player's: better no shooter than the owner (ADR-040).
        return live() instanceof Projectile projectile
                        && !(bridge.machineActors() && projectile.cachedOwner instanceof FakePlayer)
                ? Optional.ofNullable(projectile.ownerUUID)
                : Optional.empty();
    }

    @Override
    public final void setOwner(UUID owner) {
        bridge.requireMainThread("entity owner");
        Entity entity = writable();
        if (entity instanceof TamableAnimal animal) {
            // Paper's CraftTameableAnimal#setOwner: tame state first, the target is dropped, then
            // the owner (a null owner untames and clears).
            animal.setTame(owner != null, true);
            if (owner != null) {
                dropTarget(animal);
            }
            animal.setOwnerUUID(owner);
        } else if (entity instanceof AbstractHorse horse) {
            horse.setTamed(owner != null);
            if (owner != null) {
                dropTarget(horse);
            }
            horse.setOwnerUUID(owner);
        }
    }

    /** The bridge's own write: no target event (ADR-052). */
    private static void dropTarget(Mob mob) {
        Mob previous = TargetMixinSupport.beginWrite(mob);
        try {
            mob.setTarget(null);
        } finally {
            TargetMixinSupport.endWrite(previous);
        }
    }

    @Override
    public final void setTamed(boolean tamed) {
        bridge.requireMainThread("entity tamed state");
        Entity entity = writable();
        if (entity instanceof TamableAnimal animal) {
            animal.setTame(tamed, true);
            if (!tamed) {
                animal.setOwnerUUID(null);
            }
        } else if (entity instanceof AbstractHorse horse) {
            // CraftAbstractHorse#setTamed only flips the flag; the owner stays.
            horse.setTamed(tamed);
        }
    }

    @Override
    public final void setShooter(UUID shooter) {
        bridge.requireMainThread("projectile shooter");
        if (writable() instanceof Projectile projectile) {
            DispenserSources.remove(projectile);
            Entity owner = shooter == null ? null : bridge.findEntity(shooter, lastWorldKey);
            if (owner != null) {
                projectile.setOwner(owner);
            } else {
                // Projectile#setOwner ignores null, so a clear writes the two fields itself.
                projectile.ownerUUID = null;
                projectile.cachedOwner = null;
            }
        }
    }

    @Override
    public final EntityCategory category() {
        return traits.category();
    }

    @Override
    public final boolean tameable() {
        return traits.tameable();
    }

    @Override
    public final EntityKind entityKind() {
        return traits.kind();
    }

    // --- ADR-051 -------------------------------------------------------------------------------

    @Override
    public final boolean isInWorld() {
        Entity entity = live();
        if (entity == null || !entity.isAddedToLevel()) {
            return false;
        }
        release(); // it may have been added as a rider of another entity
        return true;
    }

    @Override
    public final boolean startRiding(EntityBridge vehicle, boolean force) {
        bridge.requireMainThread("entity riding");
        Entity rider = writable();
        Entity mount = vehicle instanceof McEntity wrapper ? wrapper.writable() : null;
        // The game does not compare the worlds; Paper does.
        // live() may answer a removed player.
        return rider != null
                && mount != null
                && !rider.isRemoved()
                && !mount.isRemoved()
                && rider.level() == mount.level()
                && rider.startRiding(mount, force);
    }

    @Override
    public final void stopRiding() {
        bridge.requireMainThread("entity dismount");
        Entity entity = writable();
        if (entity != null) {
            entity.stopRiding();
        }
    }

    @Override
    public final Optional<BlockLoot> loot() {
        bridge.requireMainThread("entity loot");
        Entity entity = live();
        if (entity instanceof Mob mob) {
            return Optional.of(lootOf(mob.getLootTable(), mob.lootTableSeed));
        }
        if (entity instanceof ContainerEntity container) {
            return Optional.of(lootOf(container.getLootTable(), container.getLootTableSeed()));
        }
        return Optional.empty();
    }

    private static BlockLoot lootOf(ResourceKey<LootTable> table, long seed) {
        return new BlockLoot(table == null ? null : table.location().toString(), seed);
    }

    static ResourceKey<LootTable> lootTableKey(String key) {
        if (key == null) {
            return null;
        }
        // ResourceLocation#parse throws an exception that is no IllegalArgumentException.
        ResourceLocation id = ResourceLocation.tryParse(key);
        if (id == null) {
            throw new IllegalArgumentException("Not a loot table key: " + key);
        }
        return ResourceKey.create(Registries.LOOT_TABLE, id);
    }

    @Override
    public final boolean setLootTable(String key) {
        bridge.requireMainThread("entity loot");
        ResourceKey<LootTable> table = lootTableKey(key);
        Entity entity = writable();
        if (entity instanceof Mob mob) {
            mob.lootTable = table;
            return true;
        }
        if (entity instanceof ContainerEntity container) {
            // The stacks as they are: every other read of the container rolls a pending table.
            if (table != null && !container.getItemStacks().stream().allMatch(ItemStack::isEmpty)) {
                return false;
            }
            container.setLootTable(table);
            return true;
        }
        return false;
    }

    @Override
    public final void setLootSeed(long seed) {
        bridge.requireMainThread("entity loot");
        Entity entity = writable();
        if (entity instanceof Mob mob) {
            mob.lootTableSeed = seed;
        } else if (entity instanceof ContainerEntity container) {
            container.setLootTableSeed(seed);
        }
    }

    @Override
    public final Optional<EntityOrigin> origin() {
        Entity entity = live();
        if (entity == null) {
            return Optional.empty();
        }
        EntityOriginData origin = ((EntityPluginDataCarrier) entity).eris$origin();
        if (origin == null) {
            return Optional.empty();
        }
        // Saved without a world: the entity's, as on Paper.
        UUID world =
                origin.worldId() != null ? origin.worldId() : EntityOriginData.worldIdOf(entity);
        return world == null
                ? Optional.empty()
                : Optional.of(
                        new EntityOrigin(new Vec3d(origin.x(), origin.y(), origin.z()), world));
    }

    @Override
    public Object nativeHandle() {
        return live();
    }

    @Override
    public final boolean equals(Object other) {
        // A machine is equal to itself only, never to its owner, in both directions.
        return this == other
                || !machine
                        && other instanceof McEntity entity
                        && !entity.machine
                        && entity.uuid.equals(uuid);
    }

    @Override
    public final int hashCode() {
        return machine ? System.identityHashCode(this) : uuid.hashCode();
    }

    /**
     * The game object even if it was removed or died: the target and the leash holder of Paper are
     * stored whatever their state (ADR-027 fact 13), so the writes need the last handle. Null only
     * once the object was collected.
     */
    final Entity handle() {
        Entity entity = live();
        return entity != null ? entity : lastSeen();
    }

    @Override
    public final boolean leashed() {
        return live() instanceof Leashable leashable && leashable.isLeashed();
    }

    @Override
    public final Optional<EntityBridge> leashHolder() {
        if (live() instanceof Leashable leashable) {
            Entity holder = leashable.getLeashHolder();
            if (holder != null) {
                return Optional.of(bridge.entity(holder));
            }
        }
        return Optional.empty();
    }

    @Override
    public final boolean setLeashHolder(EntityBridge holder) {
        bridge.requireMainThread("leash");
        // Paper's PaperLeashable#setLeashHolder (ADR-027 fact 9). Only public game methods run, so
        // a mod that watches the leash sees the change; no canBeLeashed, type or distance check.
        // The handle even when removed: Paper writes to whatever the wrapper holds.
        if (!(writableHandle() instanceof Leashable leashable)) {
            return false;
        }
        if (holder == null) {
            if (!leashable.isLeashed()) {
                return false;
            }
            leashable.dropLeash(true, false);
            return true;
        }
        if (!(holder instanceof McEntity wrapper)) {
            throw new IllegalArgumentException("Not a platform entity: " + holder);
        }
        Entity target = wrapper.handle();
        if (target == null || !target.isAlive()) {
            return false;
        }
        if (leashable.isLeashed()) {
            leashable.dropLeash(true, false);
        }
        leashable.setLeashedTo(target, true);
        return true;
    }

    @Override
    public final Optional<dev.brms.eris.bridge.BlockRef> shooterBlock() {
        // A projectile whose owner was set afterwards has an entity shooter, as Paper's setOwner
        // clears the block source.
        if (live() instanceof Projectile projectile && projectile.ownerUUID == null) {
            return Optional.ofNullable(DispenserSources.get(projectile));
        }
        return Optional.empty();
    }

    @Override
    public final Optional<EntityBridge> primedBy() {
        // handle(), not live(): the game discards primed TNT before it explodes (ADR-039).
        if (!(handle() instanceof PrimedTnt tnt)) {
            return Optional.empty();
        }
        LivingEntity owner = tnt.getOwner();
        if (owner == null) {
            return Optional.empty();
        }
        return Optional.of(
                owner instanceof ServerPlayer player
                        ? bridge.ownerPlayer(player)
                        : bridge.entity(owner));
    }

    @Override
    public final byte[] persistentData() {
        // handle(), not live(): the data of a removed entity stays readable (ADR-019).
        Entity entity = handle();
        return entity == null ? new byte[0] : EntityPluginData.read(entity);
    }

    @Override
    public final void setPersistentData(byte[] nbt) {
        bridge.requireMainThread("entity persistent data");
        // Parsed before the entity is looked up: bad bytes are refused even when it is gone.
        CompoundTag values = EntityPluginData.parse(nbt);
        Entity entity = writableHandle();
        if (entity != null) {
            EntityPluginData.replace(entity, values);
        }
    }

    @Override
    public final Optional<LightningInfo> lightning() {
        // handle(), not live(): the answer is also wanted for a bolt that is gone or was refused.
        if (!(handle() instanceof LightningBolt bolt)) {
            return Optional.empty();
        }
        ServerPlayer cause = bolt.getCause();
        return Optional.of(
                new LightningInfo(
                        McWorld.isEffectBolt(bolt),
                        cause == null ? Optional.empty() : Optional.of(bridge.ownerPlayer(cause))));
    }

    @Override
    public final Optional<MinecartBridge> minecart() {
        return traits.kind() == EntityKind.MINECART
                ? Optional.of(new McMinecart(this))
                : Optional.empty();
    }

    @Override
    public final Optional<CloudPotion> arrowPotion() {
        return live() instanceof Arrow arrow
                ? Optional.of(
                        McAreaEffectCloud.potionOf(((ArrowAccess) arrow).eris$potionContents()))
                : Optional.empty();
    }

    @Override
    public final void setArrowPotion(CloudPotion potion) {
        bridge.requireMainThread("arrow potion");
        // Built before anything changes: an unknown key changes nothing.
        PotionContents contents =
                McAreaEffectCloud.contentsOf(
                        potion,
                        live() instanceof Arrow read
                                ? ((ArrowAccess) read).eris$potionContents()
                                : PotionContents.EMPTY);
        if (live() instanceof Arrow arrow) {
            ((ArrowAccess) arrow).eris$setPotionContents(contents);
        }
    }

    @Override
    public final int arrowColor() {
        return live() instanceof Arrow arrow ? arrow.getColor() : -1;
    }

    @Override
    public final boolean dropsItem() {
        return live() instanceof FallingBlockEntity block && block.dropItem;
    }

    @Override
    public final void setDropsItem(boolean drops) {
        bridge.requireMainThread("falling block drop");
        if (live() instanceof FallingBlockEntity block) {
            block.dropItem = drops;
        }
    }

    @Override
    public final Optional<AreaEffectCloudBridge> areaEffectCloud() {
        return areaEffectCloud ? Optional.of(new McAreaEffectCloud(this)) : Optional.empty();
    }

    @Override
    public final Optional<BoatBridge> boat() {
        return traits.kind() == EntityKind.BOAT || traits.kind() == EntityKind.CHEST_BOAT
                ? Optional.of(new McBoat(this))
                : Optional.empty();
    }

    @Override
    public final Optional<InventoryBridge> containerInventory() {
        return traits.container()
                ? Optional.of(McInventory.ofEntity(bridge, this, null))
                : Optional.empty();
    }

    @Override
    public final Optional<HorseBridge> horse() {
        return traits.breed() == null
                ? Optional.empty()
                : Optional.of(new McHorse(this, traits.breed()));
    }

    @Override
    public final Optional<RaiderBridge> raider() {
        return traits.raider() ? Optional.of(new McRaider(this)) : Optional.empty();
    }

    @Override
    public final Optional<ExperienceOrbBridge> experienceOrb() {
        return traits.orb() ? Optional.of(new McExperienceOrb(this)) : Optional.empty();
    }

    // --- ADR-066: box, place and state -------------------------------------------------------

    @Override
    public final Box3d boundingBox() {
        Entity entity = live();
        if (entity == null) {
            entity = lastSeen();
        }
        if (entity == null) {
            return new Box3d(Vec3d.ZERO, Vec3d.ZERO);
        }
        AABB box = entity.getBoundingBox();
        return new Box3d(
                new Vec3d(finite(box.minX), finite(box.minY), finite(box.minZ)),
                new Vec3d(finite(box.maxX), finite(box.maxY), finite(box.maxZ)));
    }

    @Override
    public final double width() {
        Entity entity = live() != null ? live() : lastSeen();
        return entity == null ? 0 : entity.getBbWidth();
    }

    @Override
    public final double height() {
        Entity entity = live() != null ? live() : lastSeen();
        return entity == null ? 0 : entity.getBbHeight();
    }

    @Override
    public final boolean isOnGround() {
        Entity entity = live();
        // As CraftEntity#isOnGround: an arrow answers whether it is stuck.
        if (entity instanceof AbstractArrow arrow) {
            return arrow.inGround;
        }
        return entity != null && entity.onGround();
    }

    @Override
    public final boolean isInWater() {
        Entity entity = live();
        return entity != null && entity.isInWater();
    }

    @Override
    public final boolean isUnderWater() {
        Entity entity = live();
        return entity != null && entity.isUnderWater();
    }

    @Override
    public final boolean isInLava() {
        Entity entity = live();
        return entity != null && entity.isInLava();
    }

    @Override
    public final BlockSide facing() {
        Entity entity = live() != null ? live() : lastSeen();
        if (entity == null) {
            return BlockSide.NORTH;
        }
        return switch (entity.getMotionDirection()) {
            case DOWN -> BlockSide.DOWN;
            case UP -> BlockSide.UP;
            case NORTH -> BlockSide.NORTH;
            case SOUTH -> BlockSide.SOUTH;
            case WEST -> BlockSide.WEST;
            case EAST -> BlockSide.EAST;
        };
    }

    @Override
    public final int ticksLived() {
        Entity entity = live();
        return entity == null ? 0 : entity.tickCount;
    }

    @Override
    public final void setTicksLived(int ticks) {
        bridge.requireMainThread("entity age");
        Entity entity = writable();
        if (entity != null) {
            entity.tickCount = ticks;
        }
    }

    @Override
    public final boolean flag(EntityFlag flag) {
        Entity entity = live();
        if (entity == null) {
            return false;
        }
        return switch (flag) {
            case GLOWING -> entity.isCurrentlyGlowing();
            // The question posts EntityInvulnerabilityCheckEvent: only on the server thread.
            case INVULNERABLE ->
                    server.isSameThread()
                            ? entity.isInvulnerableTo(entity.damageSources().generic())
                            : entity.isInvulnerable();
            case SILENT -> entity.isSilent();
            case GRAVITY -> !entity.isNoGravity();
            case NAME_VISIBLE -> entity.isCustomNameVisible();
        };
    }

    @Override
    public final void setFlag(EntityFlag flag, boolean on) {
        bridge.requireMainThread("entity state change");
        Entity entity = writable();
        if (entity == null) {
            return;
        }
        switch (flag) {
            case GLOWING -> entity.setGlowingTag(on);
            case INVULNERABLE -> entity.setInvulnerable(on);
            case SILENT -> entity.setSilent(on);
            case GRAVITY -> entity.setNoGravity(!on);
            case NAME_VISIBLE -> entity.setCustomNameVisible(on);
        }
    }

    @Override
    public final void setSneaking(boolean sneaking) {
        bridge.requireMainThread("entity state change");
        Entity entity = writable();
        if (entity != null) {
            entity.setShiftKeyDown(sneaking);
        }
    }

    @Override
    public final Set<String> scoreboardTags() {
        bridge.requireMainThread("entity scoreboard tags");
        Entity entity = live();
        return entity == null ? Set.of() : Set.copyOf(entity.getTags());
    }

    @Override
    public final boolean addScoreboardTag(String tag) {
        bridge.requireMainThread("entity scoreboard tags");
        Entity entity = writable();
        return entity != null && entity.addTag(tag);
    }

    @Override
    public final boolean removeScoreboardTag(String tag) {
        bridge.requireMainThread("entity scoreboard tags");
        Entity entity = writable();
        return entity != null && entity.removeTag(tag);
    }
}
