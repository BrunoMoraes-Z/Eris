# ADR-033: Custom world generators and the `bukkit.yml` `worlds` section

- Status: **Proposed** (owner decisions of 2026-12-20 on the file's authority; the generator feature itself is future work)
- Date: 2026-12-20
- Relates to: ADR-032 and its Amendment A (config in `eris.toml`), ADR-015 (modded content and world naming), ADR-009 (threading), ADR-014, ARCHITECTURE 6.2 (dependency rules)
- Evidence: **[verified]** = `javap -c` on `paper-1.21.1.jar` build 133 (`local/systemtest/paper-base/versions/1.21.1/`); **[to verify]** = still open. The plugin facts (PlotSquared writes `worlds.<name>.generator`, Multiverse-Core reads it) are per the config-file study (2026-12-20).

## Context

PlotSquared writes `bukkit.yml` `worlds.<name>.generator` and Multiverse-Core reads it. This is the only case where a plugin depends on a Bukkit config **file** on disk (ADR-032 Amendment A.1). It changes how a world is generated, so unlike every other `bukkit.yml` key it cannot be a served value.

## Decision

1. **Exception to "`eris.toml` is the source of truth" (owner, 2026-12-20).** For the `worlds` section of `<server>/bukkit.yml`, **the file on disk is authoritative and read-write**. Plugins may write it directly (YAML `save()` on their own `File`); Eris honours those writes. This is the only exception. Every other `bukkit.yml` key is **not honoured from the file**: it is neither read nor written, and stays in `eris.toml` (ADR-032 Amendment A.3). Amendment A.2 item 3 ("a future generated read-only view") is superseded by this ADR.
2. Eris reads only `worlds.<name>.generator` and `worlds.<name>.biome-provider`. It writes only the `worlds` section, by read-modify-write that keeps every other top-level key and comment a plugin put there (Bukkit `YamlConfiguration`, binding only).
3. Nothing in this ADR is built until the prerequisites below exist. Until then Eris keeps Amendment A behaviour and logs one INFO when a `worlds.*.generator` entry is found ("custom generators are not supported yet; entry ignored").

## How Paper 1.21.1 build 133 reads it **[verified]**

- `CraftServer.getGenerator(String world)`: reads `configuration` (the loaded `bukkit.yml`), section `worlds`, then the section named `world`, then the string `generator`. Empty or missing: returns `null` (vanilla). Otherwise `split(":", 2)` into plugin name and optional id; looks the plugin up in the `SimplePluginManager`; unknown plugin: `SEVERE` and `null`; plugin not enabled: `SEVERE` and `null`; otherwise `Plugin#getDefaultWorldGenerator(worldName, id)`, with a thrown exception logged `SEVERE` and `null`; a `null` result also logs `SEVERE`.
- `CraftServer.getBiomeProvider(String world)`: the same path with key `biome-provider` and `Plugin#getDefaultBiomeProvider(worldName, id)`.
- `CraftServer.createWorld(WorldCreator)`: first `Preconditions.checkState` that startup is over ("Cannot create additional worlds on STARTUP"); returns the existing world if the name or key is loaded; requires the folder to be a directory if it exists; **when the creator carries no generator it calls `getGenerator(name)` (and `getBiomeProvider(name)` likewise)**; picks the `LevelStem` from `WorldCreator#environment`; then `generatorSettings` (a `WorldCreator` field, not a `bukkit.yml` key) feeds the flat/noise settings.
- `bukkit.yml` is loaded once into `CraftServer.configuration` at start; Paper does not watch it. A plugin that edits the file at runtime therefore only has effect on the next start, or when it passes its generator in the `WorldCreator` itself (Multiverse and PlotSquared do both: they write the file so a restart picks the world up).
- `generator-settings` is **not** a `worlds.<name>` key in this build; the `id` after the colon is the only per-world string handed to the plugin.

## What Eris needs (prerequisites)

Owner: `eris-architect` design before any code; none of this exists today.

1. **Plugin world-creation API.** `ErisServer#createWorld`, `getWorld`/`getWorlds`, `unloadWorld` for runtime dimensions (ADR-015 naming), with the same `STARTUP` guard as Paper and `@MainThread` (ADR-009). Creating a `ServerLevel` at runtime on NeoForge 1.21.1 (level stem registry, `MinecraftServer#levels`, level storage access, saving, client sync of the dimension) is `mc-internals-investigator` research first. Designed in ADR-068.
2. **Wrapping Bukkit's `ChunkGenerator`/`BiomeProvider` as a vanilla generator.** A `bridge-api` port with primitive-only contracts (platform cannot see Paper API, binding cannot see Minecraft: ARCHITECTURE 6.2) carries chunk data, biome queries, spawn location and the populator hooks. A platform class (a subclass of Minecraft's `ChunkGenerator` plus a `BiomeSource`) calls it for noise, surface, bedrock, caves, decorations and populators. Its codec must be registered so the level can be saved and reloaded. The Paper side adapts `ChunkGenerator#generateNoise/Surface/Bedrock/Caves`, `BiomeProvider` and `BlockPopulator` onto that port.
3. **Persistence.** A level whose `level.dat` names a generator type only Eris registers cannot load without Eris. Decision: plugin generators apply **only to dimensions a plugin creates**, never to the default `world`, `world_nether` and `world_the_end` that NeoForge creates before plugins load; a `worlds.world.generator` entry for those is ignored with one WARN. Removing Eris or the generator plugin must leave the default worlds loadable.

## Impact on mods (mod stability first)

- Default dimensions and all mod dimensions are untouched: the same `ChunkGenerator` instances, so no Mixin or biome modifier changes behaviour. With no plugins none of this code runs.
- A plugin dimension has no NeoForge biome modifiers or structure placement from mods unless the plugin's generator produces them (Paper has the same limit for mod-less servers). Mods keep working in it for blocks, entities and events that do not depend on worldgen; mod worldgen features that assume a vanilla generator in a dimension (structure tracking, `ChunkGenerator`-typed casts in other mods' Mixins) are the main risk and are tested with the ATM10 pack.
- NeoForge level events (`LevelEvent.Load/Unload`) fire for runtime dimensions as for any other; a mod reacting to them by assuming a datapack dimension is the second risk.
- A plugin that assigns a generator to a world name that already exists as a mod dimension is refused with a WARN, never replaced.

## File lifecycle

- **Created:** never by Eris on its own, and never for reading. Absent file means no generator mappings. Eris creates it only the first time a plugin saves the `bukkit.yml` view (`Server.Spigot#getBukkitConfig().save(...)`, Amendment A.4) with a changed `worlds` section; the new file holds just that section. A plugin that creates the file itself is equally honoured.
- **Read:** fresh on every `getGenerator`/`getBiomeProvider` call (world creation and load), cached by file modification time and size; no file watcher. This is stricter than Paper (which reads once) and costs one `stat` per world creation.
- **Amendment A.4 change:** `save` on the bukkit view now writes the `worlds` section to `bukkit.yml` (the one real YAML write); all other mapped keys still go to `eris.toml`; unmapped keys stay in memory.
- **Concurrency:** all Eris writes happen under one lock, re-read the file immediately before, change only the `worlds` section and use temp file plus atomic move (fallback to replace on Windows). A plugin's direct write racing an Eris write is last-writer-wins; the window is milliseconds and both writers touch the `worlds` section only through plugin calls, so a conflict needs two plugins saving at the same instant.
- **Malformed file:** one WARN per file version (path, line from the YAML error); the last well-formed copy seen in this process is used, and if there is none, the section counts as empty and worlds use the default generator (Paper's behaviour for a missing entry; a plugin that still passes its generator in `WorldCreator` is unaffected). Eris never overwrites a malformed file: the write is refused with a WARN and the in-memory change is kept.

## Risks

- Runtime dimension creation is the highest-risk piece of the roadmap for stability (saves, client sync, mods that cache dimension lists). Gated by the prerequisites and a kill switch (`[plugins] custom-generators`, default `false` until proven; the key is added by the implementing amendment).
- A generator plugin removed after its dimension exists: the dimension fails to load; Eris reports it and leaves the world data untouched.
- Plugin populators run on the main thread in Paper; Eris must keep chunk generation threading (worker threads in vanilla) from calling plugin code off-thread. Needs the ADR-009 review.

## Tests (when built)

Parser table for `Plugin:id`, empty, unknown and disabled plugin; malformed file keeps last good copy and is never overwritten; concurrent save from two threads; round trip of a plugin's write keeps unrelated keys and comments; default worlds unchanged with a generator entry present; a generated test plugin world (flat generator) loads, saves, restarts and reloads; the ATM10 pack boots with a plugin dimension and the mod census is unchanged; with no plugins nothing is read.

## Alternatives

- Generated read-only `bukkit.yml` view (Amendment A.2 item 3 as first written): rejected by the owner, since plugin writes must be honoured.
- Keep generator mappings in `eris.toml`: rejected, plugins write the YAML file directly and `eris.toml` would be a second source for one key.
