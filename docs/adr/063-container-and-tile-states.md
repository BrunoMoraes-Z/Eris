# ADR-063: Container and tile block states

- Status: accepted for the binding (no `bridge-api` change); the contract in "Proposed" is not implemented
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

## Proposed (needs `eris-architect`, not implemented)

Spawners, skulls, banners, command blocks, beacons, lecterns, jukeboxes, custom names, locks, furnace and brewing timers and sign colour and glow need block entity data the bridge does not carry. One pair on `WorldBridge` would cover them, close to how Paper's snapshot works: `@AnyThread Optional<byte[]> blockEntityData(x, y, z)` (the game's saved tag without position, in the byte form of ADR-019) and `@MainThread boolean setBlockEntityData(x, y, z, byte[])` (loads it into a block entity of the same type and marks it changed). Open points: the client update, and which keys a plugin write may change on a mod's block entity.
