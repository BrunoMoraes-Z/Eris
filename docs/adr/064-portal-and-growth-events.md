# ADR-064: Portal and growth events

- Status: Accepted as a design by `eris-architect`; the contracts are in `bridge-api`. G1, G2 and P1 are implemented, with their bindings (G1b, G2b, P1b); G3 is pending
- Date: 2026-12-26
- Relates to: ADR-016 (fake players), ADR-022 Amendment J (refused placements), ADR-028 and ADR-031 (mod veto, final cancel), ADR-030 (teleport gate), ADR-039 (decisions at the action site), ADR-058 (Multiverse)
- Evidence: **[verified]** read in Paper 1.21.1 build 133 (its classes, decompiled locally), in the NeoForge 21.1.268 sources, or in GriefPrevention 16.18.5 and WorldGuard 7.0.12; **[scan]** the Mixins of the 76-mod pack; **[to verify]** at implementation. No server was run for this document.

## Context

Multiverse listens to the three portal events (ADR-058). GriefPrevention and WorldGuard protect claims with `PortalCreate`, `StructureGrow` and `BlockFertilize`, and WorldGuard has flags for crop growth, fading and leaf decay. None fires on Eris. `BlockPhysics` and `BlockRedstone` stay out (ADR-039).

Everything here runs on the server thread, on Paper and on Eris. Everything is decided at the action site after every mod, so no payload is `Vetoable`, a cancel is final without `FinalVerdicts`, what a mod stopped fires nothing, and there is no `[plugins.veto]` key.

## What Paper does [verified]

| Event | Fired in | Cancel | Values that count |
|---|---|---|---|
| `PlayerPortal`, `EntityPortal` | `NetherPortalBlock` and `EndPortalBlock#getPortalDestination`, before the search on the other side | no travel; the cooldown already runs | `to` with its world; for a nether portal also search radius (128, or 16 into the nether), creation radius (16) and `canCreatePortal` |
| `PortalCreate` | `PortalShape#createPortalBlocks` (`FIRE`), `PortalForcer#createPortal` (`NETHER_PAIR`), `EndPlatformFeature#createEndPlatform` with an entity (`END_PLATFORM`, also with an empty list) | nothing is built | none by list removal; edited states count in the last two |
| `BlockGrow` | 13 block classes, before the write; bone meal on crops too | no write | the new state |
| `BlockFade` | 16 block classes | no write | none, except in `FireBlock#updateShape` |
| `LeavesDecay` | `LeavesBlock#randomTick` | leaves stay | none |
| `StructureGrow` | after the growth ran into a capture, before it is written: `SaplingBlock#advanceTree`, a player's bone meal, a dispenser | nothing is written | the list: GriefPrevention **removes** entries |
| `BlockFertilize` | after `StructureGrow` with the same list, and pre-cancelled if that was refused; player, dispenser, `Block#applyBoneMeal` | nothing is written, a player keeps the bone meal | the list |

- A player who leaves the End gets `PlayerRespawnEvent`, not `PlayerPortalEvent`. End gateways fire neither portal event.
- A player's bone meal fires no `BlockPlaceEvent`.
- `isFromBonemeal` is false for a dispenser.

## What NeoForge offers [verified]

| Event | Use |
|---|---|
| `EntityTravelToDimensionEvent` | Not a source: posted later, in `changeDimension`, without the destination. A mod that refuses there still wins |
| `BlockEvent.PortalSpawnEvent` | Source for `FIRE`, through the result of `EventHooks#onTrySpawnPortal` |
| `CropGrowEvent.Pre` | Not a source: it does not know the new state. It runs before Eris's site |
| `BlockGrowFeatureEvent`, `BonemealEvent` | Not sources: posted before anything grows. They run before Eris's site; the first may change the feature |
| `EntityPlaceEvent` | Posted for a player's bone meal too, because NeoForge captures every item use. Source for that case, through the result of its hook methods |

## Decision

### 1. Portals

| Hook | Site | Refusal and edits |
|---|---|---|
| `travel`, nether | `@WrapOperation` on the `getExitPortal` call in `NetherPortalBlock#getPortalDestination`; every edit is an argument of it | answers null. World, centre and border come from `to`. The radii, `canCreatePortal` and the traveller reach `PortalForcer` through a scope set around the call and cleared in `finally` |
| `travel`, End | `@ModifyReturnValue` on the last return of `EndPortalBlock#getPortalDestination` | null, or a new transition with the edited place |
| `create`, `FIRE` | `@ModifyReturnValue` on `EventHooks#onTrySpawnPortal` | `Optional.empty()`, the mods' own way to refuse |
| `create`, `NETHER_PAIR` | `PortalForcer#createPortal`: its writes come after its last read, so `@WrapWithCondition` on the three write calls collects them; `@ModifyReturnValue` on the last return asks and then writes | `Optional.empty()`, nothing was written |
| `create`, `END_PLATFORM` | `@WrapWithCondition` on the `createEndPlatform` call in `EndPortalBlock` | skips it; the list is computed by reading the 100 positions |

- **Order for a player:** `PortalTravel`, `PortalCreate`, `EntityTeleport`, `PlayerChangedWorld`; into the End the platform comes first. The teleport is the existing gate of ADR-030. The only change there is the cause: note `NETHER_PORTAL`, `END_PORTAL` or `END_GATEWAY` with the final place where `Entity#handlePortal` gets it. This closes open question 1 of ADR-030 without a contract.
- **The scope is set while `travel` or `create` has a listener.** WorldGuard listens only to `PortalCreate`, and both protection plugins decide by its entity, which `createPortal` does not know.
- `PortalCreate#entity` is empty for `FIRE`: `onTrySpawnPortal` does not know who lit the fire. Paper names the player. GriefPrevention and WorldGuard look only at `NETHER_PAIR` **[verified]**.
- **FTB Chunks** wraps the `createPortal` call of `getExitPortal` **[scan]** and may answer another rectangle. Eris hooks inside `createPortal` and keeps calling the original, so both apply. `canCreatePortal = false` must also refuse that other rectangle: a check on the result of the call, in addition to the one inside. It builds no blocks of its own by then: `ClaimRespectingNetherPortals` only answers a rectangle, so nothing skips `PortalCreate` **[verified in review]**.
- **Gap:** while creation is listened to, the writes of `createPortal` are held back and made by Eris. What another mod wraps around those `setBlock` calls sees none of them.
- **For the bindings:** Create's `AllPortalTracks` calls `getPortalDestination` with an entity that is in no world, so `PortalTravel` may name one (found in review).
- **A new ERROR line.** NeoForge logs "Unable to create a portal" for an empty result. When a plugin was the reason, the call is skipped.
- **Mod portals** are section 4.
- A fake player fires no `travel`.

### 2. Growing and fading

`@WrapWithCondition` on the write that Paper asks about, or a value the game tests before it when the writes that follow must be skipped as well. The handler gets position, state and flags, and writes an edited state itself.

| Payload | Classes |
|---|---|
| `BlockGrow` | Crop, Cocoa, NetherWart, PitcherCrop, Stem (age and fruit), SugarCane, Cactus, SweetBerryBush, Vine (on the same block), ChorusFlower (dying), BuddingAmethyst (all but the small bud), TurtleEgg, SnifferEgg |
| `BlockFade` | Ice (`melt`, frosted ice too), SnowLayer, the four Coral blocks, Farm (`turnToDirt`), SpreadingSnowyDirt, Nylium, RedStoneOre, Scaffolding, Frogspawn, TurtleEgg and SnifferEgg (hatching), Fire and BaseFire (going out) |
| `LeavesDecay` | `@ModifyExpressionValue` on `decaying` in `LeavesBlock#randomTick`; read the block again after the handlers |

- **What follows a refused write is refused too:** the attached stem of a refused melon, the upper half of a pitcher crop, sounds and game events. A refused sugar cane or cactus still resets its age, as on Paper.
- **A refused sniffer egg must schedule its next tick**, or it never hatches.
- `CropGrowEvent.Post` must not announce a refused growth.
- **`FireBlock#updateShape` also runs in world generation**, off the server thread. Ask only for a `ServerLevel` on its thread, and only when the result is air.
- Trampled farmland fires `EntityChangeBlock` (ADR-045) and then `BlockFade`, as on Paper.
- **Existing ports.** `BlockSpread` and `BlockForm` fit the other sites of Paper as they are: vines, mushrooms, grass, kelp, bamboo, small amethyst buds, chorus and sculk; ice, snow, concrete and copper. They need no contract and are track G3.
- **Gap:** a mod crop that writes its own state fires nothing. One that extends `CropBlock` and keeps its `randomTick` is covered.

### 3. Trees and bone meal

NeoForge has the capture Paper built for itself: `Level#captureBlockSnapshots`. A growth runs into it, then:

1. record the new states and block entities (`BlockSnapshot#create`), each position once, without positions that did not change;
2. put the old blocks back with the capture on, so that no neighbour, client or point of interest hears of it, and drop the snapshots this adds;
3. ask;
4. write what is left. A position a plugin removed keeps its old block.

Step 2 is needed: WorldGuard sets the root block to air inside the event when it removed some blocks. With the tree already in the world that would cut its trunk.

| Source | Site | Events | Refusal |
|---|---|---|---|
| natural growth, mods that call `growTree` | `@WrapOperation` on `ConfiguredFeature#place` in `TreeGrower` (two calls) and `MushroomBlock` | `StructureGrow` | answers false: the game puts the sapling back, and Ars Nouveau's "tree grown" event **[scan]** stays silent |
| bone meal without a capture: dispenser, villager, machine | `@WrapOperation` on `performBonemeal` in `BoneMealItem#applyBonemeal`, and on `growWaterPlant` in the dispenser | both | nothing is written. Unlike on Paper, the bone meal is not used up |
| a player's bone meal, already captured by NeoForge | `@ModifyReturnValue` on `EventHooks#onBlockPlace` and `#onMultiBlockPlace`, when this use went through `BoneMealItem` | both | answers true: NeoForge's own path reverts and keeps the item. The hand is sent again as in ADR-022 Amendment J |

- **The sapling is gone before `place`.** `TreeGrower` clears it (all four of a 2x2 tree) and `MushroomBlock` removes itself first, so the capture misses them. At that site Eris adds these positions to the record itself: old state the sapling, new state what stands there after `place`. Otherwise plugins would see air, and removing the root would lose the sapling.
- **Inside a bone meal** the capture is on before the sapling goes, and the `place` site does nothing. The decision is made once, at the outer site. The feature key is noted from the result of `EventHooks#fireBlockGrowFeature`, which also serves `FungusBlock`: it grows only from bone meal and calls `place` in a lambda.
- **NeoForge has switched its capture off** before `onBlockPlace` and `onMultiBlockPlace`. Eris switches it on again for steps 2 and 4 and drops the snapshots those add. NeoForge then walks its own list and notifies neighbours and clients once. Positions a plugin removed are taken out of that list, which is the one passed to `onMultiBlockPlace`; with a single position, removing it is a refusal.
- The capture flag gets its previous value back in `finally`. In a nested capture only the snapshots added since are touched.
- **Subscriptions.** The mark that a use went through `BoneMealItem`, and sending the hand again, must work with only `structure` or `fertilize` subscribed. `PlacementFrames` works only with a placement listener today.
- **Bone meal and `BlockPlaceEvent`.** By its code Eris fires `BlockPlace` for a player's bone meal today, because it follows NeoForge's event (not run). Paper does not. The place hook goes silent for such a use **in the same merge** that makes `StructureGrow` and `BlockFertilize` reach plugins; earlier would open claims, later would fire twice.
- `StructureGrow#featureKey` is mapped to `TreeType` by the binding with Paper's table. An unknown key is `TREE`: Paper stays silent there, and a mod tree would grow into a claim.
- A fake player or machine fires both events with an empty player. GriefPrevention then refuses only a growth into another owner's claim **[verified]**.
- `@WrapOperation` is used here against the rule of ADR-039 because these calls are rare: one per tree or bone meal.

**Checked in G2** (GameTests): a container the growth made does not spill when its block is put back or written again (whatever those writes spawn is thrown away, and the content comes from the recorded block entity data); bees survive in a nest. **Still to verify:** a chunk that is first loaded during the capture keeps its own late block updates out of it.

**As implemented in G2:**

- A player's bone meal is asked about at the `onBlockPlace` and `onMultiBlockPlace` calls of `CommonHooks#onPlaceItemIntoWorld`, not at the return of the `EventHooks` methods: the same answer at the same moment, but a mod that posts its own placement during the use cannot be mistaken for it.
- Drops and experience that spawn while bone meal or a growth runs are held back. A refusal discards them, a position a plugin removed loses its own, and the rest join afterwards. A mod that cancels the placement releases them.
- On a refused use by a player the old blocks are back before NeoForge is told, and Eris empties its snapshot list, so NeoForge replays nothing. This replaces "NeoForge's own path reverts" in the table above.
- `BlockPlaceEvent` goes silent for a use only when an event of this section fires for it: `BlockFertilizeEvent` has a listener, or `StructureGrowEvent` has one and the use grew a feature. Bone meal on grass or a crop with only a tree listener stays a placement.

### 4. Mod portals (owner decision)

The owner wants `PlayerPortalEvent` from mod portals too, where that is safe. The contract allows it: `PortalTravel#throughModPortal`, with cause `UNKNOWN`. Platform and binding are implemented.

**Paper is no model here [verified].** `callPortalEvent` has two callers, the nether and the End portal block, and only the three vanilla portal blocks implement `Portal`. Another portal would fire neither event. Its code still names the values: `EntityPortalEvent` gets `PortalType.CUSTOM` for any cause that is not one of the three portals, although nothing on Paper reaches that branch, and `PlayerPortalEvent` carries the cause it is given. The binding therefore uses `TeleportCause.UNKNOWN` for a player and `PortalType.CUSTOM` for an entity.

| Point | Decision |
|---|---|
| Site | `@ModifyExpressionValue` on the `getPortalDestination` call in `Entity#handlePortal`: one site for every portal that uses the game's `Portal` path |
| Asked | only for a destination in another dimension, and when the two tests that follow (`isLevelEnabled`, `canChangeDimensions`) would let the entity go. A move within one world stays a teleport |
| Not asked | the three vanilla blocks themselves (`isSamePortal`), and a call in which the nether or End hook asked already. Without the first test a player who leaves the End would get an event Paper does not fire. A mod block that extends a vanilla one is asked by whichever site it reaches |
| Refusal | answers null, as for no destination. The cooldown has started |
| Edit of `to` | a new transition with the edited place and the mod's speed. **The mod's callback after the move is replaced by the game's portal ticket**, because it was written for another place |

- **What a refusal does not undo:** what the mod did inside `getPortalDestination`, a return portal for example. `EntityTravelToDimensionEvent` refuses even later, so mods already meet this.
- **Order for a player:** `PortalTravel`, then a mod's veto through `EntityTravelToDimensionEvent`, then `EntityTeleport` with `UNKNOWN`. Plugins are asked twice about one journey, as for a nether portal.
- Radii and `canCreatePortal` are 0 and false. Edits of them do nothing.
- A plugin that treats every cause other than the End as the nether may link a mod dimension wrongly. **[to verify]** with Multiverse-NetherPortals.
- **Gap:** a mod that teleports by itself, without the `Portal` path, cannot be told from any other teleport and fires only `PlayerTeleportEvent`.

**Accepted when** GameTests with a test portal block pass: refused, redirected, unedited (the mod's callback runs), same dimension, a nether portal asked once, a player leaving the End not asked, an item entity, a mod's veto.

## As implemented in the bindings

- Each hook is subscribed by the listeners of its own Bukkit event, so a `BlockPlaceEvent` listener alone never subscribes `structure` or `fertilize`.
- `StructureGrow` and `BlockFertilize` hand out a mutable list of states; survivors are matched by identity and a changed state is written back. States a plugin adds are ignored: `BlockChanges` cannot carry them.
- `TreeType` follows `TreeGrower#setTreeType` and `FungusBlock` of Paper build 133.
- A portal's `to` is written back only when a plugin changed it. Edited states of a `PortalCreateEvent` are ignored.

## Contracts

`WorldHooks#portals()` answers `PortalHooks` (`PortalTravel`, `PortalCreate`). `BlockHooks#growth()` answers `GrowthHooks` (`BlockGrow`, `BlockFade`, `LeavesDecay`, `StructureGrow`, `BlockFertilize`). `BlockChanges` is the shared block list, edited by index. `EntityTeleport` was not stretched for travel: it fires later, with another place, and has no radii.

## Tracks

| Track | Owner | Content | Accepted when |
|---|---|---|---|
| **P1** | platform engineer 2, after H1 and H2 of ADR-065 | section 1, teleport causes | GameTests: refused, moved to another world, no portal built, FTB Chunks' shape of wrap, no new ERROR; player and item entity; the entity of a `NETHER_PAIR` with **only** `create` subscribed |
| **G1** | platform engineer 1 | section 2 | GameTests per class: refused, edited; sniffer egg hatches later; world generation unaffected |
| **G2** | platform engineer 1, after G1 | section 3 | GameTests: refused, partly removed, edited; oak with a bee nest, 2x2 tree, huge mushroom, fungus; the root removed from the list; the bone meal counted; a mod's placement veto; nested captures; each of the two hooks subscribed **alone** |
| **G3** | platform engineer 1, optional | more sites for `spread` and `form` | as G1 |
| **P1b, G1b, G2b** | `paper-plugin-engineer` | the events, each after its platform track | differentials: Multiverse portals (still open); GriefPrevention and WorldGuard with a tree and bone meal across a claim border |

**Files.** Engineer 1 owns the block Mixins, `PlacementContextMixin`, `PlacementFrames`, `ErisBlockHooks` and a new `ErisGrowthHooks`. Engineer 2 owns the portal Mixins, `ErisWorldHooks`, `ErisEntityHooks`, a new `ErisPortalHooks` and everything of ADR-065. New hooks on `EventHooks` go into a Mixin class of their own. Both add lines to `eris.mixins.json` and to the list of applied Mixins. On the binding side `PaperBinding` and `FiredEvents` are shared, so one engineer does all binding tracks.

## Consequences

- `bridge-api` grows by ten types and two accessors. No bootstrap port and no `ReleaseManifest` change.
- About 35 new Mixin classes, most with one hook. Without plugins each site is one null check, no capture is switched on and nothing is allocated, except for the call object of a `@WrapOperation` on the rare sites.
- With a listener for trees, a tree is written twice. The cost has not been measured yet.
- **Differences from Paper:** edited states of a `PortalCreate` are ignored, and it names no player for `FIRE`; the fertilize event also fires for villagers and machines, and a refused one costs them no bone meal.
- **Left out:** `EntityPortalEnter`, `EntityPortalReady`, `EntityPortalExit`, `PlayerTeleportEndGateway`, `MoistureChange`, and `EntityTeleportEvent` for entities that change dimension.

## Compared with the reference projects

By design, not read for this document: Arclight, Youer and Mohist inherit CraftBukkit's sites and its own block capture. Adopted: Paper's decision points and order. Avoided: a second capture beside NeoForge's.
