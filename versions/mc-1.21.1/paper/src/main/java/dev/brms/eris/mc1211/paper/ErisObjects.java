// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.MachineIdentity;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.WorldBridge;
import java.lang.invoke.MethodHandles;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.bossbar.BossBarImplementation;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Creature;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Tameable;

/**
 * The only place that creates Bukkit objects (roadmap guard-rail G2). Every other class asks here,
 * so there is exactly one wrapper per live player, world and entity (identity and {@code ==}
 * comparisons in plugins hold) and the CraftBukkit facade (ADR-012, option B) swaps the concrete
 * classes created here without touching a call site. Players are held strongly until they quit;
 * worlds for the life of the server (a few); other entities weakly here and strongly by their game
 * entity (ADR-059 decision 8), so a wrapper lives as long as its entity, is collected with it, and
 * {@code ==} holds.
 */
final class ErisObjects {

    private final ErisServer server;
    private final GameBridge bridge;
    private final ErisConsoleSender console;
    private final CraftFacade facade;
    private final BlockDataClasses blockDataClasses;
    private final ConcurrentHashMap<UUID, Player> players = new ConcurrentHashMap<>();
    // The bridge player of each wrapped player, for the wrappers that are not an ErisPlayer (the
    // CraftBukkit facade's CraftPlayer owns its ErisPlayer, so a plugin hands one to an API call).
    private final ConcurrentHashMap<UUID, PlayerBridge> bridges = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ErisWorld> worlds = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, EntityRef> entities = new ConcurrentHashMap<>();
    // Machine wrappers by the identity of their bridge object, never by UUID (ADR-040). The value
    // holds its key, so both are weak.
    private final java.util.concurrent.ConcurrentMap<PlayerBridge, Player> machines =
            new com.google.common.collect.MapMaker().weakKeys().weakValues().makeMap();
    private final ReferenceQueue<Entity> collected = new ReferenceQueue<>();

    private static final class EntityRef extends WeakReference<Entity> {
        final UUID uuid;
        final String typeKey;

        EntityRef(UUID uuid, String typeKey, Entity entity, ReferenceQueue<Entity> queue) {
            super(entity, queue);
            this.uuid = uuid;
            this.typeKey = typeKey;
        }

        /** The wrapper, unless collected or made for another type that had this UUID. */
        Entity of(String type) {
            return typeKey.equals(type) ? get() : null;
        }
    }

    ErisObjects(ErisServer server, GameBridge bridge, CraftFacade facade) {
        this.server = server;
        this.facade = facade;
        this.blockDataClasses =
                facade == null
                        ? new BlockDataClasses(MethodHandles.lookup(), ErisBlockData.class)
                        : facade.blockDataClasses();
        this.bridge = bridge;
        this.console = new ErisConsoleSender(server, bridge.console());
    }

    /**
     * The Bukkit wrapper of a bridge player. One wrapper per online player: cached once the player
     * is admitted (login or join) and until {@link #forget}. A player who is not online and not
     * admitted (a late caller after the quit hook: a command tree resend, a permission test) gets a
     * detached wrapper that is never cached and holds no permission state, so nothing keeps it
     * alive and nothing has to forget it. Paper's late callers get the player's own {@code
     * CraftPlayer}, whose permissible was cleared on disconnect; a permission check by UUID answers
     * the same here, through the bridge.
     *
     * <p>A mod machine (ADR-040) never reaches a lookup by UUID: it gets an object of its own,
     * unless the platform proved that the player himself is acting.
     */
    Player player(PlayerBridge player) {
        MachineIdentity machine = player.machine().orElse(null);
        if (machine != null) {
            return machine(player, machine);
        }
        Player known = players.get(player.uuid());
        if (known != null) {
            return known;
        }
        if (!server.isPrimaryThread() || bridge.player(player.uuid()).isEmpty()) {
            return detached(player);
        }
        return admit(player);
    }

    /**
     * As {@link #entity}, but never admits a player: for the reports of ADR-071 A3, which the game
     * makes while it takes a leaving player out of the world, after the quit hook and while the
     * player is still in its list. Admitting then would keep the wrapper past the quit.
     */
    Entity reported(EntityBridge entity) {
        if (entity instanceof PlayerBridge player && player.machine().isEmpty()) {
            Player known = players.get(player.uuid());
            return known != null ? known : detached(player);
        }
        return entity(entity);
    }

    private Player machine(PlayerBridge player, MachineIdentity identity) {
        if (identity.kind() == MachineIdentity.Kind.ACTING) {
            Player online = players.get(identity.uuid());
            if (online != null) {
                return online;
            }
            // The player's own bridge object, never the machine's, which must not be cached.
            PlayerBridge real = bridge.player(identity.uuid()).orElse(null);
            if (real != null && real.machine().isEmpty()) {
                return player(real);
            }
        }
        return machines.computeIfAbsent(
                player, key -> new ErisMachinePlayer(server, key, identity));
    }

    /**
     * Wraps and caches a player the binding knows is entering: at login (not yet in the player
     * list) and at join. Whoever admits a player forgets it again at quit or on a refused login.
     */
    Player admit(PlayerBridge player) {
        if (player.machine().isPresent()) {
            return player(player);
        }
        Player wrapper =
                players.computeIfAbsent(
                        player.uuid(),
                        id -> {
                            server.playerCache().name(id, player.name());
                            seedPlayed(id);
                            bridges.put(id, player);
                            return newPlayer(player);
                        });
        // For the new player object of a respawn (ADR-009 Amendment J).
        player.retainWrapper(wrapper);
        return wrapper;
    }

    /**
     * Records when the player first and last played and whether before this session, so that an
     * async task gets the right answer without any earlier main-thread read (ADR-009 Amendment D).
     * Server thread.
     */
    void seedPlayed(UUID uuid) {
        PlayerCache.Known known = server.playerCache().of(uuid);
        dev.brms.eris.bridge.OfflinePlayerBridge data = bridge.offlinePlayers().byUuid(uuid);
        known.played = data.hasPlayedBefore();
        known.first = data.firstPlayed();
        known.last = data.lastPlayed();
    }

    /**
     * Keeps a connected player's profile for reads that no tick can answer; a player who is not
     * connected keeps the last one. Server thread.
     */
    Optional<ProfileData> rememberProfile(UUID uuid) {
        Optional<ProfileData> live = bridge.profiles().ofPlayer(uuid);
        live.ifPresent(profile -> server.playerCache().of(uuid).profile = profile);
        return live;
    }

    private final PendingSpawns pendingSpawns = new PendingSpawns();

    PendingSpawns pendingSpawns() {
        return pendingSpawns;
    }

    /** The CraftBukkit facade, null on a server without it. */
    CraftFacade facade() {
        return facade;
    }

    private Player newPlayer(PlayerBridge player) {
        return facade == null ? new ErisPlayer(server, player) : facade.newPlayer(server, player);
    }

    /**
     * A wrapper that is not cached and owns no permission state. Two detached wrappers of one
     * player are equal by UUID ({@code equals}) but not {@code ==}, unlike the cached wrapper of an
     * online player, which is unique. The permission state its constructor registered is dropped
     * only while no cached wrapper exists for the UUID, decided under the cache's own lock, so a
     * later change can never clear the permissions of an online, admitted player.
     */
    private Player detached(PlayerBridge player) {
        Player wrapper = newPlayer(player);
        players.compute(
                player.uuid(),
                (id, cached) -> {
                    if (cached == null) {
                        server.permissions().detach(id);
                    }
                    return cached;
                });
        return wrapper;
    }

    /**
     * The bridge player behind a {@code Player} a plugin passed in: an {@link ErisPlayer} knows its
     * own, any other implementation (the facade's {@code CraftPlayer}) is found by UUID among the
     * wrapped players. Null for a player that is not wrapped (offline).
     */
    PlayerBridge bridgeOf(Player player) {
        if (player instanceof ErisPlayer own) {
            return own.bridge();
        }
        // By UUID a machine would be its owner.
        if (player instanceof ErisMachinePlayer) {
            return null;
        }
        return player == null ? null : bridges.get(player.getUniqueId());
    }

    /** Whether a player is currently wrapped (admitted and not yet forgotten). */
    boolean isWrapped(UUID uuid) {
        return players.containsKey(uuid);
    }

    private final Set<String> ignoredMachineWrites = ConcurrentHashMap.newKeySet();

    /** Whether this is the first change of {@code plugin} to a machine's player that is ignored. */
    boolean firstIgnoredMachineWrite(String plugin) {
        return ignoredMachineWrites.add(plugin);
    }

    private final Set<String> ignoredWrites = ConcurrentHashMap.newKeySet();

    /**
     * Notes a write the bridge cannot carry and that must not fail its caller: it is ignored, with
     * one warning per member.
     */
    void ignoreWrite(String member) {
        if (ignoredWrites.add(member)) {
            server.getLogger().warning(member + " is not implemented in Eris: the call is ignored");
        }
    }

    /** The wrapper of a world, created on first use and unique per dimension key. */
    ErisWorld world(WorldBridge world) {
        ErisWorld cached = worlds.get(world.key());
        if (cached != null && cached.bridge() == world) {
            return cached;
        }
        // A world unloaded and created again under the same key has a new bridge object: the old
        // wrapper must not be handed out for it.
        return worlds.compute(
                world.key(),
                (key, old) ->
                        old != null && old.bridge() == world
                                ? old
                                : facade == null
                                        ? new ErisWorld(server, world)
                                        : facade.newWorld(server, world));
    }

    private Entity refusedBolt;

    /**
     * Holds on to the last refused lightning bolt: the plugin that struck it gets this wrapper, and
     * nothing else keeps it alive between the event and the return (ADR-050).
     */
    void refusedBolt(Entity bolt) {
        refusedBolt = bolt;
    }

    /** Drops the wrapper of an unloaded world; a later load creates a fresh one. */
    void forgetWorld(String key) {
        worlds.remove(key);
        refusedBolt = null;
    }

    /** The wrapper of the loaded world with this dimension key, or null when it is not loaded. */
    ErisWorld worldByKey(String key) {
        return bridge.worlds().byKey(key).map(this::world).orElse(null);
    }

    /** The bridge world with this key while it is loaded. */
    Optional<WorldBridge> worldBridge(String key) {
        return bridge.worlds().byKey(key);
    }

    /** A chunk view; chunk wrappers are cheap and compare by world and coordinates. */
    ErisChunk chunk(ChunkBridge chunk) {
        return facade == null ? new ErisChunk(server, chunk) : facade.newChunk(server, chunk);
    }

    /**
     * The wrapper of any entity: the player wrapper for a player, otherwise one per entity UUID and
     * type, held weakly here and retained by the game entity of this lookup.
     */
    Entity entity(EntityBridge entity) {
        if (entity instanceof PlayerBridge player) {
            return player(player);
        }
        for (EntityRef ref = (EntityRef) collected.poll();
                ref != null;
                ref = (EntityRef) collected.poll()) {
            entities.remove(ref.uuid, ref);
        }
        EntityRef known = entities.get(entity.uuid());
        Entity existing = known == null ? null : known.of(entity.typeKey());
        if (existing != null) {
            // Through the bridge of this lookup: after a reload it has the new game object.
            entity.retainWrapper(existing);
            return existing;
        }
        Entity[] result = new Entity[1];
        entities.compute(
                entity.uuid(),
                (id, old) -> {
                    Entity current = old == null ? null : old.of(entity.typeKey());
                    if (current == null) {
                        current = create(entity);
                        old = new EntityRef(id, entity.typeKey(), current, collected);
                    }
                    result[0] = current;
                    return old;
                });
        entity.retainWrapper(result[0]);
        return result[0];
    }

    /** The entity as an egg; a mod's own egg type gets a wrapper made for this event. */
    org.bukkit.entity.Egg egg(EntityBridge entity) {
        if (entity(entity) instanceof org.bukkit.entity.Egg egg) {
            return egg;
        }
        return facade == null ? new ErisEgg(server, entity) : facade.newEgg(server, entity);
    }

    /** The entity as a thrown potion; a mod's own potion type gets a wrapper for this event. */
    org.bukkit.entity.ThrownPotion thrownPotion(EntityBridge entity) {
        if (entity(entity) instanceof org.bukkit.entity.ThrownPotion potion) {
            return potion;
        }
        return facade == null
                ? new ErisThrownPotion(server, entity)
                : facade.newThrownPotion(server, entity);
    }

    /** The entity as an area effect cloud, as {@link #thrownPotion}. */
    org.bukkit.entity.AreaEffectCloud areaEffectCloud(EntityBridge entity) {
        if (entity(entity) instanceof org.bukkit.entity.AreaEffectCloud cloud) {
            return cloud;
        }
        return facade == null
                ? new ErisAreaEffectCloud(server, entity)
                : facade.newAreaEffectCloud(server, entity);
    }

    /**
     * The wrapper of a projectile that can be picked up. A mod's arrow has no typed wrapper, so it
     * is shown as an arrow rather than have the event skipped.
     */
    org.bukkit.entity.AbstractArrow arrow(EntityBridge entity) {
        return entity(entity) instanceof org.bukkit.entity.AbstractArrow arrow
                ? arrow
                : new ErisArrow(server, entity);
    }

    /** The wrapper of a dropped item; a mod's own item entity type is one too. */
    org.bukkit.entity.Item itemEntity(EntityBridge entity) {
        if (entity(entity) instanceof org.bukkit.entity.Item item) {
            return item;
        }
        return (org.bukkit.entity.Item)
                (facade == null
                        ? new ErisItemEntity(server, entity)
                        : facade.newItemEntity(server, entity));
    }

    /**
     * The Eris wrapper of a type the API's events or protection plugins demand (ADR-045, ADR-050),
     * or null for any other.
     */
    static org.bukkit.entity.LivingEntity typed(
            ErisServer server, LivingEntityBridge entity, String typeKey) {
        // An if chain, not a switch, as everywhere in this class.
        if ("minecraft:pig".equals(typeKey)) {
            return new ErisPig(server, entity);
        }
        if ("minecraft:creeper".equals(typeKey)) {
            return new ErisCreeper(server, entity);
        }
        if ("minecraft:zombified_piglin".equals(typeKey)) {
            return new ErisPigZombie(server, entity);
        }
        if ("minecraft:enderman".equals(typeKey)) {
            return new ErisEnderman(server, entity);
        }
        if ("minecraft:snow_golem".equals(typeKey)) {
            return new ErisSnowman(server, entity);
        }
        if ("minecraft:wither".equals(typeKey)) {
            return new ErisWither(server, entity);
        }
        if ("minecraft:villager".equals(typeKey)) {
            return new ErisVillager(server, entity);
        }
        if ("minecraft:wandering_trader".equals(typeKey)) {
            return new ErisWanderingTrader(server, entity);
        }
        if ("minecraft:cod".equals(typeKey)) {
            return new ErisCod(server, entity);
        }
        if ("minecraft:salmon".equals(typeKey)) {
            return new ErisSalmon(server, entity);
        }
        if ("minecraft:tropical_fish".equals(typeKey)) {
            return new ErisTropicalFish(server, entity);
        }
        if ("minecraft:pufferfish".equals(typeKey)) {
            return new ErisPufferFish(server, entity);
        }
        if ("minecraft:tadpole".equals(typeKey)) {
            return new ErisTadpole(server, entity);
        }
        if ("minecraft:slime".equals(typeKey)) {
            return new ErisSlime(server, entity);
        }
        if ("minecraft:magma_cube".equals(typeKey)) {
            return new ErisMagmaCube(server, entity);
        }
        if ("minecraft:turtle".equals(typeKey)) {
            return new ErisTurtle(server, entity);
        }
        if ("minecraft:witch".equals(typeKey)) {
            return new ErisWitch(server, entity);
        }
        if ("minecraft:warden".equals(typeKey)) {
            return new ErisWarden(server, entity);
        }
        if ("minecraft:piglin".equals(typeKey)) {
            return new ErisPiglin(server, entity);
        }
        if ("minecraft:ender_dragon".equals(typeKey)) {
            return new ErisEnderDragon(server, entity);
        }
        if ("minecraft:sheep".equals(typeKey)) {
            return new ErisSheep(server, entity);
        }
        if ("minecraft:strider".equals(typeKey)) {
            return new ErisStrider(server, entity);
        }
        if ("minecraft:shulker".equals(typeKey)) {
            return new ErisShulker(server, entity);
        }
        if ("minecraft:elder_guardian".equals(typeKey)) {
            return new ErisElderGuardian(server, entity);
        }
        if ("minecraft:bat".equals(typeKey)) {
            return new ErisBat(server, entity);
        }
        if ("minecraft:evoker".equals(typeKey)) {
            return new ErisEvoker(server, entity);
        }
        if ("minecraft:illusioner".equals(typeKey)) {
            return new ErisIllusioner(server, entity);
        }
        if ("minecraft:skeleton_horse".equals(typeKey)) {
            return new ErisSkeletonHorse(server, entity);
        }
        return null;
    }

    /**
     * The entity as the given type: its own wrapper when it has that type, else, for a mod's
     * subclass of the vanilla class, a wrapper made for this event. Null when it is not living.
     */
    <T extends Entity> T typedEntity(EntityBridge entity, Class<T> type, String typeKey) {
        Entity own = entity(entity);
        if (type.isInstance(own)) {
            return type.cast(own);
        }
        if (!(entity instanceof LivingEntityBridge living)) {
            return null;
        }
        return type.cast(
                facade == null
                        ? typed(server, living, typeKey)
                        : facade.newTypedEntity(server, living, typeKey));
    }

    /** A new wrapper; a mod's type learns what it is from its entity (ADR-057 section 7). */
    private Entity create(EntityBridge entity) {
        EntityType type = ErisEntity.typeOf(entity.typeKey());
        if (ModdedEnums.isAdded(type)) {
            ModdedEnums.learn(type, entity.entityKind(), apiClass(shapeOf(entity)));
        }
        return wrapper(entity);
    }

    /** The API interface a wrapper of this shape implements, the most specific one. */
    private static Class<? extends Entity> apiClass(EntityShape shape) {
        // An if chain, not a switch, as everywhere in this class.
        if (shape == EntityShape.MINECART) {
            return org.bukkit.entity.Minecart.class;
        }
        if (shape == EntityShape.CHEST_BOAT) {
            return org.bukkit.entity.ChestBoat.class;
        }
        if (shape == EntityShape.BOAT) {
            return org.bukkit.entity.Boat.class;
        }
        if (shape == EntityShape.VEHICLE) {
            return org.bukkit.entity.Vehicle.class;
        }
        if (shape == EntityShape.ABSTRACT_HORSE) {
            return org.bukkit.entity.AbstractHorse.class;
        }
        if (shape == EntityShape.TAMEABLE) {
            return Tameable.class;
        }
        if (shape == EntityShape.ANIMALS) {
            return Animals.class;
        }
        if (shape == EntityShape.RAIDER) {
            return org.bukkit.entity.Raider.class;
        }
        if (shape == EntityShape.MONSTER || shape == EntityShape.AGEABLE_MONSTER) {
            return Monster.class;
        }
        if (shape == EntityShape.CREATURE || shape == EntityShape.AGEABLE_CREATURE) {
            return Creature.class;
        }
        if (shape == EntityShape.MOB) {
            return Mob.class;
        }
        if (shape == EntityShape.PROJECTILE) {
            return Projectile.class;
        }
        return shape == EntityShape.LIVING ? org.bukkit.entity.LivingEntity.class : Entity.class;
    }

    private Entity wrapper(EntityBridge entity) {
        if ("minecraft:lightning_bolt".equals(entity.typeKey())) {
            return new ErisLightning(server, entity);
        }
        if (facade == null && "minecraft:experience_orb".equals(entity.typeKey())) {
            return new ErisExperienceOrb(server, entity);
        }
        // By interface: a mod's bobber has its own type key.
        if (facade == null && entity instanceof dev.brms.eris.bridge.FishingHookBridge bobber) {
            return new ErisFishHook(server, bobber);
        }
        if ("minecraft:item".equals(entity.typeKey())) {
            return facade == null
                    ? new ErisItemEntity(server, entity)
                    : facade.newItemEntity(server, entity);
        }
        if (facade == null && "minecraft:arrow".equals(entity.typeKey())) {
            return new ErisArrow(server, entity);
        }
        if (facade == null && "minecraft:spectral_arrow".equals(entity.typeKey())) {
            return new ErisSpectralArrow(server, entity);
        }
        if (facade == null && "minecraft:trident".equals(entity.typeKey())) {
            return new ErisTrident(server, entity);
        }
        if (facade == null && "minecraft:snowball".equals(entity.typeKey())) {
            return new ErisSnowball(server, entity);
        }
        if (facade == null && "minecraft:ender_pearl".equals(entity.typeKey())) {
            return new ErisEnderPearl(server, entity);
        }
        if (facade == null && "minecraft:area_effect_cloud".equals(entity.typeKey())) {
            return new ErisAreaEffectCloud(server, entity);
        }
        if (facade == null && "minecraft:potion".equals(entity.typeKey())) {
            return new ErisThrownPotion(server, entity);
        }
        if (facade == null && "minecraft:experience_bottle".equals(entity.typeKey())) {
            return new ErisThrownExpBottle(server, entity);
        }
        if (facade == null && "minecraft:firework_rocket".equals(entity.typeKey())) {
            return new ErisFirework(server, entity);
        }
        if (facade == null && "minecraft:falling_block".equals(entity.typeKey())) {
            return new ErisFallingBlock(server, entity);
        }
        if (facade == null && "minecraft:hopper_minecart".equals(entity.typeKey())) {
            return new ErisHopperMinecart(server, entity);
        }
        if (facade == null && "minecraft:chest_minecart".equals(entity.typeKey())) {
            return new ErisStorageMinecart(server, entity);
        }
        if (facade == null && "minecraft:tnt_minecart".equals(entity.typeKey())) {
            return new ErisExplosiveMinecart(server, entity);
        }
        if (facade == null) {
            Entity decoration = decoration(entity);
            if (decoration != null) {
                return decoration;
            }
        }
        if (facade == null && entity instanceof LivingEntityBridge living) {
            Entity typed = typed(server, living, entity.typeKey());
            if (typed != null) {
                return typed;
            }
        }
        if (entity instanceof LivingEntityBridge living) {
            return facade == null
                    ? livingOf(living)
                    : facade.newLivingEntity(server, living, shapeOf(living));
        }
        if (facade == null && "minecraft:small_fireball".equals(entity.typeKey())) {
            return new ErisSmallFireball(server, entity);
        }
        if (facade == null && "minecraft:fireball".equals(entity.typeKey())) {
            return new ErisLargeFireball(server, entity);
        }
        if (facade == null && "minecraft:dragon_fireball".equals(entity.typeKey())) {
            return new ErisDragonFireball(server, entity);
        }
        if (facade == null
                && shapeOf(entity) == EntityShape.PROJECTILE
                && !"minecraft:egg".equals(entity.typeKey())) {
            return new ErisProjectile(server, entity);
        }
        if (facade != null) {
            return facade.newEntity(server, entity, shapeOf(entity));
        }
        return plain(entity, shapeOf(entity));
    }

    private Entity plain(EntityBridge entity, EntityShape shape) {
        // An if chain, not a switch, as everywhere in this class.
        if ("minecraft:egg".equals(entity.typeKey())) {
            return new ErisEgg(server, entity);
        }
        if (shape == EntityShape.MINECART) {
            return new ErisMinecart(server, entity);
        }
        if (shape == EntityShape.BOAT) {
            return new ErisBoat(server, entity);
        }
        if (shape == EntityShape.CHEST_BOAT) {
            return new ErisChestBoat(server, entity);
        }
        if (shape == EntityShape.VEHICLE) {
            return new ErisVehicle(server, entity);
        }
        return new ErisEntity(server, entity);
    }

    /**
     * The class of the wrapper {@link #create} gives an entity of a vanilla type, so that a spawn
     * by class can be refused before it happens. Null when a facade does not say.
     */
    Class<?> wrapperClass(String typeKey, EntityShape shape, boolean living) {
        if ("minecraft:lightning_bolt".equals(typeKey)) {
            return ErisLightning.class;
        }
        if (facade != null) {
            return facade.wrapperClass(typeKey, shape, living);
        }
        if ("minecraft:fishing_bobber".equals(typeKey)) {
            return ErisFishHook.class;
        }
        if ("minecraft:arrow".equals(typeKey)) {
            return ErisArrow.class;
        }
        if ("minecraft:spectral_arrow".equals(typeKey)) {
            return ErisSpectralArrow.class;
        }
        if ("minecraft:trident".equals(typeKey)) {
            return ErisTrident.class;
        }
        if ("minecraft:snowball".equals(typeKey)) {
            return ErisSnowball.class;
        }
        if ("minecraft:ender_pearl".equals(typeKey)) {
            return ErisEnderPearl.class;
        }
        if ("minecraft:area_effect_cloud".equals(typeKey)) {
            return ErisAreaEffectCloud.class;
        }
        if ("minecraft:potion".equals(typeKey)) {
            return ErisThrownPotion.class;
        }
        if ("minecraft:experience_bottle".equals(typeKey)) {
            return ErisThrownExpBottle.class;
        }
        if ("minecraft:firework_rocket".equals(typeKey)) {
            return ErisFirework.class;
        }
        if ("minecraft:falling_block".equals(typeKey)) {
            return ErisFallingBlock.class;
        }
        if ("minecraft:hopper_minecart".equals(typeKey)) {
            return ErisHopperMinecart.class;
        }
        if ("minecraft:chest_minecart".equals(typeKey)) {
            return ErisStorageMinecart.class;
        }
        if ("minecraft:tnt_minecart".equals(typeKey)) {
            return ErisExplosiveMinecart.class;
        }
        if ("minecraft:tnt".equals(typeKey)) {
            return ErisTntPrimed.class;
        }
        if ("minecraft:end_crystal".equals(typeKey)) {
            return ErisEnderCrystal.class;
        }
        if ("minecraft:armor_stand".equals(typeKey)) {
            return ErisArmorStand.class;
        }
        if ("minecraft:pig".equals(typeKey)) {
            return ErisPig.class;
        }
        if ("minecraft:creeper".equals(typeKey)) {
            return ErisCreeper.class;
        }
        if ("minecraft:zombified_piglin".equals(typeKey)) {
            return ErisPigZombie.class;
        }
        if ("minecraft:enderman".equals(typeKey)) {
            return ErisEnderman.class;
        }
        if ("minecraft:snow_golem".equals(typeKey)) {
            return ErisSnowman.class;
        }
        if ("minecraft:wither".equals(typeKey)) {
            return ErisWither.class;
        }
        if ("minecraft:experience_orb".equals(typeKey)) {
            return ErisExperienceOrb.class;
        }
        if ("minecraft:villager".equals(typeKey)) {
            return ErisVillager.class;
        }
        if ("minecraft:wandering_trader".equals(typeKey)) {
            return ErisWanderingTrader.class;
        }
        if ("minecraft:cod".equals(typeKey)) {
            return ErisCod.class;
        }
        if ("minecraft:salmon".equals(typeKey)) {
            return ErisSalmon.class;
        }
        if ("minecraft:tropical_fish".equals(typeKey)) {
            return ErisTropicalFish.class;
        }
        if ("minecraft:pufferfish".equals(typeKey)) {
            return ErisPufferFish.class;
        }
        if ("minecraft:tadpole".equals(typeKey)) {
            return ErisTadpole.class;
        }
        if ("minecraft:slime".equals(typeKey)) {
            return ErisSlime.class;
        }
        if ("minecraft:magma_cube".equals(typeKey)) {
            return ErisMagmaCube.class;
        }
        if ("minecraft:turtle".equals(typeKey)) {
            return ErisTurtle.class;
        }
        if ("minecraft:witch".equals(typeKey)) {
            return ErisWitch.class;
        }
        if ("minecraft:warden".equals(typeKey)) {
            return ErisWarden.class;
        }
        if ("minecraft:piglin".equals(typeKey)) {
            return ErisPiglin.class;
        }
        if ("minecraft:ender_dragon".equals(typeKey)) {
            return ErisEnderDragon.class;
        }
        if ("minecraft:sheep".equals(typeKey)) {
            return ErisSheep.class;
        }
        if ("minecraft:strider".equals(typeKey)) {
            return ErisStrider.class;
        }
        if ("minecraft:shulker".equals(typeKey)) {
            return ErisShulker.class;
        }
        if ("minecraft:elder_guardian".equals(typeKey)) {
            return ErisElderGuardian.class;
        }
        if ("minecraft:bat".equals(typeKey)) {
            return ErisBat.class;
        }
        if ("minecraft:evoker".equals(typeKey)) {
            return ErisEvoker.class;
        }
        if ("minecraft:illusioner".equals(typeKey)) {
            return ErisIllusioner.class;
        }
        if ("minecraft:skeleton_horse".equals(typeKey)) {
            return ErisSkeletonHorse.class;
        }
        if (living) {
            if (shape == EntityShape.ABSTRACT_HORSE) {
                return ErisAbstractHorse.class;
            }
            if (shape == EntityShape.TAMEABLE) {
                return ErisTameable.class;
            }
            if (shape == EntityShape.ANIMALS) {
                return ErisAnimals.class;
            }
            if (shape == EntityShape.AGEABLE_MONSTER) {
                return ErisAgeableMonster.class;
            }
            if (shape == EntityShape.RAIDER) {
                return ErisRaider.class;
            }
            if (shape == EntityShape.MONSTER) {
                return ErisMonster.class;
            }
            if (shape == EntityShape.AGEABLE_CREATURE) {
                return ErisAgeable.class;
            }
            if (shape == EntityShape.CREATURE) {
                return ErisCreature.class;
            }
            return shape == EntityShape.MOB ? ErisMob.class : ErisLivingEntity.class;
        }
        if ("minecraft:small_fireball".equals(typeKey)) {
            return ErisSmallFireball.class;
        }
        if ("minecraft:fireball".equals(typeKey)) {
            return ErisLargeFireball.class;
        }
        if ("minecraft:dragon_fireball".equals(typeKey)) {
            return ErisDragonFireball.class;
        }
        if (shape == EntityShape.MINECART) {
            return ErisMinecart.class;
        }
        if (shape == EntityShape.BOAT) {
            return ErisBoat.class;
        }
        if (shape == EntityShape.CHEST_BOAT) {
            return ErisChestBoat.class;
        }
        if (shape == EntityShape.VEHICLE) {
            return ErisVehicle.class;
        }
        if ("minecraft:egg".equals(typeKey)) {
            return ErisEgg.class;
        }
        return shape == EntityShape.PROJECTILE ? ErisProjectile.class : ErisEntity.class;
    }

    /** The wrapper of a type protection plugins test for (ADR-039), or null for any other. */
    private Entity decoration(EntityBridge entity) {
        // An if chain, not a switch, as everywhere in this class.
        String type = entity.typeKey();
        if ("minecraft:item_frame".equals(type)) {
            return new ErisItemFrame(server, entity);
        }
        if ("minecraft:glow_item_frame".equals(type)) {
            return new ErisGlowItemFrame(server, entity);
        }
        if ("minecraft:painting".equals(type)) {
            return new ErisPainting(server, entity);
        }
        if ("minecraft:leash_knot".equals(type)) {
            return new ErisLeashHitch(server, entity);
        }
        if ("minecraft:tnt".equals(type)) {
            return new ErisTntPrimed(server, entity);
        }
        if ("minecraft:end_crystal".equals(type)) {
            return new ErisEnderCrystal(server, entity);
        }
        if ("minecraft:armor_stand".equals(type) && entity instanceof LivingEntityBridge living) {
            return new ErisArmorStand(server, living);
        }
        return null;
    }

    /**
     * The wrapper of an entity a hanging event is about. A mod's block-attached entity has no API
     * type, so it gets a {@code Hanging} of its own for the event: an item frame when it holds a
     * stack (a mod's subclass of the game's frame), otherwise a plain one.
     */
    org.bukkit.entity.Hanging hanging(EntityBridge entity) {
        if (entity(entity) instanceof org.bukkit.entity.Hanging hanging) {
            return hanging;
        }
        if (server.items().bridge().entityItem(entity).isPresent()) {
            return (org.bukkit.entity.Hanging)
                    (facade == null
                            ? new ErisItemFrame(server, entity)
                            : facade.newItemFrame(server, entity));
        }
        return (org.bukkit.entity.Hanging)
                (facade == null
                        ? new ErisHanging(server, entity)
                        : facade.newHanging(server, entity));
    }

    private static EntityShape shapeOf(EntityBridge entity) {
        // Only a type the API has no class for is asked: a mod's raider is one by its game class
        // (ADR-070 Amendment A), a vanilla type keeps the interface of its API class.
        EntityType known = ErisEntity.typeOf(entity.typeKey());
        if (entity instanceof LivingEntityBridge
                && (known == EntityType.UNKNOWN
                        || ModdedEnums.isAdded(known)
                        || known.getEntityClass() == null)
                && entity.raider().isPresent()) {
            return EntityShape.RAIDER;
        }
        return shapeOf(
                entity.typeKey(),
                entity.category(),
                entity.tameable(),
                entity instanceof LivingEntityBridge,
                entity.entityKind());
    }

    /**
     * The shape of an entity type. A vanilla key keeps exactly the interface Paper's {@code
     * EntityType} gives it (the API class); category, tameable flag and kind decide for a mod's
     * key, whose added constant has only a placeholder class (ADR-057), and for a key with no
     * constant. A test asserts the two derivations agree for every vanilla type.
     */
    static EntityShape shapeOf(
            String typeKey,
            dev.brms.eris.bridge.EntityCategory category,
            boolean tameable,
            boolean living,
            dev.brms.eris.bridge.EntityKind kind) {
        EntityType type = ErisEntity.typeOf(typeKey);
        // An added constant's class is only a placeholder (ADR-057): the category decides.
        if (type != EntityType.UNKNOWN
                && !ModdedEnums.isAdded(type)
                && type.getEntityClass() != null) {
            return fromApi(type.getEntityClass(), living);
        }
        return fromCategory(category, tameable, living, kind);
    }

    static EntityShape fromApi(Class<? extends Entity> type, boolean living) {
        if (org.bukkit.entity.Minecart.class.isAssignableFrom(type)) {
            return EntityShape.MINECART;
        }
        if (org.bukkit.entity.ChestBoat.class.isAssignableFrom(type)) {
            return EntityShape.CHEST_BOAT;
        }
        if (org.bukkit.entity.Boat.class.isAssignableFrom(type)) {
            return EntityShape.BOAT;
        }
        if (Projectile.class.isAssignableFrom(type)) {
            return EntityShape.PROJECTILE;
        }
        if (org.bukkit.entity.AbstractHorse.class.isAssignableFrom(type)) {
            return EntityShape.ABSTRACT_HORSE;
        }
        if (Tameable.class.isAssignableFrom(type)) {
            return EntityShape.TAMEABLE;
        }
        if (Animals.class.isAssignableFrom(type)) {
            return EntityShape.ANIMALS;
        }
        // Only the API knows which of the others are Ageable: a mod's entity (category only)
        // never gets these two shapes.
        boolean ageable = org.bukkit.entity.Ageable.class.isAssignableFrom(type);
        if (org.bukkit.entity.Raider.class.isAssignableFrom(type)) {
            return EntityShape.RAIDER;
        }
        if (Monster.class.isAssignableFrom(type)) {
            return ageable ? EntityShape.AGEABLE_MONSTER : EntityShape.MONSTER;
        }
        if (Creature.class.isAssignableFrom(type)) {
            return ageable ? EntityShape.AGEABLE_CREATURE : EntityShape.CREATURE;
        }
        if (Mob.class.isAssignableFrom(type)) {
            return EntityShape.MOB;
        }
        return living ? EntityShape.LIVING : EntityShape.PLAIN;
    }

    static EntityShape fromCategory(
            dev.brms.eris.bridge.EntityCategory category,
            boolean tameable,
            boolean living,
            dev.brms.eris.bridge.EntityKind kind) {
        // A mod's cart, one that extends the chest cart too, is a Minecart only (ADR-057).
        if (kind == dev.brms.eris.bridge.EntityKind.MINECART) {
            return EntityShape.MINECART;
        }
        if (kind == dev.brms.eris.bridge.EntityKind.CHEST_BOAT) {
            return EntityShape.CHEST_BOAT;
        }
        if (kind == dev.brms.eris.bridge.EntityKind.BOAT) {
            return EntityShape.BOAT;
        }
        if (kind == dev.brms.eris.bridge.EntityKind.VEHICLE) {
            return EntityShape.VEHICLE;
        }
        if (living
                && (kind == dev.brms.eris.bridge.EntityKind.HORSE
                        || kind == dev.brms.eris.bridge.EntityKind.HORSE_RELATIVE)) {
            return EntityShape.ABSTRACT_HORSE;
        }
        // An if chain, not a switch: a switch on the enum would add a synthetic class to this one.
        if (category == dev.brms.eris.bridge.EntityCategory.ANIMAL) {
            return tameable ? EntityShape.TAMEABLE : EntityShape.ANIMALS;
        }
        if (category == dev.brms.eris.bridge.EntityCategory.MONSTER) {
            return EntityShape.MONSTER;
        }
        if (category == dev.brms.eris.bridge.EntityCategory.CREATURE) {
            return EntityShape.CREATURE;
        }
        if (category == dev.brms.eris.bridge.EntityCategory.MOB) {
            return EntityShape.MOB;
        }
        if (category == dev.brms.eris.bridge.EntityCategory.PROJECTILE) {
            return EntityShape.PROJECTILE;
        }
        return living ? EntityShape.LIVING : EntityShape.PLAIN;
    }

    /**
     * The living wrapper that implements the interface chain of the entity's shape: the API class
     * for a vanilla type, the bridge's category and tameable flag for a mod's.
     */
    private ErisLivingEntity livingOf(LivingEntityBridge living) {
        // An if chain, not a switch: a switch on the enum shares one synthetic class with the other
        // enum switches of this one, and that class would initialise InventoryType.
        EntityShape shape = shapeOf(living);
        if (shape == EntityShape.ABSTRACT_HORSE) {
            return new ErisAbstractHorse(server, living);
        }
        if (shape == EntityShape.TAMEABLE) {
            return new ErisTameable(server, living);
        }
        if (shape == EntityShape.ANIMALS) {
            return new ErisAnimals(server, living);
        }
        if (shape == EntityShape.AGEABLE_MONSTER) {
            return new ErisAgeableMonster(server, living);
        }
        if (shape == EntityShape.RAIDER) {
            return new ErisRaider(server, living);
        }
        if (shape == EntityShape.MONSTER) {
            return new ErisMonster(server, living);
        }
        if (shape == EntityShape.AGEABLE_CREATURE) {
            return new ErisAgeable(server, living);
        }
        if (shape == EntityShape.CREATURE) {
            return new ErisCreature(server, living);
        }
        if (shape == EntityShape.MOB) {
            return new ErisMob(server, living);
        }
        return new ErisLivingEntity(server, living);
    }

    /**
     * The live entity (or online player) with this UUID, or null: on the server thread a search of
     * the loaded worlds by UUID, off it the same lookup against each world's mirror (racy, may
     * answer null). No world scan: every world indexes by UUID.
     */
    Entity entityByUuid(UUID uuid) {
        Player online = players.get(uuid);
        if (online != null) {
            return online;
        }
        for (WorldBridge world : bridge.worlds().list()) {
            Optional<EntityBridge> found = world.entity(uuid);
            if (found.isPresent()) {
                return entity(found.get());
            }
        }
        return null;
    }

    // --- blocks (ADR-022) ------------------------------------------------------------------------

    /** Block data over a canonical state string; {@code explicit} is null for data of the world. */
    ErisBlockData blockData(String state, java.util.Set<String> explicit) {
        return blockDataClasses.create(server, state, explicit);
    }

    /** A block state snapshot; a placed one reads the pending loot of its block once. */
    ErisBlockState blockState(ErisBlock block, ErisBlockData data, boolean placed) {
        if (placed) {
            requireTileOfTypedBlock(block, data);
        }
        return blockState(
                block, data, placed, placed ? pendingLoot(block, data) : null, false, null, placed);
    }

    private static void requireTileOfTypedBlock(ErisBlock block, ErisBlockData data) {
        if (EntityData.typeOf(data.blockKey()) != null) {
            EntityData.requireTile(block);
        }
    }

    /** The state that holds a container in a transfer event: it takes no items until asked. */
    ErisBlockState holderState(ErisBlock block, ErisBlockData data) {
        return blockState(block, data, true, pendingLoot(block, data), false, null, false);
    }

    /** Takes the items of a container state, on the server thread only. */
    private void capture(ErisTileState state, boolean wanted) {
        if (wanted
                && state instanceof ErisContainerBlockState container
                && server.isPrimaryThread()) {
            container.capture();
        }
    }

    /** {@code getState(false)}: a placed state whose persistent data is the block entity's. */
    ErisBlockState liveBlockState(ErisBlock block, ErisBlockData data) {
        requireTileOfTypedBlock(block, data);
        return blockState(
                block,
                data,
                true,
                pendingLoot(block, data),
                false,
                StateData.live(block, data.blockKey()),
                false);
    }

    /**
     * A block state with a loot value already captured ({@code null}: not lootable). Without {@code
     * held} persistent data, a typed state captures it from the world.
     */
    ErisBlockState blockState(
            ErisBlock block,
            ErisBlockData data,
            boolean placed,
            dev.brms.eris.bridge.BlockLoot loot,
            boolean lootChanged,
            StateData held,
            boolean takeItems) {
        org.bukkit.Material type = data.getMaterial();
        String name = type.name();
        if (!ModdedMaterials.isAdded(type)
                && (name.endsWith("_SIGN") || name.endsWith("_HANGING_SIGN"))) {
            ErisSign sign =
                    new ErisSign(block, data, placed, pluginData(block, data, placed, held));
            return facade == null ? sign : facade.newSignState(block, data, placed, sign);
        }
        if (name.equals("CHEST") || name.equals("TRAPPED_CHEST")) {
            ErisChest chest =
                    new ErisChest(block, data, placed, loot, pluginData(block, data, placed, held));
            if (lootChanged) {
                chest.copiedChange();
            }
            capture(chest, takeItems);
            return facade == null ? chest : facade.newChestState(block, data, placed, chest);
        }
        if (name.equals("HOPPER")) {
            ErisHopper hopper =
                    new ErisHopper(
                            block, data, placed, loot, pluginData(block, data, placed, held));
            if (lootChanged) {
                hopper.copiedChange();
            }
            capture(hopper, takeItems);
            return facade == null ? hopper : facade.newHopperState(block, data, placed, hopper);
        }
        if (!ModdedMaterials.isAdded(type)) {
            ErisTileState typed = typedState(block, data, placed, loot, held, name);
            if (typed != null) {
                if (lootChanged && typed instanceof ErisLootContainerState container) {
                    container.copiedChange();
                }
                capture(typed, takeItems);
                return facade == null ? typed : facade.newTileState(block, data, placed, typed);
            }
        }
        if (loot != null) {
            ErisLootableState lootable =
                    new ErisLootableState(
                            block, data, placed, loot, pluginData(block, data, placed, held));
            if (lootChanged) {
                lootable.copiedChange();
            }
            return facade == null
                    ? lootable
                    : facade.newLootableState(block, data, placed, lootable);
        }
        var info = server.blocks().info(data.blockKey());
        if (info.isPresent() && info.get().hasBlockEntity()) {
            ErisTileState tile =
                    new ErisTileState(block, data, placed, pluginData(block, data, placed, held));
            return facade == null ? tile : facade.newTileState(block, data, placed, tile);
        }
        return facade == null
                ? new ErisBlockState(block, data, placed)
                : facade.newBlockState(block, data, placed);
    }

    /** The typed state of a vanilla block (ADR-063), or null when it has none. */
    private static ErisTileState typedState(
            ErisBlock block,
            ErisBlockData data,
            boolean placed,
            dev.brms.eris.bridge.BlockLoot loot,
            StateData held,
            String name) {
        return switch (name) {
            case "SPAWNER" ->
                    new ErisCreatureSpawner(
                            block, data, placed, pluginData(block, data, placed, held));
            case "BARREL" ->
                    new ErisBarrel(
                            block, data, placed, loot, pluginData(block, data, placed, held));
            case "DISPENSER" ->
                    new ErisDispenser(
                            block, data, placed, loot, pluginData(block, data, placed, held));
            case "DROPPER" ->
                    new ErisDropper(
                            block, data, placed, loot, pluginData(block, data, placed, held));
            case "CRAFTER" ->
                    new ErisCrafter(
                            block, data, placed, loot, pluginData(block, data, placed, held));
            case "FURNACE" ->
                    new ErisFurnace(block, data, placed, pluginData(block, data, placed, held));
            case "BLAST_FURNACE" ->
                    new ErisBlastFurnace(
                            block, data, placed, pluginData(block, data, placed, held));
            case "SMOKER" ->
                    new ErisSmoker(block, data, placed, pluginData(block, data, placed, held));
            case "BREWING_STAND" ->
                    new ErisBrewingStand(
                            block, data, placed, pluginData(block, data, placed, held));
            case "BEACON" ->
                    new ErisBeacon(block, data, placed, pluginData(block, data, placed, held));
            case "END_GATEWAY" ->
                    new ErisEndGateway(block, data, placed, pluginData(block, data, placed, held));
            case "TRIAL_SPAWNER" ->
                    new ErisTrialSpawner(
                            block, data, placed, pluginData(block, data, placed, held));
            default -> {
                String type = EntityData.typeOf(data.blockKey());
                if (EntityData.BANNER.equals(type)) {
                    yield new ErisBanner(
                            block, data, placed, pluginData(block, data, placed, held));
                }
                if (EntityData.SKULL.equals(type)) {
                    yield new ErisSkull(block, data, placed, pluginData(block, data, placed, held));
                }
                if (name.endsWith("SHULKER_BOX")) {
                    yield new ErisShulkerBox(
                            block, data, placed, loot, pluginData(block, data, placed, held));
                }
                yield name.endsWith("_BED")
                        ? new ErisBed(block, data, placed, pluginData(block, data, placed, held))
                        : null;
            }
        };
    }

    /** The state of an item's block data: no block, only the tags it carries. */
    static ErisBlockState detachedState(ErisBlockData data, StateData held, ErisServer server) {
        CraftFacade facade = server.objects().facade;
        ErisTileState typed =
                switch (held.entity().type()) {
                    case EntityData.SPAWNER -> new ErisCreatureSpawner(null, data, false, held);
                    case EntityData.BANNER -> new ErisBanner(null, data, false, held);
                    case EntityData.BEACON -> new ErisBeacon(null, data, false, held);
                    default -> null;
                };
        ErisBlockState state;
        if (typed != null) {
            typed.detachFrom(server);
            state = facade == null ? typed : facade.newTileState(null, data, false, typed);
        } else {
            ErisSign sign = new ErisSign(null, data, false, held);
            sign.detachFrom(server);
            state = facade == null ? sign : facade.newSignState(null, data, false, sign);
        }
        state.detachFrom(server);
        return state;
    }

    private static StateData pluginData(
            ErisBlock block, ErisBlockData data, boolean placed, StateData held) {
        String type = EntityData.typeOf(data.blockKey());
        if (held != null
                && (type == null
                        || held.entity() != null
                                && EntityData.sameFamily(held.entity().type(), type))) {
            return held;
        }
        // A copy of a state whose block data was changed to another family starts empty.
        return StateData.capture(block, data.blockKey(), placed && held == null);
    }

    /** The holder state of a block without a typed state, for an item transfer (ADR-039). */
    ErisBlockState containerState(ErisBlockState state) {
        ErisBlock block = (ErisBlock) state.getBlock();
        ErisBlockData data = (ErisBlockData) state.getBlockData();
        ErisContainerState holder =
                new ErisContainerState(
                        block,
                        data,
                        true,
                        state.capturedLoot(),
                        StateData.capture(block, data.blockKey(), true));
        return facade == null ? holder : facade.newContainerState(block, data, true, holder);
    }

    /** Only a block with a block entity is asked; asking never rolls the loot (Amendment E). */
    private dev.brms.eris.bridge.BlockLoot pendingLoot(ErisBlock block, ErisBlockData data) {
        var info = server.blocks().info(data.blockKey());
        if (info.isEmpty() || !info.get().hasBlockEntity()) {
            return null;
        }
        return block.bridge().blockLoot(block.getX(), block.getY(), block.getZ()).orElse(null);
    }

    // --- items and inventories (ADR-020) ---------------------------------------------------------

    private final java.util.Map<dev.brms.eris.bridge.InventoryBridge, ErisInventory> pinned =
            new ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<
                    dev.brms.eris.bridge.InventoryBridge, ErisInventory>
            known = new com.google.common.collect.MapMaker().weakValues().makeMap();

    /** A detached stack over a snapshot. */
    ErisItemStack itemStack(dev.brms.eris.bridge.ItemSnapshot snapshot) {
        return facade == null
                ? new ErisItemStack(server, snapshot)
                : facade.newItemStack(server, snapshot);
    }

    // The inventory of the player whose death event is running, main thread only.
    private DeathStacks dying;

    /** Sets the stacks of the dying player and returns those of an outer death event. */
    DeathStacks dying(DeathStacks stacks) {
        DeathStacks outer = dying;
        dying = stacks;
        return outer;
    }

    /**
     * The instance to build a view over for a stack just read from {@code inventory}: in the death
     * event of its owner the one the event already has for the object.
     */
    dev.brms.eris.bridge.LiveStack held(
            dev.brms.eris.bridge.InventoryBridge inventory, dev.brms.eris.bridge.LiveStack stack) {
        return dyingOwns(inventory) ? dying.give(stack) : stack;
    }

    /** Whether the death event of the owner of {@code inventory} is running on this thread. */
    boolean dyingOwns(dev.brms.eris.bridge.InventoryBridge inventory) {
        DeathStacks stacks = dying;
        return stacks != null && server.isPrimaryThread() && stacks.covers(inventory);
    }

    /** A view of a game stack object (ADR-049). */
    ErisItemStack mirror(dev.brms.eris.bridge.LiveStack stack) {
        return facade == null
                ? new ErisItemStack(server, stack)
                : facade.newItemStackMirror(server, stack);
    }

    /**
     * The view of the stack in a slot, or {@code null} for an empty slot.
     *
     * @param peek whether pending loot is left alone where the platform can do so
     */
    ErisItemStack view(dev.brms.eris.bridge.InventoryBridge inventory, int slot, boolean peek) {
        dev.brms.eris.bridge.LiveStack stack =
                peek ? inventory.peekLive(slot) : inventory.live(slot);
        return stack == null ? null : mirror(held(inventory, stack));
    }

    /**
     * The stack in a player's hand as an event hands it out: the live object, as Paper's mirror
     * (ADR-049), or {@code null} for an empty hand. Of a mod machine it is a copy: a plugin's edits
     * do not reach the machine (ADR-040).
     */
    ErisItemStack heldView(dev.brms.eris.bridge.PlayerBridge player, boolean offHand) {
        int slot = offHand ? ErisPlayerInventory.OFF_HAND : player.heldSlot();
        if (player.machine().isPresent()) {
            dev.brms.eris.bridge.ItemSnapshot held = player.inventory().peek(slot);
            return held.isEmpty() ? null : itemStack(held);
        }
        return view(player.inventory(), slot, false);
    }

    /** The stack in a hand: never null, and for an empty slot a stack that is in no slot. */
    ErisItemStack hand(dev.brms.eris.bridge.InventoryBridge inventory, int slot) {
        dev.brms.eris.bridge.LiveStack stack = inventory.live(slot);
        return stack != null
                ? mirror(held(inventory, stack))
                : itemStack(
                        dev.brms.eris.bridge.ItemSnapshot.of(
                                dev.brms.eris.bridge.ItemSnapshot.EMPTY_KEY, 0));
    }

    /** The wrapper of a container, with the holder and title a plugin gave it when it made it. */
    ErisInventory inventory(dev.brms.eris.bridge.InventoryBridge bridgeInventory) {
        ErisInventory pinnedOne = pinned.get(bridgeInventory);
        if (pinnedOne != null) {
            return pinnedOne;
        }
        ErisInventory existing = known.get(bridgeInventory);
        if (existing != null) {
            return existing;
        }
        // The inventory of a player is the player's own wrapper (a PlayerInventory), also when it
        // is the top of another player's view.
        Optional<PlayerBridge> owner =
                bridgeInventory
                        .holderEntity()
                        .filter(PlayerBridge.class::isInstance)
                        .map(PlayerBridge.class::cast)
                        .filter(p -> p.inventory().equals(bridgeInventory));
        if (owner.isPresent() && player(owner.get()).getInventory() instanceof ErisInventory own) {
            return own;
        }
        org.bukkit.inventory.InventoryHolder holder =
                bridgeInventory
                        .holderEntity()
                        .map(e -> e instanceof PlayerBridge p ? player(p) : entity(e))
                        .filter(org.bukkit.inventory.InventoryHolder.class::isInstance)
                        .map(org.bukkit.inventory.InventoryHolder.class::cast)
                        .orElse(null);
        ErisInventory created = newInventory(bridgeInventory, holder);
        ErisInventory raced = known.putIfAbsent(bridgeInventory, created);
        return raced != null ? raced : created;
    }

    /** The wrapper of a container block's inventory, held by the block state that asked. */
    ErisInventory inventory(
            dev.brms.eris.bridge.InventoryBridge bridgeInventory,
            org.bukkit.inventory.InventoryHolder holder) {
        ErisInventory existing = known.get(bridgeInventory);
        if (existing != null) {
            return existing;
        }
        ErisInventory created = newInventory(bridgeInventory, holder);
        ErisInventory raced = known.putIfAbsent(bridgeInventory, created);
        return raced != null ? raced : created;
    }

    /** The Bukkit view of what a player has open. */
    ErisInventoryView view(
            org.bukkit.entity.HumanEntity player, dev.brms.eris.bridge.OpenView open) {
        ErisInventory bottom = (ErisInventory) ((Player) player).getInventory();
        if (open.top().isEmpty()) {
            // No key and no container: the player's own screen (OpenView). A menu of a mod without
            // a
            // container has a key and keeps its own slot numbers.
            if (open.menuTypeKey() == null
                    && player instanceof ErisPlayer own
                    && own.bridge().craftingGrid().isPresent()) {
                return ownView(player, own.bridge());
            }
            return new ErisInventoryView(server, player, bottom, bottom, true, open.legacyTitle());
        }
        ErisInventory top = inventory(open.top().get());
        return ErisInventoryView.of(server, player, top, bottom, false, open.legacyTitle());
    }

    /** The view of a player's own screen: the crafting grid above, the inventory below. */
    ErisInventoryView ownView(org.bukkit.entity.HumanEntity player, PlayerBridge of) {
        ErisInventory bottom = (ErisInventory) ((Player) player).getInventory();
        return of.craftingGrid()
                .<ErisInventoryView>map(
                        grid -> new ErisOwnView(server, player, gridOf(player, grid), bottom))
                .orElseGet(() ->
                        new ErisInventoryView(server, player, bottom, bottom, true, "Crafting"));
    }

    /**
     * The wrapper of a player's own crafting inventory. The bridge equality outlives a session, so
     * a wrapper a plugin kept of an earlier one, held by that session's player, is dropped.
     */
    private ErisInventory gridOf(
            org.bukkit.entity.HumanEntity player, dev.brms.eris.bridge.InventoryBridge grid) {
        ErisInventory cached = known.get(grid);
        if (cached != null && cached.getHolder() != player) {
            known.remove(grid, cached);
        }
        return inventory(grid);
    }

    /** A wrapper that is not cached: its holder belongs to the caller. */
    ErisInventory newInventory(
            dev.brms.eris.bridge.InventoryBridge made,
            org.bukkit.inventory.InventoryHolder holder) {
        return facade == null
                ? ErisInventory.create(server, made, holder)
                : facade.newInventory(server, made, holder);
    }

    /** A container of {@code size} slots that no block owns, for a state's snapshot items. */
    dev.brms.eris.bridge.InventoryBridge detachedContainer(int size) {
        var items = bridge.items();
        if (size == 5) {
            return items.createContainer("minecraft:hopper").orElseThrow();
        }
        if (size == 9) {
            return items.createContainer("minecraft:generic_3x3").orElseThrow();
        }
        if (size % 9 == 0) {
            return items.createContainer(size);
        }
        return new SizedInventory(detachedContainer(size < 5 ? 5 : (size / 9 + 1) * 9), size);
    }

    /** The two halves of a double chest, uncached. */
    org.bukkit.inventory.DoubleChestInventory doubleChestInventory(
            dev.brms.eris.bridge.InventoryBridge both,
            org.bukkit.inventory.Inventory left,
            org.bukkit.inventory.Inventory right) {
        return facade == null
                ? new ErisDoubleChestInventory(server, both, left, right)
                : facade.newDoubleChestInventory(server, both, left, right);
    }

    /** A player's inventory wrapper. */
    ErisPlayerInventory playerInventory(
            dev.brms.eris.bridge.InventoryBridge made,
            org.bukkit.inventory.InventoryHolder holder) {
        return facade == null
                ? new ErisPlayerInventory(server, made, holder) {}
                : facade.newPlayerInventory(server, made, holder);
    }

    /** Keeps a plugin-made inventory (and so its holder) reachable while a player has it open. */
    void pin(ErisInventory inventory) {
        pinned.values().removeIf(old -> old.bridge().viewers().isEmpty());
        pinned.put(inventory.bridge(), inventory);
    }

    void unpin(dev.brms.eris.bridge.InventoryBridge bridgeInventory) {
        pinned.remove(bridgeInventory);
    }

    /** {@code Bukkit.createInventory}: a container of a size nine multiple. */
    ErisInventory createInventory(
            org.bukkit.inventory.InventoryHolder holder, int size, String title) {
        dev.brms.eris.bridge.InventoryBridge made = bridge.items().createContainer(size);
        ErisInventory inventory = newInventory(made, holder);
        inventory.title(title);
        known.put(made, inventory);
        return inventory;
    }

    /** {@code Bukkit.createInventory} by type; only the types the bridge can build. */
    @SuppressWarnings("deprecation")
    ErisInventory createInventory(
            org.bukkit.inventory.InventoryHolder holder,
            org.bukkit.event.inventory.InventoryType type,
            String title) {
        String menu =
                switch (type) {
                    case CHEST -> "minecraft:generic_9x3";
                    case HOPPER -> "minecraft:hopper";
                    case DISPENSER, DROPPER -> "minecraft:generic_3x3";
                    default -> null;
                };
        dev.brms.eris.bridge.InventoryBridge made =
                menu == null ? null : bridge.items().createContainer(menu).orElse(null);
        if (made == null) {
            throw Unsupported.method(
                    "Server#createInventory(InventoryHolder, InventoryType." + type + ")");
        }
        ErisInventory inventory = newInventory(made, holder);
        inventory.title(title == null ? type.getDefaultTitle() : title);
        known.put(made, inventory);
        return inventory;
    }

    /** A Bukkit location for a bridge location; the world is null while it is not loaded. */
    Location location(LocationRecord at) {
        return new Location(
                worldByKey(at.worldKey()), at.x(), at.y(), at.z(), at.yaw(), at.pitch());
    }

    /**
     * The bridge location of a Bukkit location.
     *
     * @throws IllegalArgumentException when the location has no Eris world
     */
    LocationRecord record(Location location) {
        location.checkFinite();
        if (!(location.getWorld() instanceof ErisWorld world)) {
            throw new IllegalArgumentException("location.world cannot be null");
        }
        return new LocationRecord(
                world.bridge().key(),
                location.getX(),
                location.getY(),
                location.getZ(),
                location.getYaw(),
                location.getPitch());
    }

    /** The wrapped online players; safe on any thread (joins wrap, quits forget). */
    java.util.Collection<Player> onlinePlayers() {
        return java.util.Collections.unmodifiableCollection(players.values());
    }

    /** The wrapper of a player who is online and was already wrapped; safe on any thread. */
    Player onlinePlayer(UUID uuid) {
        return players.get(uuid);
    }

    /**
     * A player that may be offline. The online {@code Player} when connected, as in Paper (the same
     * object, so identity comparisons hold), otherwise a new view over the UUID.
     */
    OfflinePlayer offlinePlayer(UUID uuid, String nameHint) {
        Player online = players.get(uuid);
        if (online != null) {
            return online;
        }
        return new ErisOfflinePlayer(server, uuid, nameHint);
    }

    /** A new, mutable profile. */
    /**
     * A view found by a name that nothing proves the player still holds: reads use the UUID, bans
     * go by {@code askedName} (ADR-054). Never the online {@code Player} of that UUID, who is
     * someone with another name.
     */
    OfflinePlayer unprovenOfflinePlayer(UUID uuid, String nameHint, String askedName) {
        return new ErisOfflinePlayer(server, uuid, nameHint, askedName);
    }

    ErisPlayerProfile profile(UUID uuid, String name) {
        return new ErisPlayerProfile(server, uuid, name);
    }

    /** A new, mutable profile holding the data the game reported. */
    ErisPlayerProfile profile(ProfileData data) {
        return new ErisPlayerProfile(server, data);
    }

    /** The server console. */
    ConsoleCommandSender console() {
        return console;
    }

    // Weak on both sides: a sender lives as long as the plugin keeps it.
    private final java.util.Map<CommandSenderBridge, java.lang.ref.WeakReference<CommandSender>>
            feedbackSenders = new java.util.WeakHashMap<>();

    void feedbackSender(CommandSenderBridge made, CommandSender sender) {
        synchronized (feedbackSenders) {
            feedbackSenders.put(made, new java.lang.ref.WeakReference<>(sender));
        }
    }

    /**
     * Wraps any command source: players as {@code Player}, the console as the console and every
     * other source (command block, RCON, a test harness) as a console-like sender of its own, so a
     * reply goes back to whoever ran the command and not to the server log.
     */
    CommandSender sender(CommandSenderBridge sender) {
        if (sender instanceof PlayerBridge playerBridge) {
            MachineIdentity machine = playerBridge.machine().orElse(null);
            if (machine != null && machine.kind() != MachineIdentity.Kind.ACTING) {
                // For this command only, and no Player: see the class (ADR-040 section 6).
                return new ErisMachineCommandSender(server, playerBridge, machine);
            }
            return player(playerBridge);
        }
        if (sender == bridge.console()) {
            return console;
        }
        // A plugin's feedback sender (ADR-072) comes back as the object the plugin holds.
        synchronized (feedbackSenders) {
            java.lang.ref.WeakReference<CommandSender> made = feedbackSenders.get(sender);
            CommandSender own = made == null ? null : made.get();
            if (own != null) {
                return own;
            }
        }
        // ADR-034 Amendment A: the other kinds the platform builds reach plugins as Paper's types.
        // An if chain, not a switch: a switch on the enum would add a synthetic class (see above).
        dev.brms.eris.bridge.SenderKind kind = sender.kind();
        if (kind == dev.brms.eris.bridge.SenderKind.RCON) {
            return new ErisRconSender(server, sender);
        }
        if (kind == dev.brms.eris.bridge.SenderKind.COMMAND_BLOCK) {
            return new ErisBlockCommandSender(server, sender);
        }
        if (kind == dev.brms.eris.bridge.SenderKind.ENTITY
                || kind == dev.brms.eris.bridge.SenderKind.COMMAND_BLOCK_MINECART) {
            dev.brms.eris.bridge.EntityBridge origin = sender.entity();
            if (origin != null) {
                Entity entity = entity(origin);
                if (entity instanceof CommandSender asSender) {
                    return asSender;
                }
            }
        }
        return new ErisConsoleSender(server, sender);
    }

    /** The Adventure bars each player sees (ADR-053); the sets are read from any thread. */
    private final Map<UUID, Set<BossBar>> bossBars = new ConcurrentHashMap<>();

    /** Shows an Adventure bar. Server thread; a player who has left is ignored. */
    void showBossBar(PlayerBridge player, BossBar bar) {
        UUID uuid = player.uuid();
        // A queued call may run after the quit, when nothing would hide the bar again.
        if (player.machine().isPresent() || !isWrapped(uuid) || bridge.player(uuid).isEmpty()) {
            return;
        }
        BossBarImplementation.get(bar, ErisBossBarImplementation.class).show(server, player);
        bossBars.computeIfAbsent(uuid, id -> ConcurrentHashMap.newKeySet()).add(bar);
    }

    /** Hides an Adventure bar. Server thread. */
    void hideBossBar(PlayerBridge player, BossBar bar) {
        if (player.machine().isPresent()) {
            return;
        }
        Set<BossBar> active = bossBars.get(player.uuid());
        if (active != null && active.remove(bar)) {
            BossBarImplementation.get(bar, ErisBossBarImplementation.class).hide(player);
        }
    }

    Iterable<BossBar> activeBossBars(UUID uuid) {
        Set<BossBar> active = bossBars.get(uuid);
        return active == null ? Set.of() : Collections.unmodifiableSet(active);
    }

    /** Without this a bar shown to a player who left would keep its listener for ever. */
    private void hideBossBars(UUID uuid) {
        Set<BossBar> active = bossBars.get(uuid);
        PlayerBridge player = bridges.get(uuid);
        if (active == null || player == null) {
            return;
        }
        for (BossBar bar : active.toArray(BossBar[]::new)) {
            try {
                hideBossBar(player, bar);
            } catch (RuntimeException failure) {
                server.getLogger()
                        .log(
                                Level.WARNING,
                                "Could not hide a boss bar from a leaving player",
                                failure);
            }
        }
        bossBars.remove(uuid);
    }

    /** Drops the wrapper of a player who left. */
    void forget(UUID uuid) {
        hideBossBars(uuid);
        players.remove(uuid);
        bridges.remove(uuid);
        server.permissions().detach(uuid);
    }
}
