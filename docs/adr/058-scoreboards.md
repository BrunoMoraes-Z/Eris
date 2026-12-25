# ADR-058: Scoreboards, and what Multiverse-Core needs to load

- Status: Proposed; design by `eris-architect`. T1 (loading), T2 (platform) and T3 (binding) are implemented; `WorldBridge` members and `GameBridge#scoreboards` are abstract. Of T4, `MultiverseLoadTest`, `ScoreboardDifferentialTest` (API answers and exception texts) and `ScoreboardRestartDifferentialTest` exist; the comparison of scoreboard packets (`MinimalClient`) does not. The mod-dimension run on the test pack of the T1 acceptance is still open
- Date: 2026-12-25
- Relates to: ADR-009 (threads), ADR-012 (facade), ADR-022 (presentation packets), ADR-053 (same form of contract), ADR-055 (one set of game rules)
- Evidence: Paper facts were read in the decompiled 1.21.1 build 133 server, game facts in the NeoForge 21.1.268 patched sources, plugin facts in the decompiled Multiverse-Core 5.9.0 jar, mod facts in the jars of the test pack. No server was run. **[to verify]** marks what the implementer must check

## Context

On a real server Multiverse-Core 5.9.0 disables itself: "Failed to load Multiverse-Core config.yml". The constructor of its command manager (ACF) calls `Server#getScoreboardManager`, which throws. ACF only stores the manager; it reads no scoreboard. The whole scoreboard API is missing: `Scoreboard`, `Objective`, `Team`, `Score`, `Criteria`, `Player#getScoreboard` and `setScoreboard`.

### Paper [read]

- The manager is null until the first world is about to load, so `load: STARTUP` plugins get null.
- `getMainScoreboard` wraps the game's `ServerScoreboard`. `getNewScoreboard` wraps a new `ServerScoreboard` that is never saved. Creation throws `Asynchronous scoreboard creation!` off the server thread; no other call is guarded.
- Paper patches every send of `ServerScoreboard`: a packet goes only to players whose current scoreboard is this one.
- `setScoreboard` sends the client the removal of the old displayed objectives and teams, then the full new scoreboard. The choice survives death and is dropped after the quit event.
- Criteria (deaths, kills, health, statistics) also update plugin scoreboards. One is registered for that, weakly, when it gets its first objective that is not `dummy`. The option `track-plugin-scoreboards` registers all of them; it is off by default.
- Teams of a private scoreboard have no game effect: `Entity#getTeam` reads the main one.

## Decision

### 1. Contract (landed)

| Type | Content |
|---|---|
| `GameBridge#scoreboards()` | abstract since T3 |
| `Scoreboards` | `main()`, `create()`, `shownTo(player)`, `show(player, board)`, `fixedCriteria()`, `criterion(name)` |
| `ScoreboardBridge`, `ObjectiveBridge`, `TeamBridge` | live handles; equal when they stand for the same game object |
| `ScoreState`, `ScoreCriterion`, `ScoreNumberFormat`, `ScoreOwner` | values |
| `WorldBridge` (T1) | `difficulty`, `setDifficulty`, `pvpAllowed`, `setPvpAllowed`, `gameRuleDefault`, `coordinateScale`, `hasSkyLight`, `isFlat`, `generatesStructures`; `setSpawn` now refuses outside the overworld |

The Javadoc is the contract. Contract test: `ScoreboardContractTest`.

- **`main()` is empty until the game has read the saved scoreboard.** This prevents data loss. If a plugin registers an objective earlier and the saved file has one of that name, `ScoreboardSaveData#load` throws, `DimensionDataStorage` logs it and starts with fresh data, and the next save overwrites the file. The platform answers from the overworld's `LevelEvent.Load` on, which follows `readScoreboard`.
- **`registered()` compares the object, not the name.** Paper checks the name only, so an old handle can write to a dropped objective after another takes its name. On a scoreboard shared with mods that is not acceptable.
- **`ScoreOwner` carries the entity** because the game copies its name into the score when the objective auto-updates displays. A text entry has no name to copy.

### 2. Platform: the main scoreboard

`McScoreboard` wraps `MinecraftServer#getScoreboard()` and calls the game's own methods, so mods, `/scoreboard`, the save file and the clients see every change.

### 3. Platform: private scoreboards

`PrivateScoreboard` extends the plain `Scoreboard`, **not** `ServerScoreboard`, and sends its own packets to its viewers only. Reasons:

- `ServerScoreboard` sends to every player, so it would need the same filter again.
- Mods treat any scoreboard they hook as the server's. In the test pack Waystones injects into `ServerScoreboard` and Lootr into `Scoreboard`.

Rules:

1. It overrides every `on...` method of `Scoreboard` and does not call `super`: those bodies are empty, and Lootr's hooks sit in them.
2. `addPlayerToTeam` and `removePlayerFromTeam` need `super`, and Lootr injects in both: it drops its team cache and, with team loot on, resynchronises players. Read in Lootr 1.11.38.128, this only costs a refresh. `MinecraftDefaultTeamResolver` refills the cache from `Level#getScoreboard()` (the main scoreboard), answers from `Player#getTeam` (the same) and derives a team's id from its name. The resynchronisation of a team selects the online players whose `getTeam()` is that very object, so none for a private team. The one of a removed member resends which nearby containers that player has seen opened; it reads and sends only.
3. Tracking follows `ServerScoreboard`: an objective is sent when it gets its first slot and its scores only while it has one.
4. The state per player is keyed by UUID with the `connection` it was set for; another connection means the main scoreboard. It is dropped at the end of the logout listener, after the quit hook. The `ServerPlayer` object changes at respawn, so it is never the key.
5. `show` changes the state first, then sends: for the old scoreboard, removal of each displayed objective (once) and of each team; for the new one, every team, then each displayed objective with its scores. Same order as `PlayerList#updateEntireScoreboard`, which is protected and takes a `ServerScoreboard`, so the platform has its own method for both kinds.

### 4. Platform: two Mixins

| Mixin | Hook | Idle |
|---|---|---|
| `ServerScoreboardViewersMixin` | `@WrapWithCondition` on each `PlayerList#broadcastAll` call, and on `connection.send` in `startTrackingObjective` and `stopTrackingObjective` | returns `true` at once when no player looks at a private scoreboard |
| `ScoreboardCriteriaMixin` | `@WrapWithCondition` on the `List#forEach` call of `Scoreboard#forAllObjectives` | returns `true` at once when no private scoreboard has a criterion |

- With a private viewer, the first one sends the packet itself to everyone else and returns `false`. Without this the main scoreboard leaks into the sidebar of players who look at another one.
- The second one, when `this` is the server's scoreboard, runs the same update on the registered private ones and always returns `true`. One hook covers every caller, mods included. The weak set holds the game scoreboards; an objective a plugin keeps holds its scoreboard.
- The first one acts only when `this` is the server's scoreboard: a mod may make a `ServerScoreboard` of its own.
- Both follow section 8.3 of the architecture: no allocation when idle, one `MixinAudit` GameTest each. `forAllObjectives` runs at each statistic and health change, so its idle path belongs in the allocation GameTests.

A mod that sends scoreboard packets itself still reaches every player.

### 5. Binding

- `ErisScoreboardManager`, `ErisScoreboard`, `ErisObjective`, `ErisTeam`, `ErisScore`, `ErisCriteria`. `getScoreboardManager()` answers null while `main()` is empty, as on Paper.
- **Identity.** Plugins compare scoreboards with `==`. One `ErisScoreboard` per bridge scoreboard, in a weak identity map with weak values.
- **Checks and messages as Paper**, among them `Unregistered scoreboard component`, `An objective of name '%s' already exists`, `Team name '%s' is already in use`, `Scoreboard cannot be null`, `Cannot set player scoreboard to an unregistered Scoreboard`, `Cannot set scoreboard yet (invalid player connection)` and the limit of 32767 characters.
- **Criteria.** `Criteria`'s constants call `Server#getScoreboardCriteria` in a static initialiser. The binding reads `fixedCriteria()` once when it starts, so that never waits for another thread. An unknown name gives a criterion with that name that counts as `dummy`. `UnsafeValues#getStatisticCriteriaKey` is missing too and comes with it.
- `setDisplaySlot` first empties every slot of the objective, as Paper does; the bridge's `display` does not.
- `Player` and `Entity` arguments may be facade objects: use `ErisObjects#bridgeOf`. The entry is the player's name, or the entity's UUID as text.
- `customName()` on Paper creates nothing for a missing score; keep that. `Team#audiences` answers the online members.
- **Threads.** `getNewScoreboard` throws Paper's text. Void writes use `AsyncGuard.run`. Writes that answer (`registerNewObjective`, `registerNewTeam`, `removeEntry`) use `writeOnMainThread`, because sidebar plugins make them from async tasks. A queued write to a component that is gone by then is dropped silently.

### 6. What else Multiverse-Core calls

Found by comparing every Bukkit call in the jar with the classes of the binding. On enable it imports every loaded world, mod dimensions included, and applies its settings to each one.

**Called while it enables, and missing (T1).** `onEnable` ignores the failure of the import, so these would leave a plugin that is enabled and knows no world.

| Call | Decision |
|---|---|
| `World#getDifficulty`, `setDifficulty` | The game keeps one difficulty. Only the overworld writes it; elsewhere a different value is ignored with one WARN per world. Otherwise the last world loaded would decide for the server |
| `World#setPVP` | Per dimension, as on Paper: a tri-state in a `@Unique` field of `ServerLevel` (duck interface), read by a `@ModifyReturnValue` on `ServerPlayer#isPvpAllowed`, which is where Paper reads it. No Mixin effect while unset. `getPVP` answers it too |
| `World#setKeepSpawnInMemory` | Paper writes the rule `spawnChunkRadius`, which here is shared. Outside the overworld: nothing. In the overworld `false` writes 0, and `true` writes the default only when the rule is 0. Paper would reset a larger radius |
| `World#isClearWeather`, `getCoordinateScale` | Plain reads |

**Works, but does harm: `World#setSpawnLocation`.** Multiverse calls it for every dimension. Outside the overworld `ServerLevel#setDefaultSpawnPos` stores nothing, but adds a spawn ticket that keeps chunks loaded and sends a compass position to every player. With mod dimensions this is a permanent tick cost, so T1 makes `McWorld#setSpawn` answer `false` there. Multiverse keeps its own spawn in `worlds.yml`.

**Called by commands or non-default settings, and missing.**

- T1, cheap: `World#getWorldType`, `canGenerateStructures`, `hasSkyLight`, `getGameRuleDefault`.
- Later: `World#save`, `setSpawnLimit`, `setTicksPerSpawns`, `Entity#getSpawnCategory`, `getEntitySpawnReason`, `leaveVehicle`, `Server#selectEntities`.
- **`Server#createWorld` and `unloadWorld`. `/mv create`, `/mv import` of a folder, `/mv clone` and `/mv unload` cannot work without them**, nor can the automatic load of a world that is not a dimension of the game. Dimensions made at run time need an ADR of their own.

**Events it listens to that Eris does not fire:** `PlayerPortalEvent`, `EntityPortalEvent`, `PortalCreateEvent`, `PreCreatureSpawnEvent`, `PlayerAdvancementCriterionGrantEvent`. None is in `FiredEvents`. The matching settings have no effect; nothing fails.

**Harmless warnings:** Multiverse looks for `bukkit.yml` and `config/paper-global.yml` (world generators), and for the game's `EntityType` class when it has no NMS grant (its spawn categories stay empty).

### 7. Known differences from Paper

- Handles of a removed objective or team stay dead when the name is used again.
- Off-thread writes run in the next tick; ones that answer wait for it.
- `addEntries` sends one packet per entry on the main scoreboard, the game's own form. Paper batches them.
- A number format of a mod's own type reads as none. Paper throws.
- `Criteria.statistic` with a material or an entity type is paper-api code that drops the namespace, so for a mod's material or entity it names a criterion that does not exist and counts as `dummy`. `Criteria.create` with the full name works.
- PvP set by a plugin lasts until the server stops, as on Paper. Multiverse sets it to its own value, `true` by default, for every world: with `pvp=false` in `server.properties` it turns PvP on, on Paper and here.
- Difficulty, spawn and `spawnChunkRadius` are shared by all dimensions.
- Multiverse-Core applies its `worlds.yml` on every boot. It writes the difficulty of the overworld's entry again, so a change an owner made in the game is undone. `spawnChunkRadius` follows its keep-spawn-in-memory setting (section 6): off writes 0 on every boot, on writes the default only over 0, so an owner's non-zero radius survives.
- The mod case of PvP is overridden too: a mod that refuses PvP through `MinecraftServer#setPvpAllowed` is replaced by the per-level value a plugin set. A mod that changes the answer of `ServerPlayer#isPvpAllowed` still wins.

### 8. Racy reads

The game keeps scoreboards in fastutil maps, whose iterators can fail with more than `ConcurrentModificationException` when another thread writes. A read off the server thread copies, tries again a few times on any `RuntimeException`, then answers empty.

## Tracks

T1 comes first. T2 and T3 need only the contract and may run in parallel with each other. T4 follows both.

| Track | Owner | Content |
|---|---|---|
| **T1** Multiverse loads | `neoforge-platform-engineer`, both sides | `ErisServer#getScoreboardManager` with an `ErisScoreboardManager` whose two methods still throw through the bridge default; the T1 rows of section 6; `WorldBridge` additions made abstract; `McWorld#setSpawn`; Mixins `ServerPlayerPvpMixin` and `ServerLevelPvpMixin` (the field), each with its audit test |
| **T2** Platform scoreboards | `neoforge-platform-engineer` | `McScoreboards`, `McScoreboard`, `PrivateScoreboard`, `McObjective`, `McTeam`; the two Mixins; logout cleanup |
| **T3** Binding scoreboards | `paper-plugin-engineer` | section 5, the stub table of `paper/build.gradle`, a `FakeScoreboards`, `Player#getScoreboard` and `setScoreboard`, facade `CraftServer` and `CraftPlayer` |
| **T4** System | `stability-perf-engineer` | `ScoreboardDifferentialTest`, `MultiverseLoadTest`, scoreboard packets in `MinimalClient` |

Until T2 makes `scoreboards()` real, T1 answers the manager from the first world on, using `Server#getWorlds`, not `main()`.

### Acceptance

- **T1:** with the real jar, `/mv list` shows the three worlds and `worlds.yml` holds them; no stack trace; difficulty and `spawnChunkRadius` are the same as before Multiverse; so is the overworld's spawn, unless Multiverse logs that it moved an unsafe one; no spawn ticket exists in another dimension. A second boot gives the same. Once on the test pack, for the mod dimensions. GameTests: PvP refused in one dimension and allowed in another, both Mixins applied; `setSpawn` in the nether adds no ticket and sends no packet.
- **T2 GameTests:** an objective made through the bridge is seen by `/scoreboard` and the reverse; a player on a private scoreboard gets no packet of the main one, and the others still do; a switch there and back restores the client; state survives respawn and ends at logout; a death counts on both kinds; `main()` is empty before the overworld loads and a saved scoreboard survives a STARTUP plugin; both Mixins applied; idle hooks allocate nothing; no private scoreboard is saved.
- **T3 unit tests:** every check and message, enum mappings both ways, identity (`==`) of scoreboards, off-thread calls, `Criteria` constants loaded from an async thread.
- **T4:** a fixture with a sidebar, team prefixes and colours, number formats, and a criterion on a private scoreboard; packets and API answers compared with Paper.

**Performance.** Without plugins: two static checks, no listener, no field on scoreboards; one unset field per level. A write to a private scoreboard costs one walk over the player list.

## Options rejected

1. **Return null or an empty manager.** Null passes no further than ACF's dependency table **[to verify]**, and hides the missing API from every other plugin.
2. **Private scoreboards as `ServerScoreboard`, as Paper.** See section 3.
3. **Private scoreboards as packets only.** Criteria, teams and lookups would be written again.
4. **Per-dimension difficulty and spawn through `DerivedLevelData`.** Mods and the game read these as global values, and nothing would save them. Can be reopened if an owner needs it.
5. **`server.setPvpAllowed` for `setPVP`.** The last world loaded would decide for all.

## Compared with the reference projects

Not read for this ADR. Adopted from Paper: the main scoreboard is the game's, viewers filter the sends, weak registration for criteria. Avoided: patches on `ServerScoreboard` and at each criterion call site.
