// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.WorldBridge;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Registry;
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
 * worlds for the life of the server (a few); other entities weakly, so an entity the game dropped
 * and no plugin references is collected, and while a plugin holds one {@code ==} still holds.
 */
final class ErisObjects {

    private final ErisServer server;
    private final GameBridge bridge;
    private final ErisConsoleSender console;
    private final CraftFacade facade;
    private final ConcurrentHashMap<UUID, Player> players = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ErisWorld> worlds = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, EntityRef> entities = new ConcurrentHashMap<>();
    private final ReferenceQueue<Entity> collected = new ReferenceQueue<>();

    private static final class EntityRef extends WeakReference<Entity> {
        final UUID uuid;

        EntityRef(UUID uuid, Entity entity, ReferenceQueue<Entity> queue) {
            super(entity, queue);
            this.uuid = uuid;
        }
    }

    ErisObjects(ErisServer server, GameBridge bridge, CraftFacade facade) {
        this.server = server;
        this.facade = facade;
        this.bridge = bridge;
        this.console = new ErisConsoleSender(server, bridge.console());
    }

    /** The Bukkit wrapper of a bridge player, created on first use and unique per player. */
    Player player(PlayerBridge player) {
        return players.computeIfAbsent(
                player.uuid(),
                id -> {
                    server.playerCache().name(id, player.name());
                    return facade == null
                            ? new ErisPlayer(server, player)
                            : facade.newPlayer(server, player);
                });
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

    /** Drops the wrapper of an unloaded world; a later load creates a fresh one. */
    void forgetWorld(String key) {
        worlds.remove(key);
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
     * The wrapper of any entity: the player wrapper for a player, otherwise one per entity UUID,
     * held weakly.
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
        Entity existing = known == null ? null : known.get();
        if (existing != null) {
            return existing;
        }
        Entity[] result = new Entity[1];
        entities.compute(
                entity.uuid(),
                (id, old) -> {
                    Entity current = old == null ? null : old.get();
                    if (current == null) {
                        current = create(entity);
                        old = new EntityRef(id, current, collected);
                    }
                    result[0] = current;
                    return old;
                });
        return result[0];
    }

    private Entity create(EntityBridge entity) {
        if ("minecraft:lightning_bolt".equals(entity.typeKey())) {
            return new ErisLightning(server, entity, false);
        }
        if ("minecraft:item".equals(entity.typeKey())) {
            return facade == null
                    ? new ErisItemEntity(server, entity)
                    : facade.newItemEntity(server, entity);
        }
        if (entity instanceof LivingEntityBridge living) {
            return facade == null ? livingOf(living) : facade.newLivingEntity(server, living);
        }
        if (facade == null
                && apiClass(entity) != null
                && Projectile.class.isAssignableFrom(apiClass(entity))) {
            return new ErisProjectile(server, entity);
        }
        return facade == null ? new ErisEntity(server, entity) : facade.newEntity(server, entity);
    }

    /**
     * The API class of the entity's type, or null for an entity the API does not know (a mod's).
     */
    private static Class<? extends Entity> apiClass(EntityBridge entity) {
        org.bukkit.NamespacedKey key = org.bukkit.NamespacedKey.fromString(entity.typeKey());
        EntityType type = key == null ? null : Registry.ENTITY_TYPE.get(key);
        return type == null || type == EntityType.UNKNOWN ? null : type.getEntityClass();
    }

    /** The living wrapper that implements the sub-interfaces of the entity's API class. */
    private ErisLivingEntity livingOf(LivingEntityBridge living) {
        Class<? extends Entity> type = apiClass(living);
        if (type == null) {
            return new ErisLivingEntity(server, living);
        }
        if (Tameable.class.isAssignableFrom(type)) {
            return new ErisTameable(server, living);
        }
        if (Animals.class.isAssignableFrom(type)) {
            return new ErisAnimals(server, living);
        }
        if (Monster.class.isAssignableFrom(type)) {
            return new ErisMonster(server, living);
        }
        if (Creature.class.isAssignableFrom(type)) {
            return new ErisCreature(server, living);
        }
        if (Mob.class.isAssignableFrom(type)) {
            return new ErisMob(server, living);
        }
        return new ErisLivingEntity(server, living);
    }

    // --- blocks (ADR-022) ------------------------------------------------------------------------

    /** Block data over a canonical state string; {@code explicit} is null for data of the world. */
    ErisBlockData blockData(String state, java.util.Set<String> explicit) {
        String key = Blocks.keyOf(state);
        if (key.endsWith("_wall_sign") && !key.endsWith("_hanging_sign")) {
            return new ErisWallSignData(server, state, explicit);
        }
        if (key.endsWith("_sign")
                && !key.endsWith("_wall_sign")
                && !key.endsWith("_hanging_sign")) {
            return new ErisSignData(server, state, explicit);
        }
        return facade == null
                ? new ErisBlockData(server, state, explicit)
                : facade.newBlockData(server, state, explicit);
    }

    /** A block state snapshot. */
    ErisBlockState blockState(ErisBlock block, ErisBlockData data, boolean placed) {
        String name = data.getMaterial().name();
        if (name.endsWith("_SIGN") || name.endsWith("_HANGING_SIGN")) {
            return new ErisSign(block, data, placed);
        }
        if (name.equals("CHEST") || name.equals("TRAPPED_CHEST")) {
            return new ErisChest(block, data, placed);
        }
        return facade == null
                ? new ErisBlockState(block, data, placed)
                : facade.newBlockState(block, data, placed);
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
                ? new ErisItemStack(server, snapshot) {}
                : facade.newItemStack(server, snapshot);
    }

    /** A stack that is a live view of one slot. */
    ErisItemStack mirror(dev.brms.eris.bridge.InventoryBridge inventory, int slot) {
        return facade == null
                ? new ErisItemStack(server, inventory, slot) {}
                : facade.newItemStackMirror(server, inventory, slot);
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
            return new ErisInventoryView(server, player, bottom, bottom, true, open.legacyTitle());
        }
        ErisInventory top = inventory(open.top().get());
        return new ErisInventoryView(server, player, top, bottom, false, open.legacyTitle());
    }

    private ErisInventory newInventory(
            dev.brms.eris.bridge.InventoryBridge made,
            org.bukkit.inventory.InventoryHolder holder) {
        return facade == null
                ? new ErisInventory(server, made, holder) {}
                : facade.newInventory(server, made, holder);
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

    /**
     * Wraps any command source: players as {@code Player}, the console as the console and every
     * other source (command block, RCON, a test harness) as a console-like sender of its own, so a
     * reply goes back to whoever ran the command and not to the server log.
     */
    CommandSender sender(CommandSenderBridge sender) {
        if (sender instanceof PlayerBridge playerBridge) {
            return player(playerBridge);
        }
        return sender == bridge.console() ? console : new ErisConsoleSender(server, sender);
    }

    /** Drops the wrapper of a player who left. */
    void forget(UUID uuid) {
        players.remove(uuid);
        server.permissions().detach(uuid);
    }
}
