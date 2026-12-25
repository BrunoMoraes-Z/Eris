# ADR-059: WorldEdit 7.3.9 with its v1_21 Paperweight adapter

- Status: **Proposed** (design by `eris-architect`); tracks A, B and C implemented
- Date: 2026-12-25
- Relates to: ADR-012 (facade, M5 row table), ADR-013 (class visibility), ADR-017 (remapper, joint acceptance with N2), ADR-020 (items), ADR-029 (Material extension, proposed), ADR-035 Amendment E (`SpigotConfig` marker), ADR-036 (compatibility database), ADR-055 (biome writes)
- Amends when accepted: ADR-012 M5 item 5 (new rows), ADR-013 (one more overlay name), ADR-036 item 9 (the WorldEdit verdict)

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
| 8 | `LevelStorageSource#createAccess(String, ResourceKey)`, the 15-argument `ServerLevel` constructor, `ServerChunkCache#close(boolean)`; private `MinecraftServer.executor` and `PrimaryLevelData.settings` | `//regen` only | [run] for the first, [bytecode] |
| 9 | modded blocks are not in `Registry.MATERIAL`, so WorldEdit has no `BlockType` for them | any edit that names or reads a modded block | [run] |

`MinecraftServer.getServer()` is already there (ADR-018).

**[run]** A throw-away prototype of rows 1 to 6 (six shims, the event, `getTags`) gave a working WorldEdit: `//set stone`, `//set oak_stairs[facing=east,half=top]`, a sign with text, a chest with items, `//undo`, `//redo`, `//replace`, `//setbiome`, `//set ##logs`, `//copy -e` and `//paste -e` with armor stands, `/schem save` and `//feature minecraft:oak`, with block states and block entity data checked by vanilla commands. On the test pack a smaller set ran: `//setbiome`, `//set ##logs`, `//set ##c:storage_blocks`, `//count`, `//set air`, `//copy -e`, `//paste -e`, `//undo`, `/schem save` and `//feature`, and nothing threw at start; signs, filled chests, `//redo` and pasted entities ran without mods only. The prototype is not committed.

### Paper identity

Not needed. **[bytecode]** `PaperLib.isPaper()` only selects the asynchronous tab-complete listener, the tick counter, block states without a snapshot, and the "use Paper" box. `identity` stays `off`.

`spigot-config` must also stay `off`: the adapter's constructor runs `SpigotConfig.config.set(...)` when that class exists, and the ProtocolLib stub has no `config` field, so the adapter would fail with `NoSuchFieldError`.

### NeoForge and mods

- **Modded blocks.** **[run]** `//set mekanism:block_osmium` is "not recognized". `//count`, `//copy`, `//set` and `//distr` over a region that holds a modded block print a stack trace or stop with a `NullPointerException`. The modded chest and block survived: WorldEdit reads the old block for its history before it writes, so the edit stops there. The rest of the region may already be edited; `//undo` ran without error. An edit without history is **[to verify]**.
- **The fix is ADR-029.** **[bytecode]** WorldEdit registers its block types from `Registry.MATERIAL`, and `BukkitAdapter.adapt(BlockType)` and `adapt(ItemType)` look the `Material` up there by full key, with no `minecraft`-only guard. Modded constants in that registry are therefore enough for the lookup; registering the block types alone is not, because a block without a `Material` has no block material. That the rest works with modded constants is **[to verify]**.
- **Unusual properties.** The adapter rejects a `Property` that is not boolean, direction, enum or integer. The test pack has none; ATM10 has one class (`PropertyString` of BrandonsCore). It matters only after ADR-029, and then an exception while the id table is built would stop WorldEdit's setup.
- **Items in hand.** With the adapter on, WorldEdit's click listener converts the held item of any player who clicks, encoding all its components with `getOrThrow()`. A modded item with a component that cannot be saved would log an error per click.
- **Cost.** WorldEdit builds an object for every state of every registered block at start. With ADR-029 that covers all mods, so time and memory must be measured on the pack.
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
6. **`//regen` is a separate, last track.** It builds a second `ServerLevel` with the key of a live dimension; mods that keep state per dimension or hook that constructor may mix the two. Mod stability comes first, so it stays unsupported (today: an error, no block changed) until a run on the pack shows it is safe. The constructor would need a new row kind that drops the three trailing Bukkit arguments.
7. **Modded blocks wait for ADR-029**, which moves ahead of the rest of N2. Until then the README says that WorldEdit edits vanilla blocks only and stops at modded ones.

Rejected: Paper identity for WorldEdit (not needed, more Paper-only paths); setting `allow-editing-on-unsupported-versions` for the owner (no block entities, properties or schematics); Mixins that add the members (ADR-012 rule).

## Tracks

Size: S up to about 200 changed lines, M up to about 600, tests included. A, B and C are independent.

| Track | Owner | Scope | Size | Acceptance |
|---|---|---|---|---|
| A rows | `paper-plugin-engineer`, GameTest by `neoforge-platform-engineer` | decision 1 | M | a unit test per row; GameTests for `doPlace` true and false with a nested change, biome, entity with passengers and a vetoed spawn |
| B world setup | `paper-plugin-engineer`, bridge read by `neoforge-platform-engineer` | decisions 2 and 3 | S | one event per world, before that world's load event and before its spawn area is prepared; tag ids equal the registry's |
| C watchdog | `paper-plugin-engineer` | decision 4 | S | an edit longer than a short `max-tick-time` does not stop the server; a real hang still does |
| D switch on | `paper-plugin-engineer`, differential by `stability-perf-engineer` | decision 5, after A, B and C | S to M | `WorldEditDifferentialTest` with empty lists: adapter loaded, the four adapter-only steps and the prototype's commands equal Paper; `WorldGuardDifferentialTest` green; a real client on the test pack clicks blocks with component-heavy modded items in hand (a filled backpack) with no error and the interaction unchanged; closes the joint acceptance of ADR-017 |
| E modded blocks | `paper-plugin-engineer` | ADR-029, after its sign-off, with a WorldEdit run on the pack in its acceptance, vanilla editing included | L, own plan | `//set`, `//copy`, `//paste`, `//undo` of a modded chest keep its contents; start time and memory recorded |
| F regen | `neoforge-platform-engineer` | decision 6 | M | pack run: no mod error, the live dimension unchanged |

After D the owner has WorldEdit as on Paper for vanilla blocks, without `//regen`. After E, for modded blocks.

## Consequences

- No bootstrap or `ReleaseManifest` change, no new hook without plugins, one new `bridge-api` read.
- The facade loader also takes `net.neoforged.neoforge.common.util.BlockSnapshot` from the game layer, by exact name (`ParentPolicy#FACADE_GAME_CLASSES`): the `setBlockState` shim reads the snapshots NeoForge captures. No overlay consults the list, so plugins see NeoForge no more than before (ADR-013, note on ADR-059).
- Newer WorldEdit builds inherit the grant (ADR-036 A1). One that calls another CraftBukkit member would fail during an edit instead of refusing at start.
- FastAsyncWorldEdit stays `off`: it needs Paper identity and Paper internals.

## Still to verify

The adapter with a real player (wand, brushes, `//paste` with block updates), the prototype against Paper side by side, edits without history over modded blocks, which granted plugins probe `WatchdogThread`, and the state count and start cost with ADR-029.

## Implementation notes (tracks B and C)

**Track B.** `WorldInitEvent` is fired by the binding from the world-load hook, before `WorldLoadEvent`; the hook is subscribed when a plugin listens to either. NeoForge posts `LevelEvent.Load` for the overworld before `setInitialSpawn`, so the event precedes the spawn search and `prepareLevels`, as on Paper. `ItemBridge#tagKeys` is `@AnyThread` (decision 3 first said `@MainThread` by mistake). The platform read is safe on any thread: `MappedRegistry.tags` is a volatile map that a running server replaces and never changes in place. NeoForge clears it in place only when a failed mod registration rolls the registries back, before a server exists. `Server#getTags` reads the ids and then each tag's members, so a call during a data pack reload may mix old and new tags.

**Track C.** The facade's `org.spigotmc.WatchdogThread` holds `instance`, `lastTick` and `tick()`. `lastTick` starts non-zero: WorldEdit's `SpigotWatchdog` calls `tick()` only while `lastTick != 0`, which on Paper the server loop guarantees, and Eris does not tick from the loop. `tick()` calls `CraftServer#erisTickWatchdog`, which needs the access transformer line for `MinecraftServer.nextTickTimeNanos` (platform; the facade compiles with the same file). Of the cached service plugins only WorldEdit and FastAsyncWorldEdit (which stays `off`) name the class.

**Known differences from Paper.**

- Paper fires the init event of every start-up world first and the load events afterwards; Eris goes world by world.
- `Server#getTags` answers blocks and items; `fluids`, `entity_types` and `game_events` throw `UnsupportedOperationException`. A tag is a snapshot of its vanilla members: modded members have no `Material` (ADR-029), so a tag of modded entries only is empty.
- `WatchdogThread` is not a `Thread` and has no `doStart`/`doStop`; `lastTick` moves only when a plugin calls `tick()`.
- `tick()` off the server thread updates `lastTick` only.
- Paper's `tick()` only feeds its watchdog. Vanilla's watchdog reads the tick loop's own next tick time, so `tick()` also stops the server from reporting "Can't keep up!" and from catching up the ticks lost before the call.

**Still open.** The acceptance run of track C on a dedicated server (short `max-tick-time`, a long edit survives, a real hang still stops) has not been done: the GameTest server runs no watchdog.
