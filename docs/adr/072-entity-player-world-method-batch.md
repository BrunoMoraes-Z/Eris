# ADR-072: Second batch of entity, player, world and server methods

- Status: Accepted; contracts and spawn by class implemented, the pieces of section 6 open
- Date: 2027-01-02
- Relates to: ADR-066 (first batch, whose refusals this one reviews), ADR-009 (threads), ADR-019 (plugin data), ADR-022 (visibility), ADR-055 section 6 (facade), ADR-068 (worlds), ADR-069 (offline statistics), ADR-071 "Mob data" (silent defaults)
- Evidence: Paper facts with `javap -c` in 1.21.1 build 133, game facts in the NeoForge 21.1.268 patched sources. Nothing was run on a server. **[to verify]** marks what the implementer checks

## Context

Events are at 77 %, methods at 36 % (1702 of 4696 on this branch), and a method without an answer throws `UnsupportedOperationException` inside the plugin. The missing members of `Entity`, `LivingEntity`, `Mob`, `HumanEntity`, `Player`, `OfflinePlayer`, `World`, `Chunk`, `Block` and `Server` were ranked by what plugins call.

**Scan.** The constant pools of the 14 jars in `local/cache/service-plugins` (13 plugins, LuckPerms in two versions, nested jars included) were matched, by name, parameter types and owner, with `unsupported.txt`. A call on `Player` was dropped when only `OfflinePlayer` lacks the member. The result is short:

| Called by | Still unsupported |
|---|---|
| EssentialsX | `OfflinePlayer#getStatistic(Statistic)`, `createCommandSender(Consumer)` |
| WorldGuard | `/wg report`: `getViewDistance`, `getAllowFlight`, `getGenerateStructures`, `getWorldType`, `getDatapackManager`; `Player#getExhaustion` |
| Multiverse-Core | `World#save`, `setTicksPerSpawns`, `setSpawnLimit`, `getSpawnCategory`, `getEntitySpawnReason`, `unloadWorld` |
| FastAsyncWorldEdit | `getDatapackManager`, `Block#getDrops`, `World#getPersistentDataContainer`, `Player#setViewDistance`, `Server#shutdown`, `generateTree` with a delegate |
| WorldEdit | `generateTree` with a predicate |
| GriefPrevention | `Block#getCollisionShape` |
| ProtocolLib | `sendRawMessage` on a `Conversable` |
| XSeries, shaded into SkinsRestorer (weak evidence, as in ADR-066) | `launchProjectile`, `setCollidable`, `setMaximumAir`, `createWorldBorder`, `Player#setWorldBorder`, `playNote`, `createMap` |

**Everything else in the ranking is judgement**: what homes, combat log, shop, protection, minigame, hologram and admin plugins commonly call. No count supports it.

## Ranking, the first 30

S = scan, W = weak scan, J = judgement.

| # | Members | Why | Answer |
|---|---|---|---|
| 1 | `addRecipe`, `removeRecipe` | J: every custom item plugin | own ADR |
| 2 | `Player#setResourcePack` and its family | J: items, minigames, menus | contract |
| 3 | `OfflinePlayer#getStatistic` | S | contract (ADR-069) |
| 4 | `setCooldown`, `getCooldown`, `hasCooldown` | J: combat, abilities | contract |
| 5 | `getViewDistance`, `getAllowFlight`, `getWorldType`, `getGenerateStructures` | S | contract |
| 6 | `getDatapackManager` | S, twice | contract |
| 7 | `launchProjectile` | W, J: abilities, guns | contract |
| 8 | `Player#breakBlock` | J: tree and vein mining | contract |
| 9 | `Chunk#getPersistentDataContainer` | J: claims, spawners | contract and hook |
| 10 | `setPersistent`, `isPersistent` | J: holograms, minigame mobs | contract and hook |
| 11 | `setInvisible`, `isInvisible` | J: holograms, seats, vanish | contract and hook |
| 12 | `incrementStatistic`, `setStatistic` and relatives | J: stats, quests | binding only |
| 13 | `Block#getDrops` | S, J: auto pickup, drills | contract |
| 14 | `isBlocking`, `isHandRaised`, `getActiveItem` and relatives | J: combat, anticheat | contract |
| 15 | `getEntitySpawnReason`, `fromMobSpawner` | S, J: mob farms, economy | contract and hook |
| 16 | `getSpawnCategory` | S | contract |
| 17 | `setTicksPerSpawns`, `setSpawnLimit` and relatives | S | contract and hook |
| 18 | `World#save`, `setAutoSave` | S, J: backups | existing contract, platform missing |
| 19 | `hideEntity`, `showEntity`, `setVisibleByDefault` | J: personal holograms | contract, existing hook |
| 20 | `sendSignChange`, `sendBlockDamage`, `sendEquipmentChange` | J: menus by sign, mines, disguises | contract |
| 21 | `spawnFallingBlock`, `spawnArrow`, `dropItem` with a function | J: effects, arenas | contract; binding only |
| 22 | `Mob#getPathfinder`, `lookAt` | J: pets, NPCs | contract |
| 23 | `World#getPersistentDataContainer` | S | contract |
| 24 | `setCollidable` | W, J: minigames, vanish | contract and hook |
| 25 | `isSprinting`, `setSprinting` | J: combat | contract |
| 26 | `OfflinePlayer#getLocation`, `getRespawnLocation` | J: homes, admin | contract |
| 27 | `beginConversation` and relatives, `sendRawMessage` | S for the last, J: shops, quests | binding only |
| 28 | `setHealthScale` and relatives | J: role play | contract and hook |
| 29 | `createWorldBorder`, `Player#setWorldBorder` | W, J: red screen, plots | contract |
| 30 | `discoverRecipe` and relatives, `getCollisionShape`, `setAware` | S for the second, J | contract; the last a hook |

`unloadWorld` (S) belongs to ADR-068, track T3. The places from 31 on are in the pieces of section 6, ordered by value.

## Decision

### 1. Contracts

Silent defaults as in ADR-071 "Mob data": a missing implementation answers a neutral value and never throws. The Javadoc is the contract.

| Type | New |
|---|---|
| `EntityBridge` | `isInvisible`, `isPersistent`, `isVisibleByDefault`, `hasVisualFire` and their setters, `spawnSource`, `setSpawnSource`, `spawnCategory`, `wetness`, `pose`, `collidesIn`, `trackedBy`, `broadcastEvent` |
| `LivingEntityBridge` | `mob()`, `itemUse`, `isBlocking`, `startUsingItem`, `stopUsingItem`, `finishUsingItem`, `setItemUseRemaining`, `bodyYaw`, `isJumping`, `isCollidable`, `collisionExemptions` and setters, `playHurtAnimation`, `breathesUnderWater`, `damageEquipment`, `damageItem`, `createProjectile` |
| `MobBridge` | the view of a mob: hands, aggression, awareness, looks, walking, experience |
| `ClientBridge` (`PlayerBridge#client()`) | packets that change only what one client sees |
| `PlayerBridge` | sprint, attack strength, cooldowns, exhaustion, previous mode, last death, sleep, fishing hook, spectated entity, levels, idle time, client facts, `breakBlock`, `digSpeed`, `dropHeld`, recipe book, `openSign`, `lookAt`, entity visibility, tab listing, health scale, pack answer, `saveData` |
| `WorldBridge` | `counts`, `playersSeeing`, `climate`, `clearWeatherTime`, `persistentData`, `createFallingBlock`, `blockDrops`, `blockShape`, `canSurvive`, `applyBoneMeal`, `tickBlock`, `spawnLimit`, `spawnInterval` and setters |
| `ChunkBridge` | `inhabitedTime`, `persistentData` and setters, `status`, `mayContainState`, `mayContainBiome` |
| `BlockBridge`, `ItemBridge`, `CommandBridge` | `stateInfo`, `isPreferredTool`; `createItemEntity`; `feedbackSender` |
| `ServerInfoBridge` | `settings`, `tickTimes`, `dataPacks`, whitelist, default mode, message, limit, `savePlayers`, `stop` |
| `OfflinePlayerDirectory` | `statistic` (ADR-069), `saved` |
| Values | `ItemUse`, `Wetness`, `MobPath`, `BorderView`, `ResourcePack`, `BlockClimate`, `WorldCounts`, `BlockStateInfo`, `BlockTick`, `SavedPlayer`, `ServerSettings`, `DataPackInfo` |

**Threads.** What Paper reads from a plain field is an `@AnyThread` racy snapshot. What asks a block, a mod or a container of the game, and every write, is `@MainThread`. Exceptions: the two reads of a player's file run on the calling thread, and `stop` only sets a flag. Off the server thread the binding follows ADR-009, classes 2 and 3; class 3 covers the calls of `ClientBridge`, which Paper does not guard.

**Coverage cannot hide a default.** With silent defaults the report counts a member as answered once the binding overrides it. `SilentDefaultsTest` in the platform therefore compares every default method of ten bridges that `Mc*` does not override with a list of open names, and each piece takes its names off that list.

### 2. Plugin state must not fight with mods

One rule for everything the game itself does not know:

1. **It only narrows.** Persistence, collision, visibility by default and awareness are a second condition beside the game's and the mod's answer. `setPersistent(true)` and `setCollidable(true)` only withdraw the plugin's veto; they never make a mod's transient entity be saved, nor a mod's ghost solid. Invisibility is an exception: the plugin's `true` holds until the plugin takes it back. So is a raised spawn limit (section 3).
2. **The condition sits at the value the game tests**, never in an override, so the mod's own method is still called.
3. **Saved only when it differs from the default**, in the entity's root compound under Paper's names (`Bukkit.persist`, `Bukkit.invisible`, `Bukkit.visibleByDefault`, `Bukkit.Aware`). An entity no plugin touched is saved byte for byte as on official NeoForge.
4. **The persistence test reads the entity's own mark, not whether plugins run**: plugins are disabled before the last save (the exception of ARCHITECTURE section 8.3). The other marks act only while plugins run, and they are kept over a save without plugins.

### 3. Hooks

| State | Site | Note |
|---|---|---|
| Persistence | the `save` call in `EntityStorage#storeEntities`; the loop over riders in `Entity#saveWithoutId`; the mount written into the player's file (`RootVehicle`) | Not the `shouldBeSaved` filter of `PersistentEntitySectionManager#storeChunkSections`: the same list is what an unload removes, so a marked entity would stay behind **[read]**. Paper refuses in `saveAsPassenger`; Eris does not, because a mod that picks up an entity with it would get nothing and then remove the entity |
| Invisibility | the argument of `setSharedFlag` in `Entity#setInvisible` | `updateInvisibilityStatus` runs at each change of effects and would clear the flag. `ArmorStand` keeps a field of its own |
| Collision | results of `LivingEntity#isPushable`, `LivingEntity#isPickable` and `EntitySelector#pushableBy` | Exemptions count for pushing only. A mob class that overrides the first two keeps its answer |
| Awareness | `Mob#serverAiStep`, after the idle counter | Paper returns there |
| Spawn reason | the site that records the origin (ADR-051) | Only while plugins run. A plugin's own reason is set before the entity is added and wins |
| Spawn limits and intervals | the number `NaturalSpawner$SpawnState#canSpawnForCategory` computes, and the category loop of `spawnForChunk` | Read from a small array of the level, null until a plugin writes. A raised limit counts for the whole world only: `LocalMobCapCalculator`, the limit around one player, keeps the game's number, as on Paper without its per-player option **[read]**. This is the second exception to rule 1 of section 2. **Amends ADR-066 section 6**: Multiverse-Core calls these to close a category in a world, and closing only narrows |
| Chunk data | `ChunkDataEvent.Save` and `Load` of NeoForge, no Mixin | Key `ChunkBukkitValues`, as Paper. The data of a chunk is kept and written back also without plugins, or a start without them would delete it. An empty one writes nothing |
| Health scale | the health packet in `ServerPlayer#doTick` and the maximum-health attribute sent to the player itself | Every other client and the server keep the real numbers |
| Client brand | the payload Mixin that exists, on the configuration phase too | the game ignores the brand **[read]** |

`hideEntity` needs no new hook: the tracker asks `Visibility` by UUID for every entity already. A world's data needs none either: it is a `SavedData` file of its own, made with the first write. Paper keeps it in the world's `level.dat`, which Eris has once for all dimensions; worlds moved from Paper lose it. Known difference.

### 4. Semantics that are easy to get wrong

- **Statistics.** Increment and decrement are a read and a write over `PlayerBridge#statistic`, on the server thread, with the event Paper fires. An amount below 1 throws, as does a decrement below 0. Writes for an offline player stay refused (ADR-069).
- **`breakBlock`** uses `ServerPlayerGameMode#destroyBlock`, which posts NeoForge's break event, so the plugin's own `BlockBreakEvent` handler is called again inside the call, as on Paper.
- **`launchProjectile`.** The platform holds the table of speeds and spreads of Paper's `CraftLivingEntity` and answers empty for anything else; the binding then throws Paper's `IllegalArgumentException`. Order: create, velocity when one is given, function, add. `ProjectileLaunchEvent` must come once, from the add **[to verify against ADR-065]**. An arrow made this way cannot be picked up into an item the shooter never had, unless its `pickup` says so, as on Paper.
- **Falling blocks** start with `time` 1, or the game takes them for one that just left its block.
- **`createEntity` and `addEntity`** of Bukkit map onto ADR-051; adding a dropped item or a falling block again after it was added throws.
- **Spectating** goes through `ServerPlayer#setCamera`, whose hook is there already. The binding raises nothing.
- **Cooldowns** go through `ItemCooldowns#addCooldown`, whose hook is there already.
- **Resource packs.** Every `setResourcePack` takes the other packs away first; `addResourcePack` does not. The id of a pack given without one is `UUID.nameUUIDFromBytes(url)`. A hash must be 20 bytes or null, an empty one counts as null **[to verify]**. Changing the packs of a player also removes a mod's or the server's own, as on Paper.
- **Recipes.** Only keys the server has a recipe for; a mod's recipe shown as `Special` counts.
- **Conversations** need no hook: while a player converses the binding takes the message in its chat handler, cancels the chat before any event, and hands it to the conversation on the server thread. It subscribes to the chat hook while anyone converses. The tracker is Paper's class, so it is written anew.
- **Health scale** keeps Paper's checks; a scale without `setHealthScaled` switches it on.
- **`unloadChunk(x, z, false)` saves** (owner decision in ADR-066). All four forms only answer whether the chunk is loaded: a chunk nobody holds unloads by itself, and Eris takes away no ticket of the game or a mod.
- **`isSlimeChunk`** is a formula over the seed; the `java.util.Random` of the JDK is the game's generator for it.
- **`getLoadLevel`** maps by position in the enum, as Paper: `FULL` is `BORDER`, `BLOCK_TICKING` is `TICKING`.
- **`createExplosion` with the source given**: the game never hurts the source. `excludeSourceFromDamage = false` is ignored. Known difference.
- **`getDrops`** rolls the loot, with NeoForge's global modifiers, but posts no `BlockDropsEvent`, so a mod that changes drops in that event is not seen. Paper answers nothing for a wrong tool; the binding asks `isPreferredTool` first.
- **`SavedPlayer`** is parsed with the game's data fixer when the file is older, and no player object is built. An online player is asked directly.
- **Server writes.** `setWhitelist` must go through the same path as the command, so `WhitelistToggleEvent` comes once. `setMaxPlayers` writes a final field of `PlayerList`: an accessor marked mutable, and a mod that overrides `getMaxPlayers` keeps its answer.
- **Machines** (ADR-040) have no client, no book and no sleep: the defaults are their answer, and `ErisMachinePlayer` must override what `ErisPlayer` gains.
- **Neutral reads.** Members that got a neutral answer in the stub generator for protection listeners give the real one from here on; the entry is taken out with the piece.

### 5. Spawn by class

`World#spawn(Location, Class, ...)` was refused for the types of ADR-071 W1 and W2, because the function given to it, or the code after it, calls setters that threw and left a stray entity.

**Rule.** A type is allowed when every setter of its own interfaces answers. Interfaces whose other types are spawned by class already do not count (`Entity`, `LivingEntity`, `Mob`, `Creature`, `Monster`, `Animals`, `Ageable`, `Breedable`, `Tameable`, `Projectile`), nor do `setChargingAttack` and `setPodium`, which no one calls on a fresh mob.

Allowed now: `Slime`, `MagmaCube`, `Sheep`, `Shulker`, `Piglin`, `EnderDragon`. `ExperienceOrb` follows with piece G3 of ADR-071, whose platform half writes its value. Still refused: villager, wandering trader, the fish, turtle, witch, warden, strider, elder guardian, bat, evoker, illusioner, skeleton horse, dragon fireball. `MobTypesTest` computes the rule from the wrappers, so whoever adds the last setter of a type must also take it off the list in `ErisWorld`.

The rule says that no setter throws, not that each one reaches the game. Two do not: `Slime#setWander` has no effect until piece G9 of ADR-071, and the piglin's barter and interest lists ignore writes with a warning (refused there). The function of a spawn runs on an entity that is created and not added; the platform's writes reach it, because the bridge holds the object **[read, `McEntity#live`]**.

### 6. Pieces

Three lanes with files of their own. Lanes run in parallel, the pieces of one lane one after another, because they share its wrapper classes. Each piece has a platform half first and a binding half.

| Piece | Members | Count | Platform files | Binding files |
|---|---|---|---|---|
| **A1** Marks and facts of entities | `isInvisible`, `isPersistent`, `isVisualFire` with setters; `getEntitySpawnReason`, `fromMobSpawner`, `getSpawnCategory`, `getPose`, the six of rain, bubbles and powder snow, `getTrackedBy`, `getTrackedPlayers`, `playEffect`, `broadcastHurtAnimation`, `collidesAt`, `wouldCollideUsing`, `getScoreboardEntryName`, `teamDisplayName`, `getMaxFireTicks`, `isTicking`; `isCollidable`, `setCollidable`, `getCollidableExemptions`; `isAware`, `setAware` | 31 | `McEntity`, `McLivingEntity`, new `McMob`, Mixins of section 3 | `ErisEntity`, `ErisLivingEntity`, `ErisMob`, `ErisCreature`, `ErisMonster` |
| **A2** Item use and shots | the 12 members of the item in use; `launchProjectile` (3); arrows stuck, body yaw, jumping (2 each); `playHurtAnimation`, `canBreatheUnderwater`; `damageItemStack`, `broadcastSlotBreak` (2 each) | 27 | `McLivingEntity`, new `McProjectiles` | `ErisLivingEntity`, new `Shots` |
| **A3** Mobs that walk | `getPathfinder` with the members of `Pathfinder`; `lookAt` (6); left hand, aggression (2 each); head speed, pitch, experience, daylight | 15 and 17 | `McMob` | `ErisMob` and its two siblings through one helper, new `ErisPathfinder` |
| **B1** What a player does | sprint (2), `isBlocking`, `isHandRaised`, attack strength (4), cooldowns (3), exhaustion, previous mode, last death (2), sleep (5), fish hook, spectator (2), experience (5), idle (2), `breakBlock`, `dropItem(boolean)`, `isConnected`, `saveData`, `lookAt` (2), `setRespawnLocation` (2) | 38 | `McPlayer`, new `McPlayerActions` (also `digSpeed`) | `ErisPlayer`, `ErisMachinePlayer` |
| **B2** Packs, statistics, recipes | resource packs (12), statistics (15), recipe book (6), `openSign` (2), brand and distances (5) | 40 | `McPlayer`, new `McClient`, `ErisInputHooks` for the answer | `ErisPlayer`, new `ResourcePacks`, `StatisticKeys` |
| **B3** Only for one client | sign text (4), block damage (3), equipment, effects, experience, completions, notes, the three screens, `sendHurtAnimation`, `sendEntityEffect`, `sendOpLevel`, border (2 and `Server#createWorldBorder`), `transfer`, `playerListName` (2) | 32 | `McClient` | `ErisPlayer`, new `ErisClientBorder`; one method of `ErisServer` |
| **B4** Seen, listed, scaled, talking | `hideEntity`, `showEntity`, `canSee(Entity)`, visible by default (2), tab listing (3), health scale (4), conversations (6) and `sendRawMessage` (2) of players and the console | 27 | `Visibility`, `McPlayer`, the health Mixin | `ErisPlayer`, `ErisConsoleSender`, new `Conversations`; two methods of `ErisEntity`, after A1 |
| **C1** Blocks and offline players | every missing member of `Block` (24); `OfflinePlayer` statistics (3), places (4), persistent data | 32 | new `McBlockActions`, `McBlocks`, `McOfflinePlayers` | `ErisBlock`, `ErisOfflinePlayer`, `OfflineView` |
| **C2** The server | 20 reads of `settings`, `getTickTimes` and the whitelist; both data pack managers (read only); `savePlayers`, `shutdown`, whitelist (3), `setDefaultGameMode`, `setMotd`, `motd`, `setMaxPlayers`; `createCommandSender`, `createBlockData` and `createInventory` in their last form, the two messages, `shouldSendChatPreviews` | 37 | `McServerInfo`, `BrigadierCommands` | `ErisServer`, new `ErisDataPacks` |
| **C3** Worlds that run | `save`, auto save, distances read (3), players of a chunk (2), `isChunkInUse`, `getIntersectingChunks`, counts (4), clear weather (2), climate (5), plugin channels (2), `playNote`, falling blocks (3), `spawnArrow` (2), `dropItem` with a function (2), `createEntity`, `addEntity`, `createExplosion` with the source, the four of unloading | 38 | `McWorld`, new `McClimate`, `McItems` | `ErisWorld` |
| **C4** Stored data and spawn rules | `Chunk` without its two structure members (16); `World#getPersistentDataContainer`; spawn limits and ticks per spawn, writes (14) | 31 | `McChunk`, `McWorld`, new `ChunkPluginData` and `SpawnRules`, the spawner Mixin | `ErisChunk`, `ErisWorld`, `ErisPersistentDataContainer` |

**Order.** Wave 1: A1, B1, C2. Wave 2: A2, B2, C4. Wave 3: A3, B3, C1. Wave 4: B4, C3, but `World#save` and auto save move up into C4 when Multiverse-Core is tested first. After wave 2 the scan has only `Block` and world members left.

**Shared files of every piece:** the list in `SilentDefaultsTest` (a block per bridge), `eris.mixins.json`, `accesstransformer.cfg`, the GameTest registration, the fakes, `docs/PROGRESS.md`, `docs/compatibility/`.

**Facade.** A default method of the Paper API that a wrapper now overrides needs a forward by hand (ADR-055 section 6): `launchProjectile` has none, `getPathfinder` none, but the `sendEquipmentChange`, `lookAt` and `playNote` families and `Chunk` do **[to verify per piece with `OverrideAuditTest`]**.

### 7. Tests

Every contract member gets one GameTest that the platform answers and one binding test over the fakes. In addition:

| Piece | GameTests | Differential (one at most) |
|---|---|---|
| A1 | a marked entity is gone after its chunk was unloaded and loaded, also as a rider and at a save without plugins; an entity of a mod that is never saved stays unsaved after `setPersistent(true)`; an entity nobody marked has the same saved bytes as before; invisible through the end of an effect; a slime created, given size 4 and then added is of size 4; the pair that pushes and the pair that does not, with a team rule on top; an unaware mob falls and is pushed but does not think | marks, spawn reason and wetness of a zombie, a spawner's zombie and a plugin's |
| A2 | one launch event per shot; a mod's item use event is posted; a worn-out tool breaks once and is gone once | `launchProjectile` of every type: velocity, shooter, events |
| A3 | a mob walks to a place and stops; a path into an unloaded chunk loads nothing | none |
| B1 | `breakBlock` refused by a mod's listener leaves block and tool; drops fall once; `dropHeld` at a full and an empty hand conserves the items; a cooldown asks the hook once | cooldown, attack strength, experience, sleep |
| B2 | a pack's answer is kept until the login ends; a statistic of a mod's item | statistics and recipe book with their events; packs by the recorded packets |
| B3 | packets by a recording client; nothing is sent to a player who left | none: `sendSignChange` and the others are compared in the GameTest with the game's own packets |
| B4 | a hidden entity stays hidden when tracked again and through a reload of its chunk; the scaled client and the unscaled server; a conversation's line reaches no chat listener | a conversation with a prompt, escape and timeout |
| C1 | a mod's loot modifier is in `blockDrops`; a shape of a mod's block; a file from before the last data version | `Block` members over thirty states |
| C2 | the limit; the whitelist event comes once; `stop` from another thread | `/wg report` |
| C3 | a falling block lands once; an item given to a function is in the world once, and none when the add is refused | none: EssentialsX and Multiverse-Core tests cover it |
| C4 | chunk data over a save and a start **without plugins**; a chunk without data has the same bytes as before; a limit of 0 closes one category and not a mod's; no cost in `canSpawnForCategory` without a plugin | Multiverse-Core: `spawning` settings of a world |

### 8. Refused or left for later

| Members | Reason |
|---|---|
| View, send and simulation distance, the writes of `Player` and `World` (6) | Paper's own chunk system. The game sends and ticks one distance; a per-player value would need its chunk tracking replaced, where mods hook too. They still throw: a plugin that lowers the distance to spare the server must not believe it did. FastAsyncWorldEdit calls it for its experimental dynamic chunk rendering only **[read: the setting guards the class; its default is to verify]** |
| `setHardcore`, `setMaximumNoDamageTicks`, `setMaximumAir`, `registerAttribute` | as in ADR-066: one level data for all dimensions, a constant, and fields that mods read through their own overrides |
| `setAffectsSpawning`, flying fall damage, regeneration and starvation rates, void damage, friction, `lockFreezeTicks`, `setPose`, `setNoPhysics` | fields of Paper in code that runs each tick, or state the client overrules; no plugin known that needs them |
| `Player#loadData` | replaces a live inventory with a saved one: items are lost or doubled |
| `copy`, `createSnapshot`, `getAsString`, the entity factory | copies the saved data of a mod's entity, items and owners included. Needs rules of its own |
| `Server#reload`, `reloadData`, `reloadPermissions`, `updateResources` | Bukkit's reload breaks plugins; a data reload belongs to the operator (`/reload` can be dispatched) |
| Statistic writes of an offline player (15) | ADR-069: collides with a login |
| `regenerateChunk`, `getCategory`, `setHurtDirection` | Paper throws too |
| `addRecipe` to `updateRecipes`, `craftItem` | **own ADR, the next one by value**: recipes live in a map that every reload replaces and that mods and recipe viewers cache |
| Maps, advancements, merchants (`openMerchant`, `createMerchant`), loot tables by key | own ADRs: each is a family of types |
| `getStructures`, `locateNearestStructure`, `locateNearestBiome` | the structure registry is not there yet, and a search may hold the tick for seconds |
| `getMemory`, mob goals, raids and the dragon battle of a world, tick manager, warden numbers, shoulders, cookies, sounds of an entity, bee stingers, map and block entity packets, sent chunks | next batch: no obstacle known, little use |
| `generateTree` with a consumer, predicate or delegate | as in ADR-066 |
| `createWorld`, `unloadWorld`, generators, populators | ADR-068 |
| `Item` and the other entity types | not in this batch. Pickup, owner and lifetime of a dropped item come first |

## Consequences

- 348 members of the API and the 17 of `Pathfinder` get an answer when all pieces land, at most 7 points of method coverage (the report counts a member once where it is declared). Wave 1 alone is 106.
- Nine groups of hooks. Without plugins each reads one field and changes nothing; chunk data and persistence read the object's own mark instead, which is null for everything no plugin touched. C4 and A1 run the allocation test and the idle MSPT budget.
- Compared with the reference projects: Arclight, Mohist and Youer carry CraftBukkit's fields and tests inside the game's methods, which also overrides what a mod answers. Eris adopts Paper's names in the saved data, so worlds move, and avoids the override by rule 1 of section 2.

## Amendment A: entity data that must be true (2027-01-02)

Status: accepted; contracts implemented, pieces D1 to D3 open. Evidence as above: `javap` on build 133 and the 21.1.268 sources, nothing run.

**Context.** After the follow-up of ADR-071 a read of an entity type answers a neutral value instead of throwing, so that a protection listener keeps working. For some reads that is worse than an exception: plugins read and then remove. A trident saver that is told "a plain trident" gives that back and deletes the enchanted one; an anti-lag cleaner that is told "not from a player" clears a player's drop.

**Rule.** For data a plugin may act on by removing the entity, the answer is the game's or there is none. So:

1. Each kind has a view, present exactly for the game's class and its subclasses, a mod's included. The members of a view have no defaults: whoever gives the view answers all of it, from `handle()` and, for an entity that is gone, from the last object (`lastSeen()`). The wrapper's entry in `NeutralReads` goes with the piece.
2. The binding half is merged with its platform half or after it, never before. There is then no entity of these kinds without its view, and the binding may treat an empty one as a bug.
3. The fakes fail a test that reads what it did not give (`FakeViews`).

| Kind | View | Semantics that are easy to get wrong |
|---|---|---|
| Arrow, trident, a mod's arrow | `arrow()`, `trident()` | `item()` is the whole stack, `pickupItemStack`. An infinity bow's arrow and a mob's carry an item too, so a plugin must also see the true `pickup()`. `setItem` of a trident does not change its loyalty: the game takes that at the throw. Attached block: the one at its position while `inBlock`. The block that shot it is `shooterBlock()` already. Knockback strength and `setShotFromCrossbow` do nothing on Paper either |
| Falling block | `fallingBlock()` | `getBlockData` and `getMaterial` no longer wait for an event. A block entity's data is not handed out with `getBlockState`. Paper's two damage setters also switch `hurtsEntities` on above 0, which is the binding's part. The game always ends one after 600 ticks: `doesAutoExpire` is true, its setter is refused |
| Armour stand | `armorStand()` | Bukkit turns in radians, `getBodyRotations` and the contract in degrees. A hand slot counts as disabled when the stand has no arms. `Bukkit#setDisabledSlots` writes the three bits of each slot. `canMove` and `canTick` are fields of Paper: the answers are true here, the setters are ignored with one warning |
| Enderman | `enderman()` | |
| Creeper | `creeper()` | `setPowered` asks `CreeperPowerEvent` in the binding, as Paper does in its wrapper; the contract asks nobody, or it would come twice. Fuse checks are the binding's. The igniter is noted at the click while plugins run |
| Dropped item | `droppedItem()` | `canPlayerPickup` is a pickup delay other than 32767, `willAge` and `isUnlimitedLifetime` are the age -32768. NeoForge keeps a mod's life span in `lifespan`, which stays as it is. `mobsMayTake` is a second condition beside `hasPickUpDelay` in the loop of `Mob#aiStep`; a mob that finds items in another way is asked through the events |
| Firework | `firework()` | `setFireworkMeta` writes the item and then a new lifetime from the power, two calls |
| Painting | `paintingVariant()` | `Art` is an enum: for a mod's or a data pack's picture `getArt` answers null, because any constant would be false and a saver would hang another picture. Known difference; Paper throws for one without a key |
| Primed TNT | `primedTnt()` | Power and fire are marks for the explosion site, where `ExplosionPrime` starts from them (`PrimedTntBlastMixin` exists) |
| Zombified piglin | `neutralMob()` | The game's interface, so wolves, bees and a mod's mobs can use it later. `setAngry(true)` is 400 ticks |
| Warden | `warden()` | 40 and 80 are the game's steps; the level is the binding's. `setAnger` is forget, then add, as on Paper |
| Wither | `wither()` | `canTravelThroughPortals` is a field of Paper: false is the game's answer, the setter stays refused |
| Hopper and TNT minecart | `minecart()` | The pickup cooldown of a hopper minecart throws on Paper too |
| Zombie | `zombie()` | See below |

**Zombie as a type.** An entity with `zombie()` is a `Zombie` for plugins, so `(Zombie) entity` holds as EssentialsX does it. The binding gives `Zombie` to zombies, to zombie villagers and to a mod's subclass, `Husk` and `Drowned` to those two, and `PigZombie` stays. New shape `ZOMBIE`, decided by the view after the vanilla key, before the category; the facade gets it from the same place. A zombie villager is not a `ZombieVillager` yet: its profession and cure need a contract, and a cast fails as it does today. `setVillager` and `setVillagerProfession` throw as on Paper. `burnsInDay` is the one mark: a second condition at `Zombie#isSunSensitive`'s result, saved as `Paper.ShouldBurnInDay`. Paper lets `true` burn a husk; Eris does not (rule 1 of section 2).

**A mod's arrow** is an `AbstractArrow`, `Trident` when it extends the game's trident: a new shape, by the view, with the mod's own `EntityType`. Today it is a `Projectile` only, so a collector of arrows does not see it.

| Piece | Kinds | Members | Platform files | Binding files |
|---|---|---|---|---|
| **D1** | arrow, trident, falling block, dropped item | 70 | new `McArrow`, `McTrident`, `McFallingBlock`, `McDroppedItem` and accessors, the pickup condition; `EntityTraits`, `McEntity` | `ErisArrow`, `ErisSpectralArrow`, `ErisTrident`, new `ErisAbstractArrow`, `ErisFallingBlock`, `ErisItemEntity`; `EntityShape`, `ErisObjects` |
| **D2** | zombie, armour stand, enderman, creeper | 100 | new `McZombie`, `McArmorStand`, `McEnderman`, `McCreeper`; `EntityTraits`, `McLivingEntity` | new `ErisZombie`, `ErisHusk`, `ErisDrowned`; `ErisPigZombie`, `ErisArmorStand`, `ErisEnderman`, `ErisCreeper`; `EntityShape`, `ErisObjects` |
| **D3** | firework, painting, TNT, anger, warden, wither, carts | 65 | new `McFirework`, `McPrimedTnt`, `McNeutralMob`, `McWarden`, `McWither`; `McMinecart` | the wrapper of each |

The counts are rounded; most members are one line over the view. D1 first, as it is what loses items. D1 and D2 share `EntityShape` and `ErisObjects`, and all three share `McEntity` or `McLivingEntity` with A1 and A2: run them in lane A, in front of A2.

**Tests.** D1: an enchanted, named and damaged trident is the same stack in `getItemStack`, read in the hit event, from the entity list and after its chunk was unloaded and loaded; take and remove leaves exactly one; a mod's arrow with a mod's item; a falling chest of a mod keeps its data and a changed state drops it; a mob leaves a forbidden item, and takes it when allowed again. D2: EssentialsX `/spawnmob zombie:baby`; a baby husk; each lock of a stand against a click. D3: a picture of a mod answers null and hangs unchanged; TNT with power 0 and with fire. One differential for each piece over every read of its kinds from a spawn, the entity list and an event.
