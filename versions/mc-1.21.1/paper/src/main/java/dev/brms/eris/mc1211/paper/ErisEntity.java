// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.Box3d;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityFlag;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.bridge.TeleportRequest;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.paper.generated.UnsupportedEntity;
import io.papermc.paper.entity.TeleportFlag;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * An {@code Entity} backed by an {@link EntityBridge}: identity, location, velocity, teleport,
 * passengers, custom name, removal and metadata, box, state flags, scoreboard tags and nearby
 * entities. What is left throws a clear {@link UnsupportedOperationException} until the bridge
 * carries it.
 *
 * <p>Teleports follow {@code CraftEntity#teleport} of Paper 1.21.1 (verified with {@code javap} on
 * build 133): the checks first, then the Bukkit event (here {@link EntityTeleportEvent}; {@link
 * ErisPlayer} fires {@code PlayerTeleportEvent}), then the move. A teleport off the server thread
 * throws {@code Asynchronous entity teleport!}.
 *
 * <p>Public and non-final only so the CraftBukkit facade (ADR-012) can extend it; the constructor
 * is protected and nothing here is meant for plugins.
 */
@SuppressWarnings({"unchecked", "this-escape"}) // erased stubs; subclasses are the facade
public class ErisEntity extends UnsupportedEntity {

    private static volatile Map<String, EntityType> types;

    private final ErisServer server;
    private final EntityBridge bridge;
    private volatile Entity owner;
    private volatile PersistentDataContainer persistentData;

    protected ErisEntity(ErisServer server, EntityBridge bridge) {
        this.server = server;
        this.bridge = bridge;
    }

    /** The bridge entity this wrapper stands for (facade use). */
    protected final EntityBridge entityBridge() {
        return bridge;
    }

    /** The server (facade use). */
    protected final ErisServer erisServer() {
        return server;
    }

    /** A write that runs now on the server thread, otherwise on the next tick (facade use). */
    protected final void onServerThread(String method, Runnable write) {
        AsyncGuard.run(server, method, write);
    }

    /**
     * Tells this object that another one is the Bukkit object plugins see (the CraftBukkit facade
     * forwards to an Eris object it owns). Events and results then carry the owner, so identity and
     * {@code instanceof} checks of plugins hold.
     */
    public final void adoptedBy(Entity owner) {
        this.owner = owner;
    }

    /** The object plugins see: the owner when this is a delegate, else this. */
    protected final Entity self() {
        Entity current = owner;
        return current != null ? current : this;
    }

    // --- Persistent data (ADR-019) ------------------------------------------------------------

    @Override
    public PersistentDataContainer getPersistentDataContainer() {
        PersistentDataContainer container = persistentData;
        if (container == null) {
            container = new ErisPersistentDataContainer(new EntityDataStore(server, bridge));
            persistentData = container;
        }
        return container;
    }

    // --- Permissions (players override all of these) ------------------------------------------

    @Override
    public boolean isPermissionSet(String name) {
        return server.entityPermissions().isPermissionSet(name);
    }

    @Override
    public boolean isPermissionSet(Permission permission) {
        return server.entityPermissions().isPermissionSet(permission);
    }

    @Override
    public boolean hasPermission(String name) {
        return server.entityPermissions().hasPermission(name);
    }

    @Override
    public boolean hasPermission(Permission permission) {
        return server.entityPermissions().hasPermission(permission);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin) {
        return server.entityPermissions().addAttachment(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, String name, boolean value) {
        return server.entityPermissions().addAttachment(plugin, name, value);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, int ticks) {
        return server.entityPermissions().addAttachment(plugin, ticks);
    }

    @Override
    public PermissionAttachment addAttachment(
            Plugin plugin, String name, boolean value, int ticks) {
        return server.entityPermissions().addAttachment(plugin, name, value, ticks);
    }

    @Override
    public void removeAttachment(PermissionAttachment attachment) {
        server.entityPermissions().removeAttachment(attachment);
    }

    @Override
    public void recalculatePermissions() {
        server.entityPermissions().recalculatePermissions();
    }

    @Override
    public Set<PermissionAttachmentInfo> getEffectivePermissions() {
        return server.entityPermissions().getEffectivePermissions();
    }

    @Override
    public boolean isOp() {
        return false;
    }

    @Override
    public void setOp(boolean value) {
        // As CraftEntity: an entity cannot be made operator.
    }

    // --- Identity ---------------------------------------------------------------------------

    @Override
    public UUID getUniqueId() {
        return bridge.uuid();
    }

    @Override
    public int getEntityId() {
        return bridge.entityId();
    }

    @Override
    public Server getServer() {
        return server;
    }

    @Override
    public EntityType getType() {
        return typeOf(bridge.typeKey());
    }

    /**
     * The Bukkit constant of an entity type key, mods' included (ADR-057); a key without one is
     * UNKNOWN. Built without {@code Registry}, whose class initialisation needs the plugin layer's
     * services and fails outside a plugin call.
     */
    static EntityType typeOf(String key) {
        Map<String, EntityType> map = types;
        if (map == null) {
            map = new HashMap<>();
            for (EntityType type : EntityType.values()) {
                try {
                    map.put(type.getKey().toString(), type);
                } catch (IllegalArgumentException | UnsupportedOperationException e) {
                    // UNKNOWN has no key
                }
            }
            types = map;
        }
        return map.getOrDefault(key, EntityType.UNKNOWN);
    }

    @Override
    public String getName() {
        return bridge.customName().orElseGet(() -> typeName(bridge.typeKey()));
    }

    @Override
    public Component name() {
        return Component.text(getName());
    }

    /** "minecraft:iron_golem" as "Iron Golem"; Paper translates the type name, Eris derives it. */
    static String typeName(String key) {
        String path = key.substring(key.indexOf(':') + 1);
        StringBuilder name = new StringBuilder();
        for (String word : path.split("[_/]")) {
            if (!word.isEmpty()) {
                if (name.length() > 0) {
                    name.append(' ');
                }
                name.append(word.substring(0, 1).toUpperCase(Locale.ROOT))
                        .append(word.substring(1));
            }
        }
        return name.toString();
    }

    // --- State ------------------------------------------------------------------------------

    @Override
    public io.papermc.paper.threadedregions.scheduler.EntityScheduler getScheduler() {
        return server.entityScheduler(self());
    }

    @Override
    public boolean isDead() {
        return !bridge.isAlive();
    }

    /** Set when a plugin cancelled this entity's spawn: the entity never entered the world. */
    private volatile boolean notAdded;

    final void notAdded() {
        notAdded = true;
    }

    /**
     * The facade forwards a Craft entity to a delegate it owns, and the refusal is noted on the
     * object plugins see: the delegate asks its owner.
     */
    private boolean refused() {
        return notAdded || owner instanceof ErisEntity seen && seen.notAdded;
    }

    @Override
    public boolean isValid() {
        return !refused() && bridge.isAlive();
    }

    @Override
    public boolean isInWorld() {
        return !refused() && bridge.isInWorld();
    }

    @Override
    public void remove() {
        AsyncGuard.catchOp(server, AsyncGuard.ENTITY_REMOVE);
        bridge.remove();
    }

    // --- Position ---------------------------------------------------------------------------

    /** As Paper's {@code CraftEntity#getOrigin}: a saved world that is gone gives a null world. */
    @Override
    public Location getOrigin() {
        return bridge.origin()
                .map(origin -> {
                    Vec3d at = origin.position();
                    return new Location(server.getWorld(origin.worldId()), at.x(), at.y(), at.z());
                })
                .orElse(null);
    }

    @Override
    public Location getLocation() {
        return server.objects().location(bridge.location());
    }

    @Override
    public Location getLocation(Location loc) {
        if (loc != null) {
            LocationRecord at = bridge.location();
            loc.setWorld(server.objects().worldByKey(at.worldKey()));
            loc.setX(at.x());
            loc.setY(at.y());
            loc.setZ(at.z());
            loc.setYaw(at.yaw());
            loc.setPitch(at.pitch());
        }
        return loc;
    }

    @Override
    public double getX() {
        return bridge.location().x();
    }

    @Override
    public double getY() {
        return bridge.location().y();
    }

    @Override
    public double getZ() {
        return bridge.location().z();
    }

    @Override
    public float getYaw() {
        return bridge.location().yaw();
    }

    @Override
    public float getPitch() {
        return bridge.location().pitch();
    }

    @Override
    public World getWorld() {
        return server.objects().worldByKey(bridge.worldKey());
    }

    @Override
    public Vector getVelocity() {
        Vec3d velocity = bridge.velocity();
        return new Vector(velocity.x(), velocity.y(), velocity.z());
    }

    @Override
    public void setVelocity(Vector velocity) {
        if (velocity == null) {
            throw new IllegalArgumentException("velocity");
        }
        velocity.checkFinite();
        Vec3d value = new Vec3d(velocity.getX(), velocity.getY(), velocity.getZ());
        AsyncGuard.run(server, "Entity#setVelocity", () -> bridge.setVelocity(value));
    }

    @Override
    public void setRotation(float yaw, float pitch) {
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            throw new IllegalArgumentException("rotation not finite");
        }
        AsyncGuard.run(
                server,
                "Entity#setRotation",
                () ->
                        bridge.teleport(
                                new TeleportRequest(
                                        bridge.location().withRotation(yaw, pitch),
                                        TeleportReason.PLUGIN,
                                        true,
                                        true)));
    }

    // --- Teleport ---------------------------------------------------------------------------

    @Override
    public boolean teleport(Location location) {
        return teleport(location, TeleportCause.PLUGIN);
    }

    @Override
    public boolean teleport(Location location, TeleportCause cause) {
        return teleport(location, cause, new TeleportFlag[0]);
    }

    @Override
    public boolean teleport(Entity destination) {
        return teleport(destination.getLocation());
    }

    @Override
    public boolean teleport(Entity destination, TeleportCause cause) {
        return teleport(destination.getLocation(), cause);
    }

    @Override
    public boolean teleport(Location location, TeleportCause cause, TeleportFlag... flags) {
        if (location == null) {
            throw new IllegalArgumentException("location cannot be null");
        }
        location.checkFinite();
        AsyncGuard.catchOp(server, AsyncGuard.ENTITY_TELEPORT);
        java.util.Set<TeleportFlag> given = java.util.Set.of(flags);
        boolean retainVehicle = given.contains(TeleportFlag.EntityState.RETAIN_VEHICLE);
        boolean retainPassengers = given.contains(TeleportFlag.EntityState.RETAIN_PASSENGERS);
        World target = location.getWorld();
        // Paper 1.21.1 build 133, CraftEntity#teleport(Location, TeleportCause, TeleportFlag...)
        // (javap -c, offsets 57-147): the three refusals below, in this order, all come before
        // EntityTeleportEvent is created at offset 148, and they compare the Location's world with
        // getWorld() by reference, so a null world counts as a different world.
        boolean sameWorld = target != null && target.equals(getWorld());
        boolean vehicle = !bridge.passengers().isEmpty();
        boolean passenger = bridge.vehicle().isPresent();
        if (retainPassengers && vehicle && !sameWorld) {
            return false;
        }
        if (retainVehicle && passenger && !sameWorld) {
            return false;
        }
        if ((!retainPassengers && vehicle) || !canTeleport()) {
            return false;
        }
        Location destination = decide(getLocation(), location, cause, given);
        if (destination == null) {
            return false;
        }
        beforeMove(given);
        return bridge.teleport(
                new TeleportRequest(
                        server.objects().record(destination),
                        reason(cause),
                        retainVehicle,
                        retainPassengers));
    }

    /** What happens between an accepted teleport and the move; {@link ErisPlayer} closes there. */
    protected void beforeMove(java.util.Set<TeleportFlag> flags) {}

    /** Whether the entity may be teleported at all; a player also needs health above zero. */
    protected boolean canTeleport() {
        return bridge.isAlive();
    }

    /**
     * Fires the Bukkit event that authorises a teleport and returns the final destination, or null
     * when it was cancelled. {@link ErisPlayer} fires {@code PlayerTeleportEvent} instead.
     */
    protected Location decide(
            Location from, Location to, TeleportCause cause, java.util.Set<TeleportFlag> flags) {
        if (!server.erisPluginManager().hasListeners(EntityTeleportEvent.class)) {
            return to;
        }
        EntityTeleportEvent event = new EntityTeleportEvent(self(), from, to);
        server.erisPluginManager().callEvent(event);
        return event.isCancelled() ? null : event.getTo();
    }

    @Override
    public CompletableFuture<Boolean> teleportAsync(
            Location location, TeleportCause cause, TeleportFlag... flags) {
        if (location == null) {
            throw new IllegalArgumentException("location cannot be null");
        }
        location.checkFinite();
        Location destination = location.clone();
        if (!(destination.getWorld() instanceof ErisWorld world)) {
            throw new IllegalArgumentException("location.world cannot be null");
        }
        // Paper: load the destination chunk first (urgently, generating), then teleport on the
        // server thread, which fires the Bukkit events at that moment.
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        world.bridge()
                .chunkAsync(destination.getBlockX() >> 4, destination.getBlockZ() >> 4, true, true)
                .whenComplete((chunk, failure) ->
                        // The bridge completes on the server thread, but the teleport and
                        // its events must not depend on that: hop explicitly.
                        server.mainQueue()
                                .execute(() -> {
                                    try {
                                        result.complete(
                                                failure == null
                                                        && chunk.isPresent()
                                                        && teleport(destination, cause, flags));
                                    } catch (Throwable t) {
                                        result.completeExceptionally(t);
                                    }
                                }));
        return result;
    }

    static TeleportCause cause(TeleportReason reason) {
        try {
            return TeleportCause.valueOf(reason.name());
        } catch (IllegalArgumentException e) {
            return TeleportCause.UNKNOWN;
        }
    }

    static TeleportReason reason(TeleportCause cause) {
        try {
            return TeleportReason.valueOf(cause.name());
        } catch (IllegalArgumentException e) {
            return TeleportReason.UNKNOWN;
        }
    }

    // --- Passengers -------------------------------------------------------------------------

    @Override
    public List<Entity> getPassengers() {
        AsyncGuard.racy(server, "Entity#getPassengers");
        List<Entity> passengers = new ArrayList<>();
        for (EntityBridge passenger : bridge.passengers()) {
            passengers.add(server.objects().entity(passenger));
        }
        return passengers;
    }

    @Override
    public Entity getPassenger() {
        List<Entity> passengers = getPassengers();
        return passengers.isEmpty() ? null : passengers.get(0);
    }

    @Override
    public boolean isEmpty() {
        return bridge.passengers().isEmpty();
    }

    // Writes, as CraftEntity of Paper 1.21.1 build 133 (javap -c): the checks first, then the
    // game's own startRiding and stopRiding through the bridge, so a mod's refusal stands.

    /**
     * Only an entity that is in the world, or on its way in (the spawn hook), is ridden or rides:
     * one whose spawn was refused is neither.
     */
    private boolean mountable(EntityBridge entity) {
        return server.objects().pendingSpawns().contains(entity) || entity.isInWorld();
    }

    private boolean ride(EntityBridge rider, boolean force) {
        if (!rider.startRiding(bridge, force)) {
            return false;
        }
        server.objects().pendingSpawns().mounted(bridge, rider);
        return true;
    }

    @Override
    public boolean setPassenger(Entity passenger) {
        if (equals(passenger)) {
            throw new IllegalArgumentException("Entity cannot ride itself.");
        }
        if (!(passenger instanceof ErisEntity other) || passenger instanceof ErisMachinePlayer) {
            return false;
        }
        AsyncGuard.catchOp(server, "entity set passenger");
        if (!mountable(bridge) || !mountable(other.bridge)) {
            return false;
        }
        eject();
        return ride(other.bridge, false);
    }

    @Override
    public boolean addPassenger(Entity passenger) {
        if (passenger == null) {
            throw new IllegalArgumentException("Entity passenger cannot be null");
        }
        if (equals(passenger)) {
            throw new IllegalArgumentException("Entity cannot ride itself.");
        }
        ErisEntity other = (ErisEntity) passenger;
        if (other instanceof ErisMachinePlayer) {
            return false;
        }
        AsyncGuard.catchOp(server, "entity add passenger");
        return mountable(bridge) && mountable(other.bridge) && ride(other.bridge, true);
    }

    /** As Paper: the passenger leaves whatever it rides, this entity or not; always true. */
    @Override
    public boolean removePassenger(Entity passenger) {
        if (passenger == null) {
            throw new IllegalArgumentException("Entity passenger cannot be null");
        }
        ErisEntity other = (ErisEntity) passenger;
        AsyncGuard.catchOp(server, "entity remove passenger");
        other.bridge.stopRiding();
        return true;
    }

    @Override
    public boolean isInsideVehicle() {
        return bridge.vehicle().isPresent();
    }

    /** As Paper: true whenever it rode something, even if a mod or a plugin refused the exit. */
    @Override
    public boolean leaveVehicle() {
        AsyncGuard.catchOp(server, "entity leave vehicle");
        if (bridge.vehicle().isEmpty()) {
            return false;
        }
        bridge.stopRiding();
        return true;
    }

    @Override
    public Entity getVehicle() {
        return bridge.vehicle().map(server.objects()::entity).orElse(null);
    }

    // --- Custom name ------------------------------------------------------------------------

    @Override
    public String getCustomName() {
        return bridge.customName().orElse(null);
    }

    @Override
    public void setCustomName(String name) {
        AsyncGuard.run(server, "Entity#setCustomName", () -> bridge.setCustomName(name));
    }

    @Override
    public Component customName() {
        return bridge.customName()
                .map(text ->
                        (Component) LegacyComponentSerializer.legacySection().deserialize(text))
                .orElse(null);
    }

    @Override
    public void customName(Component name) {
        String text =
                name == null ? null : LegacyComponentSerializer.legacySection().serialize(name);
        AsyncGuard.run(server, "Entity#customName", () -> bridge.setCustomName(text));
    }

    // --- Messages: an entity that is not a player receives nothing, as in Paper --------------

    @Override
    public void sendMessage(String message) {}

    @Override
    public void sendMessage(String... messages) {}

    @Override
    public void sendMessage(UUID sender, String message) {}

    @Override
    public void sendMessage(UUID sender, String... messages) {}

    // --- Metadata ---------------------------------------------------------------------------

    @Override
    public void setMetadata(String key, MetadataValue value) {
        server.playerMetadata().setMetadata(bridge.uuid(), key, value);
    }

    @Override
    public List<MetadataValue> getMetadata(String key) {
        return server.playerMetadata().getMetadata(bridge.uuid(), key);
    }

    @Override
    public boolean hasMetadata(String key) {
        return server.playerMetadata().hasMetadata(bridge.uuid(), key);
    }

    @Override
    public void removeMetadata(String key, Plugin plugin) {
        server.playerMetadata().removeMetadata(bridge.uuid(), key, plugin);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Entity entity
                && !(entity instanceof ErisMachinePlayer)
                && bridge.uuid().equals(entity.getUniqueId());
    }

    @Override
    public int hashCode() {
        return bridge.uuid().hashCode();
    }

    @Override
    public String toString() {
        return "CraftEntity{id=" + bridge.entityId() + "}";
    }

    // --- Fire, freeze, fall (ADR-022) ---------------------------------------------------------

    @Override
    public int getFireTicks() {
        return bridge.fireTicks();
    }

    @Override
    public void setFireTicks(int ticks) {
        AsyncGuard.run(server, "Entity#setFireTicks", () -> bridge.setFireTicks(ticks));
    }

    @Override
    public int getPortalCooldown() {
        return bridge.portalCooldown();
    }

    @Override
    public void setPortalCooldown(int cooldown) {
        AsyncGuard.run(
                server, "Entity#setPortalCooldown", () -> bridge.setPortalCooldown(cooldown));
    }

    @Override
    public int getFreezeTicks() {
        return bridge.freezeTicks();
    }

    @Override
    public int getMaxFreezeTicks() {
        return bridge.maxFreezeTicks();
    }

    @Override
    public void setFreezeTicks(int ticks) {
        if (ticks < 0) {
            throw new IllegalArgumentException("Ticks (" + ticks + ") cannot be less than 0");
        }
        AsyncGuard.run(server, "Entity#setFreezeTicks", () -> bridge.setFreezeTicks(ticks));
    }

    @Override
    public boolean isFrozen() {
        return bridge.freezeTicks() >= bridge.maxFreezeTicks();
    }

    @Override
    public float getFallDistance() {
        return bridge.fallDistance();
    }

    @Override
    public void setFallDistance(float distance) {
        AsyncGuard.run(server, "Entity#setFallDistance", () -> bridge.setFallDistance(distance));
    }

    @Override
    public boolean eject() {
        AsyncGuard.catchOp(server, "entity eject");
        return bridge.ejectPassengers();
    }

    @Override
    public org.bukkit.entity.Entity.Spigot spigot() {
        return SenderSupport.ENTITY_SPIGOT;
    }

    // --- Box, place and state (ADR-066; CraftEntity of Paper 1.21.1 build 133, javap) ----------

    @Override
    public BoundingBox getBoundingBox() {
        Box3d box = bridge.boundingBox();
        return new BoundingBox(
                box.min().x(),
                box.min().y(),
                box.min().z(),
                box.max().x(),
                box.max().y(),
                box.max().z());
    }

    @Override
    public double getHeight() {
        return bridge.height();
    }

    @Override
    public double getWidth() {
        return bridge.width();
    }

    @Override
    public BlockFace getFacing() {
        return BlockFace.valueOf(bridge.facing().name());
    }

    @Override
    public boolean isOnGround() {
        return bridge.isOnGround();
    }

    @Override
    public boolean isInWater() {
        return bridge.isInWater();
    }

    @Override
    public boolean isUnderWater() {
        return bridge.isUnderWater();
    }

    @Override
    public boolean isInLava() {
        return bridge.isInLava();
    }

    @Override
    public List<Entity> getNearbyEntities(double x, double y, double z) {
        AsyncGuard.catchOp(server, "getNearbyEntities");
        UUID own = bridge.uuid();
        BoundingBox box = getBoundingBox().expand(x, y, z);
        return new ArrayList<>(
                getWorld().getNearbyEntities(box, other -> !other.getUniqueId().equals(own)));
    }

    private void setFlag(String method, EntityFlag flag, boolean on) {
        AsyncGuard.run(server, method, () -> bridge.setFlag(flag, on));
    }

    @Override
    public boolean isGlowing() {
        return bridge.flag(EntityFlag.GLOWING);
    }

    @Override
    public void setGlowing(boolean glowing) {
        setFlag("Entity#setGlowing", EntityFlag.GLOWING, glowing);
    }

    @Override
    public boolean isInvulnerable() {
        return bridge.flag(EntityFlag.INVULNERABLE);
    }

    @Override
    public void setInvulnerable(boolean invulnerable) {
        setFlag("Entity#setInvulnerable", EntityFlag.INVULNERABLE, invulnerable);
    }

    @Override
    public boolean isSilent() {
        return bridge.flag(EntityFlag.SILENT);
    }

    @Override
    public void setSilent(boolean silent) {
        setFlag("Entity#setSilent", EntityFlag.SILENT, silent);
    }

    @Override
    public boolean hasGravity() {
        return bridge.flag(EntityFlag.GRAVITY);
    }

    @Override
    public void setGravity(boolean gravity) {
        setFlag("Entity#setGravity", EntityFlag.GRAVITY, gravity);
    }

    @Override
    public boolean isCustomNameVisible() {
        return bridge.flag(EntityFlag.NAME_VISIBLE);
    }

    @Override
    public void setCustomNameVisible(boolean visible) {
        setFlag("Entity#setCustomNameVisible", EntityFlag.NAME_VISIBLE, visible);
    }

    @Override
    public boolean isSneaking() {
        return bridge.isSneaking();
    }

    @Override
    public void setSneaking(boolean sneaking) {
        AsyncGuard.run(server, "Entity#setSneaking", () -> bridge.setSneaking(sneaking));
    }

    @Override
    public int getTicksLived() {
        return bridge.ticksLived();
    }

    @Override
    public void setTicksLived(int value) {
        if (value <= 0) {
            throw new IllegalArgumentException("Age value (" + value + ") must be greater than 0");
        }
        AsyncGuard.run(server, "Entity#setTicksLived", () -> bridge.setTicksLived(value));
    }

    @Override
    public Set<String> getScoreboardTags() {
        return new ErisScoreboardTags(server, bridge);
    }

    @Override
    public boolean addScoreboardTag(String tag) {
        return getScoreboardTags().add(tag);
    }

    @Override
    public boolean removeScoreboardTag(String tag) {
        return getScoreboardTags().remove(tag);
    }

    /** As Paper's {@code CraftEntity#lastDamageEvent}: kept in the object plugins see. */
    private volatile EntityDamageEvent lastDamageEvent;

    @Override
    public EntityDamageEvent getLastDamageCause() {
        return lastDamageEvent;
    }

    @Override
    public void setLastDamageCause(EntityDamageEvent event) {
        lastDamageEvent = event;
    }
}
