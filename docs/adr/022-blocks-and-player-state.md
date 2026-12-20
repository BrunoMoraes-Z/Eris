# ADR-022: Blocks, block events and player state (M3 block half)

- Status: draft, awaiting `eris-architect` review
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
| `WorldBridge` additions | `seaLevel`, `logicalHeight`, `blockState`, `hasBlockEntity`, `setBlockState(x, y, z, state, physics)`, `highestBlockY`, `isChunkGenerated`, `border()` (`WorldBorderBridge`), rain and thunder times, `spawnEntity`, `strikeLightning`, `explode` |
| `LivingEntityBridge`, `EntityBridge` additions | fire, freeze, fall distance, eye height, sneaking, eject; effects (`EffectInfo`), equipment (`EquipmentSlotKind`), drop chances, air, `damage` |
| `PlayerBridge` additions | title, sound, tab list, walk and fly speed, exp, level, exhaustion, `canSee`, address, locale, `chat`, `updateCommands`, statistics, client time and weather, compass, respawn point, workstation menus |

A block state is a string in the command form (`minecraft:oak_log[axis=y]`), the same technique as ADR-020's SNBT: it is lossless for mods (the game's own parser and printer), needs no per-property schema in the contract and is what `BlockData#getAsString` prints. Facts that never change (`solid`, `air`, property lists) travel once per key in `BlockTypeInfo`, so `Material#isSolid` is a map read and never a world read.

### 2. Threading

`blockState`, `hasBlockEntity` and `highestBlockY` are main-thread: they load the chunk like Paper. Off the server thread the game has no non-blocking chunk read (`ServerChunkCache#getChunkNow` returns null there; `getChunk` would block on the server thread and can deadlock it), so the platform fails fast with `Asynchronous block read!` (ADR-009 guarded reason) instead of answering wrongly. Paper tolerates the blocking read and ADR-009 lets unguarded reads proceed as racy snapshots, so this is a stricter difference and an open decision for `eris-architect`: async block scanners (WorldEdit, GriefPrevention) will hit the error. Options: a bounded blocking read, a read of loaded chunks only through a platform mirror, or keeping the fail-fast. Every write is main-thread and fails fast with Paper's asynchronous message. `BlockTypeInfo` and `parseState` stay `@AnyThread` (frozen registry).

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
- **Block data.** `getAsString(true)`, `merge` and `matches` follow Paper's "explicitly set" rule: data made by `createBlockData(String)` remembers the properties of the text, data made from a bare type or `Material` has none, data read from a world block has none recorded (all properties count). `Material#createBlockData` on an item that is not a block answers a `NullPointerException`, as Paper.
- **Equipment.** A player's equipment is its inventory in Paper (`CraftInventoryPlayer implements EntityEquipment`): an empty slot reads `null`, the drop chance is 1 and cannot be set. A mob's equipment returns a stack (air when empty).
- **Block-entity guard, vanilla only.** Paper removes the old block entity before `setBlock` when the block changes. Eris does that only for `minecraft:` blocks (the same split as ADR-020 for items): a mod's block runs its own `onRemove` (network detach, multiblock notify) with its block entity in place and the game removes the entity right after. Evidence: `BlockBridgeGameTests.aModdedBlockEntityKeepsItsCleanupWhenAPluginReplacesIt` with a test-only mod block (`TestModBlocks`) whose cleanup reads its block entity.
- **Break outcome.** A plugin's experience and `dropItems` are applied in the `BlockDropsEvent` of the same break only (same position, same tick); an experience value is always applied so `getExpToDrop()` is what drops (ore experience is random in NeoForge); creative breaks report 0 and fire no drops event.
- **Hide and show.** `hidePlayer` sends the player-info removal and the entity removal to one viewer; `showPlayer` sends the info again and pairs the entity with that viewer only through the tracker entry (access transformers on `ChunkMap#entityMap` and `ChunkMap$TrackedEntity#removePlayer/updatePlayer`); `ChunkMap#removeEntity` was rejected because it unpairs a player target from every tracked entity and fires the chunk watch events of mods.
- **Explosions.** Paper's `Level.ExplosionInteraction.STANDARD` does not exist in vanilla; Eris maps "break blocks" to `TNT` (destroys, with decay only if the `tntExplosionDropDecay` rule is on) and "no block interaction" to `NONE`.

Known differences from Paper (all documented in the classes):

- Open decision for `eris-architect`: block reads and writes off the server thread fail with `Asynchronous block read!` or `Asynchronous block change!`; Paper's reads block until the server thread serves them.
- `BlockPlaceEvent` fires after the game placed the block and a cancel restores it (Paper fires before). `BlockMultiPlaceEvent` is a plain `BlockPlaceEvent` at the first position. No `BlockDamageEvent`, `BlockBreakEvent` for non-player breakers, or fake-player events (ADR-016 default).
- `BlockState` holds block data only (no tile-entity state: `Sign`, `Chest`, `CreatureSpawner` throw a clear error); `BlockData` has no property sub-interfaces (`Directional`, `Waterlogged`, ...).
- `EntityEquipment` of a mob returns copies, not live mirrors; `Player#setSleepingIgnored` is recorded but the game's sleep percentage ignores it; `hidePlayer` hides through one packet pair and the entity can reappear when it leaves and re-enters view range; `getPlayerTime` of a relative time follows the game time from the moment of the call, not the world's later jumps; `World#spawn(Location, Class)` accepts only `Entity`/`LivingEntity` (the entity sub-interfaces do not exist yet); `LightningStrike` flash counts are fixed.
- `Block#getBiome`, `getLightLevel`, `getDrops`, `breakNaturally`, ray tracing and `Block` power queries are not implemented (clear error).
