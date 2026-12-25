# ADR-051: Entity calls without the CraftBukkit facade

- Status: Accepted; the contracts are in `bridge-api`, and the platform (P1) and binding (B1) tracks are implemented. The bridge methods are not abstract yet and the differential rows (S1) are not written
- Date: 2026-12-24
- Relates to: ADR-009 (threads), ADR-012 (facade), ADR-019 (entity data storage), ADR-022 Amendment E (`BlockLoot`), ADR-028 (mod veto), ADR-044 (spawn hook), ADR-047 (vehicle events, not written)
- Evidence: Paper facts were read with `javap` in 1.21.1 build 133, game facts in the NeoForge 21.1.268 patched sources. Nothing was run. **[to verify]** marks what the implementer checks

## Context

The binding cannot answer these calls from the bridge, so they work only on a server with the CraftBukkit facade, or not at all:

| Bukkit call | Today |
|---|---|
| `World#getNearbyEntities` | facade only (`CraftWorld#nearbyEntities`) |
| `Ageable` | facade only (`CraftAgeable`, `CraftAgeableMonster`); the plain wrappers are not `Ageable` |
| `addPassenger`, `setPassenger`, `removePassenger` | facade only, except removing a single passenger |
| `Lootable` of mobs | read with the facade, never written |
| `Lootable` of container minecarts | facade only (`CartLoot`) |
| `Lootable` of blocks | read, never written |
| `Entity#getOrigin` | always null |
| `World#spawn` with a function | the function runs inside the spawn hook, or after the add when nothing listens; a mob without randomized data is refused |

None of them needs a CraftBukkit type. The facade was only the shortest way to the game object.

## Options

1. Keep growing the game calls of `CraftFacade`. Rejected: a plugin without an NMS grant would keep getting `UnsupportedOperationException` for plain Paper API.
2. Methods on the existing bridge types. **Chosen.**
3. A separate port for entity calls. Rejected: it would split one entity over two objects.

## Decision

### 1. Contracts

```java
// WorldBridge
@MainThread List<EntityBridge> entitiesIntersecting(Vec3d min, Vec3d max);
@MainThread boolean setBlockLoot(int x, int y, int z, BlockLoot loot);
@MainThread Optional<EntityBridge> createEntity(LocationRecord at, String entityTypeKey, boolean finalizeSpawn);
@MainThread boolean addEntity(EntityBridge entity);
// EntityBridge
@AnyThread  boolean isInWorld();
@MainThread boolean startRiding(EntityBridge vehicle, boolean force);   // called on the rider
@MainThread void stopRiding();
@MainThread Optional<BlockLoot> loot();
@MainThread boolean setLootTable(String key);
@MainThread void setLootSeed(long seed);
@AnyThread  Optional<EntityOrigin> origin();
// LivingEntityBridge
@AnyThread  int age();
@MainThread void setAge(int age);
```

The Javadoc is the contract. The defaults **throw** `UnsupportedOperationException` with the method name, unlike the neutral defaults of the hooks: a neutral answer here would be a wrong one. They exist only so that the tracks can land separately. The last track makes the methods abstract.

`isInWorld()` was not asked for, but the passenger calls and the cleanup after a refused spawn need it (`CraftFacade#inLevel`).

### 2. Points that are easy to get wrong

- **Nearby.** The filter stays in the binding. `Vec3d` is finite, so the binding turns an infinite side of a `BoundingBox` into `Double.MAX_VALUE` with its sign and answers a NaN box with an empty list. The X limit moves from `CraftWorld#searchArea` to the platform. Dragon parts stay out, as today; Paper returns them. Known gap.
- **Riding.** Paper refuses a vehicle in another world and the game does not, so the platform checks it. NeoForge asks mods before it looks at `force`, so a veto stands (ADR-028).
- **Mob loot.** `Mob#getLootTable` answers the type's own table when none was set. Writing it back would fix it (`DeathLootTable`), hence two setters. The two fields are private and need one access transformer each.
- **Container loot.** NeoForge saves the table or the items; Paper saves both. A table on a container that holds items is refused and the binding throws, as `CartLoot` does now. `RandomizableContainerBlockEntity#isEmpty` **rolls** a pending table: the platform looks for a pending table first and calls it only when there is none, then calls `setChanged`.
- **Block states.** The `Lootable` setters change the captured state. `update()` writes the loot after the block, and only when the plugin changed it: Eris's state holds no items, so writing an untouched table could refill a chest that was opened in between.
- **Age.** The rules of `AgeRules` move to the binding. The age lock is a field Paper adds to the game and stays unsupported.

### 3. Origin

Paper sets the origin when an entity without one starts being tracked, players included, and saves it as `Paper.Origin` (three doubles) and `Paper.OriginWorld` (a UUID). Eris uses the same keys and the same moment, in the entity Mixin of ADR-019:

- It **records** only while plugins run. Without plugins no entity gets an origin, so the saved data stays that of official NeoForge.
- **Load and save** look at the data, not at the plugins, for the reason of ADR-019 section 3.
- An entity first added without plugins gets its position at the next load as origin, as on Paper for a world that comes from vanilla.
- A saved origin that is not three finite numbers is ignored. One without a world takes the entity's world, as on Paper.
- The world is a UUID in `EntityOrigin`, because it may be unknown; Paper then answers a location with a null world. The binding looks it up with `Bukkit#getWorld`.

The cost with plugins is one reference per entity and about 80 bytes of NBT, as on Paper.

### 4. Create, then add

Paper's order is create, `finalizeSpawn`, the plugin's function, add. `createEntity` does the first two and `addEntity` the last; the binding runs the function in between.

- `McEntity` holds its entity weakly, and no world holds one that was not added. The object `createEntity` returns therefore holds it strongly until the add. A map in the platform would leak the ones a plugin never adds.
- `addFreshEntityWithPassengers` adds every rider again, also one that is already in the world, which posts its join event twice. `addEntity` skips those.
- `addEntity` keeps the lightning note of `spawnEntity` (ADR-050).
- A function may mount entities, which the binding allows only for entities in the world or in `PendingSpawns`. The new entity must be in `PendingSpawns` from its creation to the end of the add, or `addPassenger` inside the function stops working. The nested entry of the spawn hook must not drop the mounts noted before it.
- When the function throws, the entity is detached and never added.
- The spawn reason still comes from `PluginSpawn`; its `Setup` goes away. `spawnEntity` stays as it is.

## Tracks

They can be written in parallel. **P1 merges first**: the binding would otherwise throw where the facade answers today.

| Track | Owner | Work | Tests |
|---|---|---|---|
| **P1** platform | `neoforge-platform-engineer` | All methods in `McWorld`, `McEntity`, `McLivingEntity`; the access transformers; origin in the ADR-019 Mixin and its holder, with the hook at the start of tracking and a static scan of the test pack for it. Done: the hook is `ServerLevel$EntityCallbacks#onTrackingStart`, which no Mixin of the 76 pack jars targets. The origin is a field of its own next to the holder, and a respawned player keeps it, because Paper reuses the player object (`PlayerList#respawn` returns its parameter) | GameTests, below |
| **B1** paper | `paper-plugin-engineer` | `ErisWorld`, `ErisEntity`, `ErisLivingEntity`, `ErisLootableState`, chest and hopper states; plain `Ageable` and minecart `Lootable` wrappers, so `EntityShape` no longer asks for the facade; the fakes. Then remove `startRiding`, `stopRiding`, `inLevel` and `mobLoot` from `CraftFacade`, and `CartLoot`, `AgeRules` and `nearbyEntities` from the facade, and make the bridge methods abstract | The existing facade tests, run without a facade |
| **S1** system | `stability-perf-engineer` | Differential rows against Paper for each line of the first table, an origin across a restart, and a no-plugin run whose saved entities have no `Paper.*` key | |

**GameTests**

- Nearby: a box that touches only the edge of a large entity, a box past the X limit, no dragon parts, players included.
- Riding: another world, a mod's refusal with `force`, a removed entity, a player as rider.
- Age: an animal, a zombie, a piglin, a zoglin, a mod's `AgeableMob`, an armour stand.
- Loot: a seed alone does not fix a sheep's table; null restores it; a minecart and a chest with items refuse; a pending table is replaced without a roll; a chest boat; a mod's container.
- Create and add: the entity survives a forced garbage collection in between; one join event, also with a rider that is in the world already; a refusal; a jockey; a second add and another world throw.
- Origin: kept through save and load and a dimension change; Paper's saved form is read; nothing is recorded without plugins.
- Off the server thread every `@MainThread` method throws and the three racy reads work.

## Consequences

- No new idle cost: nothing here is a hook, except the origin, which is one check when tracking starts.
- `CraftFacade` loses its section of game calls and only makes wrappers again.
- Still unsupported: the age lock, `LootTable#populateLoot` and `#fillInventory`, spawning hangings and items by class, and `VehicleEnterEvent` and `EntityMountEvent` (ADR-047), which on Paper fire for the passenger calls too.
- `Entity#getNearbyEntities` needs the entity's own bounding box and is not part of this ADR.

## Compared with the reference projects

Arclight, Mohist and Youer carry CraftBukkit, whose entity classes hold the game object, so they need no such contracts. Eris keeps the separation of ARCHITECTURE sections 6.2 and 9.2 and pays with these methods.
