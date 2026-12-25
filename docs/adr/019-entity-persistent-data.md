# ADR-019: Persistent data of entities

- Status: accepted. The platform half (track P1) and the binding (B1) are implemented; of the system tests (S1), `EntityDataProtectionDifferentialTest` and `EntityDataRestartDifferentialTest` pass; the run that starts the same world once without plugins is not written. The owner confirmed decision 3 (data kept on a server without plugins)
- Date: 2026-12-24
- Relates to: ADR-009 (threads), ADR-012 (facade), ADR-039 (`primedBy` answers for removed entities), ADR-048 (persistent data of items, proposed on `feature/item-meta`)
- Evidence: **[Paper]** read with `javap` on Paper 1.21.1 build 133. **[NeoForge]** read in the 21.1.268 sources. Behaviour is described, not copied (ADR-011)

## Context

GriefPrevention 16.18.5 calls `Entity#getPersistentDataContainer()` in its damage handler for hoglins, polar bears and pandas. The binding throws, ten failures disable the plugin, and every claim is left unprotected (`EntityDataProtectionDifferentialTest`).

This number was reserved for the storage format of plugin data in world data. This ADR settles it for entities. Chunks, worlds, block entities and the read-only view of an `OfflinePlayer` are out of scope.

## Facts

**Paper**

- `CraftEntity` owns the container. `Entity#saveWithoutId` writes it as the root compound `BukkitValues`, one entry per `namespace:key`, only when it is not empty. `Entity#load` reads it near its end, after `readAdditionalSaveData`, only when the tag is a compound, and **merges** it into the container (`putAll`).
- No thread check on any method.
- The container lives as long as the Bukkit object, so it is readable and writable after the entity died or was removed.
- A respawn keeps the same `ServerPlayer`, so a player keeps the data through death and the return from the End.
- A dimension change moves the Bukkit object to the new entity. `Mob#convertTo` does not carry the data.

**NeoForge**

- An unknown root key is ignored on load and is gone after the next save.
- `Entity#getPersistentData()` is saved under `NeoForgeData`.
- `PlayerList#respawn` builds a new `ServerPlayer`. `ServerPlayer#restoreFrom` copies chosen fields, does not call `load`, and posts `PlayerEvent.Clone` for a death and for the return from the End.
- `Entity#restoreFrom` (dimension change) is `saveWithoutId` followed by `load`.
- `PlayerList#remove` posts the logout event before it saves the player. `ServerStoppingEvent` comes before the last save of players and worlds.
- Chunk entities are loaded on the server thread, but world generation creates and saves entities on worker threads (`ProtoChunk#addEntity`).

## Options

1. **`NeoForgeData`**: no Mixin, and the data survives official NeoForge. Rejected: not Paper's place, so data is lost when a world moves to or from Paper, and it shares a compound with mods.
2. **A NeoForge data attachment**: public API with copy on death. Rejected: same format problem, and it needs a registry entry, which ARCHITECTURE 8.4 avoids.
3. **Paper's `BukkitValues`, with a hook on save and load. Chosen.** Worlds move in both directions, and it is the choice ADR-048 makes for items.

For the contract, one call per key was considered. It would make a read of a large container cheaper, but needs more methods and a second store shape next to the one items use. It can be added if a profile asks for it.

## Decision

### 1. Contract (`bridge-api`)

```java
@AnyThread  byte[] persistentData();
@MainThread void setPersistentData(byte[] nbt);
```

- The bytes are uncompressed binary NBT: type byte 10, an empty name, the compound. That is the form of `PersistentDataContainer#serializeToBytes`. Binary NBT keeps typed arrays, lists and NaN apart, which SNBT did not for items (ADR-048 point 6).
- No data is a zero-length array, in both directions. An empty compound also clears.
- The caller owns the array it gets; the platform keeps no reference to the array it is given.
- Bytes that are not one valid compound, `null` included, throw `IllegalArgumentException` in the setter and change nothing. A save must never fail because of them.
- Both methods are abstract.

### 2. Storage (`versions/*/platform`)

- A Mixin on `Entity` adds one field, a holder that is `null` until the entity has data. The holder has a volatile reference to a compound that is **never changed after it is published**; a write replaces it. That is what makes the read safe from any thread.
- **Save:** `@ModifyReturnValue` on `saveWithoutId`. With data, it puts a copy under `BukkitValues`.
- **Load:** `@Inject` at the tail of `load`. With a compound under `BukkitValues`, it merges a copy into the current data. As on Paper, `/data merge` can therefore add and change entries but not remove them.
- Both touch only the entity they run on, never the bridge, because they also run on world generation threads.
- **Respawn:** a `PlayerEvent.Clone` listener, registered at mod construction with priority `HIGHEST`, gives the new player **the same holder object**, not a copy. Until `PlayerRespawnEvent` the bridge can still resolve the old player, and a write in that window must not be lost. While plugins run it creates the holder if there is none; otherwise it returns when there is none.
- Dimension change and conversion need no hook of their own.

### 3. Without plugins

The save, load and respawn hooks are **not** behind a "plugins are active" switch. They look at the data: a `null` check on save, one key lookup on load. This is a deliberate exception to `if (!hook.active()) return` (ARCHITECTURE 8.3), for two reasons:

- plugins are disabled at `ServerStoppingEvent`, before the last save, so a switch would lose data at every stop;
- one start without plugins, for example to find a fault, would erase the plugin data of every entity it saves.

An entity without `BukkitValues`, which is every entity of a world that never had plugins, loads and saves exactly as on official NeoForge. Where the key exists, Eris keeps it and official NeoForge drops it. That is a difference in saved data, not in game behaviour, and the owner confirmed it.

### 4. Which entity answers

| Entity | Result |
|---|---|
| alive | its data |
| dead or removed, game object still exists | still readable and writable, as on Paper (`McEntity#handle()`, not `live()`). A write after the last save is lost, as on Paper |
| game object collected | reads empty, writes do nothing. Paper keeps the data as long as the plugin keeps the `Entity` |
| unloaded and loaded again | the data of the loaded entity. An old Paper object shows its old data |
| not in the world yet (spawn event, `World#spawn` consumer) | works on the object and is saved once it is added. A refused spawn drops it |
| changed dimension | the data came along; writes go to the new entity |
| converted (zombie to drowned) | the new entity starts empty |
| player after death or the End | kept |
| player in the quit event | readable, and a write is saved |

### 5. Threads (ADR-009)

- Reads work on any thread and may be one tick old.
- Writes from another thread are unguarded on Paper, so the binding queues them with one warning (`AsyncGuard.run`). It must queue the **whole operation**: read, change, write. Queuing finished bytes would let two async `set` calls erase each other, or erase a write of the server thread.
- `toPrimitive` of the plugin's data type runs at once on the calling thread, so its exceptions reach the caller.
- This covers `set`, `remove`, `readFromBytes` and the target of `copyTo`. A container that belongs to no entity runs inline.
- `MainQueue` is drained once per tick. No tick follows a stop, so `PaperBinding#close` drains it before the plugins are disabled and again after the wait for async tasks, before the last save. A write from a task that outlives that wait is lost, where Paper applies it at once. A thread also does not see its own queued write until the next tick.
- `setPersistentData` off the server thread throws `Asynchronous entity persistent data!`.

### 6. Reuse from `feature/item-meta`

`ErisPersistentDataContainer`, `ErisDataContainerView` and `NbtBytes` work over a two-method store and compile on `main` unchanged. They use `Snbt` in code only for `equals` and `hashCode`. `main`'s `Snbt` prints typed arrays as object identities, so equality would be silently wrong.

The binding was built on top of the merged ADR-048 work, so it reuses the three files and its `Snbt`, whose printer sorts keys and prints typed arrays by content: `equals` and `hashCode` compare the structure.

## Consequences

- One reference per entity, one `null` check per entity save and one map lookup per entity load. Nothing per tick.
- A read costs the size of the entity's data. An entity without data costs nothing.
- `/data get entity` shows `BukkitValues`, and a mod that stores an entity as NBT (mob nets, spawners) carries it, both as on Paper.
- Plugins may nest at most 128 compounds and lists in a container, the container included, for entities and items. `set` and `copyTo` throw `IllegalArgumentException` and `readFromBytes` throws `IOException`. The game reads at most 512 levels from the root of a chunk or player file, and Paper has no limit of its own. Data already stored deeper is still read.
- A string longer than 65535 bytes in modified UTF-8 is refused by `set` with `IllegalArgumentException`. Paper accepts it and saves an empty string.
- A mod entity that overrides `saveWithoutId` or `load` without calling `super` does not keep the data.
- Test pack scan (76 jars with their nested jars): every mod override of the two methods calls `super`. Balm injects at the head of `load` without cancelling. Cupboard cancels `load` only after it has already failed, so such an entity does not get its data back.
- Allocation of the save hook without data, measured with a marker entity: 1080 B per save with and without the Mixin.
- Known gap, designed in ADR-052: GriefPrevention sets its mark on an animal in `EntityTargetEvent` (reason `TEMPT`), which Eris does not fire yet. The plugin stays enabled, but it cannot tell that a player lured the animal, so its answer for such an animal can differ from Paper.
- Plugin data of a Paper world survives the move to Eris. Paper's other keys (`Paper.Origin`, `Bukkit.persist` and the like) are still dropped.

## Tracks

They can run in parallel once this contract is in. Both rows of `EntityDataProtectionDifferentialTest` go green only with P1 and B1. When they do, the open-gaps line of `PLUGIN-ROADMAP.md`, `PROGRESS.md` and the README table are updated.

| Track | Owner | Work | Tests |
|---|---|---|---|
| **P1** platform | `neoforge-platform-engineer` | The `Entity` Mixin with a duck interface, the holder, the `Clone` listener, `McEntity#persistentData` and `#setPersistentData` over `handle()`. Static scan of the test pack for Mixins on the two methods | GameTests, below |
| **B1** paper | `paper-plugin-engineer` | The three files, a store over the bridge, whole-operation queuing, `ErisEntity#getPersistentDataContainer` (players included), the fakes | Unit tests, below |
| **S1** system | `stability-perf-engineer` | The restart and no-plugin runs | System tests, below |

**GameTests** (new class in the `items` area)

- Round trip through save and load for every tag type, typed arrays and nested containers included; a tag written in Paper's form is read.
- Without data: no key in the saved tag and no allocation by the save hook.
- Load merges; a `BukkitValues` that is not a compound is ignored; changing the saved or the loaded tag afterwards does not change the entity.
- Dimension change keeps the data, conversion does not, death and the End return keep it, and a write to the old player between `Clone` and `PlayerRespawnEvent` is kept.
- A removed entity, an entity not added yet, a mod entity.
- Bad bytes throw and change nothing; a write off the server thread throws; a read off it works.
- `MixinAudit.isApplied`.

**Unit tests** (fake bridge)

- Every `PersistentDataType` including lists; `copyTo`, `readFromBytes`, equality with arrays and in another key order.
- Two async `set` calls with different keys both survive, and so does a server-thread write between them.
- An exception from `toPrimitive` reaches an async caller.
- The container through `CraftEntity` and `CraftPlayer`.

**System tests**

- `EntityDataProtectionDifferentialTest`, both rows.
- A fixture plugin compared with Paper: write in a spawn event, in the death event, in the quit event and in `onDisable`; restart; read again.
- The same world started once without plugins and then with them keeps the data (decision 3).
- `ParityTest`, `MixinAuditTest` and the test pack, because the Mixin is on `Entity`.
