# ADR-063: Container and tile block states

- Status: accepted for the binding (no `bridge-api` change); Amendment A accepted by `eris-architect` with changes; Amendment B (beacons) decided, not implemented
- Date: 2026-12-26
- Relates to: ADR-022 (block states, Amendment E), ADR-019 Amendment A (block entity data), ADR-039 (holders of transfers)

## Context

Outside signs, chests and hoppers, `Block#getState` answered a plain state, so `(Barrel) state`, `(Furnace) state` and `(TileState) state` failed. `getSnapshotInventory` of a chest and a hopper answered the live inventory: a plugin that cleared the "snapshot" deleted real items.

Facts, read with `javap` on the Paper 1.21.1 build 133 server jar: `CraftBlockEntityState#update` copies the whole snapshot, items included, onto a block entity of the same class and calls `setChanged`; `CraftContainer#getSnapshotInventory` wraps the snapshot; `CraftChest#getInventory` of a placed state is live and `getSnapshotInventory` is this block only.

## Decision

1. Typed states: `Barrel`, `ShulkerBox`, `Dispenser`, `Dropper`, `Crafter`, `Furnace`, `BlastFurnace`, `Smoker`, `BrewingStand`, `Bed`, next to `Sign`, `Chest` and `Hopper`. Only vanilla blocks get them; a member the bridge does not back throws.
2. Every other block with a block entity, a mod's included, answers a `TileState`, so its persistent data can be read and written. `update` writes the data only onto a block of the same kind (the vanilla block entity family; a mod's block is its own kind).
3. `FurnaceInventory` and `BrewerInventory` for the inventories of those states and of an open furnace or brewing stand.
4. A state made on the server thread holds the items its block had then (read with `peek`, so no loot is rolled). `getSnapshotInventory` is a detached container (`ItemBridge#createContainer`) filled from them on the first call. A state without a snapshot (`getState(false)`) answers the block's own slots, as Paper does (`CraftBlockEntityState` with snapshots disabled uses the block entity itself).
5. `update` writes onto a block entity that survives it only the slots the plugin changed. It survives only when the block stays the same block: another colour of shulker box is another block, and the game (as Paper's `CraftBlock.setTypeAndData`) removes the old block entity. A block entity that `update` had to place again takes every item of the state, as on Paper. A container with loot pending takes none.
6. The holders of automatic item transfers take no items when they are made; a hopper move does not copy slots.
7. When `update` replaces a block entity by one of the same family, the new one keeps the pending loot, and, for a state without items of its own (live, off the server thread, event holder, copy), the items of the replaced one. A live state also keeps the persistent data. Paper copies the whole block entity there (`CraftBlockEntityState#applyTo`); for a live state that is the removed entity, so the same content. A state of another family keeps nothing, as on Paper: the items of the replaced block are destroyed, not dropped.

### Differences from Paper

- Custom name and lock are not carried over to a replaced block entity: the bridge does not carry them.
- A state without items of its own carries the items of the block as it is at `update`; on Paper a snapshot state writes those of its creation, and a live state those of its own block entity, which differ when another block of the family stands there by then.
- `update(true)` onto a removed container does not restore a loot table the state captured, only its items.
- On the server thread `getState` of a container reads every slot, and of any block entity its persistent data. Not measured against a budget.
- Lock, custom name and the other members the bridge does not back throw.
- **`update` does not revert items.** On Paper it writes the whole snapshot onto a standing container, which puts back items that left since the state was made and removes items that arrived. Eris leaves them, because that loses or duplicates items.
- A state made off the server thread, or the holder of a transfer event, takes the items at the first `getSnapshotInventory` call.
- The snapshot inventory of a furnace cannot be opened for a player, and has no game container behind it (`CraftInventory#getInventory` answers null).
- `BlockState#copy` of Paper is not placed, so its `update` does nothing. A copy in Eris writes no item either, but still writes the block, the loot and the persistent data (as before).
- The furnace inventory of a hopper event is a plain inventory, and the holder of an open furnace's inventory is null (both as before).

## Amendment A: spawners, skulls, banners and signs (2026-12-28, accepted by `eris-architect` with changes)

`WorldBridge` gains one pair: `@MainThread Optional<byte[]> blockEntityData(x, y, z)` and `@MainThread boolean setBlockEntityData(x, y, z, type, byte[])`, both abstract.

1. Only the vanilla `mob_spawner`, `skull`, `banner`, `sign` and `hanging_sign` block entities on vanilla blocks. A mod's block entity, and every other vanilla one, is neither read nor written.
2. Only the keys of the type cross the bridge (listed on the method). Mod attachments, `NeoForgeData` and `PublicBukkitValues` are never read or accepted.
3. A write overlays the given keys on what the live block entity saves now and loads that. `neoforge:attachments` and `NeoForgeData` are taken out before loading (NeoForge loads them only when present, so the live objects stay); `PublicBukkitValues` stays in, because loading without it clears it. The block entity is marked changed and the clients are sent its data.
4. `blockEntityData` is main thread only and reads the block entity directly. Off the server thread `getState()` and `getState(false)` of a sign, spawner, skull or banner throw `IllegalStateException` with Paper's text, "Tile is null, asynchronous access?" (`CraftBlockStates$BlockEntityStateFactory#createBlockState`), before any block entity is asked for: waiting for the server thread would hang a server thread that joins the task. A snapshot made on the server thread stays readable and editable on any thread. The other state types are unchanged.
5. The typed data travels in `StateData`, so `copy`, `getState(false)`, `update` and the CraftBukkit facade treat it as they treat persistent data. A snapshot writes all its keys (last writer wins, as `CraftBlockEntityState#applyTo`); the owner of a head is written to player heads only, where a state without one takes it off (an empty `profile` string, turned into `setOwner(null)` by the platform).
6. Item meta: `BlockStateMeta#getBlockState` answers a detached state for spawners, signs (PDC included) and shields (a `Banner`); `setBlockState` stores it in `block_entity_data`, or for a shield in `base_color` and `banner_patterns`. `ShieldMeta` is implemented. No bridge change.

Read with `javap` on Paper 1.21.1 build 133 and the pinned NeoForge: `CraftCreatureSpawner`, `CraftSkull`, `CraftBanner`, `CraftSign`, `CraftSignSide`, `CraftMetaBlockState`, `CraftMetaShield`, `BaseSpawner`, and the `loadAdditional` of `BlockEntity`, `SkullBlockEntity`, `BannerBlockEntity` and `SignBlockEntity`.

`WorldBridge#sign`, `#setSign` and `SignText` are removed: the binding reads and writes signs through this pair, and `setSign` refused a waxed sign, which Paper writes. `GameplayHooks#signEdit` and `SignEdit` are unrelated and stay. Both new methods are abstract.

### Differences from Paper

- A live state (`getState(false)`) of these four blocks also throws when its data is read off the server thread; on Paper it reads the block entity itself from that thread.
- Spawner delays above 32767 are saved as 32767: Paper keeps them in keys of its own that the game does not read.
- `getSpawnedEntity`, `setSpawnedEntity`, the potential spawns, `setSpawnedItem`, `isActivated` and `resetTimer` throw (they need entity snapshots).
- `Skull#setOwner` does not ask Mojang: a name that is not online gets the id the server knows it by, where Paper answers false for a name its profile cache cannot resolve.
- Banner patterns a data pack defines inline are not listed and stay on the block; Paper drops them on `update`.
- The allowed editor of a sign is absent and `setAllowedEditorUniqueId` throws; `getTargetSide` and `getInteractableSideFor` answer the front (as before).
- Sign line JSON is written by Adventure's serializer; the game saves it again in its own form on a placed sign, but an item keeps the text as written.
- `BlockStateMeta` of the other block items (chest, furnace and the rest) still throws.
- Command blocks, lecterns, jukeboxes, custom names of containers, locks and timers are still not carried. Beacons: Amendment B.

## Amendment B: beacons (2027-01-02, ruling of `eris-architect`, not implemented)

The pair of Amendment A also carries the vanilla `minecraft:beacon`. No new method.

- **Keys:** `Levels` (the tier, read only: the game does not load it and counts the base itself every 80 ticks), `primary_effect`, `secondary_effect`, `CustomName` (JSON), `Lock`.
- **Taking away.** A write keeps every key that is absent, and the game's own load keeps the name when `CustomName` is absent. So an empty string takes away the effect, the name or the lock. The platform clears the name with `setCustomName(null)`; the game reads an empty effect or lock as none.
- A state is a snapshot, as on Paper: `update` writes the four keys. Writing raises no beacon event.
- **Computed by the binding,** as Paper's `BeaconBlockEntity`: the primary effect lasts `(9 + tier * 2) * 20` ticks, ambient, with particles, amplifier 1 from tier 4 when both effects are the same; the secondary one is null below tier 4 and when it equals the primary. `getEntitiesInRange` is the players, without spectators, in the block's box grown by `tier * 10 + 10` and raised by the height of the world; `getEffectRange` is that number. It reads the tier of the live block.
- **Differences from Paper:** `setEffectRange` is ignored with one warning. An effect that no beacon offers is dropped when it is written; Paper keeps it until the next load.
