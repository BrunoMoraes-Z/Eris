# ADR-022: Blocks, block events and player state (M3 block half)

- Status: accepted (implemented in M3 and M4; amended in M4 slice 2: `breakNaturally`, `blockEntities`, tile-entity states)
- Date: 2026-12-20
- Relates to: ADR-008 (hybrid events), ADR-009 (threading), ADR-012 (CraftBukkit facade), ADR-015 (modded content), ADR-016 (fake players), ADR-020 (items), roadmap M3 and N2

## Context

EssentialsX's safe-teleport path (`/home`, `/spawn`, `/tp*`, `/back`) reads blocks (`World#getBlockAt`, `Block#getType`, `Material#isSolid`, `World#getHighestBlockYAt`), and its commands call a long list of `Player` and `World` members (call-site report, roadmap M3). GriefPrevention and WorldGuard need cancellable block break and place events. Mods add blocks and block entities, so a plugin write must never orphan or corrupt a block entity.

Facts verified with `javap` on the Paper 1.21.1 build 133 server jar:

1. `CraftBlock.setTypeAndData(LevelAccessor, BlockPos, old, new, applyPhysics)`: when the old state has a block entity and the new block differs, a `Level` gets `removeBlockEntity(pos)` first; then `setBlock(pos, new, 3)` with physics, or `setBlock(pos, new, 1042)` followed by `sendBlockUpdated(pos, old, new, 3)` without.
2. `CraftBlockType.isSolid` is `defaultBlockState().blocksMotion()`, `isAir` is `defaultBlockState().isAir()`, `isOccluding` is `isRedstoneConductor`. `Material#isSolid`, `isAir`, `isOccluding` and `isBlock` go through `asBlockType()`.
3. `RegionAccessor#getHighestBlockYAt(x, z)` is `getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING)`; the value is `LevelChunk#getHeight(type, x, z)` of the chunk loaded synchronously.
4. `createExplosion(x, y, z, power)` is `createExplosion(x, y, z, power, false, true)`; block breaking false selects `Level.ExplosionInteraction.NONE`.

## Decision

### 1. Contract (`bridge-api`, version-neutral, no `net.minecraft`)

| Type | Role |
|---|---|
| `BlockBridge` (`GameBridge.blocks()`) | `type(key)` returns `BlockTypeInfo`; `parseState(text)` canonicalises a state with the game's own parser; `hooks()` |
| `BlockTypeInfo` (record) | Immutable per-key facts: default state string, properties and their values, `air`, `solid`, `occluding`, `hasBlockEntity`, hardness, blast resistance, translation key, item key |
| `BlockHooks` | `breakBlock` (`BlockBreak`: player, position, state, exp, dropItems, cancellable) and `placeBlock` (`BlockPlace`: placed and replaced state, cancellable) |
| `WorldBridge` additions | `seaLevel`, `logicalHeight`, `blockState`, `hasBlockEntity`, `setBlockState(x, y, z, state, physics)`, `highestBlockY`, `isChunkGenerated`, `border()` (`WorldBorderBridge`), rain and thunder times, `spawnEntity`, `strikeLightning`, `explode`, `breakNaturally(x, y, z, tool, triggerEffect, dropExperience)` (`@MainThread`, M4 slice 2) |
| `ChunkBridge` addition | `blockEntities()`: positions of a loaded chunk's block entities (`@AnyThread`, M4 slice 2) |
| `LivingEntityBridge`, `EntityBridge` additions | fire, freeze, fall distance, eye height, sneaking, eject; effects (`EffectInfo`), equipment (`EquipmentSlotKind`), drop chances, air, `damage` |
| `PlayerBridge` additions | title, sound, tab list, walk and fly speed, exp, level, exhaustion, `canSee`, address, locale, `chat`, `updateCommands`, statistics, client time and weather, compass, respawn point, workstation menus |

A block state is a string in the command form (`minecraft:oak_log[axis=y]`), the same technique as ADR-020's SNBT: it is lossless for mods (the game's own parser and printer), needs no per-property schema in the contract and is what `BlockData#getAsString` prints. Facts that never change (`solid`, `air`, property lists) travel once per key in `BlockTypeInfo`, so `Material#isSolid` is a map read and never a world read.

### 2. Threading

`blockState`, `hasBlockEntity`, `highestBlockY` and `ChunkBridge#blockEntities` are `@AnyThread` with Paper's semantics (build 133, checked with `javap`; the architect rejected the first draft, which failed fast off the server thread). On the server thread they load the chunk. Off it:
- a chunk that is loaded and fully published is read racily without blocking, through the holder in `ChunkMap#getVisibleChunkIfPresent` and a polled `getFullChunkFuture` (`ServerChunkCache#getChunkNow` answers null off the server thread, so it is not used); a `RuntimeException` from a torn palette read is retried once;
- otherwise (an unloaded chunk, or a second tear) the read hops to the server thread through `AsyncReads`: a queue drained at most eight entries per tick, at most 64 callers queued at once, and no time limit (Amendment F): the caller waits as on Paper and is released only when the server will serve no more reads;
- one WARN per plugin call site (first non-Eris, non-Bukkit stack frame) names the read.
`blockEntities` differs in one respect: the block entity map is a plain `HashMap` that a resize can tear silently, so off the server thread it always takes the hop and never the racy copy. Writes stay main-thread and fail fast with Paper's `Asynchronous block change!`. `LivingEntityBridge.equipment` stays `@MainThread` on purpose (it encodes data components with registry-aware codecs). `BlockTypeInfo` and `parseState` are `@AnyThread` (frozen registry). Evidence: `anAsyncScanNeitherDeadlocksNorStarvesTheTick` (2000 racy reads plus three unloaded chunks from another thread while the server ticks).

### 3. Block events

- `BlockBreak` comes from NeoForge `BlockEvent.BreakEvent`; `BlockPlace` from `BlockEvent.EntityPlaceEvent`. Each NeoForge listener is installed only while a plugin listens (`ActivatingHookPoint`, as ADR-020) and runs at `LOW` priority, after mods.
- Only real players fire them. Fake players (NeoForge `FakePlayer`) and non-player entities are skipped: ADR-016's safe default until the policy API of M4 exists.
- Cancel is the NeoForge cancel: `BreakEvent` cancel leaves block, block entity and tool alone and the game resends the block; `EntityPlaceEvent` cancel makes the game restore the block snapshots it captured (block and block entity), and the platform resends the item count and the block.

### 4. Zero-cost rule

No Mixin is needed. Without a plugin listening, no NeoForge listener is installed, the hooks cost one volatile read, and `blockState`/`setBlockState` are only reached by plugin calls.

## Consequences

- Plugins read and write blocks of every mod through strings; `Material` stays the vanilla enum (ADR-020), a modded block is the placeholder material with its key on the `BlockData`.
- `BlockState` snapshots hold the state string only: tile-entity-specific state classes (`Sign`, `Chest` inventory views, ...) arrive with the plugins that need them.
- `Player#hidePlayer` hides through packets once; the game's entity tracker is not blocked from re-adding the entity (a known difference, platform notes).
- Known differences from Paper are listed in "Implementation notes" when the implementation lands.

## Implementation notes

Verified against Paper 1.21.1 build 133 (differentials `BlocksDifferentialTest` and `EssentialsDifferentialTest`).

- **Platform.** `McBlocks` (facts, parsing, hooks), `ErisBlockHooks` (NeoForge `BlockEvent.BreakEvent`, `EntityPlaceEvent` and `BlockDropsEvent`, each installed only while a plugin listens), `McBorder`, `ClientStates` (per-player time, weather and tab list name, corrected from a per-tick listener installed on first use), the new members of `McWorld`, `McEntity`, `McLivingEntity` and `McPlayer`, and `McMenus#workstation`. No Mixin was needed, so there is no new `MixinAudit` entry. One access transformer line widens `Mob#getEquipmentDropChance`.
- **Break and place.** NeoForge 21.1.268 has no experience on `BreakEvent`: the hook computes it with `getExpDrop` and a changed value or `dropItems(false)` is applied in the `BlockDropsEvent` of the same break. `EntityPlaceEvent` is fired by `CommonHooks.onPlaceItemIntoWorld` after the placement and the game itself reverts a cancel (every captured snapshot, block entity included, and the stack size); the hook adds the placed-against position (found among the six neighbours by state), the item and the hand.
- **Block data.** `getAsString(true)`, `merge` and `matches` follow Paper's "explicitly set" rule: data made by `createBlockData(String)` remembers the properties of the text, data made from a bare type or `Material` has none, data read from a world block has none recorded (all properties count). `merge` takes only a data parsed from a text (otherwise `IllegalArgumentException`) and its result has none recorded. `Material#createBlockData` on an item that is not a block answers a `NullPointerException`, as Paper.
- **Equipment.** A player's equipment is its inventory in Paper (`CraftInventoryPlayer implements EntityEquipment`): an empty slot reads `null`, the drop chance is 1 and cannot be set. A mob's equipment returns a stack (air when empty).
- **Block-entity guard, vanilla only; `Clearable` for mods.** Paper removes the old block entity before `setBlock` when the block changes. Eris does that only for `minecraft:` blocks (the same split as ADR-020 for items): a mod's block runs its own `onRemove` (network detach, multiblock notify) with its block entity in place and the game removes the entity right after. Before the write, a mod's block entity that is `Clearable` is emptied (as `/setblock` does), so a replace does not spill it; a mod container that drops its contents in `onRemove` still drops them (known difference from Paper, whose guard removes the entity first). Evidence: `BlockBridgeGameTests.aModdedBlockEntityKeepsItsCleanupWhenAPluginReplacesIt` with a test-only mod block (`TestModBlocks`) whose cleanup reads its block entity.
- **Break outcome.** A plugin's experience and `dropItems` are applied in the `BlockDropsEvent` of the same break only (same position, same tick); an experience value is always applied so `getExpToDrop()` is what drops (ore experience is random in NeoForge); creative breaks report 0 and fire no drops event.
- **Hide and show.** The hidden set lives in `Visibility`; `ChunkMapTrackedEntityMixin` (HEAD of `ChunkMap$TrackedEntity#updatePlayer`, priority 1, `MixinAudit`ed, a single volatile read and return while nobody is hidden) skips pairing for a hidden viewer, so the target stays unpaired when the viewer leaves range and returns, and when the target logs out and in (a join listener removes the tab entry the game just sent). `hidePlayer` sends the player-info removal and unpairs through the tracker entry (`removePlayer`, access transformers on `ChunkMap#entityMap` and `ChunkMap$TrackedEntity#removePlayer/updatePlayer`), `showPlayer` sends the info again and pairs that viewer only. NeoForge's `StopTracking` and `StartTracking` fire from the game's own unpairing and pairing, as when Paper's `hideEntity` removes the viewer from the tracker. A viewer's hidden set ends when the viewer leaves. `ChunkMap#removeEntity` was rejected because it unpairs a player target from every tracked entity and fires the chunk watch events of mods. ATM10 check (468 mods): mixins on `TrackedEntity` exist in Ars Nouveau (`TrackedEntityMixin`, uses `updatePlayer`) and SecurityCraft (`TrackedEntityMixin`, `updatePlayer`); Balm has accessors for `ChunkMap` and `TrackedEntity`; no other jar touches them. Both `updatePlayer` mixins apply together with ours (Mixin merges injectors); the pack run is not repeated here.
- **Place cancel.** `CommonHooks.onPlaceItemIntoWorld` restores every captured snapshot (a door's two halves, block entities) and the stack (the count is; the components of the stack are not, see Amendment I): `aCancelledPlaceRestoresEveryCapturedSnapshot`. What leaks on cancel: the placement sound and the `placed_block` advancement trigger already ran inside `BlockItem.place`, and bucket placement does not go through this path at all (`CommonHooks` skips snapshot capture for buckets), so a bucket fires no `BlockPlaceEvent`.
- **Against and hand.** NeoForge's `EntityPlaceEvent` carries the placed-against state, not its position or the hit face, and no hand: the position is found among the six neighbours by state (the first match wins when two neighbours share a state) and the hand is the main hand when it holds the matching block item, else the off hand. A real hit face needs a Mixin on `Item#useOn`; recorded as a follow-up. **Amended by ADR-039 section 8:** for a real player's use of an item the hand and the item come from the placement's `UseOnContext`, because the comparison is wrong when the placed block is not the item's own block (wall torches, signs, banners, skulls, powder snow). The comparison remains only for a place event that a mod posts on its own.
- **Explosions.** Paper's `Level.ExplosionInteraction.STANDARD` does not exist in vanilla; Eris maps "break blocks" to `TNT` (destroys, with decay only if the `tntExplosionDropDecay` rule is on) and "no block interaction" to `NONE`.

Known differences from Paper (all documented in the classes):

- Block writes off the server thread fail with `Asynchronous block change!`. Reads off the server thread follow Paper (see Threading); a read of an unloaded chunk off the thread waits as long as the server thread takes, as on Paper (Amendment F).
- `BlockPlaceEvent` fires after the game placed the block and a cancel restores it (Paper fires before). `BlockMultiPlaceEvent` fires for a placement of several positions (Amendment I). No `BlockDamageEvent`, `BlockBreakEvent` for non-player breakers, or fake-player events (ADR-016 default).
- `Sign` and `Chest` states exist (M4); `CreatureSpawner` and the other tile-entity states throw a clear error. `BlockData` sub-interfaces are default methods over the state string (`BlockDataTraits`), combined per block into a hidden class (`BlockDataClasses`): vanilla blocks as `block-data.tsv` (extracted from the Paper jar) lists them, mod blocks only the general ones whose property values match Bukkit's, plus the two sign types by name. Every sub-interface a vanilla block has in Paper is typed; a unit test replays the answers recorded from Paper for each accessor.
- `EntityEquipment` of a mob returns copies, not live mirrors; `Player#setSleepingIgnored` is recorded but the game's sleep percentage ignores it; `hidePlayer` hides through one packet pair and the entity can reappear when it leaves and re-enters view range; `getPlayerTime` of a relative time follows the game time from the moment of the call, not the world's later jumps; `World#spawn(Location, Class)` accepts only `Entity`/`LivingEntity` (the entity sub-interfaces `Animals`, `Monster`, `Creature` and `Mob` exist for entities from the world, not yet for `spawn`); `LightningStrike` flash counts are fixed.
- `Block#getBiome`, `getDrops`, ray tracing and `Block` power queries are not implemented (clear error). `breakNaturally` is (M4 slice 2) and returns removed-and-dropped as Paper does; `Chunk#getTileEntities` of an unloaded chunk answers empty where Paper loads the chunk.

## Follow-ups

- Split `PlayerBridge` (about 90 members now) into presentation, statistics and connection sub-interfaces; not done here to keep the contract diff reviewable.
- A real hit face and hand for `BlockPlace` (Mixin on the use-on path).
- `BlockDamageEvent`, fake-player and machine events (ADR-016 policy API, M4).

## Amendment C: WorldGuard slice contract additions (2026-12-20, accepted by `eris-architect`)

Facts verified with `javap` on Paper 1.21.1 build 133 (`paper-1.21.1.jar`):

- `CraftServer#getSpawnRadius` returns `DedicatedServer#getSpawnProtectionRadius`, the `spawn-protection` property. `setSpawnRadius` only does `configuration.set("settings.spawn-radius", n)` and `saveConfig()` (bukkit.yml); it never touches the game value.
- `LivingEntity#isGliding`/`setGliding` are `getSharedFlag(7)`/`setSharedFlag(7, b)`; `isSwimming`/`setSwimming` are `LivingEntity#isSwimming`/`setSwimming` (both on `LivingEntity` in the Bukkit API, not `Entity`). None is guarded by `catchOp`.
- `CraftPlayer#playEffect(Location, Effect, int)` sends one `ClientboundLevelEventPacket(effect.getId(), CraftLocation.toBlockPosition(loc), data, false)` to this player only: no world check, no distance check, nothing if the connection is null. `Effect#getId` is the vanilla level event id. The generic overload checks `Effect#getData`/`isApplicable` and converts through `CraftEffect#getDataValue`.
- `CraftWorld#playEffect(Location, Effect, int data, int radius)` builds the same packet and sends it to every player of the same world with `player.getLocation().distanceSquared(loc) <= radius*radius`; the overloads without a radius use 64.
- `CraftEffect#getDataValue`: `Integer` as is; `Color` is `asRGB`; a record `Material` (not AIR) is `Item.getId(item)`; a `BlockFace` is `Direction#get3DDataValue` (cartesian only); smoke is a fixed direction table (invalid is `Bad smoke direction!`); a block `Material` or `BlockData` is `Block.getId(state)`; a `Boolean` is 0/1.

Rulings:

1. **P1, changed.** Approved: `ServerInfoBridge#spawnProtectionRadius()` (`@AnyThread int`). The platform reads `MinecraftServer#getSpawnProtectionRadius()` live (dedicated: `spawn-protection`). **Rejected:** `setSpawnProtectionRadius`; Paper's setter changes only bukkit.yml, so the binding writes bukkit.yml `settings.spawn-radius` (one `saveConfig`) and the getter keeps answering the game value. No game mutation, so no threading rule is needed for the setter.
2. **P2, changed.** Approved on `LivingEntityBridge` (not `EntityBridge`, matching the Bukkit API): `isGliding()`, `isSwimming()` (`@AnyThread`, racy snapshot of the synched flags; ADR-009 verification 4) and `setGliding(boolean)`, `setSwimming(boolean)` (`@MainThread`). Off the server thread the binding queues the void setters through `MainQueue` with one WARN (ADR-009 decision 2, class 3); the platform throws `Asynchronous entity state change!`-style `IllegalStateException` on a direct off-thread call. Platform: `isFallFlying` flag 7 via `getSharedFlag(7)`/`setSharedFlag(7, b)`; `isSwimming`/`setSwimming` as the game's own methods. Known difference: the game clears flag 7 on its own tick when the entity is not actually flying.
3. **P3, changed.** `PlayerBridge#playLevelEvent(LocationRecord at, int eventId, int data)` is approved (`@MainThread`, void; off-thread the binding queues it like `playSound`, one WARN). `World#playEffect` is covered by `WorldBridge#playLevelEvent(LocationRecord at, int eventId, int data, int radius)` (`@MainThread`). The binding maps `Effect#getId` to `eventId`, applies the radius default 64, and does the `Effect`/data conversion itself (it is Bukkit-side). Two raw-id reads are added for data conversion: `BlockBridge#stateRawId(String state)` (`Block.getId(parseState)`) and `ItemBridge#itemRawId(String key)` (`Item.getId`), both `@AnyThread`, -1 when unknown; `BlockFace`, `Color`, smoke and `Boolean` need no game call. The platform builds `ClientboundLevelEventPacket(eventId, BlockPos.containing(at), data, false)`; the world variant selects players of the world by `distanceSquared(player position, at) <= radius * radius` and skips players with no connection. Vanilla `Level#levelEvent` is not used: its radius is fixed and it excludes a player.

This amendment is the whole record; no separate ADR is needed (same families as ADR-022's player and entity state tables).

> Amendment C update (ADR-032): `setSpawnRadius` now writes `[bukkit] spawn-radius` in `eris.toml` instead of `bukkit.yml`; the getter is unchanged.

## Amendment D: live `allow-nether` and idle timeout (ServerInfoBridge)

Facts verified with `javap` on Paper 1.21.1 build 133: `CraftServer#getAllowNether` returns `getProperties().allowNether`; `getIdleTimeout` returns `DedicatedServer#getPlayerIdleTimeout`; `setIdleTimeout(int)` calls `DedicatedServer#setPlayerIdleTimeout` only, with no `server.properties` write and no config save.

Ruling (ADR-009 threading):

1. Approved: `ServerInfoBridge#allowNether()` (`@AnyThread boolean`) and `playerIdleTimeout()` (`@AnyThread int`, minutes, 0 = none). Racy snapshot reads of plain fields, like the other server properties. The platform reads `MinecraftServer#isNetherEnabled()` and `getPlayerIdleTimeout()` live.
2. Approved: `ServerInfoBridge#setPlayerIdleTimeout(int)` (`@MainThread`), in memory only. This matches Paper and is the opposite of `setSpawnRadius` (Amendment C), because Paper's idle setter mutates the game value. It is never persisted, so a restart restores `player-idle-timeout`. The binding must call it on the main thread (queue it off-thread with one WARN, as for other mutations).
3. No `setAllowNether`: Paper has none.

## Amendment E: chunk capture, stored biome and pending loot (2026-12-22, ruling of `eris-architect`)

GriefPrevention 16.18.5 needs `Chunk#getChunkSnapshot`: after a claim is made, `AutoExtendClaimTask` copies the claim's loaded chunks on the server thread and scans the copies in an async task.

### Facts

Read with `javap` on Paper 1.21.1 build 133 and the GriefPrevention jar, and in the NeoForge 21.1.268 sources:

1. `CraftChunk#getChunkSnapshot` has no thread guard. It takes `getHandle(ChunkStatus.FULL)`, which loads **and generates** the chunk. It copies the block palettes of the sections that are not all air, and the biome palettes, height map (`MOTION_BLOCKING`) and light when asked. The three-argument overload passes `includeLight = true`; its third argument is the biome *temperature*, which only makes it copy the biomes.
2. `getCaptureFullTime` is `World#getFullTime`, which is `WorldBridge#dayTimeTotal()`. `WorldBridge#fullTime()` is the world age, a different number.
3. `contains(...)` is `PalettedContainer#maybeHas`: it answers from the palette, which keeps replaced entries, and `GlobalPalette#maybeHas` is always `true`.
4. `getRawBiomeTemperature` calls `Biome#getTemperature(BlockPos)` at the world position (`chunkX << 4 | x`, y, `chunkZ << 4 | z`). The method is private in the game and caches per thread.
5. `Biome` is an enum in the 1.21.1 API. A biome with no constant is `Biome.CUSTOM`.
6. `World#getBiome` reads the stored cell (`getNoiseBiome(x >> 2, y >> 2, z >> 2)`) and never loads a chunk: without one it asks the generator (`getUncachedNoiseBiome`). `getComputedBiome` is the blended one.
7. `DataLayer#getData()` allocates into the live layer when the layer is uniform. `DataLayer#copy()` does not.
8. `AutoExtendClaimTask.scheduleAsync` calls `getTileEntities()` and tests `state instanceof Lootable && getLootTable() == null` **before** `getChunkSnapshot(false, true, false)`. `ErisChest` already is a `Lootable` (through `Chest`), and its generated `getLootTable()` throws. **So with the snapshot alone, a claim with a chest in one of its chunks would still fail.** The scan then reads `getBlockType` and `getBiome` for every cell.
9. On Paper `Lootable` covers chest, trapped chest, barrel, hopper, dispenser, dropper, shulker box, crafter, decorated pot and brushable block; not furnaces or brewing stands. All but the brushable block implement the game's `RandomizableContainer`.

### Ruling 1: the capture

Accepted with changes: `ChunkBridge#capture(boolean heightMap, boolean biomes, boolean light)`, `@AnyThread`, returning `Optional<ChunkCapture>`.

| Point | Decision |
|---|---|
| Shape | An interface, as proposed. `fullTime` is renamed `dayTimeTotal` (fact 2) |
| Loading | Loaded: copied. Saved as fully generated but not loaded: loaded with `generate = false`. Never generated, world unloaded or server stopping: empty, and nothing is generated. The binding turns empty into an `IllegalStateException` that names the chunk; an all-air snapshot would be a wrong answer |
| Threads | The copy is always made on the server thread. Another thread takes the hop of section 2, as `blockEntities` does and for the same reason: a palette copied during a resize can be wrong without failing, and would only show when a cell is read, too late to retry. Off-thread, a missing chunk is loaded through the asynchronous path and copied on completion, so the tick does not block on disk; the wait has no time limit (Amendment F) |
| States | Strings, no palette form. `blockState` and `biome` must return the same `String` instance for the same value and allocate nothing |
| Precision of `contains*` | As Paper (fact 3): `false` is certain, `true` may be stale |
| Data not captured | `IllegalStateException`; the binding uses Paper's messages |

**Strings are fast enough if the binding keeps a map.** Simulated on JDK 21 with plain maps (200,000 interned states, 100 in the chunk), 65,536 cells:

| Binding | Time | Allocation |
|---|---|---|
| Cuts the key out of the state on every read | about 5 to 7 ms | 4 MB |
| Map from state string to `Material` | about 0.7 ms | none |

The palette read itself is not in these numbers. The second form is required, in `Blocks`, so that ADR-029 changes one place. A per-palette form would save one map read per cell and put palette indices in the contract; it can be added later without breaking anything if a map renderer needs it.

**Memory** (24 sections, measured on the platform implementation): 58 to 203 KB per snapshot for blocks, palettes included, on chunks with every section filled (up to 600 states), and a few KB for a flat chunk; the computed worst case, when every section has more than 256 states and the pack needs 20 bits per state, is about 260 KB. Light adds up to 96 KB, and Bukkit's shorter overload always asks for it. A copied palette shares its resize handler with the original, so a snapshot also keeps the live section containers reachable, as on Paper, though not the chunk or the world. The plugin owns the snapshot, so nothing caps how many it keeps; Paper does not either.

**Modded content.** The bridge always gives the real key. The Bukkit enums cannot: a mod's biome is `Biome.CUSTOM`, as Paper answers for a datapack biome, and a mod's block is the placeholder `STRUCTURE_VOID` until ADR-029 (ADR-057 will replace `CUSTOM` with a real constant). GriefPrevention's list of player blocks never contains `STRUCTURE_VOID`: it does not name it, and the 35 tags it adds (`PLANKS`, `LOGS`, ...) come from `ErisMaterialTag`, which drops members without a `Material` constant instead of answering the placeholder. So modded terrain never drags a claim down, and **a claim is not extended to a build made only of modded blocks**. That is a known difference that ADR-029 may change.

### Ruling 2: pending loot

`WorldBridge#blockLoot(x, y, z)`, `@AnyThread`, returns `Optional<BlockLoot>`: empty when the block cannot hold a loot table, present with a `null` table when none is pending, otherwise the key and the seed. It keys on the game's `RandomizableContainer`, so mod containers are covered, and only reads the field: going through the inventory would roll the loot.

The binding reads it once, when the state is made, and only for a block with a block entity (`BlockTypeInfo#hasBlockEntity`):

- `ErisChest` answers `getLootTable`, `hasLootTable` and `getSeed` from it.
- Any other block with a present value gets one generic state that implements `Lootable` and nothing more. `Barrel`, `Hopper` and the other typed states stay out, and so does `TileState`, whose data container would throw.
- `getLootTable` returns a small `LootTable` with a working `getKey`; rolling it and all setters keep the clear error.
- With the CraftBukkit facade the generic state must come from a `CraftFacade` factory and extend `CraftBlockState`, because `CraftBlockStates#getBlockState` casts to it. By reading, that cast already fails for chests and signs, which are created before the facade is asked; the same slice should fix it.

Known difference: a brushable block (suspicious sand or gravel) is not `Lootable`.

### Ruling 3: milestones

- **`World#getBiome` and `Block#getBiome`** fit now: they are a listed gap of EssentialsX and share the biome key. `WorldBridge#biome(x, y, z)` is added with the semantics of fact 6. Off the server thread it must not use `Level#getChunk`, which waits for the server thread: published chunk, else the generator.
- **`ChunkSnapshot`** is covered completely by `ChunkCapture`: every method of the 1.21.1 interface has a source, except the legacy `getData`, which stays unsupported.
- **`getComputedBiome`, `World#getEmptyChunkSnapshot` and the biome registry** stay in M6 (`setBiome` is implemented by [ADR-055](055-world-writes-power-and-facade-text.md)). Each is an addition, not a change of these methods.

### Work and acceptance

The three new methods are `default` and throw only so that this contract compiles before its implementation. **The slice is not done until those defaults are removed.** `capture`, `blockLoot` and the binding work land together (fact 8).

Status: implemented. In the binding, `getBlockType` and `getBiome` of a snapshot allocate nothing (`ChunkSnapshotAllocationTest`); `getBlockData` answers a new object per call, as Paper does, because a `BlockData` is mutable, so only the material and biome maps are kept. With the facade, signs, chests and lootable blocks are `CraftBlockState`s from `CraftFacade` factories (`NmsFacadeTest`). A missing light layer answers as Paper's snapshot does (sky 15 in a dimension with sky light, block 0), which can differ from `WorldBridge#light`, where the live engine reads the layer above.

Correction to the platform row above: it first asked for an access transformer and no Mixin. ModernFix replaces `Biome#getTemperature` with a private `@Overwrite` (default on), so widening the method made a server with mods and no plugins log a static binding warning, and a mod built without `conformVisibility` would fail to apply. An invoker does not change the method's visibility. `ModConflictParityTest` covers it.

"Loaded" on the platform is the game's `getChunkNow` or the set kept from `ChunkEvent.Load` and `Unload`, never the ticket level. For a chunk that has a ticket and is still loading or generating, without waiting for it:

| Caller | Answer |
|---|---|
| `WorldBridge#biome` | the generator's biome |
| `ChunkBridge#capture` | empty if it is not saved as fully generated; a saved full chunk is loaded |
| `ChunkBridge#nativeHandle` | `null` |
| `ChunkBridge#isLoaded`, `WorldBridge#isChunkLoaded` | `false` |

`ChunkEvent.Unload` fires before the save. While the event is dispatched (from a `HIGHEST` to a `LOWEST` listener of Eris), the chunk still counts as loaded, so `capture` and `biome` read it, and a chunk load answers with it instead of reading the old file. Outside that window a mod's listener gets what vanilla gives: one at `HIGHEST` registered before Eris already sees the chunk as loaded but a chunk load there reads the old file, as `Level#getChunk` does; one at `LOWEST` registered after Eris runs when the chunk no longer counts as loaded, so a capture or a load there reads the old file.

Open before a plugin-facing `ChunkUnloadEvent` is added: `WorldBridge#blockState` and `#blockLoot` called inside `ChunkEvent.Unload` still go through `Level`, load the old file and roll the block back. No plugin can run there today.

Known difference: in `onDisable`, a snapshot taken off the server thread of a loaded chunk works on Paper and is empty on Eris, because reads that need the server thread are refused from the start of the stop.

| Module | Work | Tests |
|---|---|---|
| `versions/*/platform` | `McChunk#capture` with `PalettedContainer#copy()`, `DataLayer#copy()` and a height map copy; `McWorld#blockLoot` and `biome`; an `@Invoker` accessor Mixin (`BiomeAccess`) for `Biome#getTemperature`, not an access transformer (see the note above) | GameTests: a later write does not change the capture; a modded state and biome keep their keys; capture from another thread; an ungenerated chunk gives empty and stays ungenerated; the same `String` instance twice; `blockLoot` on a dungeon chest, a placed barrel, a furnace and a mod container, with the loot still pending afterwards |
| `versions/*/paper` | `ErisChunkSnapshot`, `Chunk#getChunkSnapshot` (three overloads; `biomes = includeBiome or includeTemperature`), the state and biome maps, the loot states, `World#getBiome` and `Block#getBiome` | Fake-bridge unit tests: a tag with modded members never contains the placeholder, flag mapping, Paper's messages, `CUSTOM`, coordinate checks, empty to `IllegalStateException` |
| `versions/*/craftbukkit` | Factory for the lootable state; the `CraftBlockStates` cast | `getBlockState` on a chest, a sign and a barrel |
| `testkit` | `ProtectionDifferentialTest`: the claim depth step becomes equal to Paper; add a buried chest and a buried barrel | The GriefPrevention scenario logs no exception, with and without an NMS grant |

With no plugin nothing calls any of this, so the idle cost is zero.

## Amendment F: off-thread reads wait as on Paper (2026-12-25, approved by the owner)

Paper's `ServerChunkCache#getChunk` off the server thread joins a main-thread task without a limit. Eris gave up after five seconds, which failed plugin reads on a busy machine that Paper would have served. The limit is removed.

- **Wait.** A block read, a tile entity read, a chunk capture and an off-thread `World#getChunkAt` wait without a time limit: for a place in the queue, for their turn and for the load. An interrupt does not end the wait; the thread's interrupt flag is restored.
- **Stop.** A waiting caller never holds up the stop. `AsyncReads` waits in slices of 250 ms and releases its callers once it is closed or the server is not running any more; they get `IllegalStateException("Asynchronous block read aborted: the server is stopping")`, a capture answers empty. The platform closes it, and the chunk loader, before the plugins are disabled, and again at `ServerStoppedEvent` (a crash skips `ServerStoppingEvent`). The closed loader completes pending loads empty, and later ones too unless the chunk is loaded and the caller is on the server thread, so `onDisable` still loads and captures synchronously.
- **Blocked on a load.** The future of a chunk load, and every stage derived from it, waits in the same slices in `join` and `get`. While the load is pending, a thread blocked on any of them throws the stopping exception once the server ended, even while the server thread is held in the tick (a `SIGTERM` or `Bukkit.shutdown()` while that thread joins the waiting task). After the load completed they wait like a plain `CompletableFuture`, so a slow stage behind it, such as a save that `onDisable` joins, is waited for. If the stop abandoned the load, `join` and `get` throw once the stage is done; a stage the plugin completed before that (`complete`, `completeOnTimeout`) keeps its value. `get` throws the raw `IllegalStateException`, not an `ExecutionException`. Nothing is completed by the waiting thread and callbacks still see an empty load. `teleportAsync` and combinators such as `CompletableFuture.allOf` return plain futures and are released only by the close, as is a second load composed (`thenCompose`) behind one that already completed.
- **No chunk.** The off-thread `getChunkAt` of a chunk to be generated that ends empty on a running server (failed load, unloaded world) throws Paper's `IllegalStateException("Chunk not loaded when requested")`. A pending load does not expire: its ticket has no timeout and is removed when the load ends.
- **Warning.** A wait past five seconds is logged, at most once a minute for all block reads together: call site, thread, and either that the server is ticking (the read waits for its turn or for the load) or that no tick has finished for n seconds, with the top frames of the server thread. `getChunkAt` reports its own long wait once, with call site and thread but without the state of the server thread.
- **Deadlock.** A server thread that waits for a reader while the reader waits for the server thread is not detected. The warning names it and the watchdog ends it, as on Paper. With `max-tick-time=-1` there is no watchdog and the deadlock lasts until the process is stopped.
- **Where reads are served.** Paper runs the task of a read inside `managedBlock` as well, so a server thread that is loading a chunk can serve readers meanwhile. Eris serves the block read queue at the end of a tick. So a server thread that waits while pumping its tasks, for something that depends on a reader, finishes on Paper and deadlocks on Eris. This concerns the reads that use that queue: block reads, tile entity reads and captures.
- **`getChunkAt(x, z, false)` differs from Paper.** Paper (build 133, `javap` of `CraftWorld#getChunkAt(int, int, boolean)`) answers a lazy `Chunk` for the coordinates and loads nothing. Eris loads a chunk that is saved as fully generated and answers null for any other.
- **Async pool.** Every blocked reader holds a thread of the plugin scheduler's pool, which is bounded while the server runs (ADR-009 Amendment C) and unbounded on Paper. With every thread blocked in a read, a task queued behind them does not start; if the server thread waits for that task, Eris deadlocks where Paper would not.

## Amendment G: piston move reaction (2026-12-24, ruling of `eris-architect`)

WorldGuard 7.0.12 calls `Block#getPistonMoveReaction()` for every block an extending piston pushes. The binding throws there, and ten failures disable the plugin, which leaves every region unprotected (`PistonDisableDifferentialTest`).

**Facts** (`javap` on Paper 1.21.1 build 133, NeoForge 21.1.268 sources)

- `CraftBlock` and `CraftBlockData` both read `BlockState#getPistonPushReaction` of the current state, on every call and with no thread check, and map it by ordinal.
- NeoForge's `BlockState#getPistonPushReaction` first asks the block (`IBlockExtension#getPistonPushReaction(BlockState)`), then falls back to the block's properties. A mod can therefore answer differently per state.

**Ruling:** `BlockBridge#pistonReaction(String state)`, `@AnyThread`, returns the new enum `PistonReaction`, or empty for an invalid state. It is a separate live read, not a field of `BlockTypeInfo`: that record is cached per block from the default state. The platform may cache the parsed state, never the reaction.

| `PistonReaction` | NeoForge `PushReaction` | Bukkit `PistonMoveReaction` |
|---|---|---|
| `NORMAL` | `NORMAL` | `MOVE` |
| `DESTROY` | `DESTROY` | `BREAK` |
| `BLOCK` | `BLOCK` | `BLOCK` |
| `IGNORE` | `IGNORE` | `IGNORE` |
| `PUSH_ONLY` | `PUSH_ONLY` | `PUSH_ONLY` |

Both mappings go by name, not by ordinal. The method was a throwing `default` while the contract stood alone; it is abstract now that the platform and the test fakes of the paper module implement it.

| Module | Work | Tests |
|---|---|---|
| `versions/*/platform` | `McBlocks#pistonReaction` over the cached parsed state | GameTests: one vanilla block for each of `NORMAL`, `DESTROY`, `BLOCK` and `PUSH_ONLY`, compared with the game's own answer; a test mod block that answers per state; an invalid state gives empty; a call from another thread |
| `versions/*/paper` | `ErisBlock#getPistonMoveReaction` from the state now at the position, `ErisBlockData#getPistonMoveReaction` from its own state; `FakeBlocks` | Unit tests of the five mappings and of both callers; a block changed between two calls gives the new answer |
| `versions/*/craftbukkit` | None expected: the generated forwards carry the method | `CraftBlock` and `CraftBlockData` answer (`NmsFacadeTest`) |
| `testkit` | None | `PistonDisableDifferentialTest` green, `-Peris.scope=blocks` |

Nothing calls this without plugins, so the idle cost is zero. `Entity#getPistonMoveReaction` is a different read and stays unsupported.

## Amendment H: opening a book (2026-12-25, ruling of `eris-architect`)

Plugins call `Player#openBook(ItemStack)`, which throws in Eris, and Adventure's `openBook(Book)`, whose default in `Audience` does nothing. No existing bridge member can send the open-book packet: `open` and `openWorkstation` open menus, and `sendPluginMessage` carries only custom payloads.

Facts, read with `javap` on the Paper 1.21.1 build 133 server jar:

1. `CraftPlayer#openBook(ItemStack)` throws `IllegalArgumentException` for null (`ItemStack cannot be null`) and for a type other than `WRITTEN_BOOK` (`ItemStack Material (%s) must be Material.WRITTEN_BOOK`). It then **writes the book into the main hand**, calls `ServerPlayer#openItemGui`, and writes the old item back. There is no `finally`: an exception in between leaves the book in the hand and loses the item. No event is called and there is no thread guard.
2. `CraftPlayer#openBook(Book)` writes no inventory. It sends three packets: `ClientboundContainerSetSlotPacket` with the book (container 0, the selected hotbar slot), `ClientboundOpenBookPacket(MAIN_HAND)`, and the slot packet again with the real item. The title is plain text in the player's locale, at most 32 characters (otherwise `IllegalArgumentException`); the author is plain text; the generation is 0 and the content is not marked as resolved.
3. `openItemGui` resolves the text components of a book only when Paper's `item-validation.resolve-selectors-in-books` is on. Its default is off.

**Ruling:** one new member, `PlayerBridge#openBook(ItemSnapshot book)`, `@MainThread`, void. Both Bukkit forms use it, and it sends the three packets of fact 2.

| Option | Verdict |
|---|---|
| Swap the hand item and put it back, as `CraftPlayer#openBook(ItemStack)` | Rejected: a failure in between loses an item, and mods could see the swap |
| Slot packet, open packet, slot packet | Adopted: the server's inventory is never written |
| A general "send a fake slot" member plus an "open book" member | Rejected: two contracts, and a caller could forget to restore the slot |

- The platform builds the stack before it sends anything, so a bad book throws and the client sees nothing.
- Components are not resolved, as on Paper by default. Resolving would run selectors with the player's command source.
- The method was given a throwing `default` so that the contract compiles alone. It becomes abstract once the platform and the test fake implement it.

| Module | Work | Tests |
|---|---|---|
| `versions/*/platform` | `McPlayer#openBook` | GameTests: the three packets in order, to this player only; the hand keeps the same stack object, with a full and with an empty hand, and with a container open; a wrong item or a bad component throws and sends nothing; an off-thread call throws |
| `versions/*/paper` | `ErisPlayer#openBook` in both forms, `ErisBookMeta#spigot()`; `FakeBridge` | Unit tests of the argument checks and messages, the book built from an Adventure `Book`, the queued off-thread call, and every `BookMeta.Spigot` method on both kinds of book |
| `testkit` | A step in the held item fixture (`helddrive`) | Differential with Paper: inventory and events the same before and after both forms; the client receives the book, the open packet and the real item, in that order |

Known differences from Paper: the slot packets do not advance the menu's state id; an off-thread call is queued with one warning (Paper runs it there); a page whose JSON is over the component's length limit throws, where Paper sends it. A legacy page over 1024 characters set through `spigot()` on a writable book is kept in the meta, but the platform refuses it when the item is written. A translatable title or author with no `GlobalTranslator` translation is sent as the plain serializer renders it.

The `testkit` row is not built: the test client does not read the slot and open-book packets, so the packet order is covered by the platform GameTests only.

No Mixin or listener is added and nothing calls this without plugins, so the idle cost is zero.

`BookMeta#spigot()` needs no contract: it converts pages between BungeeCord components and the JSON that `ErisBookMeta` already stores (ADR-048).

## Amendment I: placements of several blocks (2026-12-26, ruling of `eris-architect`)

Bukkit's `BlockMultiPlaceEvent` tells a plugin every position that one use of an item changed. Until now Eris fired a plain `BlockPlaceEvent` at the first one, so a bed or a door whose second half reached over a claim border was judged by its first half only.

**Facts** (Paper 1.21.1 build 133 with `javap`; NeoForge 21.1.268 sources):

1. Paper keeps the captured states in a `LinkedHashMap` by position, and `Level#setBlock` adds a position only when it is not there yet: one entry per position, the first state, in capture order.
2. `ItemStack#useOn` fires `BlockMultiPlaceEvent` for more than one entry and `BlockPlaceEvent` for exactly one. Both get `UseOnContext#getClickedPos` as the clicked block. `getBlock` and `getBlockReplacedState` are those of entry 0.
3. `BlockMultiPlaceEvent` has no handler list of its own. It shares the one of `BlockPlaceEvent`, so there is no new subscription.
4. A cancel, or `setBuild(false)`, reverts every entry.
5. NeoForge's `Level#setBlock` adds a snapshot at every call, so a position can repeat, and `CommonHooks#onPlaceItemIntoWorld` posts `EntityMultiPlaceEvent` for more than one snapshot, also when all are at one position. A cancel restores them all in reverse order, so the oldest state wins.
6. WorldGuard judges the position of every entry. GriefPrevention handles the event too.

**Ruling:** `BlockPlace` gets `replacedBlocks()`, an immutable list of `ReplacedBlock(BlockCoord pos, String state)`, empty for a single position, and a constructor that takes the captured list. The other constructors stay.

| Option | Verdict |
|---|---|
| A second payload and hook for multiple placements | Rejected: Bukkit has one handler list, so both would always be subscribed together |
| The platform removes repeated positions and passes a clean list | Rejected: a mistake there is a wrong event, and it is only testable in a game |
| The payload takes what was captured and keeps the first entry of each position | Adopted: x, y, z, `replaced` and entry 0 cannot disagree, and it is unit-tested |

- **Clicked block.** `againstX/Y/Z` come from the placement frame (`PlacementFrames`, ADR-039 section 8) when there is one. The search among the six neighbours stays for a placement that a mod posts on its own. This also corrects single placements next to two equal neighbours, and those that replace the clicked plant.
- The binding fires `BlockMultiPlaceEvent` when the list is not empty, else `BlockPlaceEvent`. The rest of the handler (live stack, retyped stack, veto) is the same for both.

| Module | Work | Tests |
|---|---|---|
| `versions/*/platform` | `ErisBlockHooks#onPlace`: the list from `EntityMultiPlaceEvent#getReplacedBlockSnapshots`, the clicked block from the frame | GameTests: bed, door, door over a tall plant, one position twice, a click that replaces grass, a cancel that restores all |
| `versions/*/paper` | `BlockEvents#onPlace`; the "known differences" text of the class | Unit tests of both events, entry 0, one cancel, a mod veto |
| `testkit` | A step in an existing WorldGuard scenario | Differential: a bed across a region border |

With no listener nothing changes. With one, a single placement costs one small list more.

Status: implemented. Evidence: `BlockMultiPlaceGameTests`, and the bed and door rows of `WorldGuardDifferentialTest`, equal on Paper and Eris.

**Known gaps** of this amendment (items dropped during a refused use, and a refused use that still costs durability) are closed by Amendment J.

## Amendment J: a refused placement leaves no item behind or missing (2026-12-26)

**Facts** (Paper 1.21.1 build 133 with `javap`; NeoForge 21.1.268 sources):

1. Paper's `ItemStack#useOn` saves the count and the component patch before `Item#useOn`, restores both before it asks, and writes the new ones back only if the event is accepted and the listeners left count and patch unchanged.
2. NeoForge's `CommonHooks#onPlaceItemIntoWorld` saves `getComponents()`, the live map. Its restore before the event and its write after it change nothing, so a refused use keeps its damage.
3. Paper skips `BlockState#onRemove` while it puts a refused placement back (`Level#isBlockPlaceCancelled`). NeoForge does not, so a refused chest item that carries contents spills them and keeps them: a duplication.
4. Paper's `Block#popResource` has no such guard: what a block drops during the use stays in the world after a refusal (hanging roots from rooted dirt).
5. NeoForge never restored what a use took from or added to other inventory slots, which mod items do.

**Ruling.** While a plugin listens to placements, and only then:

- the used stack has its components from before the use when the event is posted, and gets the result back on the accepted path as Paper does;
- when a plugin's refusal takes effect and no block entity was at the clicked or a changed position, item entities the use put into the world are removed (not the loot of what died) and every inventory slot the use changed is put back, unless a plugin changed it in the event;
- what the restore of the blocks spills is removed only as far as the player keeps those items anyway: the contents the used item carries (`container`, `block_entity_data` items) and what was put back into slots. A spill where a block entity stood before the use is left whole unless the used item is a block item, because it may be the old block's contents moved into the new one (a container upgrade with a filled item). A block item that also moves the old contents there cannot be told apart and can lose as many as it carries. The reverse also holds: another item that copies what it carries into a block replacing a block entity, and keeps it, would leave both;
- a use that exchanged the used stack in the hand for another one (a powder snow bucket, or a mod item) has the used stack in the hand while the plugins are asked, but never a stack that was not in the hand before the use;
- the client is resent its inventory.

No Mixin beyond three injections in `CommonHooks#onPlaceItemIntoWorld`; the drops are caught with `EntityJoinLevelEvent`, registered only with the place listener.

**Differences from Paper**, both on the side of not duplicating or losing items: the drops of fact 4 are removed, and the slots of fact 5 are restored.

**Not covered.** A loss is worse than a duplication NeoForge already has, so these are left as NeoForge leaves them: a block entity at the clicked or a changed position (a mod may move contents out before the block is captured, and the revert brings it back empty), so nothing the use took, gave or dropped is touched there; contents an item carries in a mod's own components or as a loot table; material a mod item takes from outside the inventory; blocks changed without `Level#setBlock`; a refusal by a mod alone, apart from fact 2 while a plugin listens. One risk remains where no block entity was involved: a mod item that moves items into the inventory or the world from a source the revert does not restore (another container, an entity it removes) loses them on a refusal. Two narrower ones exist with a block entity present: a stack a listener puts in the hand to replace the used one during the use is discarded by the refusal, and contents the use moves from the block into the used item itself are lost when the item gets its old components back.

Evidence: `PlaceCancelGameTests`, `PlaceCancelDifferentialTest`.
