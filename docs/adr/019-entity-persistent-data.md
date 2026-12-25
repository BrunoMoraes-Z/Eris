# ADR-019: Persistent data of entities

- Status: accepted. The platform half (track P1) and the binding (B1) are implemented; of the system tests (S1), `EntityDataProtectionDifferentialTest` and `EntityDataRestartDifferentialTest` pass; the run that starts the same world once without plugins is not written. The owner confirmed decision 3 (data kept on a server without plugins)
- Date: 2026-12-24
- Relates to: ADR-009 (threads), ADR-012 (facade), ADR-039 (`primedBy` answers for removed entities), ADR-048 (persistent data of items, proposed on `feature/item-meta`)
- Evidence: **[Paper]** read with `javap` on Paper 1.21.1 build 133. **[NeoForge]** read in the 21.1.268 sources. Behaviour is described, not copied (ADR-011)

## Context

GriefPrevention 16.18.5 calls `Entity#getPersistentDataContainer()` in its damage handler for hoglins, polar bears and pandas. The binding throws, ten failures disable the plugin, and every claim is left unprotected (`EntityDataProtectionDifferentialTest`).

This number was reserved for the storage format of plugin data in world data. This ADR settles it for entities. Chunks, worlds and the read-only view of an `OfflinePlayer` are out of scope; block entities came with Amendment A.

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

## Amendment A: block entities (2026-12-25, ruling of `eris-architect`)

Status: contract in `bridge-api`, platform (P2) and binding (B2) implemented; the system tests (S2) pass, except the test pack, which is not run.

EssentialsX 2.21.0 stores the owner of its signs with `Sign#getPersistentDataContainer().set(...)` and `Sign#update()` (`ModernSignDataProvider`). The binding throws. This amendment brings block entities into scope. Chunks, worlds and the `OfflinePlayer` view stay out.

### Facts

**[Paper]** (`javap`, 1.21.1 build 133)

- Every `BlockEntity` owns a container. `saveWithoutMetadata` and `saveCustomOnly` write it as the root compound `PublicBukkitValues` (not `BukkitValues`), only when it is not empty. Every other save method goes through these two.
- `BlockEntity#loadAdditional` **clears** the container, then reads the key if it is a compound. An entity's load merges; a block entity's load replaces.
- `sanitizeSentNbt` removes the key from what clients get, in `ClientboundBlockEntityDataPacket#create` and in `BlockEntityInfo#create` of the chunk packet.
- A block state owns a detached copy of the block entity. `getPersistentDataContainer` answers the copy's container. `update` writes the whole copy, so the container replaces the one in the world, last writer wins, but only onto a block entity of the same class. `copy()` has a container of its own.
- `getState(false)` works on the block entity itself: a write to its container is live, without `update`.
- Replacing the block with another one removes the block entity and its data. The dropped item does not carry it. `saveToItem` (creative pick with NBT) does.

**[NeoForge]** (21.1.268 sources)

- An unknown root key is ignored on load and gone after the next save.
- `saveWithoutMetadata`, `saveCustomOnly`, `loadWithComponents` and `loadCustomOnly` are `final`. Chunk saves, structure templates, `/clone`, `/data`, falling blocks, `CustomData#loadInto` and NeoForge's `BlockSnapshot` all use them. A mod's block entity cannot bypass them by overriding `saveAdditional` or `loadAdditional` without `super`.
- A block entity still packed in its chunk is saved from its raw tag, so the key survives there already.
- `getUpdateTag` of signs, skulls and others is `saveCustomOnly`: without a filter, plugin data would reach clients.

**Test pack** (112 jars with nested ones, 55 214 classes, static scan by names in Mixin classes): none injects into the four methods or into `ClientboundBlockEntityDataPacket#create`. Supplementaries has a callback in `BlockEntityInfo#create` that queues a capability sync and leaves the tag alone, and it lets pistons carry a block entity as NBT, so the data moves with the block. No class uses the key.

### Decision

1. **Contract** (`WorldBridge`): `blockPersistentData` (any thread) and `setBlockPersistentData` (main thread), in the byte form of decision 1. The defaults throw and go once the platform implements them.
2. **Storage: Paper's `PublicBukkitValues`**, so worlds move in both directions. A Mixin on `BlockEntity` adds one volatile reference to a compound that is never changed after it is published; it is `null` without data.
   - Save: `@ModifyReturnValue` on `saveWithoutMetadata` and `saveCustomOnly` puts a copy.
   - Load: `@Inject` at `TAIL` of `loadWithComponents` and `loadCustomOnly` **replaces** the data; without a compound under the key it becomes `null`. The final methods are hooked, not `loadAdditional`, for the reason above.
   - Every block entity is covered, a mod's included, also where the binding has no typed state.
3. **Clients never see it.** The key is removed from the tag in the two packet factories, when the block entity has data.
4. **Always on, as in decision 3 of this ADR.** The save, load and packet hooks look at the data and never ask whether plugins run: the last save comes after the plugins are disabled, and one start without plugins must not erase anything. Without data the cost is a `null` check per save and per packet and one map lookup per load, and the saved and sent tags are those of official NeoForge. Only the bridge methods need a running plugin. The owner confirmed decision 3 for entities, and its extension to block entities on 2026-12-25.
5. **A write marks the chunk unsaved** (`Level#blockEntityChanged`) and nothing else. Paper calls `setChanged()`, which updates comparators and runs a mod's override; the data concerns neither. Equal data is not written.
6. **Binding: snapshot and live states.**

   | State | Container |
   |---|---|
   | `getState()`, `getState(true)` | a detached copy taken when the state is made, so it is readable after the block broke; `update` writes all of it, as Paper |
   | `getState(false)` | live: each call reads and writes the block entity; `update` writes no container |
   | `copy()` | a detached copy of the current content |
   | made where the position had no block entity (for example the state of a drop event) | empty; `update` writes it only if a plugin changed it |

   `update` writes only if it returned `true` and the state's type still has the block entity kind it was made with (sign, hanging sign, chest, trapped chest, hopper). Waxed signs keep their text but take the data. A live write is dropped once the block is of another type.
7. **Scope of the binding:** the typed states that exist: `Sign` (hanging signs included), `Chest`, `Hopper`. The other states are no `TileState` in Eris; their data is kept but cannot be read by a plugin yet.

### Rejected

- Storing the data in a NeoForge attachment or `NeoForgeData`: see options 1 and 2 above.
- Writing in `update` only what a plugin changed: safer against a stale state, but `update(true)` on a block that was broken and put back would lose the data, which Paper restores.
- A `getState(false)` that answers a snapshot, as today: the usual `getState(false)` write without `update` would be lost silently.

### Consequences

- As on Paper: `/data`, `/clone`, structure templates and mods that carry a block entity as NBT take the data along; `/setblock` with NBT and `/data` can replace it; a creative pick copies it into the item.
- Official NeoForge drops the data of every block entity in a chunk it loads and saves, also when nothing in the chunk was changed; a chunk it never loads keeps it. Eris without plugins keeps it.
- A world from Paper logs `Missing data pack paper` on Eris, as on official NeoForge.
- EssentialsX 2.21.0 writes `essentials:sign-owner` on a trade sign when the sign is used, not when it is made, on Paper too.
- The state of `BlockDropItemEvent` has no container data; Paper's has.
- A live state whose block was broken and replaced by one of the same type writes to the new block. Paper writes to the removed one.
- `Inventory#getHolder(false)` of a sign, chest or hopper answers a live state too, as on Paper, so a write through it is not lost.
- A snapshot holds the bytes read when it was made and parses them only when a plugin uses the container; an untouched state writes them back as they were.
- A state that read no block entity writes only a container a plugin put something into, never an empty one.
- `copy()` of a sign state reads the sign's lines from the world again (older than this amendment); its container is independent.
- A mod that sends a saved block entity in a payload of its own, or inside another block entity's update tag (a block carried by a piston with Supplementaries), sends the data too. So does a Create contraption, which sends the raw `getUpdateTag` of each block entity it carries (`Contraption#addBlock`, Create 6.0.10). Paper's filter has the same limit.
- A mod that drops a block with `saveToItem` puts the data into the dropped item, and it goes where the item goes. This is `saveCustomOnly` as the game uses it for a creative pick.
- The save and load hooks are applied before the injectors of mods (`order = 100`), so a mod that sets the return value at `RETURN` keeps the data in the tag (probe `OrderProbeBlockSaveMixin`). No `allow` is set: a mod that overwrites a save method with several returns starts as on official NeoForge.
- Still open: a mod that cancels at `HEAD` of one of the four methods skips the hook. A cancelled save writes no data, and a cancelled load leaves the block entity with what it had.

### Tracks

P2 and B2 can be written in parallel. **B2 merges after P2**: `getState` of a sign, chest or hopper calls the contract, whose default throws.

**P2 platform** (`neoforge-platform-engineer`)

- `BlockEntityPluginData` and a carrier interface next to `EntityPluginData`. The byte form, its parser and its quota move into one package-private helper used by both; `EntityPluginData` keeps its behaviour and its tests.
- `BlockEntityPluginDataMixin` (the four methods) and two packet Mixins: `@ModifyExpressionValue` on the `BiFunction#apply` call of `ClientboundBlockEntityDataPacket#create(BlockEntity, BiFunction)` and on the `getUpdateTag` call of `ClientboundLevelChunkPacketData$BlockEntityInfo#create`. `require = 1`, explicit priority, no bridge access: worldgen threads run them.
- `McWorld`: the read uses the `read(...)` path of `blockLoot`, with its answer to a racy miss. The setter parses first, then `Level#getBlockEntity`, compares, publishes, `blockEntityChanged`. Remove the two defaults and implement the methods in the binding's `FakeWorlds`.
- GameTests: every tag type through save and load, for a sign, a chest and a mod's block entity, one whose `saveAdditional` skips `super` included; a tag in Paper's form is read; without data the saved, update and chunk packet tags equal the official ones; load without the key, or with a key that is no compound, clears; changing a saved or loaded tag afterwards changes nothing; both packets of a sign with data lack the key while the save has it; a real chunk serialise and deserialise round trip, and a save with no plugin runtime open; a write marks a clean chunk unsaved, an equal one does not, and no comparator updates; sign edit, waxing and rotation keep the data; replacing the block drops it; a cancelled place or break (`BlockSnapshot`) and `/clone` keep it; bad bytes throw and change nothing; write off the server thread throws, read off it works; `MixinAudit.isApplied` for all three.

**B2 paper** (`paper-plugin-engineer`, facade included)

- A `StateData` holder (as `StateLoot`) in `ErisSign`, `ErisChest`, `ErisHopper`, reached through an overridable method of `ErisBlockState` that `CraftSign`, `CraftChest` and `CraftHopper` delegate, as `changedLoot` does. `ErisBlockState#update` writes it after the loot. `copy()` passes it on.
- `getPersistentDataContainer` and `isSnapshot`. The live mode goes through `Block#getState(false)` and `Chunk#getTileEntities(false)`; its store follows `EntityDataStore` (whole-operation queue off the server thread). The snapshot store runs the same `check`, so a value NBT cannot hold fails in `set`, not in `update`.
- Unit tests, each with and without the facade: the EssentialsX sequence; a snapshot write is invisible until `update`; two states, last writer wins; the container after the block broke; `update(true)` onto air restores the data; `update` onto another type or after `setType` to another kind writes nothing; `update(false)` that answers `false` writes nothing; waxed sign; `copy()` is independent; live read and write without `update`; two async live writes both survive; depth and string limits.

**S2 system** (`stability-perf-engineer`)

- Differential with Paper: a fixture plugin writes on a sign (`SignChangeEvent` plus `update`, and `getState(false)`), a chest and a hopper; edit the sign, unload and reload the chunk, restart, read, break, replace, read.
- The same world: Eris with plugins, Eris without plugins (load, change and save the chunk), Eris with plugins: the data is there. A world saved by Paper read by Eris, and the other way round.
- EssentialsX sign creation and use without an error. `ParityTest`, `ClientJoinTest`, `MixinAuditTest` and the test pack, because the Mixin is on `BlockEntity`.
