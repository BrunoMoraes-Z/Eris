# ADR-068: Worlds created, loaded and unloaded by plugins

- Status: Accepted (owner, 2026-12-28); design by `eris-architect`. Tracks T1 and T2 are implemented (see "T1 as built" and "T2 as built"); creating is switched off by default. The choices of the last section are the owner's
- Date: 2026-12-28
- Relates to: ADR-009 (threads), ADR-012 (facade), ADR-015 (world names), ADR-032 (`eris.toml`), ADR-033 (plugin generators), ADR-055 (game rules, world folder), ADR-058 (Multiverse), ADR-059 (`RegenLevel`), ADR-064 (portals); ARCHITECTURE 4, 6.2, 8.3, 8.4, 9.2
- Evidence: **[verified]** was read in the NeoForge 21.1.268 patched sources, in Paper 1.21.1 build 133 (decompiled locally), in the Multiverse-Core sources at tag 5.9.0, or in the public repositories of Youer (`1.21.1`), Arclight (`FeudalKings`) and Infiniverse (`1.21.1`). **[scan]** is a constant-pool scan or decompiled class of the 76-mod test pack. **[to verify]** is for the implementer. Nothing was run

## Context

`Server#createWorld` and `unloadWorld` do not exist on Eris, so Multiverse-Core 5.9.0 loads and lists worlds but `/mv create`, `import`, `load`, `unload`, `delete`, `clone` and `regen` fail (ADR-058 section 6). ADR-033 made this the first prerequisite of plugin generators.

Even the first step fails: `new WorldCreator(name)` calls `UnsafeValues#getMainLevelName` **[verified]**, which `ErisUnsafeValues` does not implement.

A created world is a new `ServerLevel` in a server full of mods. Mod stability comes first, so the design changes nothing for existing dimensions, and nothing at all until a plugin asks.

## Facts

### The game and NeoForge [verified]

- `createLevels` builds each level, puts it in `MinecraftServer.levels` and posts `LevelEvent.Load`. A level that does so later is ticked and saved like the others: `forgeGetWorldMap()` and `markWorldsDirty()` are public (deprecated, "internal"), and the tick loop runs over an array rebuilt after `markWorldsDirty`.
- The dimension (`LEVEL_STEM`) registry is **not** sent to clients. `DIMENSION_TYPE` is, during configuration. Login and respawn packets name a level key and a dimension type. A client therefore enters an unknown level as long as its *type* existed when it joined. The list of levels in the login packet feeds command suggestions.
- `Registries.LEVEL_STEM` and `Registries.DIMENSION` have the same id, `dimension`.
- `level.dat` of the main world stores every entry of the `LEVEL_STEM` registry, and `createLevels` makes a level of each at the next start.
- The vanilla folder of a key other than the three is `<access>/dimensions/<namespace>/<path>`.
- Biome modifiers are applied once, before `ServerAboutToStart`, to the biomes of the registry; then each registered generator gets `refreshFeaturesPerStep()`.
- `ServerLevel#getSeed`, the structure check, the structure manager, `findNearestMapStructure` and `ChunkStatusTasks#generateStructureStarts` read the seed or the structure flag of the **server's** world data.
- `prepareLevels` restores forced chunks (vanilla's and `ForcedChunkManager`'s) at start only.
- `ServerLevel#saveLevelData` writes a level's dragon fight into the **server's** world data.
- `ChunkMap#tick` unloads nothing while `noSave` is set. A drain that waits for `hasWork()` would never end.
- `ServerLevel#close` always saves chunks and entities, but not the saved data of mods (`DimensionDataStorage`). The server drains first and saves everything after.
- The seed is not part of a generator: `ChunkMap` makes the noise state and the structure state from `level.getSeed()`, and `NoiseBasedChunkGenerator` holds only its settings and biome source.
- The overworld's registered generator follows the `level-type` of the main world: on a flat server it is flat.
- **`keepInventory` is read twice, in two levels.** `Player#dropEquipment` asks the level of the death, `ServerPlayer#restoreFrom` the level of the respawn. With one set of rules both agree. If they differ, a player who dies where the rule is on and respawns where it is off keeps nothing and drops nothing: the items are gone.

### The mods [scan]

- **Applied Energistics 2** adds its spatial level at the end of `createLevels`: constructor, `levels.put`, `LevelEvent.Load`, no `LEVEL_STEM` entry. So the pack already runs with an unregistered level.
- **Infiniverse**, inside Ars Nouveau, creates levels while the server runs, with the same map and `markWorldsDirty`. So the pack's mods already meet levels that appear late. It does register a stem, by unfreezing the registry, and removes it by rebuilding private registry fields by reflection.
- **TerraBlender** prepares each registered generator at server start, with the server's seed. The state sits in the `ParameterList`, which biome sources made from the same preset share, and is written once: later calls are ignored.
- 11 mods other than Infiniverse name `LevelEvent.Load` and 17 name `Unload` (client classes included), among them AE2, Create, Immersive Engineering, Mekanism and Sophisticated Core. AE2's tick handler also listens to `ChunkEvent.Unload`.
- 50 jars (nested ones counted) read `getGameTime()`, in 509 classes. All levels share one game time on NeoForge, so mods may compare times taken in different dimensions.
- No mod but AE2 and Infiniverse names `DerivedLevelData`, both to build a level.

### Paper [verified]

- Order in `createWorld`: refuse before the worlds are loaded; return the world when name and key both match it, throw when only one does; open `<container>/<name>` with its own `session.lock`; read or make its `level.dat`; build the level; register; `WorldInitEvent`; initial spawn; spawn chunks; `WorldLoadEvent`.
- The key is `creator.key()`: `minecraft:<name>`, lower case, spaces as `_`.
- The folder holds `level.dat`, `uid.dat`, `data` and `region`, with `DIM-1` or `DIM1` in between for a nether or an end.
- Each world has its own game rules, difficulty, time, weather, spawn and border. All dimensions share the random sequences of the overworld.
- A world whose `uid.dat` is already in use is not loaded and `createWorld` answers null.
- `unloadWorld` answers false for null, for the overworld, with players inside and when `WorldUnloadEvent` is cancelled. It then saves if asked, closes and forgets the level.
- **Paper does not load created worlds at start.** The plugin that made one calls `createWorld` again.

### Multiverse-Core 5.9.0 [verified]

- A folder counts as a world when it has two of `level.dat`, `DIM1`, `DIM-1`, `paper-world.yml`, `data`, `entities`, `poi`, `region`, looked up in `<container>/<name>`. The vanilla layout for a custom key would fail this test.
- On enable it calls `createWorld` for each autoload world, with name, key, environment, seed and generator only. **World type, generator settings and the structures flag are not passed**: the world must remember them itself.
- `delete` calls `unloadWorld(world, false)` and deletes `World#getWorldFolder()` at once. `regen` is delete, then create with the same key.
- `clone` calls `World#save` with flush, copies the folder without `uid.dat` and `session.lock`, creates, then resets border and game rules unless told to keep them. If game rules were shared, that would reset the rules of the whole server.
- An exception from `createWorld`, or null, becomes an error message and a stack trace in the log. Nothing else breaks.

### The reference projects [verified]

| | Youer | Arclight | Infiniverse |
|---|---|---|---|
| Stem | decoded again from the world preset; biome modifiers applied again; code of its own for TerraBlender and Lithostitched | the server's own stem (the world type is ignored) | given by the mod |
| Storage | `<container>/<name>` | `<container>/<name>` | main world |
| Registry | not registered | not registered | registered |
| `LevelEvent.Load` | after the spawn chunks | when registered, after the initial spawn | when registered |
| `LevelEvent.Unload` | none in `unloadWorld` | posted after the level left the map | after the level left the map; the level is never closed |

Adopted: Paper's layout and order, Arclight's use of the server's stem, no registration (AE2, Youer, Arclight), Infiniverse's public map calls. Avoided: a second decoding that needs code per worldgen mod (Youer), a missing or late `Unload` (Youer, Arclight), registry reflection (Infiniverse; forbidden here). Only behaviour was studied, no code is copied.

## Decision

### 1. A level of its own class, not registered as a dimension

`RuntimeLevel extends ServerLevel`, in `versions/*/platform`, as `RegenLevel` does in the facade. It is built on the server thread with an existing dimension type, put in the live map with `forgeGetWorldMap().put`, then `markWorldsDirty()`. The map is never replaced by a copy, because AE2 and Infiniverse write to it.

It is **not** added to the `LEVEL_STEM` registry. Registering would write the world into the main `level.dat`; the next start, also of official NeoForge without Eris, would create it by itself, in another folder and with the server's seed.

`RuntimeLevel` overrides:

| Method | Why |
|---|---|
| `getSeed` | the world's own. The superclass constructor calls it, so it must read the level data, never a field of the subclass |
| `save` | also writes the world's `level.dat`. The server's save loop, `/save-all` and the stop then need no Eris code, and it works after the plugins and the bridge are closed |
| `close` | also releases the storage and its lock |
| `setDefaultSpawnPos` | stores in its own data, moves its own spawn ticket, tells its own players only (vanilla tells everybody) |
| `onBlockStateChange` | off the server thread, vanilla queues a point of interest update that would run after an unload and wait for ever (ADR-059). The override queues a task that does nothing once the level is closed |

Two Mixins make the world options its own: one on the `worldGenOptions()` calls in the constructor and in `findNearestMapStructure` of `ServerLevel`, one on the call in `ChunkStatusTasks#generateStructureStarts`. Both are `@ModifyExpressionValue` and return the original unless the level is a `RuntimeLevel`.

### 2. Clients

Only the dimension types of the overworld, nether and end are used. Every client has them, vanilla and NeoForge alike, so nothing is synced and Eris registers no payload (8.4). Known limit: players already online do not get the new name as a suggestion in vanilla commands until they join again.

### 3. Terrain: the server's own generator

| Asked for | Generator |
|---|---|
| `NETHER`, `THE_END` | **the same instance** the server's dimension uses |
| `NORMAL` environment, type `NORMAL` | **the same instance** as the server's overworld, unless that is flat, debug, or noise with the settings `minecraft:amplified` or `minecraft:large_biomes`; then the `NORMAL` world preset |
| type `AMPLIFIED`, `LARGE_BIOMES` | the world preset |
| type `FLAT` | flat, from `generatorSettings` |
| a `ChunkGenerator` or `BiomeProvider`, from the creator or from `bukkit.yml` | refused with an exception until ADR-033 is built |
| environment `CUSTOM` | refused, as on Paper |

A generator taken from a preset gets `refreshFeaturesPerStep()` first. An overworld changed by a data pack is used as it is, as on Paper.

The seed belongs to the level, so the same instance serves two levels, and biome modifiers, TerraBlender and data packs are already applied to it. No code per worldgen mod is needed.

- Consequence: TerraBlender's layout of mod biome *regions* follows the main seed in every world. The terrain and the biomes inside a region follow the world's own seed.
- TerraBlender prepared only the registered generators. In a world made from a preset, mod biomes may be missing or have vanilla surfaces. That includes a `NORMAL` world on a server whose main world is flat. **[to verify]**
- Refusing a generator is on purpose. Normal terrain in a world meant to be void or plots cannot be undone.

### 4. Folder and `level.dat`

`<container>/<name>`, as Paper: `region`, `entities`, `poi` and `data` directly inside, or in `DIM-1` or `DIM1`. A subclass of `LevelStorageAccess` overrides `getDimensionPath`; its constructor needs one access transformer line. Saved data that mods keep through `level.getDataStorage()`, and NeoForge's level attachments, land in this folder. Folders made by Paper can be imported, and the reverse, as far as their blocks exist there.

`level.dat` holds the world's own data. Three points are easy to get wrong:

- **Write** the dimensions as the three vanilla ones, with this world's own stem at its place. The game's own call would write all dimensions of the server, and a flat world would come back as normal terrain.
- **Write** a `NORMAL` world, a nether and an end as the *vanilla preset*, not as the server's generator. Paper can then read it.
- **Read** the stem from the file directly. `WorldDimensions#bake` prefers the server's registry over the file. A stem that is the vanilla default is treated as type `NORMAL` in section 3, so a normal world stays normal on a flat server; any other is used as stored. The seed and the structures flag also come from the file and win over the creator, as on Paper.

A `level.dat` that cannot be read, not even its backup, and one of a newer version are refused, and the folder is left untouched.

**Refused names:** outside the container, inside or around the folder of a loaded world, and the server's own folders (`mods`, `config`, `plugins`, `libraries`, `logs`, `crash-reports`, `defaultconfigs`, `versions`, `cache`, `.eris`), without regard to case.

### 5. What is shared and what is the world's own

| | Created world | Other dimensions (unchanged) |
|---|---|---|
| Game time (world age) | **the server's** | the server's |
| Time of day, weather | own | the overworld's |
| Game rules, difficulty | own; a new world starts with the defaults and `EASY`, as on Paper | the server's |
| Rule `keepInventory` | **the server's** | the server's |
| Spawn, border | own | the overworld's |
| Random sequences, maps, scoreboards | the overworld's | the overworld's |

The level data wraps a `PrimaryLevelData`. Game time is the one value answered from the overworld. Paper gives each world its own, but a mod that stores a time in one dimension and compares it in another would wait for days, or finish at once. `World#getGameTime` therefore differs from Paper.

**`keepInventory` stays the server's**, because a different value in one world destroys items (see Facts). One hook in `restoreFrom` would cover the game's inventory, but not mods: Curios, Tombstone and Twilight Forest read the rule too **[scan]**. The world's `GameRules` object answers this one rule from the server's, without a Mixin. A plugin that writes it in a created world is ignored with one WARN per world, as for difficulty in ADR-058. A plugin can still keep a player's items through `PlayerDeathEvent`, subject to ADR-044.

Consequences for existing code: `McWorld#setSpawn` and `setDifficulty` refuse everything but the overworld (ADR-058), `generatesStructures` reads the server's data, and `McWorldWrites#setGameRule` calls the rule's server-wide callback, which for `spawnChunkRadius` moves the *overworld's* ticket. Each needs a branch for a `RuntimeLevel`. `/gamerule` and `/difficulty` keep changing the server's values only.

The client is told the overworld's border at every dimension change (`PlayerList#sendLevelInfo`), so a small Mixin there sends the world's own, and the border's changes go to its own players.

### 6. Creating

1. Checks, each before anything is written: worlds are loaded, server thread, creation is switched on, name, key, folder, duplicate `uid.dat`, generator.
2. Open the storage, read or make the level data, build the level.
3. Put it in the map, `markWorldsDirty`, make the bridge object.
4. `WorldInitEvent`.
5. **`LevelEvent.Load`.** Before the initial spawn, as `createLevels` does for the overworld, so that mods know the level before its first chunk.
6. A new world gets its initial spawn from the game's own method, which also asks mods (`LevelEvent.CreateSpawnPosition`).
7. Forced chunks are restored, vanilla's and NeoForge's, and the spawn switches are set.
8. The spawn ticket is added. Paper waits here until all spawn chunks are ready. Eris lets them load over the next ticks, because the server stands still meanwhile.
9. `WorldLoadEvent`.

**A failure anywhere rolls back:** the level leaves the map, `LevelEvent.Unload` is posted if `Load` was, the level and its storage are closed. The folder stays. A mod that throws in its `Load` listener must not leave a half-made level that ticks.

`createWorld` is allowed during a level tick, for example from a portal event, because the tick loop runs over an array. It is refused while the server saves its levels, where a plugin can be called from inside a loop over the map.

**Names.** The Bukkit name is the creator's, exactly; it does not go through the table of ADR-015. A name or key that belongs to a loaded dimension follows Paper's rule. `McWorlds` must use the storage's folder for `uid.dat` and `getWorldFolder`, not the main level's.

### 7. Restart

As on Paper, Eris does not load created worlds by itself; the plugin does, in `onEnable`. On Eris that is `ServerStartingEvent`: the levels exist, no player is in, and mods that go through all levels in `ServerStartedEvent` see the new ones.

- Without the plugin, or without Eris, the folder is simply not loaded, and the main world is unaffected.
- A player who logged out in a world that is no longer loaded appears in the overworld at the same coordinates, with a WARN. That is what official NeoForge does when a mod's dimension is gone. **[to verify]** what Paper does.

### 8. Unloading

`unloadWorld` answers false, and changes nothing, unless Eris created the level. So **a mod's dimension, the nether and the end can never be unloaded, and `/mv delete` cannot delete their folder.** Paper would unload its nether. Players inside: false.

The call must be finished when it returns, because Multiverse deletes the folder next. Infiniverse's way, at the end of the tick, is not possible. During a level tick it is refused with an exception: the tick loop would go on to tick a closed level. Two listeners that exist while plugins run, on `LevelTickEvent.Pre` (first) and `Post` (last), set and clear one flag. It is also refused while `isCurrentlySaving()`, like creating. Commands and scheduler tasks run outside both.

1. The binding fires `WorldUnloadEvent`; a cancel answers false. Then the checks run again, since a listener may have moved a player.
2. `noSave` is cleared, or nothing would unload. Without `save`, the discard flag (below) is set.
3. The tickets are removed and the chunks drained, as the server does at stop, in slices with a time limit (the reasoning of `ServerStopMixin`), with the watchdog fed (ADR-059). Mods get their chunk, block entity and entity unload events. **This happens without `save` too:** otherwise the machines of mods that clean up on these events would live on in a dead level.
   **With `save`, the full save comes now, not before:** mods write to their saved data while chunks unload, and `close` does not store it.
4. `LevelEvent.Unload`, with the level still in the map, as at server stop.
5. The level leaves the map, `markWorldsDirty`, and is closed: region files, then `session.lock`. On Windows one open file is enough to make the delete fail.
6. The bridge and binding objects are dropped. `McWorlds.all` keeps an unloaded world today; after `/mv regen` it would answer with the old UUID and seed.

If the drain does not finish in time:

- with `save`, the level stays loaded and works on. What left memory was saved, so nothing is lost. Its spawn, forced-chunk and plugin tickets (ADR-066 Amendment A) are added again, one WARN is logged, the answer is false;
- without `save`, the unload goes on with steps 4 to 6 and one WARN. A level that has begun to discard must never return to service: some of its chunks would be old and some new, which doubles or loses items. That closing with chunk work left cannot hang is **[to verify]**; WorldEdit's `//regen` and Paper close without a drain.

**`save = false` must discard**, because plugins that reset an arena unload without saving and load again. But the drain and `close` both save. A flag on the level therefore stops three writers, each by one Mixin that tests for a `RuntimeLevel` first: the `isUnsaved()` test in `ChunkMap#save` answers false, and the `simpleRegionStorage.write` calls in `EntityStorage#storeEntities` and `SectionStorage#writeColumn` answer a finished future. Only the write call may be skipped: `writeColumn` also clears the list of changed columns, and without that `hasWork()` stays true and the drain never ends. What an autosave wrote before stays written, as on Paper; `World#setAutoSave(false)` prevents that.

At server stop nothing of this runs. The game saves, posts `Unload` for and closes the level like any other.

### 9. Mods and a level that comes and goes

- Data that a mod keeps by dimension key outside the level (claims, waystones, maps) outlives a deleted world and applies again to one with the same key. Eris cannot know it. To be documented for owners.
- A created `THE_END` has no dragon fight: the constructor makes one for the key `the_end` only. Eris must not add it as Paper does, because it would be saved over the real one.
- `Level` objects held after an unload leak memory. The pack test looks for them.

### 10. Portals

The game compares keys, not types **[verified]**. In a created world an obsidian frame cannot be lit, and a portal in a created nether leads to the main nether. Paper compares the kind of world. A later track adds a `@ModifyReturnValue` on `BaseFireBlock#inPortalDimension` and a value hook on the destination key in `NetherPortalBlock` and `EndPortalBlock`, each only for a `RuntimeLevel`. Links between pairs (`foo` and `foo_nether`) are the work of Multiverse-NetherPortals, through the events of ADR-064.

### 11. Switch

`[plugins] create-worlds` in `eris.toml`. Off: `createWorld` throws, naming the key, before anything is written. It never affects existing dimensions.

## `bridge-api`

```java
/** GameBridge#worldLifecycle(): worlds a plugin creates and unloads. */
public interface WorldLifecycle {
    @MainThread WorldCreation create(WorldRequest request);
    /** Whether unload would be tried: created by create, loaded, empty of players. */
    @MainThread boolean canUnload(String worldKey);
    /** Synchronous. False when nothing changed. Throws during a level tick. */
    @MainThread boolean unload(String worldKey, boolean save);
}

public record WorldRequest(String name, String key, WorldEnvironment environment, long seed,
        Terrain terrain, String generatorSettings, boolean structures, boolean hardcore,
        boolean keepSpawnLoaded) {
    public enum Terrain { NORMAL, FLAT, AMPLIFIED, LARGE_BIOMES }
}

public sealed interface WorldCreation {
    record Ready(WorldBridge world) implements WorldCreation {}
    record Refused(Reason reason, String detail) implements WorldCreation {}
    enum Reason { SWITCHED_OFF, NO_WORLDS_YET, SAVING, NAME, NOT_A_FOLDER, NAME_OR_KEY_TAKEN,
        DUPLICATE_UID, LOCKED, UNREADABLE, FAILED }
}
```

- `WorldHooks#init()` with `WorldInit(WorldBridge)`: today `WorldInitEvent` comes from the load hook; here the spawn lies between them. For other dimensions it fires right before `load`, as now.
- `WorldUnload` gets `boolean requested`. The binding then drops its objects without firing a second `WorldUnloadEvent`.
- `WorldBridge`: `save(boolean flush)`, `autoSave()`, `autoSave(boolean)`. Its Javadoc of `setSpawn` changes.
- The binding turns a refusal into Paper's exception or null (`DUPLICATE_UID`, `UNREADABLE`), and refuses generators itself: `bridge-api` does not know them until ADR-033.
- No Minecraft or Paper type crosses (6.2). New methods default to "unsupported" until the platform implements them, then become abstract.

## Tracks

In order; T3 and T4 can run in parallel after T2. The switch stays off until T6 has passed.

| Track | Owner | Content | Size | Main risk |
|---|---|---|---|---|
| **T1** Storage and level data | `neoforge-platform-engineer` | contracts; storage access; level data; reading and writing `level.dat`; name rules; the `eris.toml` key in `eris-meta`, with `server-loader-engineer` | M | a wrong stem on reload destroys a world's look for good |
| **T2** Create | `neoforge-platform-engineer` | `RuntimeLevel`, the two option Mixins, section 6 with rollback, `McWorlds` | L | mods that meet a late level; a stall on the main thread |
| **T3** Unload | `neoforge-platform-engineer` | section 8, the three discard Mixins | L | hangs, leaks, data loss |
| **T4** Own settings | `neoforge-platform-engineer` | rules, difficulty, spawn, weather, border and its Mixin | M | a write that reaches the overworld |
| **T5** Binding | `paper-plugin-engineer` | `createWorld`, `unloadWorld`, `getMainLevelName`, `World#save`, `isAutoSave`, `setAutoSave`, exceptions, events, the `bukkit.yml` refusal, facade | M | event order |
| **T6** System | `stability-perf-engineer` | below | M | |
| **T7** Portals | `neoforge-platform-engineer` | section 10 | S | a mod that hooks the same methods |
| **T8** Generators | `eris-architect` first | ADR-033: void and plot worlds | L | plugin code on worker threads |

### Acceptance

- **T1, unit and GameTests:** a normal world made and read on a server whose main world is flat is normal; a flat world, one without structures and one with its own seed come back the same; the written file holds three dimensions; a file with an unknown mod generator is read; a broken file is refused and unchanged; every refused name; `NETHER` lands in `DIM-1`.
- **T2 GameTests:** `Load` once and before the first chunk; the level ticks and is saved by `/save-all`; two worlds with one generator and different seeds differ, and the overworld's chunks are the same with and without them; `/locate` agrees with the generated structures; a listener that throws leaves no level, no lock and no file handle; the main `level.dat` does not name the world. Each Mixin has its audit test (8.3).
- **T3 GameTests:** `Unload` once, after all chunk unloads; the folder can be deleted at once **on Windows**; `save = false` keeps blocks, entities and points of interest of the last save; `save = true` keeps the last change; unload and load again 20 times without a leaked level after a forced collection; data a mod marks as changed in its chunk unload listener is saved; a drain that runs out of time, with and without `save`; refused with a player, for the nether, for a mod's dimension, during a level tick and during a save; a block changed off-thread right before the unload does not hang the server.
- **T4 GameTests:** each setting written in a created world leaves the overworld and its players as they were, and the reverse; values survive a reload; a death in a created world with a respawn in the overworld, with `keepInventory` on and off, neither loses nor doubles an item.
- **T6:** `CreateWorldDifferentialTest` with a fixture plugin against Paper: answers, exceptions, event order, folder contents, restart. `MultiverseWorldsTest` with the real jar: create in each environment, flat, restart with autoload, import of a folder Paper made, clone, unload, load, regen, delete. A real-protocol client enters and leaves a created world. On the test pack: create, visit, ten minutes of soak, unload, stop and restart; machines of AE2, Create, Mekanism and Immersive Engineering placed in it before the unload; a death there with Curios and Tombstone items; no new WARN or ERROR; then the same world folder booted by official NeoForge.
- **Performance:** with no created world, one type test per hook and no allocation; the no-plugin parity tests are unchanged. A created world costs what a mod's dimension costs.

## Risks

| Risk | Answer |
|---|---|
| A mod caches the list of levels at start | the pack already has late levels (Infiniverse); soak on the pack; the switch |
| Another mod's Mixin in `ServerLevel` expects a registered dimension | AE2's level has none either; pack run. ATM10 later |
| A stop with a created world hangs | the game's own path, plus `ServerStopMixin`; tested in T6 |
| Creating stalls the server | the search for a spawn loads chunks; measured on the pack in T2, the watchdog is fed |
| NeoForge changes the two deprecated methods | the version is pinned; both calls live in one class |
| Items lost at a death between two worlds | `keepInventory` is the server's; tested with Curios and Tombstone |
| Data loss by delete | only created worlds can be unloaded, and the name rules |

## Consequences

- Multiverse-Core works for vanilla-type worlds after T6. Void and plot worlds wait for T8, portals for T7.
- `/mv clone` of `world` copies the whole main folder, with the nether, the end and all mod dimensions inside it, because NeoForge keeps them there. `/mv clone` of the nether, the end or a mod's dimension fails: Multiverse looks for them in the container.
- Differences from Paper: game time and `keepInventory` are shared; spawn chunks are not waited for; only created worlds unload; no dragon fight; no plugin generators yet.
- Item 1 of ADR-033's prerequisites and the open point of ADR-058 section 6 are designed here.

## Options rejected

1. **Main world storage (`world/dimensions/...`), as Infiniverse.** Multiverse would find no folder to import, clone or load after a restart.
2. **Register in `LEVEL_STEM`.** See section 1.
3. **Copy-on-write level map, as Paper.** Needs a non-final field and breaks mods that hold the map.
4. **`DerivedLevelData`.** Cheapest and closest to a mod's dimension, but game rules reset by `/mv clone` would hit the whole server, and spawn, weather and seed would have no place.
5. **Own game time, as Paper.** See section 5.
6. **Load created worlds at start by Eris.** Paper does not; the world would come back after its plugin was removed.
7. **Write a data pack and ask for a restart.** Safest for mods, but it is not what `createWorld` promises.

## T1 as built

`versions/*/platform`, package `world`: `WorldNameRules`, `RuntimeStorageAccess`, `LevelDatFile`, `WorldStems`, `RuntimeLevelData`, `PluginWorld` (the entry point for T2). Points that section 4 left open:

- The stored stem and the running stem are kept apart. The stored one is written back exactly as read.
- The `level.dat` of a new world is written before `PluginWorld#open` returns, so that no chunk can exist without the options it was made with.
- A world with the server's terrain is marked in `level.dat` (`Data.ErisServerTerrain`, the environment), so that a data pack that changes the `NORMAL` preset cannot make it look like a custom stem. Without the mark (a folder from Paper) it is decided by content.
- "A file with an unknown mod generator is read" holds for **other** dimensions. When the world's **own** stem does not decode completely (an unknown generator, block or biome, or no stem or seed; the game itself would read an unknown flat layer as air), the folder is refused as `UNREADABLE`.
- Flat settings that cannot be read, or that name an unknown biome or structure set, refuse the creation as `FAILED`; the game would use its default terrain or plains instead.
- The switch is a key in `eris.toml` only. Reading it belongs to the track that implements `create` (T2).

## T2 as built

`versions/*/platform`: `world.RuntimeLevel`, `world.RuntimeLevels` (build and discard), `bridge.ErisWorldLifecycle` (checks and events), the Mixins `RuntimeLevelWorldOptionsMixin` and `RuntimeLevelStructureStartsMixin`, and one access transformer line for `MinecraftServer#setInitialSpawn`. `[plugins] create-worlds` is read when the plugins start.

Changes to T1 after its review:

- A name is also refused inside the folder of anything that looks like a world, for an existing folder that holds something but no world, and for a link or junction, of the folder or of a folder the world writes into, that leaves the container.
- `Data` keys of a stored `level.dat` that neither the game nor Eris writes are kept.
- A world left unfinished by a failed creation (`initialized` false) warns when the stored options override the requested ones.

Points that sections 1 and 6 left open:

- Name and key are compared before the folder rules, so that a loaded world is returned and not refused as a folder in use.
- A discarded level (a rollback) first unloads its chunks, within 10 seconds, so that mods hear of each, as at a stop. `LevelEvent.Unload` is then posted with the level **still in the map**, as in section 8 and at server stop; only then does it leave the map and close. Section 6 names the two steps in the other order.
- `level.dat` is written once the whole creation has succeeded. A world left unfinished stays `initialized` false and gets its initial spawn again.
- A normal world gets the overworld's custom spawners, a nether and an end none, as on Paper. `keepSpawnLoaded` false sets the world's own `spawnChunkRadius` to 0, as on Paper.
- The spawn switches follow the world's own difficulty and the `spawn-monsters` property.
- The `init` hook now fires for every level, right before `load`; no binding subscribes it yet. T5 must take `WorldInitEvent` from it and stop firing it from `load`.
- `WorldLifecycle#unload` still throws and `canUnload` answers false (T3).

- A key of the server's `LEVEL_STEM` registry is refused even while its level is not loaded yet.
- While the initial spawn is searched, each chunk it completes feeds the watchdog.

Known limits: if the chunks of a discarded level do not finish within the 10 seconds, `close` still saves them with an unbounded unload drain (the loop `ServerStopMixin` describes), which can hang while a chunk is not ready for saving; T3 has to solve this. Also, a level whose constructor throws releases the folder but not what the constructor had already opened; the stall on the main thread is logged per world and has not yet been measured on the test pack.

## Choices for the owner

Decided by the owner on 2026-12-28: every recommendation below is accepted (own settings with `keepInventory` shared, switch on once T6 passes, mod biomes, never unload the nether, the end or a mod dimension, portals first).

1. **Settings of a created world.** Recommended: its own game rules, difficulty, time of day, weather, spawn and border, as on Paper, but **`keepInventory` shared**, because a per-world value destroys items of the game and of mods (section 5). Servers that want to keep items in one world only would need that rule per world, with a hook for the game's inventory and no protection for mod items. The other way: shared like every mod dimension; `/gamerule` then covers it, but `/mv clone` can reset the server's rules.
2. **The switch, once T6 has passed.** Recommended: on. ADR-033 planned "off until proven" for generators, and T8 keeps that.
3. **Mod biomes.** Recommended: created worlds use the server's generator, mod biomes and structures included. The alternative, vanilla terrain for them, needs a second set of generators.
4. **Unloading the nether, the end and mod dimensions.** Recommended: never, although Paper allows it for the nether and the end.
5. **What comes first after Multiverse works:** portals (T7, small) or void and plot worlds (T8, large).
