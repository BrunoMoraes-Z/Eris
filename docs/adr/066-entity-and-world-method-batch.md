# ADR-066: Entity and world method batch

- Status: Accepted; both tracks implemented and reviewed
- Date: 2026-12-26
- Continued by: [ADR-072](072-entity-player-world-method-batch.md), which amends section 6 (collision, persistence, invisibility, spawn limits and ticks, the next batch)
- Relates to: ADR-009 (threads), ADR-012 and ADR-055 section 6 (facade), ADR-028 (mod veto), ADR-043 (healing), ADR-051 (entity calls), ADR-056 (sounds)
- Evidence: Paper facts were read with `javap` in 1.21.1 build 133, game facts in the NeoForge 21.1.268 patched sources. Nothing was run. **[to verify]** marks what the implementer checks

## Context

At `65e4a11b` the binding implements 1194 of 4696 abstract methods. `LivingEntity` (25 of 123) and `World` (103 of 243) have the largest gaps a plugin can reach.

The call sites of the 12 plugin jars in `local/cache/service-plugins` were read from their constant pools and compared with `unsupported.txt`. Only calls whose owner is an entity or world type count.

| Called by | Still unsupported |
|---|---|
| EssentialsX | `World#generateTree(Location, TreeType)`, `Entity#setLastDamageCause` |
| GriefPrevention | `getTargetBlockExact(int, FluidCollisionMode)` |
| SkinsRestorer | `resetMaxHealth` |
| WorldGuard (`/wg report`) | `getAllowAnimals`, `getAllowMonsters`, the spawn limits of a world |
| WorldEdit, FastAsyncWorldEdit | `generateTree` with a `Predicate` or a `BlockChangeDelegate`; `Player#setViewDistance` |
| XSeries, a library shaded into SkinsRestorer | particles, `getAttribute`, glowing, gravity, silent, invulnerable, absorption, no-damage ticks. Weak evidence: the library offers them, SkinsRestorer may never call them |

The target plugins therefore need only a few of these methods. **The rest of the batch is chosen by judgement**: calls that are common in combat, hologram, minigame and protection plugins. No call count supports that part.

## Decision

### 1. What gets in

A method is in the batch when a public game method, or one narrow access transformer, can do it. No new Mixin, no new saved data, no setting the game does not have. Types of single mobs (`Horse`, `Villager`, `Zombie`) and the members of `Mob` belong to another track.

The batch has **158 methods**: 81 in track E and 77 in track W, 28 of them particle overloads over one conversion. All are abstract, so all count for the coverage figure.

### 2. Track E: entities (81)

**`Entity` (28)**

- Box and place: `getBoundingBox`, `getHeight`, `getWidth`, `getFacing`, `isOnGround`, `isInWater`, `isUnderWater`, `isInLava`, `getNearbyEntities(double, double, double)`
- State, read and write: `isGlowing`, `setGlowing`, `isInvulnerable`, `setInvulnerable`, `isSilent`, `setSilent`, `hasGravity`, `setGravity`, `isCustomNameVisible`, `setCustomNameVisible`, `isSneaking`, `setSneaking`, `getTicksLived`, `setTicksLived`
- `getScoreboardTags`, `addScoreboardTag`, `removeScoreboardTag`
- `getLastDamageCause`, `setLastDamageCause`

**`LivingEntity` with `Damageable` and `Attributable` (40)**

- Health: `getAbsorptionAmount`, `setAbsorptionAmount`, `setMaxHealth`, `resetMaxHealth`, `heal(double, RegainReason)`, `getAttribute`
- Damage: `damage(double, DamageSource)`, `getNoDamageTicks`, `setNoDamageTicks`, `getMaximumNoDamageTicks`, `getLastDamage`, `setLastDamage`, `getKiller`, `setKiller`, `attack`, `knockback`
- `clearActivePotionEffects`, `getRemoveWhenFarAway`, `setRemoveWhenFarAway`, `getCanPickupItems`, `setCanPickupItems`, `swingMainHand`, `swingOffHand`, `isSleeping`, `isClimbing`, `isRiptiding`, `getEyeHeight(boolean)`
- Sight: `hasLineOfSight(Entity)`, `hasLineOfSight(Location)`, `getLastTwoTargetBlocks`, `rayTraceBlocks` (2), `rayTraceEntities(int, boolean)`, `getTargetBlock(int, FluidMode)`, `getTargetBlockExact(int, FluidCollisionMode)`, `getTargetBlockFace` (2), `getTargetBlockInfo(int, FluidMode)`, `getTargetEntity(int, boolean)`, `getTargetEntityInfo(int, boolean)`

**`AttributeInstance` (13)**: every method.

### 3. Track W: worlds (77)

**`World` (63)**

- Rays: `rayTraceBlocks` (4), `rayTraceEntities` (5), `rayTrace` (2), `lineOfSightExists`, `hasCollisionsIn`
- `spawnParticle` (14)
- Blocks: `setType` (2), `setBlockData` (2), `generateTree(Location, TreeType)`, `generateTree(Location, Random, TreeType)`
- Forced chunks: `isChunkForceLoaded`, `setChunkForceLoaded`, `getForceLoadedChunks`
- Dimension: `isNatural`, `isBedWorks`, `isRespawnAnchorWorks`, `isPiglinSafe`, `isUltraWarm`, `hasCeiling`, `hasRaids`, `isFixedTime`, `isDayTime`, `isHardcore`
- Spawning: `getAllowAnimals`, `getAllowMonsters`, `setSpawnFlags`, `getSpawnLimit` and its six getters by category, `getTicksPerSpawns` and its six

**`Player` (14)**: `spawnParticle`. It is here because it shares the data conversion, and track E does not touch `ErisPlayer`. If the track gets long, this part lands last.

### 4. Contracts

The Javadoc is the contract. The defaults throw, as in ADR-051, and become abstract when the last track lands.

| Type | New |
|---|---|
| `EntityBridge` | `boundingBox`, `width`, `height`, `isOnGround`, `isInWater`, `isUnderWater`, `isInLava`, `facing`, `ticksLived`, `setTicksLived`, `flag`, `setFlag`, `setSneaking`, `scoreboardTags`, `addScoreboardTag`, `removeScoreboardTag` |
| `LivingEntityBridge` | `attribute`, `absorption`, `setAbsorption`, `heal`, `damage(double, DamageRequest)`, `noDamageTicks`, `setNoDamageTicks`, `maximumNoDamageTicks`, `lastDamage`, `setLastDamage`, `killer`, `setKiller`, `clearEffects`, `hasLineOfSight` (2), `targetEntity`, `removeWhenFarAway`, `setRemoveWhenFarAway`, `canPickUpItems`, `setCanPickUpItems`, `swing`, `attack`, `knockback`, `isSleeping`, `isClimbing`, `isRiptiding` |
| `WorldBridge` | `rayTraceBlocks`, `hasCollisions`, `spawnParticles`, `forcedChunks`, `setChunkForced`, `dimensionTraits`, `isDay`, `isHardcore`, `spawnsMonsters`, `spawnsAnimals`, `setSpawnFlags`, `placeFeature` |
| `PlayerBridge` | `spawnParticles` |
| New types | `AttributeBridge`, `AttributeModifierInfo`, `Box3d`, `BlockHit`, `EntityHit`, `EntityFlag`, `RayFluids`, `DamageRequest`, `DimensionTraits`, `ParticleBurst`, `ParticleData` |

Everything else is composed in the binding. Off the server thread it uses `AsyncGuard.run` for void calls and the `ErisServer` helpers for calls that answer; `getNearbyEntities` throws, as on Paper.

### 5. Points that are easy to get wrong

**Track E**

- **Attributes.** `AttributeMap#getInstance` inserts into a plain map, so a racy read must not call it. `hasAttribute`, `getValue` and `getBaseValue` do not insert. A read that fails because the map changed answers the default. The list of modifiers is main thread only and may use `getInstance`, as Paper does. `getAttribute` answers null when the entity lacks the attribute. The methods by `UUID` use the key `minecraft:<uuid>`, after Paper's table of old vanilla ids (`AttributeMappings`) **[to verify: its content]**.
- **`setMaxHealth`** sets the base value, then lowers the health when it is above the new number. `resetMaxHealth` uses the attribute's default, 20, not the mob's own. Both as on Paper.
- **`isInvulnerable`** asks `isInvulnerableTo(generic)` on Paper. In NeoForge that posts an event, so off the server thread only the flag is read.
- **`heal`** notes its cause for the hook of ADR-043 before it calls the game, and drops the note when a mod stopped the heal, or the next heal gets it.
- **`setKiller`** writes the fields: `setLastHurtByPlayer` sets the timer to the entity's age, Paper sets 100, or 0 for null. Paper writes `lastHurtByMob` without its timestamp, so the mob does not start to fight back.
- **`damage(double, DamageSource)`** needs the direct entity and the location, which `ErisDamageSource` and its builder drop today.
- **`getLastDamageCause`** is the last event the binding built, kept in the wrapper as on Paper. The event is built only while a plugin listens, so without a listener it is null. Known gap.
- **`setCanPickupItems(false)` on a player** throws `UnsupportedOperationException`: Paper added a field for it. The getter answers `true` for a player.
- **`getScoreboardTags`** is the live set on Paper. The binding answers a set whose `add` and `remove` go through the bridge.
- **`setTicksLived`** on a dropped item also changes its despawn age on Paper, and on a falling block its fall time. Not here. Known gap.
- **`getTargetBlockExact(int)`** exists as an approximation and becomes the ray trace.

**Track W**

- **Rays load no chunk.** The one exception in the batch is `hasLineOfSight(Entity)` of track E, the game's own check. Paper stops without a hit at a chunk that is not loaded; `Level#clip` in NeoForge would load it. The platform walks `BlockGetter#traverseBlocks` itself with `getChunkNow`, and keeps `clipWithInteractionOverride`.
- `rayTraceEntities` is composed from `getNearbyEntities` and `BoundingBox#rayTrace`. A distance below 0 answers null.
- **Particles.** The 32 and 512 blocks hold for `World` only; a player's own call always sends. The Bukkit data is turned into the immutable `ParticleData` before the call is queued, because plugins reuse and change their objects. Old `MaterialData` is accepted. Async particle calls are common in plugins; they arrive one tick later.
- **Forced chunks.** `setChunkForced` with nothing to change clears the unsaved flag of earlier marks (MC-143952, ARCHITECTURE section 15). The platform compares first. This protects plugin calls only, not `/forceload`.
- **Spawn limits and ticks per spawn** answer what `Server` answers already. No contract.
- **Spawn flags** of a dimension are overwritten by the game when the difficulty changes.
- **Trees.** The binding maps `TreeType` to the feature keys of `CraftRegionAccessor#generateTree`; crimson and warped fungus use the planted form. No `StructureGrowEvent` fires, as on Paper.
- **`setType`, `setBlockData`** go through `setBlockState` with physics.

### 6. Left out, with the reason

| Methods | Reason |
|---|---|
| `setMaximumNoDamageTicks` | the game field is a constant that the compiler copied into its readers |
| `setMaximumAir`, `setCollidable`, `isCollidable`, `setPersistent`, `isPersistent`, `setInvisible`, `registerAttribute`, `World#getPersistentDataContainer` | Paper adds a field or method to the game; needs Mixins, and most need saved data |
| `getCategory` | Paper throws too |
| setters of spawn limits, ticks per spawn, view and simulation distance, `setHardcore` | the game has no such setting per dimension |
| `unloadChunk` (3), `unloadChunkRequest` | `save = false` throws away unsaved chunk data, that of mods included; owner decision |
| `generateTree` with a consumer, predicate or delegate | needs a capture of the changes; no target plugin uses it without its own fallback **[to verify]** |

**Next batch, no obstacle known:** item use (`getActiveItem` and relatives), arrows and stingers in the body, body yaw, `launchProjectile`, falling blocks, `spawnArrow`, save and autosave, counts, players seeing a chunk, plugin messages to a world, view distance reads, and the `Server` reads of `/wg report` (`getAllowFlight`, `getViewDistance`, `getGenerateStructures`, `getWorldType`).

## Tracks

| Track | Platform half | Binding half |
|---|---|---|
| **E** | `McEntity`, `McLivingEntity`, new `McAttribute` | `ErisEntity`, `ErisLivingEntity`, `ErisDamageSource` and its builder, new `ErisAttributeInstance`, the place that fires `EntityDamageEvent` |
| **W** | `McWorld`, new `McRays` and `McParticles`, `McPlayer` for particles | `ErisWorld`, new `Particles` and `Trees`, `ErisPlayer` for particles |

- **Dependencies, at run time only.** The sight methods of E call `World#rayTraceBlocks` of W; `World#rayTraceEntities` of W calls `Entity#getBoundingBox` of E. Both compile alone, because they call the Paper interfaces. Each track tests against its fake; the second to merge runs the GameTests of both pairs.
- **Shared files:** `accesstransformer.cfg`, `paper/build.gradle` (stub of `AttributeInstance`, E), the test fakes, the GameTest registration, `docs/PROGRESS.md`.
- **Access transformers.** E: `AbstractArrow#inGround`, `LivingEntity#lastHurt`, `lastHurtByPlayer`, `lastHurtByPlayerTime`, `lastHurtByMob`, `Mob#persistenceRequired` (the game can only set it to true). W: `ServerChunkCache#spawnEnemies`, `spawnFriendlies`.
- **Facade.** `CraftPlayerBase` and its siblings forward abstract methods only. A default method that the binding overrides needs a forward by hand (ADR-055 section 6).

## Acceptance

| Track | GameTests | Binding tests |
|---|---|---|
| E | reading an attribute's values creates no instance; a mod's attribute by key; a modifier added twice throws; a transient one is not saved; one regain event with its reason, also after a heal a mod stopped; a kill credited by `setKiller` drops player loot; sight at 128 blocks and into an unloaded chunk; `targetEntity` behind a wall | off-thread rules, tag set, UUID keys, `setMaxHealth` below the health, player pickup |
| W | a ray through grass, water and a filter; a ray into an unloaded chunk loads nothing; **a forced mark survives a second identical call and a save**; each `ParticleData` form builds its options, wrong data throws; range and hidden source; an oak, a mushroom, chorus; traits of the three dimensions | every overload reaches the same burst; data copied before queueing; all `TreeType` constants mapped |

Differential rows against Paper: an entity's state after each setter, attribute modifiers, hit block, face and position of ten rays, a fixture that reads the spawn settings of each world, and EssentialsX `/tree` and `/bigtree`. A tree's shape is random: compare the answer and that a tree stands there. `/wg report` still fails after this batch, because it also reads four `Server` methods of the next one.

Every new `@MainThread` method throws off the server thread.

## Consequences

- No hook and no Mixin: a server without plugins is untouched.
- Coverage goes from 1194 to 1352 of 4696 (28.8%) when both tracks land.
- Compared with the reference projects: Arclight, Mohist and Youer carry CraftBukkit and add Paper's fields to the game, so they have the setters of section 6. Eris leaves them out until a plugin needs one and an ADR covers its saved data.

## Owner decisions

- 2026-12-26: `World#unloadChunk(x, z, false)`, when implemented, always saves the chunk. Eris never discards unsaved chunk data, mods' included, although Paper does.

## Known gaps found in review

- A permanent attribute modifier on a player is lost at death. Paper keeps the same `ServerPlayer` on respawn; NeoForge creates a new one and copies base values only. `setMaxHealth` and `setBaseValue` survive. Left as the game behaves until decided.
- Off the server thread, ray traces and `lineOfSightExists` wait for the server thread (up to 10 s, then they throw), and a plugin's block filter runs there.
- A very long upward ray keeps walking above the build height, as on Paper.
- The EssentialsX `/tree` and `/bigtree` differential and a Paper differential for the entity track are not written.

## Amendment A: plugin chunk tickets (2026-12-29, accepted by `eris-architect` with changes)

Status: implemented (platform and binding); the failed unload of ADR-068 (T3) comes with that track. Paper facts were read in the decompiled 1.21.1 build 133, game facts in the NeoForge 21.1.268 sources. Nothing was run.

### Facts

- **Paper.** `CraftWorld#addPluginChunkTicket` requires an enabled plugin, adds a ticket of its own type at distance 2 (level 31, entity ticking) and loads the chunk synchronously when the ticket is new. `PaperPluginInstanceManager#disablePlugin` removes a plugin's tickets of every world as its last step.
- **Paper, empty worlds.** `WorldConfiguration.UnsupportedSettings#disableWorldTickingWhenEmpty` is `false` by default, so on Paper every world always ticks its entities, with or without tickets.
- **NeoForge, empty worlds.** `ServerLevel#tick` stops entities and block entities after 300 ticks without players unless `ForcedChunkManager.hasForcedChunks` is true. That knows `/forceload` and the chunks mods force through NeoForge, not other ticket types.
- `DistanceManager#removeTicketsOnClosing` drops every ticket that is not `UNKNOWN` or `POST_TELEPORT`. The unload of ADR-068 calls it, many times, while it drains.
- `MinecraftServer#execute` on the server thread queues the task when another task is running, so it is no way to release something at once.

### Decision

| Point | Decision |
|---|---|
| Contract | `WorldBridge`: `addPluginTicket`, `removePluginTicket`, `removePluginTickets`, `pluginTicketOwners`, `pluginTickets` |
| Owner | **The plugin's name, a `String`**, not an `Object` as proposed. Identity through stable keys (ARCHITECTURE section 9.2); an object would hold the plugin's class loader in the game layer if a release were ever missed. The binding turns names into `Plugin` objects and leaves out a name that is no longer known |
| Empty world | **A world with a plugin ticket keeps ticking.** A plugin that holds a chunk for a farm or a machine expects that, and on Paper it holds. A world without a ticket goes idle as on official NeoForge; that stays a known difference from Paper |
| Threads | Changes on the server thread, done when the call returns. The two lists are racy snapshots, as Paper does not guard them |
| Defaults | They throw, except `removePluginTickets`: it runs at every disable, and nothing can be held before the platform implements `addPluginTicket` |

### Rules for the platform

1. Its own record, chunk to owners, kept with the **level** and not with the key, is the truth. The game gets **one** ticket per chunk of one `TicketType<ChunkPos>` (distance 2, `forceTicks` false, no timeout), added with the first owner and removed with the last. The record can be read from any thread.
2. While a level has a ticket, a `LevelTickEvent.Pre` listener calls the public `ServerLevel#resetEmptyTime` for it. NeoForge posts that event right before `ServerLevel#tick`. The listener is registered with the first ticket and removed with the last: no Mixin, and nothing exists on a server without plugins.
3. **Unload (ADR-068 T3).** While a level is being unloaded, `addPluginTicket` answers `false`, or a handler of a chunk unload could keep the drain from ending; removals still work on the record. A failed unload puts the game tickets back from the record. A finished unload, or a discard, drops the record.
4. `forcedChunks`, NeoForge's `ForcedChunkManager` and `chunks.dat` are not touched.

### Rules for the binding

1. `addPluginChunkTicket` checks for null and `isEnabled` as Paper does. A call from another thread checks `isEnabled` again when it runs on the server thread, or a ticket could appear after its plugin's release.
2. The release calls the bridge directly for every world, never through `AsyncGuard`, the main queue or `server.execute`. It runs after `onDisable` even when that threw, and also when a plugin fails while it is being enabled (`PluginInstance#discard`), because `onEnable` may have taken tickets already. One world that fails does not keep the others from being released. One exception: a plugin disabled from another thread of a running server has its release queued, because the call is refused there and the tickets would stay.
3. `getPluginChunkTickets()` may load a chunk to answer, as on Paper, and is then a server thread call like `getChunkAt`; the bridge call under it is not.

### Acceptance

- **GameTests:** a new ticket loads the chunk and its entities tick; two owners on one chunk, the first release keeps it; the chunk unloads after the last; a `/forceload` mark and a plugin ticket on one chunk do not remove each other; nothing in `chunks.dat`; an entity in an empty dimension still ticks after 400 ticks with a ticket and stops without; no listener is registered without tickets.
- **Binding tests:** a disabled plugin is refused; an off-thread add that runs after the disable adds nothing; the release after an `onDisable` and an `onEnable` that throw.
- **Differential:** add, list and remove, and the tickets of a disabled plugin.
- With T3: a failed unload keeps the tickets, a finished one followed by a load of the same key has none.

### Compared with the reference projects

Paper adds the ticket type and its queries to the game's chunk system, and ports of CraftBukkit carry that as patches. Eris adopts Paper's level and life cycle and avoids the patch: the record lives beside the game, which sees an ordinary ticket.
