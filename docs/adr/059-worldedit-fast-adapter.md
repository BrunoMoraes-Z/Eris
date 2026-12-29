# ADR-059: WorldEdit 7.3.9 with its v1_21 Paperweight adapter

- Status: **Proposed** (design by `eris-architect`); tracks A, B, C and G (decision 8) implemented; track D measured; **the database verdict is `nms = "on"`**; the ADR-029 Amendment A prerequisites are in; track F (`//regen`) implemented (decision 6, "Track F as built"); see also "Track D as measured", "Mod blocks with states on demand" and "Item in hand with the verdict on"
- Date: 2026-12-25
- Relates to: ADR-012 (facade, M5 row table), ADR-013 (class visibility), ADR-017 (remapper, joint acceptance with N2), ADR-020 (items), ADR-029 (Material extension, proposed), ADR-035 Amendment E (`SpigotConfig` marker), ADR-036 (compatibility database), ADR-055 (biome writes)
- Amends when accepted: ADR-012 M5 item 5 (new rows) and its wrapper lifetime, ADR-013 (one more overlay name), ADR-036 item 9 (the WorldEdit verdict)

Evidence tags: **[run]** executed on 2026-12-25 on commit `e3780783`, on a real Eris server driven from the console, with the pinned jar (sha256 `75df26f1...`), with NeoForge alone or with the 76-mod test pack; **[bytecode]** read with `javap`, a decompiler for WorldEdit's own classes, or a link check of the 64 remapped `adapter/impl/v1_21` classes against the installed NeoForge 21.1.268 server jars, the facade, the binding and the Paper API. The same check against Paper build 133 reports nothing missing. **[to verify]** is open.

## Context

The owner's server reports that WorldEdit does not support the version, that "CraftBukkit is not a supported Bukkit platform", and refuses edits.

### What the message means

It is not a version or Paper check. **[bytecode]** `WorldEditPlugin#loadAdapter` tries every bundled adapter; when none loads it logs the banner, and adds the CraftBukkit line if `org.spigotmc.SpigotConfig` is absent. On Eris none loads because the compatibility database says `nms = "off"` for WorldEdit, so the plugin sees no Minecraft class and is not remapped. That verdict was right when it was recorded; its reason ("an adapter that still fails without N2") is no longer true.

### What works today, once the plugin is granted

**[run]** With `nms-plugins = ["WorldEdit"]` and no code change the jar is remapped (3,087 classes, 2.3 s, mapping file already on disk) and WorldEdit logs `Using ...v1_21.PaperweightAdapter as the Bukkit adapter`. No facade class is missing, and `CraftServer.worlds`, `getChunkFutureMainThread` and `mainThreadProcessor` are found. Edits then fail with `NoSuchMethodError`. **A grant alone is therefore not a fix.**

### What is missing

| # | Missing | Used by | Evidence |
|---|---|---|---|
| 1 | `LevelChunk#setBlockState(BlockPos, BlockState, boolean, boolean)` | every edit | [run] |
| 2 | `LevelChunk#setBiome(int, int, int, Holder)` | `//setbiome`, pasted biomes | [run] |
| 3 | `ServerLevel#addFreshEntityWithPassengers(Entity, SpawnReason)`, `Entity#getBukkitEntity()` | pasted entities | [bytecode] |
| 4 | `ServerLevel#getWorld()`, `#getCraftServer()` | features that add entities; the optional EVENTS side effect | [bytecode] |
| 5 | `WorldInitEvent` is never fired | `setupWorldData`: block tags (`##logs`) and the block state id table | [run] |
| 6 | `Server#getTags(String, Class)` throws `UnsupportedOperationException` | same method, right after 5 | [run] |
| 7 | `org.spigotmc.WatchdogThread`; the fallback looks for `MinecraftServer.nextTickTime`, which is `nextTickTimeNanos` in 1.21.1 | keeps a long edit from being taken for a hang | [bytecode] |
| 8 | `LevelStorageSource#createAccess(String, ResourceKey)`, the 15-argument `ServerLevel` constructor, `ServerChunkCache#close(boolean)`; private `MinecraftServer.executor` and `PrimaryLevelData.settings`. The list is complete for linking, but linking is not enough: see decision 6 | `//regen` only | [run] for the first, [bytecode] |
| 9 | modded blocks are not in `Registry.MATERIAL`, so WorldEdit has no `BlockType` for them | any edit that names or reads a modded block | [run] |

`MinecraftServer.getServer()` is already there (ADR-018).

**[run]** A throw-away prototype of rows 1 to 6 (six shims, the event, `getTags`) gave a working WorldEdit: `//set stone`, `//set oak_stairs[facing=east,half=top]`, a sign with text, a chest with items, `//undo`, `//redo`, `//replace`, `//setbiome`, `//set ##logs`, `//copy -e` and `//paste -e` with armor stands, `/schem save` and `//feature minecraft:oak`, with block states and block entity data checked by vanilla commands. On the test pack a smaller set ran: `//setbiome`, `//set ##logs`, `//set ##c:storage_blocks`, `//count`, `//set air`, `//copy -e`, `//paste -e`, `//undo`, `/schem save` and `//feature`, and nothing threw at start; signs, filled chests, `//redo` and pasted entities ran without mods only. The prototype is not committed.

### Undo of pasted entities

**[bytecode]**, not reproduced on a server. For each pasted entity WorldEdit's history keeps a `BukkitEntity`, which holds the Bukkit entity only through a `WeakReference`. When that is cleared, `BukkitEntity#remove()` returns true and removes nothing, and `EntityCreate#undo` ignores the result. On Paper the wrapper is a strong field of the game entity (`Entity.bukkitEntity`), copied by `Entity#restoreFrom`, so it lives as long as the entity. On Eris nothing else holds it: `ErisObjects` keeps non-player wrappers weakly, with and without the facade. A garbage collection between `//paste -e` and `//undo` therefore leaves the entity in the world, contents included, and a redo adds a second one.

### Paper identity

Not needed. **[bytecode]** `PaperLib.isPaper()` only selects the asynchronous tab-complete listener, the tick counter, block states without a snapshot, and the "use Paper" box. `identity` stays `off`.

`spigot-config` must also stay `off`: the adapter's constructor runs `SpigotConfig.config.set(...)` when that class exists, and the ProtocolLib stub has no `config` field, so the adapter would fail with `NoSuchFieldError`.

### NeoForge and mods

- **Modded blocks.** **[run]** `//set mekanism:block_osmium` is "not recognized". `//count`, `//copy`, `//set` and `//distr` over a region that holds a modded block print a stack trace or stop with a `NullPointerException`. The modded chest and block survived: WorldEdit reads the old block for its history before it writes, so the edit stops there. The rest of the region may already be edited; `//undo` ran without error. An edit without history is **[to verify]**.
- **The fix is ADR-029.** **[bytecode]** WorldEdit registers its block types from `Registry.MATERIAL`, and `BukkitAdapter.adapt(BlockType)` and `adapt(ItemType)` look the `Material` up there by full key, with no `minecraft`-only guard. Modded constants in that registry are therefore enough for the lookup; registering the block types alone is not, because a block without a `Material` has no block material. That the rest works with modded constants is **[to verify]**.
- **Unusual properties.** The adapter rejects a `Property` that is not boolean, direction, enum or integer. The test pack has none; ATM10 has one class (`PropertyString` of BrandonsCore). It matters only after ADR-029, and then an exception while the id table is built would stop WorldEdit's setup.
- **Items in hand.** With the adapter on, WorldEdit's click listener converts the held item of any player who clicks, encoding all its components with `getOrThrow()`. A modded item with a component that cannot be saved would log an error per click.
- **Cost.** WorldEdit builds an object for every state of every registered block at start. With ADR-029 that covers all mods, so time and memory must be measured on the pack. ADR-029 Amendment A measured it (about 560 MB more on the test pack) and replaces it: states are built only for the blocks that are used.
- **Block placement.** NeoForge's `setBlockState(pos, state, moved)` equals Paper's four-argument method with `doPlace = true`, apart from the flags that capture placements.

## Decision

1. **Members 1 to 4 are `NmsShimRewriter` rows** under the ADR-012 M5 conditions, for every granted plugin. No Mixin, no member added to a game class.
   - `setBlockState`: `doPlace = true` calls the vanilla method. `false` (WorldEdit with the UPDATE side effect off) must skip only the outer `onPlace`. Setting `captureBlockSnapshots` around the call is not enough by itself: blocks changed by a nested `onRemove` would be captured and never sent to clients. The shim replays the captured nested changes as NeoForge does after an item use, restores the previous flag and list in a `finally`, and has its own GameTest.
   - `setBiome`: arguments are quart coordinates; it shares the cell write of ADR-055 and clamps Y as Paper does.
   - `addFreshEntityWithPassengers`: the vanilla call, with the spawn reason passed to `CreatureSpawnEvent` as `World#spawnEntity` does.
   - `getBukkitEntity`: the one wrapper of the entity (ADR-012 identity rule); null when a mod or plugin refused the spawn, which WorldEdit accepts.
2. **`WorldInitEvent`** fires for each world just before `WorldLoadEvent`, from the same hook, only with a listener. Known difference **[bytecode]**: Paper fires the init event of every start-up world first and the load events afterwards, while Eris fires init and load world by world.
3. **`Server#getTags`** for blocks and items, over a new `bridge-api` read `ItemBridge#tagKeys(String registryId)` returning the tag ids. Approved here; it is `@AnyThread` like `tagValues`, because Paper's `CraftServer#getTags` has no thread check **[bytecode]** and ADR-009 decision 2 says such reads never throw.
4. **`org.spigotmc.WatchdogThread` in the facade**, with Paper's `instance`, `lastTick` and `tick()`. `tick()` moves the server's `nextTickTimeNanos` to now, which is what the vanilla watchdog compares. Served by exact name to full grants only. The architecture rule on class locations (profile `CB_BINDING`) exempts this one class by exact name, because plugins look it up under that name; every other rule of the profile still applies to it, and another class of `org.spigotmc` needs its own ADR. Before building it, check which other granted plugins probe that name.
5. **The database entry becomes `nms = "on"`, `identity = "off"`, `spigot-config` absent, in the last step only**, in the change whose differential passes (ADR-036 item 3a). Consequences: the mapping download on first start and the server-wide facade, as for ProtocolLib. If the mapping file is unavailable the jar loads unremapped and WorldEdit falls back to its generic path, as today.
6. **`//regen` is a separate, last track** (redesigned 2026-12-27, before anything of it was run). WorldEdit builds a second `ServerLevel`, generates the selected chunks in it up to `FEATURES`, and copies the blocks. See "Track F as built".

   **Why adding the missing members of row 8 is not enough** (read in the 7.3.9 bytecode and the NeoForge 21.1.268 sources):
   - *Hang after the command.* `WorldGenRegion#setBlock` calls `ServerLevel#onBlockStateChange`, which queues POI updates on the server. They run after the level is closed and wait for a read that its closed `IOWorker` never answers. A village or a bee nest is enough.
   - *Hang during the command.* WorldEdit's wait (`lambda$regenForWorld$10`) answers "not done" when a chunk failed to load, so it never ends.
   - *Seed ignored.* `ServerLevel#getSeed` returns the server's seed, whatever `//regen <seed>` says.
   - *Blocks not yet used.* `regenForWorld` requires a WorldEdit state for every block id. With states on demand (ADR-029 A6) that fails for any block not used before, vanilla included.
   - *Saving.* The vanilla `ServerChunkCache#close()` saves first, which posts `ChunkDataEvent.Save` under the key of the live dimension.

   **`RegenLevel extends ServerLevel`**, public, in the facade module under a facade prefix. It has the 15-argument constructor WorldEdit calls and ignores the three trailing Bukkit arguments, because Eris gives no world a plugin generator.
   - It uses the live dimension key, the live generator and WorldEdit's temporary storage. It is never put in `MinecraftServer.levels`, ticked or saved, and no `LevelEvent.Load`, `Unload` or `Save` is posted for it. NeoForge's constructor still posts `ModifyCustomSpawnersEvent`.
   - `getSeed()` reads `worldGenOptions` from its own level data. It must not use a field of the subclass: `ChunkMap` calls it while the super constructor runs.
   - `onBlockStateChange` does nothing.
   - It passes null for the random sequences, so the constructor makes new ones in the temporary storage instead of advancing the live ones.

   **One WorldEdit-only class edit** of `PaperweightAdapter`, next to `WorldEditLazyStates`. There are no `NmsShimRewriter` rows, because no other plugin may get a `RegenLevel` for a `ServerLevel`.
   - in `doRegen`: `new ServerLevel` becomes `new RegenLevel`; `createAccess(String, ResourceKey)` becomes a shim that calls `createAccess(String)`; both `close(false)` calls become a shim that closes the light engine and the `ChunkMap` without saving and calls `FakePlayerFactory.unloadLevel`;
   - in `regenForWorld`: `getBlockStateById(Block.getId(state))` becomes the adapter's own `adapt(BlockState)`, which builds the states of a block on first use;
   - in the wait: a failed chunk ends it, and WorldEdit's own check then reports "Failed to generate a chunk";
   - at the start of `doRegen`: a selection above a fixed number of chunks is refused before anything is built. The server stands still meanwhile, so the size is bounded (the wait feeds the watchdog, see "Track F as built"). Track F measures the limit on the pack: the largest that stays under half of the default `max-tick-time`.

   The edit has its own shape check, all or nothing. If it fails, only `//regen` stays unsupported, and the adapter and edits 1 to 5 of ADR-029 A6 are not affected. The two private fields of row 8 become access transformer lines.

   **What the owner accepts.** `//regen` runs the mods' real generation code on whole chunks.
   - `//undo` brings the blocks back, but not data a mod keeps for the whole server. Waystones registers each waystone it generates, also one that lies in a selected chunk but outside the selection, so its list can name waystones that do not exist. Immersive Engineering adds a mineral vein only where none overlaps under that dimension key, so the live key avoids most duplicates **[bytecode]**.
   - The server stands still while the command runs.
   - A mod that throws while generating stops the server, as in normal generation: the game records a fatal error that nothing clears, even though WorldEdit catches the exception.
   - Eris and vanilla code leave the live chunks, POI and entities alone, apart from the blocks and biomes WorldEdit writes. A mod that looks the live level up by its key could still change it; the pack run checks that.
   - With another seed, a mod that seeds the shared generator itself at server start (TerraBlender, in the pack) presumably keeps the regions of the server's seed **[to verify]**.

   Rejected: **a dimension key of its own** (generation code that checks the dimension fails, and mods store data for a dimension that does not exist); **generating on the live level** (POI and structure checks reach the live dimension).
7. **Modded blocks wait for ADR-029**, which moves ahead of the rest of N2. Until then the README says that WorldEdit edits vanilla blocks only and stops at modded ones. (ADR-029 Amendment A tracks 1, 2 and 5 are in; see "Mod blocks with states on demand".)
8. **The game entity holds its wrapper**, as on Paper, for the facade and the plain binding alike.
   - *Slot.* One volatile `Object` field added to `Entity` by the existing `EntityPluginDataMixin`, reached through its duck interface. The type is `Object`, so mods that reflect on `Entity` meet no Bukkit or Eris type; it is never saved or synced.
   - *Contract.* New `bridge-api` method `EntityBridge#retainWrapper(Object wrapper)`, `@AnyThread`, a no-op when the entity is gone. Approved here. `ErisObjects#entity` calls it on every lookup of a non-player, for a new wrapper and a known one; the platform writes only if the slot differs. Players stay in their own map.
   - *Cached handle.* Approved addition (`eris-architect`, 2026-12-25): the `bridge-api` interface `RetainedWrapper`, with `@AnyThread heldBy(Object gameEntity)`. The slot calls it when it takes a wrapper, and the facade's `CraftEntity` implements it to replace its cached handle, as Paper's `setHandle`. Without it the new object of a dimension change would keep the old object, and its level, reachable through the wrapper. The call runs inside `Entity#restoreFrom`, so an implementation only stores the reference: it never throws, blocks or calls the game, a plugin or the bridge. It is internal to Eris, optional, and never called without plugins.
   - *No leak.* `ErisObjects` keeps its weak map, and `McEntity` keeps its weak reference to the entity (the strong one of an entity not yet added is released as today). Only the entity points strongly at the wrapper, so both are collected together.
   - *Dimension change.* The game makes a new object with the same UUID, so a hook at the end of `Entity#restoreFrom` copies the slot, and exits at once when it is null.
   - *No plugins.* The slot stays null: one reference field per entity and one null check per dimension change, no change in behaviour.
   - *Cost with plugins.* A wrapper now lives as long as its entity instead of until the next collection, as on Paper; measure with a plugin that listens to spawns.
   - *Limits.* After a chunk unload and reload the entity is a new object and an unreferenced wrapper is lost, as on Paper. A mod that moves an entity by re-creating it without `restoreFrom` loses it too.

Rejected: Paper identity for WorldEdit (not needed, more Paper-only paths); setting `allow-editing-on-unsupported-versions` for the owner (no block entities, properties or schematics); Mixins that add the members (ADR-012 rule); strong references in `ErisObjects` released by a leave-level event (an entity that never joins, or that a mod drops silently, would leak); a rewrite of WorldEdit's `BukkitEntity` (other plugins keep weak references and metadata by wrapper too).

## Track G as built

Decision 8 is implemented, with two additions: the `RetainedWrapper` interface (now approved in decision 8) and the reuse of a wrapper for its own entity type only. The Paper statements below are from `javap` on build 133.

The plain binding is covered by paper unit tests against the fake bridge, not by GameTests: the GameTest server has the facade. The cost with a plugin that listens to spawns is not measured.

- With the facade the reference is not one way: `CraftEntity` caches its handle strongly. An entity and its wrapper are then a cycle, which is still collected once nothing else reaches it.
- The new object of a dimension change, or of a reload, re-points the wrapper's cached handle, as Paper's `restoreFrom` does with `setHandle`: `CraftEntity` implements `RetainedWrapper`, which the slot calls whenever it takes a wrapper. The old object and its level are not kept. The wrapper's bridge object is not re-pointed: from the removal of the old object until a server-thread call resolves the new one, an off-thread read says the entity is gone.
- A wrapper is reused only for the entity type it was made for: another type under the same UUID gets its own.
- A wrapper marked as never added (a refused spawn) keeps the mark for as long as the entity object lives, so `isValid()` stays false if that same object is added later. Paper's `isValid()` reads the entity's own `valid` field instead of a mark. Before, this needed a plugin holding the wrapper.
- A projectile's wrapper keeps the shooter's wrapper once `getShooter()` resolved it, and with it, under the facade, the shooter's object, for as long as the projectile lives. Paper does the same: `Entity.projectileSource` is filled once and then answered as it is.

## Tracks

Size: S up to about 200 changed lines, M up to about 600, tests included. A, B, C and G are independent.

| Track | Owner | Scope | Size | Acceptance |
|---|---|---|---|---|
| A rows | `paper-plugin-engineer`, GameTest by `neoforge-platform-engineer` | decision 1 | M | a unit test per row; GameTests for `doPlace` true and false with a nested change, biome, entity with passengers and a vetoed spawn |
| B world setup | `paper-plugin-engineer`, bridge read by `neoforge-platform-engineer` | decisions 2 and 3 | S | one event per world, before that world's load event and before its spawn area is prepared; tag ids equal the registry's |
| C watchdog | `paper-plugin-engineer` | decision 4 | S | an edit longer than a short `max-tick-time` does not stop the server; a real hang still does |
| D switch on | `paper-plugin-engineer`, differential by `stability-perf-engineer` | decision 5, after A, B, C and G | S to M | `WorldEditDifferentialTest` with empty lists: adapter loaded, the four adapter-only steps and the prototype's commands equal Paper; `WorldGuardDifferentialTest` green; a real client on the test pack clicks blocks with component-heavy modded items in hand (a filled backpack) with no error and the interaction unchanged; closes the joint acceptance of ADR-017 |
| E modded blocks | `paper-plugin-engineer` | ADR-029 Amendment A tracks 5 and 6, after its sign-off, with a WorldEdit run on the pack in its acceptance, vanilla editing included | L, own plan | `//set`, `//copy`, `//paste`, `//undo` of a modded chest keep its contents; start time and memory recorded |
| F regen | `paper-plugin-engineer`; the two access transformer lines by `neoforge-platform-engineer`; pack run by `stability-perf-engineer` | decision 6 | M | see "Acceptance of track F" |
| G wrapper lifetime (before D) | `neoforge-platform-engineer` (slot, hook), `paper-plugin-engineer` (`ErisObjects`) | decision 8 | S | GameTests with a forced collection, facade and plain: the same wrapper after the collection and after a dimension change; wrapper and entity both collected once the entity is gone; slot null without plugins; `MixinAuditTest`. In D: paste a filled chest minecart, force a collection, `//undo`, `//redo`, `//undo`: none left, no items dropped |

After D the owner has WorldEdit as on Paper for vanilla blocks, without `//regen`. Modded blocks came with ADR-029 Amendment A tracks 1, 2 and 5, before D was switched on.

### Acceptance of track F

- **Unit tests** with the real jar: the edit applies; a changed shape leaves the class as it was and edits 1 to 5 in place; a failed chunk ends the wait.
- **Against Paper**, in the three vanilla dimensions, with and without a seed: the same selection gives the same blocks, and `//undo` restores the region. Features that cross chunk borders can depend on the generation order, so each server runs the command twice first; a position that differs between two runs of the same server is not compared, and the report counts them.
- **On the test pack:**
  - a selection with a village and one with a bee nest complete, and the server ticks normally for a minute afterwards;
  - a modded biome completes with blocks WorldEdit has not used before;
  - no error from a mod;
  - blocks outside the selection, POI and entities of the live dimension are unchanged;
  - every `data/*.dat` file is compared before and after, and each difference is explained;
  - the temporary folder is deleted, also with ModernFix, which gives its stronghold cache a path in it;
  - the `RegenLevel` is collected after a forced collection;
  - the chunk limit is measured and recorded here.
- **Static scan** of the pack's Mixins on `ServerLevel`, `ServerChunkCache` and `ChunkMap`: none may replace per-dimension state of the live level. A first scan (2026-12-27) found three that change a constructor: Moonlight's two act on its own fake levels, and ModernFix's sets the cache path above.
- Then README, `docs/PROGRESS.md` and `docs/compatibility/plugins.md` say that `//regen` works, with the limits of decision 6.

## Consequences

- No bootstrap or `ReleaseManifest` change, one new hook that exits early (`restoreFrom`), two new `bridge-api` methods (`tagKeys`, `retainWrapper`) and one small interface, `RetainedWrapper`.
- The facade loader also takes `net.neoforged.neoforge.common.util.BlockSnapshot` from the game layer, by exact name (`ParentPolicy#FACADE_GAME_CLASSES`): the `setBlockState` shim reads the snapshots NeoForge captures. No overlay consults the list, so plugins see NeoForge no more than before (ADR-013, note on ADR-059). Track F adds `net.neoforged.neoforge.common.util.FakePlayerFactory` in the same way.
- Newer WorldEdit builds inherit the grant (ADR-036 A1). One that calls another CraftBukkit member would fail during an edit instead of refusing at start.
- FastAsyncWorldEdit stays `off`: it needs Paper identity and Paper internals.

## Still to verify

The adapter with a real player (brushes, `//paste` with block updates; the wand and the item in hand were driven by a protocol bot, see "Item in hand with the verdict on"), the prototype against Paper side by side, edits without history over modded blocks, which granted plugins probe `WatchdogThread`, and the state count and start cost with ADR-029.

## Track D as measured

Run on 2026-12-25 on commit `64138a61` plus the track D changes, WorldEdit 7.3.9 granted through `nms-plugins`.

**Ordering: the database verdict waits.** With the mod `Material` constants of ADR-029 track 2 (`ea480629`, in review), the adapter would build the block state table of every mod at start (about 635 MB on the test pack), which the owner rejected, so track 5 (states on demand and the 50,000 state pattern limit) has to be in first. That is necessary and not sufficient. The mod block results below hold only because WorldEdit has no block state for a mod block: reading it throws before anything is written. Once mod blocks have constants and states, WorldEdit may overwrite, move and undo mod containers, and whether their contents survive has not been tested. Before the verdict merges, the mod block commands below have to be run again on a base with tracks 2 and 5, with containers of Mekanism and Sophisticated Storage as well, and the wording of the README, PROGRESS and the database entry checked against the result. The change that sets `nms = "on"` is a separate commit, marked in its message.

**Against Paper** (`WorldEditDifferentialTest`, build 133): adapter enable, the edit commands, block properties and schematics, a sign, a filled chest, an armor stand, biomes, `##logs`, `/feature`, a pasted filled chest minecart with a forced collection before each undo and redo, `WorldInitEvent` order and the `minecraft` tags of blocks and items report the same. `//move -e` of 2,000 and 6,000 blocks into unloaded chunks loses nothing on either server.

**Duplication that Paper has too.** Removing a container minecart drops its contents (`AbstractMinecartContainer#remove`, on Paper as in vanilla), and WorldEdit removes entities that way. `//move -e`, `//cut -e` and the `//undo` of a pasted chest minecart leave the items on the ground while a filled cart still exists. The acceptance text of track G, "none left, no items dropped", is therefore wrong: the carts are removed, and the items drop as on Paper.

**Where Eris differs from Paper**, both a duplication only Paper has: after the `//undo` of a move into chunks nothing else had loaded, Paper leaves the moved armor stand and cow at the target and also restores them; after a long move Paper has rail items on the ground that Eris does not.

**Modded blocks** (Eris with Farmer's Delight, Mekanism, Sophisticated Core and Sophisticated Storage installed; console-driven, not an automated test). **The only mod container edited was the Farmer's Delight oak cabinet**; no Mekanism or Sophisticated Storage block was placed.

- The cabinet never lost its contents to an edit and nothing crashed. `//undo` restored the region after every failed edit.
- **An edit that meets a modded block can stop with an internal error and leave the region half edited.** Seen with `//set`, `//set air`, `//walls`, `//replace <pattern>`, `//cut`, `//move`, `//stack` and `//paste`; `//replace stone dirt` completed around it. `//cut` has then cleared part of the region, and `//move` has moved part of it. Chests in a multi-chunk `//move` were each either at the source or at the target.
- Putting it right depends on `//undo` while the player's history exists. History is held in memory, so a restart is expected to make the partial edit permanent (not tested). A plugin that edits through the API and does not undo on error keeps the partial edit.
- `//undo` and `//redo` write without reading (`EditSession` uses its `bypassHistory` extent). A modded container placed where they write is overwritten and its contents are gone, as a vanilla chest is. The command then reports an internal error although it wrote the blocks. After `//undo` there is nothing left to undo. After `//redo` the history position has not moved: an immediate `//undo` does not revert that redo, and it takes `//redo` again and then `//undo`. With older edits in the history, that immediate `//undo` would presumably revert an earlier edit (not tested). Both were tried on a region of 4 blocks only. No command turns history off.
- Without the grant WorldEdit refuses every edit ("Editing on unsupported versions is disabled"), so turning the verdict on is what first exposes an owner to partial edits.
- Modded blocks named in a command are still "not recognized". A Twilight Forest deer was moved, cut, copied and undone correctly. A modded container entity was not tested.

The commands, for the rerun, as typed in the console after `//world world` and `//toggleplace`, on a row of blocks `0..5,100,0` with filled vanilla chests at 0 and 4, stone at 1, 3 and 5 and the filled mod container at 2: `//pos1 0,100,0`, `//pos2 5,100,0`, then each of `//set glass`, `//set air`, `//replace stone dirt`, `//replace glass`, `//walls glass`, `//cut`, `//move 10 east`, `//move 2 east`, each followed by `//undo`. With the row vanilla and the container at the target: `//move 10 east`, `//stack 1 east`, and `//copy`, `//pos1 10,100,0`, `//paste`. With the container placed after the edit: `//set glass`, place, `//undo`; and `//set glass`, `//undo`, place, `//redo`, `//undo`, `//redo`, `//undo`. Across chunks: chests at `10..25,100,0..3`, the container at 60, `//move 40 east`, `//stack 3 east`, and `//copy`, `//pos1 50,100,0`, `//paste`, counting the filled chests before, after and after `//undo`.

**Recommendation** (at the time; met by the rerun below). Keep the verdict `off` until that rerun shows that mod container contents survive, not merely until track 5 is in.

**Watchdog** (`WorldEditWatchdogTest`, dedicated server, `max-tick-time` 15000; this is the acceptance run of track C). A `//set` of 6.5 million blocks held one tick for 46 s and its `//undo` for 33 s; the server survived both and a main-thread hang afterwards still stopped it. **The acceptance does not hold for a very short limit:** WorldEdit tells the watchdog only while it places blocks, and the side effects it applies when the edit is flushed (lighting, neighbours) run without a tick. With `max-tick-time` 3000 the server was stopped in that phase. This is WorldEdit's code, not Eris's; Paper's own watchdog defaults to 60 s. A large enough edit can stop an Eris server whose `max-tick-time` is shorter than that phase; its length at the default 60000 was not measured.

**Gaps found on the way, outside WorldEdit:** `StorageMinecart#getInventory()` outside an item transfer and `World#addPluginChunkTicket` were not implemented (the tickets are since ADR-066 Amendment A).

**Not verified:** a real client on the test pack clicking with a component-heavy modded item in hand (part of this track's acceptance, so track D is not accepted), the wand and brushes, and the joint acceptance of ADR-017.

## Mod blocks with states on demand (rerun)

Run on 2026-12-25 and 2026-12-26 on commit `60bd3a2d` (ADR-029 Amendment A tracks 1, 2 and 5), WorldEdit 7.3.9 granted through `nms-plugins`, on the 76-mod test pack on a superflat world, driven from the console; not an automated test.

**Containers:** Mekanism basic bin, Sophisticated Storage chest and barrel, Farmer's Delight oak cabinet, each with 7 diamonds, in the row of "Track D as measured" next to filled vanilla chests. After each step the check read the block (or the block entity id and item counts) of the row and its targets, and every item entity.

- `//set glass`, `//set air`, `//replace stone dirt`, `//replace glass`, `//walls glass`, `//cut`, `//move 10 east`, `//move 2 east`, `//stack 1 east` and `//copy` with `//paste`: every command completed, `//undo` gave back the row as it was, and no item entity appeared. No command stopped half-way.
- `//move` carries the container and its contents and leaves nothing behind. `//copy` and `//stack` copy the contents, as they do for a vanilla chest.
- An edit that writes over a container (the container at the target of `//move` or `//stack`, or placed after an edit and hit by `//undo` or `//redo`) removes it with its contents and drops nothing, as for a vanilla chest. `//undo` of the edit that removed it brings it back. A container placed after the edit is in no history and is gone.
- Full block entity NBT and the block state (a non-default `facing`) were compared after `//set glass` and `//undo`, after `//move` and after `//copy` with `//paste`: identical for the bin and the cabinet. The two Sophisticated Storage blocks gain `woodType: "acacia"`; vanilla `/clone` adds the same, so it is the mod's own load code. Items were unchanged.
- Sixteen by four filled chests over several chunks, one of them a Sophisticated Storage chest, kept all 64 through `//move 40 east`, `//stack 3 east`, `//copy` with `//paste` and each `//undo`.
- Mod blocks are now named in commands (`//set`, `//replace`, `//count`). `//set 1`, `//set 35:14` and an MCEdit `.schematic` work.
- `//set ##minecraft:mineable/pickaxe` is refused ("This tag has 139672 block states"), and the same tag works as a mask.

**Cost.** No `BlockState` object existed after start, with 7,979 block types; after the whole run there were 9,683 (the 8,432 of the numeric id file among them), against 238,523 for the full table. Heap in use was about 527 MiB shortly after start and 563 MiB after the run.

**Not covered:** a real client (the wand, brushes, a modded item in hand), a comparison with Paper (which has no mod blocks), machines with side or upgrade settings, Sophisticated Storage upgrades, shulker boxes, double chests and controllers, Sophisticated Backpacks, containers in chunks that are not loaded, a restart between an edit and its check, and `//regen`. The verdict was still `off` at that point.

## Item in hand with the verdict on

Run on 2026-12-26 with the verdict `on` (no `nms-plugins` entry), WorldEdit 7.3.9 and WorldGuard 7.0.12 on the 76-mod test pack on a superflat world, with a protocol bot and the console; not an automated test and not a real client.

- The adapter loaded. With a wooden axe the bot's left and right clicks set the two positions, and `//set` of `stone`, `oak_stairs[facing=east,half=top]`, `mekanism:block_osmium` and `create:andesite_casing` and each `//undo` completed.
- `PaperweightAdapter#adapt(ItemStack)` encodes the component patch eagerly with `getOrThrow()` **[bytecode]**. WorldEdit runs it from its own event bus, which catches and logs a failing handler ("Could not dispatch event") **[bytecode]**, so a failure there is not counted by `FailureBoundary`.
- An operator and a non-operator clicked a block, left and right, 12 times each. Held with contents in the item: a shulker box with diamonds, an enchanted sword, a written book and empty modded items; a Mekanism basic bin with 150 and 168 diamonds; a filled Mekanism fluid tank; a Create toolbox with 128 items; a shulker box of swords with level 255 enchantments and custom data; a large `custom_data` stack; a bundle holding a shulker box with an empty Sophisticated backpack. A Sophisticated Storage shulker box filled by hoppers holds only a storage id in the item. Held empty: a Sophisticated Backpack, a Sophisticated Storage chest (it drops its contents) and an energy cube. No error was logged, the items did not change and both plugins stayed enabled. A shulker box was placed by the right click, as vanilla does, where the next cell was free.
- **A Sophisticated Backpack with contents was not tried**: hoppers did not fill the placed one. Its contents are kept by the mod under a storage id, as for the Sophisticated Storage shulker box.
- 9,943 items of the pack's mods, as default stacks, were each held for one left click on a block: no error.

The encoding uses the game's component patch codec, the one that saves a player's inventory. **[to verify]** a real client, and components that only long play produces.

**Side effect of the verdict.** A server with WorldEdit now has the CraftBukkit facade, so every plugin on it sees facade entities. The run of `EntityStateDifferentialTest` found one member that failed under it: `Mob#setTarget` silently ignored a facade wrapper, because a facade living entity is not an `ErisLivingEntity`. Fixed in the binding (`FacadeTargetTest`).

## Implementation notes (tracks B and C)

**Track B.** `WorldInitEvent` is fired by the binding from the world-load hook, before `WorldLoadEvent`; the hook is subscribed when a plugin listens to either. NeoForge posts `LevelEvent.Load` for the overworld before `setInitialSpawn`, so the event precedes the spawn search and `prepareLevels`, as on Paper. `ItemBridge#tagKeys` is `@AnyThread` (decision 3 first said `@MainThread` by mistake). The platform read is safe on any thread: `MappedRegistry.tags` is a volatile map that a running server replaces and never changes in place. NeoForge clears it in place only when a failed mod registration rolls the registries back, before a server exists. `Server#getTags` reads the ids and then each tag's members, so a call during a data pack reload may mix old and new tags.

**Track C.** The facade's `org.spigotmc.WatchdogThread` holds `instance`, `lastTick` and `tick()`. `lastTick` starts non-zero: WorldEdit's `SpigotWatchdog` calls `tick()` only while `lastTick != 0`, which on Paper the server loop guarantees, and Eris does not tick from the loop. `tick()` calls `CraftServer#erisTickWatchdog`, which needs the access transformer line for `MinecraftServer.nextTickTimeNanos` (platform; the facade compiles with the same file). Of the cached service plugins only WorldEdit and FastAsyncWorldEdit (which stays `off`) name the class.

**Known differences from Paper.**

- Paper fires the init event of every start-up world first and the load events afterwards; Eris goes world by world.
- `Server#getTags` answers blocks and items; `fluids`, `entity_types` and `game_events` throw `UnsupportedOperationException`. A tag is a snapshot of its vanilla members: modded members have no `Material` (ADR-029), so a tag of modded entries only is empty.
- `WatchdogThread` is not a `Thread` and has no `doStart`/`doStop`; `lastTick` moves only when a plugin calls `tick()`.
- `tick()` off the server thread updates `lastTick` only.
- Paper's `tick()` only feeds its watchdog. Vanilla's watchdog reads the tick loop's own next tick time, so `tick()` also stops the server from reporting "Can't keep up!" and from catching up the ticks lost before the call.

The acceptance run of track C is under "Track D as measured": the GameTest server runs no watchdog.

## Track F as built

Implemented as designed in decision 6: `RegenLevel` and `RegenShims` in the facade module (`dev.brms.eris.craftbukkit.regen`), the adapter edit `WorldEditRegen` with its own shape check in the binding, the two access transformer lines, and `FakePlayerFactory` in `ParentPolicy#FACADE_GAME_CLASSES`. `WorldEditRegenTest` (craftbukkit module) applies the edit to the pinned jar's remapped adapter; it needs `local/cache/reobf.tiny`, which is not committed: `:versions:mc-1.21.1:craftbukkit:fetchPaperMappings` fetches it with the hashes pinned in `release.json`, as CI does. Without it the test is skipped, or fails when `ERIS_REQUIRE_SERVICE_PLUGINS=1`.

Choices made while building, not in decision 6:

- The limit is 400 chunks, counted over the bounding box of the selection, so that the check builds nothing (a long diagonal selection is refused earlier than its real chunk count). The player reads "Unable to regenerate chunks. Check console for details."; the reason is in the console.
- The wait edit turns the one `return false` of the failed-chunk branch into `return true`; WorldEdit's own check then reports the failure.
- `StructureCheck`, `StructureManager` and `EndDragonFight` still get the server's seed from the `ServerLevel` constructor. In the sources only locate-type lookups and the dragon fight read it; chunk generation up to `FEATURES` takes the level's seed.

**Chunk limit** (2026-12-27, the development machine, the 76-mod pack, default `max-tick-time` 60000; a selection one block high, so the time is nearly all generation; the live chunks loaded first):

| Chunks | Dimension | Server | `//regen` |
|---|---|---|---|
| 256 | overworld | first `//regen` since start | 14.8 s |
| 400 | overworld | first `//regen` since start | 22.1 s |
| 576 | overworld | warm | 32.4 s |
| 400 | Twilight Forest | warm | 16.0 s |
| 576 | overworld | warm, live chunks of the selection not loaded | 57.9 s |

Half of `max-tick-time` is 30 s, so the limit is 400: it bounds the wait for the generation. The measurements predate the feeding of the watchdog by that wait: every poll of it now moves `nextTickTimeNanos` to now, for at most 5 minutes per `//regen`, so a slower host or a shorter `max-tick-time` does not kill a legal `//regen`, and a wait that never ends is still stopped `max-tick-time` after those 5 minutes. The whole command can take longer, because WorldEdit also loads the live chunks and writes, and it feeds the watchdog while it writes. Two runs at the limit with a selection 61 blocks high (6.2 million blocks), each the first since start, in chunks nothing had loaded: 46.8 s with `max-tick-time` 60000 (another test run was using the machine), and 40.7 s with `max-tick-time` 35000; the server survived both, the second only because the watchdog was fed.

**Against Paper** (`WorldEditDifferentialTest#regenIsTheSameInThreeDimensions`, build 133, a 32 by 32 selection per dimension, with and without a seed, `//undo` after each run: 0 differences to the state before). Two runs of the same selection were not enough to find the positions that depend on the generation order: the seeded overworld then differed from Paper in 127 positions (trees at a chunk border), stable on both servers. Each seed therefore also runs with a selection one chunk larger to the north-west and to the south-east; each server then changes 700 to 1,200 overworld positions on its own. A position that varies on either server is not compared (overworld 1,166 and 1,187 of 65,536; nether 151 and 109; end 0), and every other position is equal.

A rerun on 2026-12-29 (main at `e8a6d8dc`) showed that the repeated runs do not catch every such position: the first run differed in 4 positions of the seeded nether, magma block on Paper and gravel on Eris in all four runs of each server, and the next run of the same build had none. `ore_magma`, `ore_gravel_nether` and `ore_blackstone` replace netherrack only and are in the same generation step, so where two of their blobs from different chunks meet, the chunk decorated first wins. Paper alone shows it: in a later run one of its own repeats put gravel on those 4 positions and another did not. The test now counts apart a nether position that holds magma, gravel or blackstone on one server and another of the three on the other (at most 64), and still requires every other position to be equal.

**On the test pack** (same date, console-driven, not an automated test):

- Selections of 8 by 8 chunks with a taiga village (20 beds and a bell before and after) and with bee nests (3 before, 2 after: features differ with the generation order), and one in `biomeswevegone:maple_taiga` whose blocks WorldEdit had not used, all completed. No error from a mod. A minute later the server ran at 20 TPS. `//undo` brought back a selection set to glass; `//regen -b` completed.
- Twilight Forest regenerated (400 chunks).
- Outside the selections, within two chunks of them: POI unchanged; blocks changed only as neighbour updates of WorldEdit's writes (leaf distance, vines, plants that lost their support and dropped items). A wait of the same length without `//regen` changed flowing lava and bee data.
- `data/*.dat`: the only differences were the game time counters (`raids*.dat`, `tb_global_clock.dat`) and `random_sequences.dat`, whose block loot sequences advance when the writes break plants; the matching items lay in the selections.
- The temporary folder was deleted (ModernFix in the pack). After a forced collection (`jcmd GC.class_histogram`) no `RegenLevel` was left, and the numbers of levels and chunk maps were those from before the first `//regen`.
- The static Mixin scan is the one of decision 6 (constructors); no new scan of the other injections was made.

**Not verified:** a real client running `//regen`; a mod that throws during generation; a chunk that fails to load on a running server (the edited wait is unit-tested); data a mod keeps for the whole server (no waystone was generated in the selections).
