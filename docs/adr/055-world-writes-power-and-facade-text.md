# ADR-055: World writes, redstone power, experience and facade text

- Status: Accepted; implemented
- Date: 2026-12-25
- Relates to: ADR-009 (threads), ADR-012 (facade), ADR-015 (world folders), ADR-022 (blocks, player state), ADR-053 (first default methods lost by the facade)
- Evidence: Paper facts were read with `javap` in 1.21.1 build 133, game facts in the NeoForge 21.1.268 patched sources, and the facade gap by reflection over the compiled classes of `942ac0ea`. No server was run.

## Context

| Bukkit call | Today |
|---|---|
| `World#setBiome`, `Block#setBiome`, `World#refreshChunk` | unsupported |
| `Block#isBlockPowered`, `isBlockIndirectlyPowered`, `isBlockFacePowered`, `isBlockFaceIndirectlyPowered`, `getBlockPower` | unsupported |
| `World#setGameRule`, `setGameRuleValue` | unsupported; the reads exist |
| `Player#giveExp`, `applyMending` | unsupported |
| `World#getWorldFolder` | guessed from the world container and checked with `uid.dat`: a stale copy can win, and a nested `level-name` or `--universe` may find nothing |
| `sendMessage(Component)` on a facade `CraftPlayer` | hex colours, hover and click are lost, see section 6 |

## Decision

Methods on `WorldBridge` and `PlayerBridge`. Their Javadoc is the contract. The defaults throw, as in ADR-051, and become abstract when the work lands. All are `@MainThread` except `folder()`. Off the server thread the binding uses `AsyncGuard.run` for void calls and the bounded `ErisServer` helpers (`writeOnMainThread` and its read twin) for calls that answer.

### 1. Biomes and chunk refresh

- `LevelChunkSection#fillBiomesFromNoise` on the one section, with a resolver that answers the old biome for the other 63 cells. It is public and publishes a new container, so the racy reads of `biome()` stay safe. Then `setUnsaved(true)`. No access transformer.
- A cell that already has the biome returns early: `World#setBiome(x, z, biome)` calls once per Y on Paper. The binding steps by 4.
- As on Paper: an unloaded chunk is left alone, nothing is sent to clients, and `Biome.CUSTOM` is an `IllegalArgumentException`.
- `refreshChunk` answers from `ChunkMap#getChunkToSend` and sends what `PlayerChunkSender#sendChunk` sends: the packet through `getAuxLightManager(...).sendLightDataTo(...)`, then `EventHooks.fireChunkSent`. Paper's plain packet would drop the light and the chunk data that mods sync. Receivers are `ChunkMap#getPlayers(pos, false)`.

### 2. Power

The three bridge reads are the game's own methods. `hasNeighborSignal` is not rebuilt from `signal`, because a mod may hook it. The binding composes the rest as Paper does:

- `isBlockPowered` is `directSignalTo > 0`; `isBlockIndirectlyPowered` is `hasNeighborSignal`.
- `isBlockFacePowered(face)` is `signal > 0` at the block's **own** position, not the neighbour's. This is Paper's behaviour and is kept.
- `isBlockFaceIndirectlyPowered(face)` takes the same signal and, when the neighbour on that face is redstone wire, the maximum with its power.
- `getBlockPower(face)` looks at the neighbour on the face, or at all six for `SELF`: a neighbour with `signal > 0` that is wire raises the result to its power. A result of 0 becomes 15 when the indirect query of that face (or of the block for `SELF`) is true.
- The wire's power comes from the block state's `power` property. For `SELF` and diagonal faces Paper hands the game a null direction (`CraftBlock#blockFaceToNotch`); Eris answers `false`, and 0 for the power of a diagonal face.

### 3. Game rules

- **NeoForge keeps one set of rules** (`DerivedLevelData` answers the overworld's), so a rule set on the nether changes every world. Eris does not emulate rules per world: mods read the shared set.
- The write uses the public `BooleanValue#set` and `IntegerValue#set` with the server, which run the callback. An integer is first tried on the same rule of a scratch `new GameRules()` with `tryDeserialize`, which knows the range. Paper stores 0 for text that does not parse and ignores the range; Eris refuses, because `spawnChunkRadius` far above 32 would load tens of thousands of chunks.
- The binding fires `WorldGameRuleChangeEvent` first (null sender), honours a cancel and writes the event's value. A mod's rule has no `GameRule` constant for the event, so it is written without one. `/gamerule` does not fire the event yet.

### 4. Experience

- `giveExp(n, mending)` is `giveExperience(mending ? applyMending(n) : n)`, as on Paper. The game resets its last sent value, so no packet is needed.
- `applyMending` repairs one item and does not recurse, as on Paper. It uses NeoForge's rate (`getXpRepairRatio`) and returns all points when the possible repair is 0, where Paper's formula would divide by zero.
- `PlayerItemMendEvent` does not fire: it needs an `ExperienceOrb` wrapper, and natural mending does not fire it either.

### 5. World folder

`McWorlds#attach` already computes the folder; `McWorld` keeps it. The search and the `uid.dat` check in `ErisWorld` go. The nether and end folders stay inside the level folder, unlike Paper (ADR-015). `Server#getWorldContainer` stays the server directory, so with a nested `level-name` or `--universe` it is not the parent of the world folder: known gap.

### 6. Facade text

The generated `CraftPlayerBase` forwards abstract methods only. `Audience#sendMessage(Component)` is a default method that ends in `CommandSender#sendMessage(Identity, Component, MessageType)`, which serialises with `LegacyComponentSerializer.legacySection()`. The facade player therefore sends legacy text. The plain `ErisPlayer` overrides `sendMessage(Component)`, but its overloads with an identity, a message type or a chat type fall into the same method.

- `ErisPlayer` and `ErisConsoleSender` also override that three-argument method and send the component. All overloads end there. The identity and the message type are ignored, as on Paper. The overloads with a `ChatType.Bound` send the bare component; Paper overrides them to decorate it with the sender's name. Known difference.
- `CraftPlayer` forwards by hand every default method that `ErisPlayer` overrides: both `sendMessage` methods, `banPlayer(String, Date, String, boolean)` and `banPlayerFull` are missing today.
- A unit test compares the two classes by reflection and fails when `ErisPlayer` overrides a default that `CraftPlayer` still takes from an interface. This is the third time this gap appeared (ADR-022 Amendment H, ADR-053), so the test is the real fix. It covers the other facade entities too; their only hit is `Mob#setLootTable(LootTable, long)`, whose default makes the same two writes, and is an allowed exception.

Rejected: a generator that forwards every default. `forEachAudience` and others hand out `this`, so plugins would get the delegate instead of the `CraftPlayer`, and the permission overrides of `CraftHumanEntity` would be bypassed.

## Acceptance

| Item | Test |
|---|---|
| Biome | GameTests: one cell changes and its neighbours do not, a mod's biome key, an unloaded chunk stays unloaded, an unknown key throws, the chunk is unsaved |
| Refresh | GameTest: `false` for an unloaded chunk; the player who has the chunk gets it again and `ChunkWatchEvent.Sent` fires once |
| Power | GameTests: lever, wire, repeater, a powered solid block, a mod block with `getSignal`; binding tests of the composed calls over the fake |
| Game rules | GameTests: the callback runs, a nether write shows in the overworld, range and text refused, a mod's rule. Binding tests: event cancelled and edited |
| Experience | GameTests: level-up, a negative amount, a mod's cancel of `PlayerXpEvent.XpChange`, mending with leftover points and with nothing damaged |
| Folder | GameTest with a nested level folder (a plain platform unit test cannot bootstrap the game); `WorldEntityTest` with a nested folder and a stale copy next to it |
| Facade | Reflection test; a hex colour, a hover and a click event reach the bridge as JSON through every `sendMessage` overload |
| Threads | Every new `@MainThread` method throws off the server thread |

## Consequences

- No hook, no Mixin, no access transformer: a server without plugins is untouched.
- Compared with Arclight, Mohist and Youer: they carry CraftBukkit's classes and patch the game to support them. Eris calls public game methods and accepts the shared game rules.
- Still open (now [ADR-056](056-player-audience.md)): `sendActionBar(Component)`, `showTitle`, `sendTitlePart`, Adventure `playSound` and `stopSound`, and the component tab list are not implemented by `ErisPlayer`. The defaults do nothing, so these calls are lost **silently**, with or without the facade.
