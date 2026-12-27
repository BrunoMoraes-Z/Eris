# ADR-045: Mobs and other entities changing the world

- Status: Proposed; design by `eris-architect`. M1 (M1a platform, M1b binding and differential) is implemented; M2 is not. Owner questions at the end carry defaults
- Date: 2026-12-24
- Relates to: ADR-039 (world-protection events; this is its "next slice" for `EntityChangeBlock` and `EntityInteract`), ADR-016 (fake players), ADR-028 (mod veto), ADR-030 and ADR-031 (deciding at the action site, a cancel is final), ADR-042 (handler list registration, in progress on another branch), ADR-043 (player action events, in design on another branch)
- Evidence tags: **[verified]** read for this ADR in the NeoForge 21.1.268 patched sources and jar, with `javap` on Paper 1.21.1 build 133, in the bytecode of the pinned WorldGuard 7.0.12 and GriefPrevention 16.18.5 jars, or by a static scan of the 76 mods of the test pack, jar-in-jar included. **[inferred]** follows from those but was not run. **[to verify]** is for the implementer. Behaviour is described, not copied (ADR-011).

## Context

On Eris an enderman takes blocks out of a claim, a wither digs through a protected region, a zombie breaks its doors, a ravager and a rabbit eat its crops and a mob tramples its farmland. WorldGuard and GriefPrevention refuse each of these on Paper, through events that Eris does not fire.

## The events

| Concrete class | Parent and handler list | WG | GP | Fired by Eris |
|----------------|-------------------------|----|----|---------------|
| `org.bukkit.event.entity.EntityChangeBlockEvent` | `EntityEvent`, own list | yes, twice | yes, twice | yes |
| `org.bukkit.event.entity.EntityBreakDoorEvent` | `EntityChangeBlockEvent`, **the parent's list** | tested with `instanceof` in the parent's handler | yes | yes |
| `org.bukkit.event.entity.EntityInteractEvent` | `EntityEvent`, own list | yes, twice | yes | yes, for farmland and turtle eggs (see below) |
| `org.bukkit.event.block.EntityBlockFormEvent` | `BlockFormEvent`, **the parent's list** | yes, and as `BlockFormEvent` | yes, for players | yes |
| `org.bukkit.event.player.PlayerInteractEvent`, action `PHYSICAL` | already fired for clicks | yes | yes, turtle eggs | yes, for farmland and turtle eggs |

All rows **[verified]**. The last one was not asked for. Paper reports a player who tramples as `PHYSICAL` and any other entity as `EntityInteract`, from the same two call sites. Eris fires no `PHYSICAL` today, so without it "farmland and turtle eggs are protected" would hold for cows and not for visitors.

### What the plugins decide with them **[verified]**

- **GriefPrevention, `EntityChangeBlock`:** refuses by type and setting (enderman, silverfish, rabbit, ravager), endermen always inside a claim, the wither in a claim that does not allow explosives, farmland to dirt by a mob always and by a player through the build check, powder snow by the responsible player, a ridden vehicle by its rider, a projectile by its shooter, and a falling block that lands in a claim it did not start in. For the last one it stores the start as metadata on the entity **at the take-off event** and reads it at the landing, so both events are needed, for the same entity.
- **GriefPrevention, others:** `EntityBreakDoor` and `EntityInteract` on farmland by setting; `EntityInteract` also when a player rides the entity.
- **WorldGuard, `EntityChangeBlock`:** settings for falling sand and gravel, endermen, the wither and doors, the region flag `wither-damage`; then every change is translated into its own break and place checks with the entity as the cause. `EntityInteract` becomes its "use block" check; settings for farmland and turtle eggs. `EntityBlockForm` becomes a place check; a setting for snow golem trails.
- Both test Java types (`FallingBlock`, `Enderman`, `Projectile`, `Vehicle`, `Snowman`), not only `EntityType`. A plain wrapper would be judged wrongly without an error.

## Paper's firing sites, ranked

`CraftEventFactory#callEntityChangeBlockEvent(entity, pos, newState[, cancelled])` builds `new EntityChangeBlockEvent(entity, block, blockData(newState))` and answers "not cancelled". 36 game classes besides the factory call it **[verified]**. "Fluid" is the state the block's fluid leaves behind, air unless waterlogged. Rank is the damage an unprotected build takes today, then how easily it is caused.

| # | Site (Paper) | `getTo()` | After a cancel on Paper | Track |
|---|--------------|-----------|-------------------------|-------|
| 1 | `WitherBoss#customServerAiStep`, each block | fluid | next block | M1 |
| 2 | `EnderMan` take goal | fluid | nothing taken | M1 |
| 3 | `EnderMan` leave goal | the carried state, shaped by its neighbours | keeps carrying it | M1 |
| 4 | `BreakDoorGoal#tick` (`EntityBreakDoorEvent`) | fluid | the breaking starts again from zero | M1 |
| 5 | `FarmBlock#fallOn`, after `PHYSICAL` or `EntityInteract` was allowed | dirt | stays farmland | M1 |
| 6 | `Ravager#aiStep`, leaves; `CropBlock#entityInside`, crops | fluid; air | next block; stays | M1 |
| 7 | `Silverfish` wake-up goal; merge goal | fluid, or the host block when griefing is off; the infested block | next block; the silverfish stays | M1 |
| 8 | `Rabbit` garden goal | fluid at age 0, otherwise one age less | the goal goes on and asks again next tick | M1 |
| 9 | `EatBlockGoal`, plant and grass block | fluid; dirt | the sheep still counts as fed | M1 |
| 10 | `Fox` berries goal; `CaveVines#use` | age 1; no berries | nothing picked | M1 |
| 11 | `HarvestFarmland`, harvest and planting | fluid; the crop | stays; tries the next seed slot | M1 |
| 12 | `TntBlock`, burning projectile | fluid | not primed | M2 |
| 13 | `ChorusFlowerBlock`, `DecoratedPotBlock`, `PointedDripstoneBlock` (trident), projectile | fluid | stays | M2 |
| 14 | `PowderSnowBlock#entityInside`, burning entity | fluid | stays, the entity keeps burning | M2 |
| 15 | `FallingBlockEntity`, take-off and landing | fluid; the falling state | stays; the falling block vanishes without a drop | M2 |
| 16 | `WaterlilyBlock`, boat | fluid | stays | M2 |

The leftovers are listed under "Left out". `EntityInteractEvent(entity, block)` has 11 sites **[verified]**: farmland, turtle egg, `RemoveBlockGoal` (a zombie crushing a turtle egg), plates (2), tripwire, button, villager doors, big dripleaf, sculk sensor, redstone ore. `EntityBlockFormEvent(entity, block, newState)` has four: snow golem trail, wither rose, and the enchantment effects `ReplaceDisk` (frost walker) and `ReplaceBlock`.

**Order.** On farmland the interact event comes first, and `EntityChangeBlock` only when it was allowed **[verified]**. Every other site fires one event.

**Pre-cancelled events.** For grass, ravager crops and powder snow Paper fires an already cancelled event when `mobGriefing` is off, so a plugin can allow it **[verified]**. Eris stays silent: a hook never turns a "no" into a "yes" (ADR-039 section 1).

## Which NeoForge event could carry this

| NeoForge event | Verdict |
|----------------|---------|
| `EntityMobGriefingEvent` | **Not usable as the source.** It has the entity, no block and no new state, and it is posted when a goal *considers* acting (an enderman's `canUse`), often without a change after it **[verified]**. It stays the mods' veto: where it says no, Eris's site is not reached |
| `LivingDestroyBlockEvent` | **Used, through the result of its hook method.** `EventHooks#onEntityDestroyBlock` is asked per block by the wither and by mods' own bosses: 14 classes of the test pack call it (12 of L_Ender's Cataclysm, one of Ars Nouveau, one of Twilight Forest) **[verified]**. This gives plugins mod mobs that no Paper site covers |
| `BlockEvent.FarmlandTrampleEvent` | **Used, through the result of `CommonHooks#onFarmlandTrample`.** Posted after the game's roll and the griefing rule, like Paper's site; the Undergarden's farmland is covered too **[verified]** |
| `BlockEvent.EntityPlaceEvent` | Posted for an enderman putting down its block. The result of `EventHooks#onBlockPlace` is what the game tests, so the hook sits there |
| anything else | none exists for the other sites |

As in ADR-039, hooking the *result* instead of adding a listener makes the plugin's cancel final without `FinalVerdicts` and without a `[plugins.veto]` key.

## Options

1. A listener on `EntityMobGriefingEvent`. Rejected: no block, wrong moment.
2. Wrap `Level#setBlock` and `destroyBlock(pos, drop, entity)` once for every entity. Tempting because it would catch any mod mob. Rejected: it is the hottest write path of the pack, mods wrap it too, most calls name no entity, and by then the action has half happened (a silverfish is gone, TNT is primed).
3. **Decide at each action site, after every mod had its say**, in the forms of ADR-039 section 1. Chosen. The list is long, but each hook is one tested value.

## Decision

### 1. Hooks

The rules of ADR-039 section 1 apply unchanged: `@ModifyExpressionValue` (MEV, with injector `order = 100`), `@ModifyReturnValue` (MRV) and `@WrapWithCondition` (WWC) only; never `@Overwrite`, `@Redirect`, `@WrapOperation` or a cancellable `@Inject`; `priority = ProtectionMixinPriority.VALUE`; `require = 1`; one `MixinAudit` entry and GameTest per Mixin. A handler reads its volatile switch first and returns when it is off, then requires a `ServerLevel` on the server thread, suspends `captureBlockSnapshots` while plugins run (as `HangingMixinSupport`), and fails open with one WARN. The targets below exist in the 21.1.268 jar **[verified]**; that each injector applies to them is **[to verify]**.

**M1, mobs**

| Action | Eris hook | On a refusal |
|--------|-----------|--------------|
| Wither, and mod mobs that ask NeoForge | MRV on `EventHooks#onEntityDestroyBlock`; rules below | answers false |
| Enderman takes | MEV on `is(ENDERMAN_HOLDABLE)` in the goal's `tick`; the clip result is read as `@Local`, and a false one fires nothing | false |
| Enderman leaves | MEV on `EventHooks#onBlockPlace` in the goal's `tick` | true ("cancelled") |
| Door | MEV on `isValidDifficulty` in `BreakDoorGoal#tick`, evaluated only in the tick the door would break | false; the goal ends and starts again from zero |
| Farmland | MRV on `CommonHooks#onFarmlandTrample`: first the use, then the change | false |
| Ravager, leaves | MEV on `getBlock` in `aiStep`; only for a `LeavesBlock` | answers the block `AIR`, so nothing is broken there |
| Ravager, crops | MEV on `canEntityGrief` in `CropBlock#entityInside` | false |
| Silverfish wakes others | WWC on `destroyBlock` and on `setBlock` in the wake-up goal | skipped |
| Silverfish merges | MEV on `isCompatibleHostBlock` in the merge goal's `start` | false; the silverfish stays |
| Rabbit | MEV on the read of `canRaid` in `tick`; only when the block is a carrot | false; the goal ends |
| Sheep | MEV on both `canEntityGrief` in `EatBlockGoal#tick` | false; the sheep still counts as fed, as on Paper |
| Villager harvests | WWC on `destroyBlock` in `HarvestFarmland#tick` | skipped |
| Villager plants | MEV on `is(VILLAGER_PLANTABLE_SEEDS)`; only when the item is a `BlockItem` | false; the seed is kept, the next slot is tried |
| Fox | MEV on `is(SWEET_BERRY_BUSH)` and on `hasGlowBerries` in `onReachedTarget` | false |
| Turtle egg, trampled | MEV on `is(TURTLE_EGG)` in `destroyEgg`, after the roll; a *use*, no change event, as Paper | false |
| Turtle egg, crushed by a zombie | MEV on the read of `ticksSinceReachedGoal` that is tested against 60, in `RemoveBlockGoal#tick`; a *use* | answers 0. Skipping `removeBlock` alone would still play the break sound and particles every tick |
| Snow golem trail, wither rose | MEV on `canSurvive` in `SnowGolem#aiStep` and `LivingEntity#createWitherRose` | false; the rose drops as an item, as on Paper |
| Frost walker and `ReplaceBlock` | MEV on `getState` in both effects' `apply` | answers the state already there; the game's write then reports "no change" **[verified]** and sends no game event |

Rules for `onEntityDestroyBlock`, which has more callers than Paper has sites:

- **The ender dragon is skipped.** It asks through `CommonHooks#canEntityDestroy`, but Paper reports it as an `EntityExplodeEvent`. Eris does not report the dragon's digging at all today (gap, below).
- **A door is skipped when the mob has a `BreakDoorGoal`** (public `goalSelector.getAvailableGoals()`, read only for a door block with a listener). `BreakDoorGoal#canUse` asks at the start; without this rule one door would give a plain change event at the start and a door event at the end.
- **A mod may ask without then destroying.** Twilight Forest's `EntityUtil#canDestroyBlock` is only a test **[verified]**; whether every caller then destroys is **[to verify]**. The event means "about to". `getTo()` is the fluid, although a mod may set something else.

An edited `newState` of a snow golem trail is set by the handler, which then answers the refusal, as for fire spread (ADR-039 section 2). The wither rose cannot do that: a refusal there drops the rose as an item, which would then exist twice, so the edited state replaces the game's local one and the game sets it. For the two effects it is simply the state answered. `EntityChangeBlockEvent` has no setter for the new state **[verified]**, so that payload is read-only.

**M2, projectiles, falling blocks, boats**

| Action | Eris hook | On a refusal |
|--------|-----------|--------------|
| TNT, burning projectile | MEV on `mayInteract` in `TntBlock#onProjectileHit` | false |
| Chorus flower, dripstone | WWC on `destroyBlock` in `onProjectileHit` | skipped |
| Decorated pot | MEV on `mayBreak` | false (it writes the block twice) |
| Powder snow | MEV on `mayInteract` in `entityInside` | false; Eris still clears the fire flag of the entity, Paper does not (known difference) |
| Lily pad | WWC on `destroyBlock` | skipped |
| Water bottle on fire, a candle or a campfire (added later: the fire goes without drops, so no other protection stops it) | `@WrapMethod` on `ThrownPotion#dowseFire`, asked only for those three blocks | that block stays lit |
| Falling block, take-off | WWC on `setBlock` and on `addFreshEntity` in `FallingBlockEntity#fall`; the refusal is a `@Unique` flag on that entity, which the second reads | the block stays, the entity never enters the world |
| Falling block, landing | MEV on the read of `cancelDrop` in `tick`. The handler repeats the game's own tests and fires only when the block would be placed | true: it vanishes **without a drop** |

**The landing must not drop an item.** GriefPrevention cancels, removes the entity and drops the item itself **[verified]**. The obvious hook, answering "cannot survive here", takes the branch where the game drops one too, and sand thrown at a claim would be duplicated. A conservation GameTest gates it. The game's own `setBlock` in `tick` is no hook either: its result is known only after the write.

### 1a. As implemented in M1a

The injectors apply to every M1 target (`-Dmixin.debug.verify=true`, one GameTest each). Where the code differs from the table above:

- **The wither asks about air.** NeoForge's `canEntityDestroy` answers true for air, so the hook method is called for the air around the wither. The hook skips air states.
- **A villager has a second way of planting.** NeoForge's `SpecialPlantable` branch takes over when the first test is false, so a refused seed that is both a `BlockItem` and `SpecialPlantable` would still be planted. A third hook, on `villagerCanPlantItem`, closes it.
- **The zombie and the turtle egg** are hooked on the constant 60, which is unique, not on one of the five reads of `ticksSinceReachedGoal`. A refusal answers `Integer.MAX_VALUE`.
- **The wither rose** takes an edited state as described above. Its actor is the entity that dies **[verified]**: Paper build 133 passes it to `handleBlockFormEvent`; the wither only decides whether the rose is set.

Also: the two enchantment effects fire nothing when the state is already there.

### 1b. As implemented in M1b

- `EntityWorldEvents` builds the events. `EntityChangeBlockEvent` and `EntityBreakDoorEvent` are subclasses that hand the constructor no data and answer `getTo` and `getBlockData` themselves, the only two readers of that field in the pinned `paper-api` (`javap`).
- `Enderman`, `Snowman` and `Wither` have wrappers, plain and facade. No `Vehicle` type for mod vehicles was looked at; it belongs to M2b.
- `Entity#getOrigin` is not implemented for these mobs. WorldGuard reads it for them only with `regions.use-paper-entity-origin`, which is off by default; with it on, its handler throws and the change is not refused.
- `MobGriefingDifferentialTest` compares each case in a protected and an unprotected pen; WorldGuard 7.0.12 and GriefPrevention 16.18.5 show no difference from Paper build 133. GriefPrevention with these settings refuses only part of the cases, and refuses a cow trampling farmland everywhere, so that control proves the question was asked, not that the block moved. Its protected wither rose case fires no event on either server, so only the WorldGuard run covers it. Each protected pen has to report an event (the rose under GriefPrevention excepted), so that two servers asking nothing cannot pass as equal.
- Not compared with Paper: a villager harvesting and planting (farmers work by day, the run keeps midnight) and `ReplaceBlock` (no vanilla enchantment uses it). Both have GameTests from M1a.
- The WorldGuard report has one more line on Eris among what the client heard: WorldEdit's notice that the platform is not one it supports (`https://enginehub.org/worldedit/#downloads`). The rows compared are the console and exit rows.
- A client that loses its connection and joins again gets `wg: welcome` and the cues of the last second once more, and the script waits while it is away.

#### 1c. Falling blocks as implemented (2026-12-26)

- The two M2 falling-block hooks are in `FallingBlockEntityMixin`, as the table says. A refused landing runs the game's `cancelDrop` branch, so an anvil still plays its breaking sound; Paper only discards.
- The bridge still has no state accessor for a falling block. The binding takes it from the event: the block still at the position at take-off, the state to be placed at landing. A `FallingBlock` that has been in neither event throws on `getBlockData`. The accessor remains the right contract.

### 2. Who the actor is (ADR-016)

- Every mob, projectile, falling block and vehicle fires, modded ones included.
- A **real player** fires too (farmland, eggs, frost walker, powder snow); the entity is then a `PlayerBridge`.
- A **`FakePlayer` never fires**, ADR-016's safe default. A projectile *shot* by a fake player does fire: it is an entity, and the plugin sees the shooter.
- Mob griefing switched off, by the rule or by a mod, reaches no hook where the game tests it first. A silverfish waking others is the exception, on Paper as well.

### 3. Mods of the test pack on the same methods

Static scan of every Mixin class **[verified]**. The full ATM10 pack was not at hand and **was not scanned [to verify]**, and neither were Mixins that name their target only by a string this scan does not know.

| Class | Mods | Meets an Eris hook? |
|-------|------|---------------------|
| `EatBlockGoal#tick` | Oh The Biomes We've Gone, Regions Unexplored (`@Inject` at `below()` and at the read of `GRASS_BLOCK`) | No. They eat their own grass in their own code: **no event for those blocks** |
| `FarmBlock#turnToDirt` | Farmer's Delight (`@Inject` at the head) | No, runs later. It may keep the soil after plugins allowed the change |
| `FallingBlockEntity#tick` | Architectury (at `onLand`), Lootr (wraps `setChanged`), Supplementaries (an argument of `getFluidState`) | No |
| `PowderSnowBlock` | Curios, Artifacts (walking on it) | No |
| `ThrownPotion#dowseFire` | Moonlight (`@Inject` at the tail, for its own lightable blocks) | Wrapped: a refusal skips it for a fire, candle or campfire block only |
| `EnderMan`, `WitherBoss`, `Ravager`, `Silverfish`, `Rabbit`, `Fox`, `SnowGolem`, `BreakDoorGoal`, `RemoveBlockGoal`, `HarvestFarmland`, `TurtleEggBlock`, `TntBlock`, `ReplaceDisk`, `EventHooks`, `CommonHooks` | none found | |

**Mod mobs.** 44 classes of the pack ask `canEntityGrief`; those that then write blocks directly fire nothing, on any hybrid. Reported are the callers of `onEntityDestroyBlock`, of `onFarmlandTrample` and of `FallingBlockEntity#fall`, and mobs that reuse the game's goals.

### 4. Performance

No subscriber: one volatile read per site, 0 B under C1 and C2, proved as in ADR-039 section 9. With a subscriber, the normal case on a protected server:

| Hook | Expected rate | Budget per event, Eris's share (empty handler) |
|------|---------------|-----------------------------------------------|
| wither and mod bosses | bursts of some hundreds in one tick | 1 us, 500 B |
| falling blocks | bursts of hundreds when sand or gravel collapses | 1.5 us, 600 B |
| snow golem | 4 asks per golem and tick while refused | 1 us, 400 B |
| frost walker | up to a disc of blocks per step | 1 us, 400 B |
| everything else | goal rate | 10 us, no allocation limit |

- Provisional, except the wither. The wither budget was 400 B while only the platform half was measured; with the binding the path does not fit it (below), so it is 500 B for the whole path. The first accepted run records the baseline; twice the baseline blocks the merge (ADR-030).
- **Wither, measured** (`EntityWorldGameTests#aWitherDigsUnderLoad`, a shared development machine): one event with an empty handler 344 B and 200 to 670 ns over several runs, inside 1 us and 400 B; the test asserts the bytes. Ten withers digging 360 blocks in one tick, ten times: 190 to 340 B per event more with a listener than without. The time of that load varied more between the two cases than the events cost (from 72 to 278 ms without a listener), so no time is recorded for it. The other rows are not measured.
- **Wither, binding share** (`EntityWorldAllocationTest`: an empty Bukkit handler over a fake bridge, so the platform's part is not in it): 80 B per event with escape analysis on, 176 B with it off, which is what the test bounds (200 B). The two halves were measured separately and add up to about 424 B (344 + 80) for the whole path; no test measures them in one run.
- `CropBlock#entityInside`, `PowderSnowBlock#entityInside` and `SnowGolem#aiStep` run every tick for every entity concerned. Their hooks come after the game's cheap tests, never before.
- State texts are built only when read, and may be cached per game state. The binding must not build `BlockData` before `getTo()`, `getBlockData()` or `getNewState()` is called; `EntityChangeBlockEvent` takes the data in its constructor, so it needs a lazy one **[to verify: `getTo()` must stay correct]**.

### 5. Contracts (landed with this ADR)

`EntityHooks#entityWorld()` returns the new `EntityWorldHooks`. That one default method is the only change to an existing `bridge-api` type.

| Hook | Payload | Bukkit event |
|------|---------|--------------|
| `EntityWorldHooks#changeBlock` | `EntityBlockChange` (`Kind.CHANGE`, `Kind.BREAK_DOOR`) | `EntityChangeBlockEvent`, `EntityBreakDoorEvent` |
| `EntityWorldHooks#useBlock` | `EntityBlockUse` | `EntityInteractEvent`, or `PlayerInteractEvent(PHYSICAL)` for a player |
| `EntityWorldHooks#formBlock` | `EntityBlockForm`, new state editable | `EntityBlockFormEvent` |

- A door is a kind and not a hook of its own, because its event shares the handler list: whoever listens to `EntityChangeBlock` hears doors as well.
- `EntityBlockUse` leaves the choice of the event to the binding. For a player Paper builds `PHYSICAL` with a null item, a null hand and the face `SELF`, and reads the plain `isCancelled()` **[verified]**.
- `BlockForm` is unchanged. `BlockFormEvent` listeners must also switch `formBlock` on, since the lists are shared.
- Contract test: `EntityWorldPayloadsTest`.

### 6. Binding rules

- New wrappers, plain and facade: `FallingBlock` (`getBlockData`, `remove`, `isDead`, metadata, valid before it enters the world), `Enderman`, `Snowman`, `Wither`, `Boat`. Whether the binding has a `Vehicle` type for mod vehicles is **[to verify]**. Metadata is kept per UUID, so it survives from take-off to landing **[inferred; test]**.
- A `FallingBlock` needs its state. `EntityBridge` has no accessor for it, and M2b asks the architect for one additive read; it is not needed for M1.
- Subscriptions follow the handler list, not the class. The exact calls depend on what ADR-042 leaves in `PaperBinding`; put the handlers in a new `EntityWorldEvents` class and keep the lines in `PaperBinding` few.
- `FiredEvents` gains `EntityChangeBlockEvent`, `EntityBreakDoorEvent`, `EntityInteractEvent` and `EntityBlockFormEvent`.

## Left out, and why

- **Player tools that Paper also reports as `EntityChangeBlock`:** axe, shovel, honeycomb, eye of ender, water bottle on dirt, cake, picking cave vines, composter. Each starts with a right click that `PlayerInteract` already lets a plugin refuse.
- **Not harmful, or only cosmetic:** lightning cleaning copper, bees growing crops and filling hives, turtles and frogs laying eggs, cobwebs of the weaving effect (its method names no entity on NeoForge).
- **Steps with no lasting change, and hot:** big dripleaf, redstone ore, sculk sensor.
- **Plates, tripwire, arrows on buttons, villagers opening doors:** the next slice. They need `PHYSICAL` for players at the same sites, or a stranger's cow is refused and the stranger is not, and they run for every touching entity. The contract already fits.
- **Pitcher crops eaten by a ravager:** Paper fires nothing there either **[verified]**.
- **The ender dragon:** needs `EntityExplodeEvent` from `EnderDragon`, which belongs to the explosion hook (gap).
- **`EntityEnterBlock`, `EntityInsideBlock`, `TurtleLayEgg`, `TNTPrime`, `EntityPlace`:** neither plugin registers any of them **[verified]**. `EntityPlace` (stands, boats, minecarts, crystals) is a player action and belongs to a vehicle slice.

## Tracks

At most two at once, as ADR-039. M2 starts when both halves of M1 are approved.

| Track | Owner | Content |
|-------|-------|---------|
| **M1a** Mobs, platform | `neoforge-platform-engineer` | section 1, M1; a new `EntityWorldMixinSupport` and `ErisEntityWorldHooks`, both apart from the existing hook classes |
| **M1b** Mobs, binding and test | `paper-plugin-engineer` | the four events and `PHYSICAL`; `Enderman`, `Snowman`, `Wither`; differential |
| **M2a** Projectiles, falling blocks, boats, platform | `neoforge-platform-engineer` | section 1, M2; item conservation |
| **M2b** The same, binding and test | `paper-plugin-engineer` | `FallingBlock`, the state accessor; differential. `Boat` moved to ADR-062, track V1b |

If M1 has to be split, rows 1 to 5 of the site table come first.

### Acceptance

- **Differential `MobGriefingDifferentialTest` (M1b)**, same jars and script on Paper build 133 and on Eris, real game actions: a WorldGuard region and a GriefPrevention claim, each with an unprotected control beside it. Compared: end states after a bound, never counts, because mobs are random.
  - a wither spawned with `/summon` and hurt; an enderman given a block with `/data` and one beside holdable blocks, under a raised number of mobs; a zombie at a door on hard difficulty;
  - a ravager in crops and leaves; a rabbit at carrots; a sheep on grass; a silverfish hurt beside infested stone;
  - a cow and a real client falling on farmland and on turtle eggs; a snow golem; frost walker boots.
  - A control that does not change **fails** the row: a mob that never acted proves nothing.
- **A logging fixture** checks class, `getTo()`, actor and the order interact then change, for one action of each row.
- **Differential `ProjectileAndFallingDifferentialTest` (M2b):** burning arrow at TNT, arrow at a chorus flower and a pot, trident at dripstone, by a member and by a stranger; sand pushed over a claim border, with the items counted; a ridden boat on lily pads.
- **GameTests**, which Paper cannot show: `FakePlayer` silent; a mob griefing listener that says no gives no event; a `LOWEST` mod listener that un-cancels `LivingDestroyBlockEvent` cannot undo a plugin's refusal; the dragon and the start of a door fire nothing; one event per wither block; a refused take-off adds no entity; a refused landing drops nothing; each Mixin applied.
- No-plugin parity, C1 and C2 allocation runs, a load GameTest for the wither and for a gravel collapse of 1000 blocks, and a boot of the test pack under `-Dmixin.debug.verify=true`.

## Consequences

- `bridge-api` grows by five types and one default method. No bootstrap port and no `ReleaseManifest` change.
- About twenty small Mixin classes, most on goals that a game update may rename; list them in `docs/PORTING.md`. `require = 1` turns a rename into a failed build, never a silent hole.
- Plugins can now refuse the digging of mod bosses, which no Paper plugin was tested with. An operator who sees a boss that no longer breaks blocks in a region sees the plugin's rule at work.
- Known differences from Paper: a refused silverfish still rolls whether to stop; a refused rabbit gives up instead of asking every tick; a refused burning entity is put out by powder snow; no pre-cancelled events; a mod seed that is only `SpecialPlantable`, not a `BlockItem` in the villager seed tag, is planted without an event; a snow golem trail with an edited state sends no `BLOCK_PLACE` game event; a refused egg stamping asks again every tick the zombie stays, as on Paper, but Paper's counter stays at 61 while on Eris it keeps counting, so the progress sounds and the downward motion go on.

## Risks

- **M2's landing hook** can duplicate or lose blocks. The conservation GameTest gates it.
- `PlayerInteractEvent(PHYSICAL)` reaches every plugin that listens to clicks. Those written for Paper expect it; it is limited here to farmland and eggs.
- A listener that removes the mob or changes the block during the event: the handler reads the block again after the listeners, and answers a refusal when it is no longer the one it asked about. Removing the mob refuses only the ask during which it was removed: a site that goes on in a loop (the golem's four corners, the wither's box) asks again for the removed mob, and that answer is the listener's.

## Compared with the reference projects

Not read for this ADR. Arclight, Youer and Mohist inherit CraftBukkit's sites **[inferred]**. Adopted: the same events at the same decisions. Avoided: rewriting the goal methods. Added: mod mobs through `LivingDestroyBlockEvent`.

## Owner questions (defaults applied)

1. **Mod bosses.** Should `EntityChangeBlock` also fire for mod mobs that ask NeoForge before destroying a block? Default: yes. Otherwise Cataclysm's bosses dig through every claim.
2. **`PHYSICAL` for players on farmland and eggs.** Default: include it in M1, otherwise visitors can trample what cows cannot.
3. **Falling blocks and projectiles** are not mobs. Default: include them as M2, after the mobs.
4. **Plates, tripwire, buttons, villager doors.** Default: leave them for the next slice, mobs and players together.
