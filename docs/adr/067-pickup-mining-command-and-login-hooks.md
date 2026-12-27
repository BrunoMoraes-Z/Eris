# ADR-067: Pickup, mining, block destruction, server commands and login place

- Status: Accepted as a design by `eris-architect`; contracts first; tracks B (blocks), C (commands), P (pickups) and L (login and respawn) are implemented
- Date: 2026-12-27
- Relates to: ADR-009 (threads), ADR-016 (fake players), ADR-028 row 18 (pickup), ADR-030 (join teleport), ADR-031 (final cancel), ADR-034 (senders), ADR-039 (decisions at the action site), ADR-044 (player death), ADR-049 (`LiveStack`), ADR-065 (entities outside the world)
- Evidence: Paper facts were read with `javap` in 1.21.1 build 133, event classes in the Paper API 1.21.1 jar, game facts in the NeoForge 21.1.268 patched sources, pack Mixins by a scan of the 76 jars of the test pack. Nothing was run. **[to verify]** marks what the implementer checks

## Context

Events that target plugins name in their classes and that never fire: `BlockDestroyEvent` (ChestShop), `BlockDamageEvent` (EssentialsX, WorldGuard, FastAsyncWorldEdit), `PlayerPickupItemEvent` (EssentialsX, WorldGuard) and `PlayerPickupArrowEvent` (EssentialsX). `ServerCommandEvent` and `RemoteServerCommandEvent` are a known gap on LuckPerms' paths. `PlayerAttemptPickupItemEvent` comes with the same hook. The Spigot layer still lacks `getPing`, `respawn` and `PlayerSpawnLocationEvent`.

## What Paper does [verified]

| Event | Fired in | Cancel | Values that count |
|---|---|---|---|
| `BlockDestroyEvent` | `Level#destroyBlock`, when the block is not air | answers false, nothing happens | effect block, `playEffect`, `willDrop`; experience, only with drops |
| `BlockDamageEvent` | `ServerPlayerGameMode#handleBlockBreakAction`, start of mining, after `getDestroyProgress`, before the insta-mine test; not in creative mode | returns, sends no block update | `setInstaBreak(true)` breaks now; `false` does not stop an insta-mine. The item is a mirror |
| `PlayerAttemptPickupItemEvent` | `ItemEntity#playerTouch`, delay over, even without room | stays; flies when asked | `flyAtPlayer` |
| `PlayerPickupItemEvent`, then `EntityPickupItemEvent` | the same, only when something fits | stays; only the first may fly | `flyAtPlayer`; a stack changed on the entity is the one given |
| `PlayerPickupArrowEvent` | `AbstractArrow#playerTouch`: pickup `ALLOWED`, stack not empty, something fits | stays | the stack of the event's item entity, which is not in the world. `flyAtPlayer` is not read |
| `ServerCommandEvent` | `DedicatedServer#handleConsoleInputs`; `BaseCommandBlock#performCommand`, blocks and minecarts, one leading slash removed | nothing runs | the command |
| `RemoteServerCommandEvent` | `DedicatedServer#runCommand`, on the server thread | nothing runs, empty answer | the command |
| `PlayerSpawnLocationEvent` | `PlayerList#placeNewPlayer`, every login, before the connection object and the login packet | none | the location, world included |

- `setCancelled` of both pickup events also sets `flyAtPlayer` to the opposite.
- `PlayerPickupArrowEvent` shares the handler list of `PlayerPickupItemEvent`. `RemoteServerCommandEvent` has its **own** list, so a `ServerCommandEvent` listener never sees RCON.
- `getPing` is `connection.latency()`. `Spigot#respawn` acts when health is 0 or less and the player is online, with the reason `PLUGIN`.

## Decision

All hooks run on the server thread, are decided after every mod and have no `[plugins.veto]` key; the pickup keeps its key and its rule of ADR-028. Every site returns first when nobody listens. `damage`, `arrowPickup` and `spawnLocation` skip fake players (ADR-016). `pickup` keeps relaying them as today; ADR-040 decides about them. Destroying a block and commands have every source.

| Hook | Site |
|---|---|
| `BlockHooks#destroy()` | `Level#destroyBlock`: `@ModifyExpressionValue` on `isAir()` asks, and a refusal answers true, so the method returns false. The drop argument, the effect state and `levelEvent` are changed at their own use |
| `BlockHooks#damage()` | `handleBlockBreakAction`: `@Inject`, cancellable, at the second `isAir()` of the start branch, with the progress local. A value hook cannot leave the method. The site runs once per click, not per tick |
| `InventoryHooks#pickup()` | the existing `ItemEntityPickupEvent.Pre` listener, plus `@WrapWithCondition` on `take` in `ItemEntity#playerTouch` for `flyAtPlayer(false)` |
| `InventoryHooks#arrowPickup()` | `AbstractArrow#playerTouch`: `@ModifyExpressionValue` on `shakeTime`, the last test before `tryPickup`; a refusal answers 1. The stack goes in through `getPickupItem()` in `tryPickup` |
| `CommandBridge#serverCommand()` | `@WrapWithCondition` on `performPrefixedCommand` in `handleConsoleInputs`, `lambda$runCommand$3` (the same name in the compiled and the shipped server) and `BaseCommandBlock#performCommand`. An edited command is run by the handler; `@WrapOperation` would allocate the argument array of `Operation#call` on a command block that runs every tick |
| `PlayerHooks#spawnLocation()` | `placeNewPlayer`, right after `setServerLevel` |
| `PlayerBridge#latency()`, `respawn()` | direct calls, no Mixin except the death note below |

### Points that are easy to get wrong

**Blocks**

- A destroy asked without drops ignores a cancel and `setWillDrop(true)` (the caller, a wrench for example, already holds the items); nested destroys made from inside handlers are asked to a depth of 8 (`BridgeReentry`).
- NeoForge rolls the experience again for `BlockDropsEvent`. The platform writes an amount only when `expEdited()`. The note must survive nesting: a mined block destroys the sign on it inside the same call.
- `getDestroyProgress` and `isAir` occur in the stop branch too. The site must be pinned to the start branch.
- A refused start does not protect a block: the stop packet can still finish it, and `BlockBreak` asks then. Same on Paper.
- **Gap:** Paper also ends an insta-mine silently when `PlayerInteractEvent` denied the item. Not here.
- `StructureGrow` lets a tree grow and puts it back (ADR-064). A `destroyBlock` inside such a trial must not ask. One happens: `HugeFungusFeature` calls it for a planted fungus. The platform does not ask while a trial holds its spawns (`BoneMealSupport.holding()`).

**Pickups**

- **Bug today:** NeoForge posts `Pre` before it tests the pickup delay, and `ErisInventoryHooks#onPickupImpl` does not test it, so `EntityPickupItemEvent` fires on every touch during the delay, and with a full inventory. The new contract forbids both. A pickup a mod forces (`TRUE`) ignores the delay and must be asked.
- `Inventory#canHold` is Paper's own. The platform counts the room itself, once for both hooks. A player with infinite materials has room for all: in NeoForge `Inventory#add` then takes the item from the ground even when nothing fits, so plugins must be asked. Paper leaves that item on the ground and fires the attempt event only. Known difference.
- The target of an item (`/give` leftovers) is tested after the events, as on Paper: they fire for an item reserved for somebody else too.
- **Which `flyAtPlayer` counts.** When something fits, the value of `PlayerPickupItemEvent` replaces the one of the attempt event; `EntityPickupItemEvent` has none, and its cancel never flies. `ItemPickup#cancelled(boolean)` resets the value, so the binding writes `flyAtPlayer` after its last `cancelled` call, or a plugin's `false` is lost.
- `ItemEntity#playerTouch` holds the stack from before the event. When a handler set another stack on the entity, the local must be read again, or a partial pickup gives the old item and leaves the new one: a duplicate.
- Paper lowers the ground stack to the part that fits while the last two events run. Eris shows the same through `getItemStack` and does not write to the live stack.
- **Gap:** a mod that stores items although the inventory is full is asked through the attempt event only. Supplementaries' quiver takes arrows at the head of `playerTouch`, before the arrow hook.
- The arrow's item entity follows the rule of ADR-065: the platform holds the object while the event runs.
- A trident returning to its owner is covered by the same site. A mod projectile that overrides `playerTouch` without `super` is not.

**Commands**

- A cancelled command block keeps `successCount` at 0 and still notes its last run.
- `Bukkit#dispatchCommand`, functions and mods do not fire the event.
- A command the plugins left alone runs as the game holds it. A command block's `//label` therefore still does not run, where Paper, which strips a second slash later, runs `label`.
- An edited command is not seen by another mod's wrapper of the same call; `CommandEvent` sees it, once, and so does the mod-block command log.
- The text may hold a password and is never logged.

**Login place**

- The level is a local of `placeNewPlayer`, used for the login packet, game rules, the scoreboard, `addNewPlayer` and the saved vehicle. Another world must replace that local, the player's level and the game mode's level together.
- The saved vehicle is loaded into the new world, as on Paper. It must not be skipped: that would delete it and its cargo.
- A world that is not loaded keeps the game's place and warns once per world. A saved position that is not finite asks nobody.
- Balm, Creeper Overhaul and ModernFix inject later in the method and see the final place.

**Respawn**

- NeoForge builds a **new** `ServerPlayer`; Paper keeps the old one. The platform must assign the result to `connection.player`, as `handleClientCommand` does. Otherwise the session stays with the removed player.
- `onRespawnPosition` can only answer `DEATH` or `END_PORTAL`. The platform notes `PLUGIN` around the call, in a `finally`.
- **A call during the death.** Eris asks `PlayerDeath` before the drops. A respawn there would copy the inventory to the new player while the old one still drops it. The platform notes the player while `ServerPlayer#die` runs and queues the respawn with `tell`; `execute` would run it at once on the server thread. Paper respawns inside the event. Known difference, on purpose: no item may be lost or doubled.
- A call while the player list is removing the player (its quit events) does nothing: it would leave a second player behind.
- A call from inside the respawn event does nothing.

## As implemented: pickups

- The pickup delay is held only against the game's own `playerTouch`, which the Mixin marks on the item entity. A mod that posts `ItemEntityPickupEvent.Pre` itself is asked whatever the delay says; Ars Nouveau posts it that way, and a magnet that ignores the delay stays refusable.
- The arrow hook is two Mixins (`AbstractArrow`, `ThrownTrident`): the trident's second way into the inventory gives the plugin's stack too.
- During the events `Item#getItemStack()` answers mirrors of one value with the rules of Paper's mirror (binding only, no contract): the second and third item event show only what fits, the count of the ground stack is restored after them, a zeroed or `AIR` stack destroys nothing there, and an edit is written to the entity after the last event.
- A view a plugin keeps reads what became of the object, as Paper's mirror: it follows the entity's stack while that is still the same object, keeps its value once another stack is set or the entity is gone, and an arrow's is empty after an allowed pickup.
- An equal stack set on the entity puts the game's own object back.
- A replaced stack makes a mod's own post of the event answer `FALSE`, because the mod may hold the old object.

## Amendment A: mod tools that take a block down (2026-12-27)

**Owner requirement.** A protection plugin must be able to stop a player from taking another player's protected blocks with a mod tool.

**Problem.** Create's `WrenchItem#onItemUseOnOther` hands out the drops and calls `destroyBlock(pos, false)` without a `BreakEvent`, and the rule above ignores a cancel of `BlockDestroyEvent` for such a destroy. Other mods of the pack do the same with their own wrenches. Read in the bytecode: AE2, Powah, Refined Storage and the backpack pickup of Sophisticated Backpacks act on `RightClickBlock` at normal priority, before Eris fires `PlayerInteractEvent` (low), so a plugin that refuses the click is too late there.

**Measured** (GameTest with Create, WorldGuard 7.0.12 and GriefPrevention 16.18.5; hopper, observer, rail and cogwheel). Without this amendment:

- A click without sneaking takes nothing.
- A non-member in a WorldGuard region on default flags is refused at the click. So is one in a GriefPrevention claim on the hopper; on the cogwheel the plugin cancels Create's own `BreakEvent`.
- On the observer and the rail GriefPrevention allows the click. The wrench removes the block and the plugin then cancels the placement NeoForge reports (next point), which puts it back; no item was seen in the inventory afterwards.
- In a WorldGuard region with `block-break deny` the click is allowed, and the wrench takes the hopper, the observer and the rail; no plugin is asked. Only a break event protects there.
- **Duplication.** With container trust in a GriefPrevention claim the wrench on a hopper left the block in place **and** put a hopper in the stranger's inventory. NeoForge (`CommonHooks#onPlaceItemIntoWorld`) reports whatever an item's `useOn` changed as a placement, the removal included; a plugin that cancels that `BlockPlaceEvent` has the block restored after the drops were handed out. A GameTest with a place-refusing listener reproduces it for the hopper, the cogwheel, dry or waterlogged (Create's own `BreakEvent` path), and the cart assembler.

**Decision.** Ask `BlockBreakEvent` at each site, before anything moves (`ModBreakSupport`, `ErisBlockHooks#refused`).

- The question goes to plugins only. No NeoForge `BreakEvent` is posted: other mods would see an event they do not see on NeoForge, and their listeners could act on it.
- Only while a plugin listens to block breaks, and only for real players. Otherwise the mod behaves as shipped, and nothing is allocated unless a plugin listens to placements.
- One `BlockBreakEvent` per take-down, for the clicked block, as for a break by hand. What comes down with it (the other segments of a belt, bounding blocks, the controller between two crushing wheels) is not asked about: a player allowed to break one end of a belt also takes the part inside a claim, as by hand. Asking for every part paid an auto-pickup plugin once per part, on every click while the structure stayed.
- A handler that changes the block counts as a refusal, at the mod sites and on Create's own `BreakEvent` alike, so the mod cannot pick up the replacement. A refusal resends the block and the inventory to the client.
- Experience edits do not apply: the mod hands the drops out itself.
- **`setDropItems(false)` discards the drops; refusing alone would be wrong**, since a plugin that switches drops off (auto-pickup) has already given its own copy.
  - Create and Applied Energistics 2 wrenches: the mod does its own removal, and the loot is emptied where it comes from, only for the length of that click: `Block#getDrops` for that player (`BlockLootDiscardMixin`; the list stays mutable, so what the mod adds afterwards is given), the cart assembler's own loot method, the factory panel's stack, and the part and facade items of an AE2 cable bus. So a tool that takes one part still takes only that part, and what was inside (a drive's cells, an inscriber's items, a chain conveyor's chains, a copycat's material) is still handed out. Discarding at the inventory instead lost those contents.
  - The other sites remove whole blocks. Eris removes the block itself as a player's break does without drops (`playerWillDestroy`, `onDestroyedByPlayer`, `destroy`), so a container spills its contents, and stops the mod.
  - Contents that a block or part keeps in its item are lost, as in a normal break with drops off.
  - A plugin that pays a whole block's drops itself for a block of which the tool takes only a part is paid again on the next click, since the rest stays. Paper has no such blocks.
- The `drop=false` rule of this ADR stays. These sites refuse before the items are handed out, so nothing is duplicated.

**A `BreakEvent` posted by a wrench.** Create posts `BreakEvent` itself when a wrench takes down one of its blocks, then hands the drops out. `WrenchItem#useOn`, `WrenchEventHandler#useOwnWrenchLogicForCreateBlocks` and AE2's `WrenchHook#onPlayerUseBlock` are wrapped with `try`/`finally`; inside them a replaced block cancels the event and `setDropItems(false)` empties the loot.

**Hand-outs before the event.** Copycats, chain conveyors and tracks hand material, chains or curve rails out before that event, so plugins are asked at the head of `onSneakWrenched` and the event of the same click is not shown to them again. A click without sneaking takes a copycat's material with no event at all; plugins are asked there too (`BlockBreakEvent` for the copycat, which stays). With `setDropItems(false)` there the copycat is removed without drops and its material spills: the plugin has paid for a whole block, and a block left behind would pay again. An event that does not mean "broken" (`EntityChangeBlockEvent`) was rejected: WorldGuard 7.0.12 refuses a player's change through it, but GriefPrevention 16.18.5's listener only checks farmland turning to dirt for a player (read in the bytecode).

**No place event for an allowed take-down.** A take-down that was allowed, by one of these sites or by a `BreakEvent` of a real player that nobody cancelled, is noted for that player, position and tick. The place event NeoForge posts is not shown to plugins only when every position of the change either keeps its block and only changed state, or was only emptied (to its fluid, to a rail for the cart assembler, to the shaft for a belt's pulley), and one of them is the noted block. The note counts once. Anything else is asked as before, so for a tool without a site the restore still happens. Mods see the event unchanged.

**Sites** (`platform.compat`, config `eris-compat.mixins.json`):

| Mod | Site |
|---|---|
| Create 6.0.10 | `WrenchItem#onItemUseOnOther` head; `CartAssemblerBlock#onSneakWrenched` head; around `WrenchItem#useOn` and `WrenchEventHandler#useOwnWrenchLogicForCreateBlocks`; `onSneakWrenched` head of `CopycatBlock`, `ChainConveyorBlock` and `TrackBlock`; the material lambda of `CopycatBlock#onWrenched`; the lambda of `FactoryPanelBlock#onSneakWrenched` |
| Vanilla | `Block#getDrops` with entity and tool, return (`require = 1`, in `eris.mixins.json`) |
| AE2 19.2.20 | `WrenchHook#onPlayerUseBlock`, the first `hasPermissions`, and around it; `CableBusBlockEntity#disassembleWithWrench`, part and facade items |
| Mekanism 10.7.19 | `WorldUtils#dismantleBlock` (the overload with the block entity) head |
| Powah 6.2.10 | `Wrench#removeWithWrench`, before `setBlockAndUpdate` |
| Refined Storage 2.0.9 | `AbstractBaseBlock#dismantle` head |
| Ender IO 8.2.15 | `onWrenched` of the machine, legacy machine and capacitor bank block entities, at `getDrops` |
| Sophisticated Backpacks 3.26.27 | `BackpackBlock#hasPermissionsToPickup` return |

**Exception to `require = 1`.** These Mixins are into optional mods, so a mod update must not stop the server. The config is `required: false` with `defaultRequire: 0`, `@Pseudo` string targets and full method descriptors, gated on the mod being loaded (`CompatMixinPlugin`). No mod class is on the compile path. What `require = 1` would have caught, `CompatAudit` reports: when a plugin starts to listen to block breaks, each target of a loaded mod whose class did not get the handler call is named once. The audit proves only that the class calls a handler, not that the mod still takes that path through the hooked method. Without such a plugin nothing is logged. `ModToolGameTests` proves every hook against the real mods (`-Peris.gametest.mods=<directory>`; without the property its tests pass without doing anything).

## Contracts

| Type | New |
|---|---|
| New payloads | `BlockDestroy`, `BlockDamage`, `ArrowPickup`, `ServerCommand`, `PlayerSpawnLocation` |
| `ItemPickup` | `fits`, `remaining`, `flyAtPlayer`, a constructor with the room; the old constructors mean "all fits" |
| `BlockHooks`, `InventoryHooks`, `CommandBridge`, `PlayerHooks` | `destroy`, `damage`; `arrowPickup`; `serverCommand`; `spawnLocation`. The default never fires |
| `PlayerBridge` | `latency` (any thread), `respawn` (main thread). The defaults throw |

`GameBridge` does not change. No bootstrap port and no `ReleaseManifest` change.

## Tracks

All four can run in parallel, each with its platform half (`neoforge-platform-engineer`) and its binding half (`paper-plugin-engineer`).

| Track | Platform files | Binding | Accepted when |
|---|---|---|---|
| **B** blocks | `ErisBlockHooks`, new `LevelDestroyBlockMixin` and `BlockDamageMixin` | two events | GameTests: refused, no drops, other effect, edited and unedited experience, a sign on a mined block; damage refused, forced insta-mine, an insta-mine with `false`, creative silent. ChestShop differential |
| **P** pickups | `ErisInventoryHooks`, `ItemEntityMixin`, new arrow Mixin and room helper | `InventoryEvents`, three events and the condition on `EntityPickupItemEvent` | GameTests: **item counts before and after** for a partial pickup, a stack replaced in the event, a full inventory, creative; silent during the delay; arrow refused and replaced, trident. WorldGuard differential |
| **C** commands | new Mixins on `DedicatedServer` and `BaseCommandBlock`, a small hook class, `BrigadierCommands` for the accessor | two events | GameTests: block and minecart, cancel, edit, comparator output. System test: console and RCON against Paper |
| **L** login and player | `McPlayer`, `ErisHooks`, new `PlayerList` Mixin, death note on `ServerPlayer` | `ErisPlayer`, the Spigot member, `PlayerSpawnLocationEvent` | GameTests: respawn, then teleport; respawn from the death event **with item counts**; reason `PLUGIN`; alive is a no-op. A client that joins in another world and with a saved vehicle; latency off the main thread |

**Shared by all four** (small additions; the second to merge resolves them): `eris.mixins.json`, `PlatformHooks`, `PaperBinding`, `FiredEvents` with `FiredEventsTest`, `FakeBridge`, the GameTest registration, `docs/PROGRESS.md` and `docs/compatibility/`.

**Overlap with open branches:** ADR-040 (`feature/machine-actors`, `design/machine-commands`) changes `ErisInventoryHooks` (P), `BrigadierCommands` (C) and `McPlayer` (L). ADR-059 (`feature/regen`) changes `accesstransformer.cfg`. `feature/fired-event-getters` changes `eris.mixins.json`. B touches none of their classes and can start first.

## Consequences

- Without plugins each new site is one check; the destroy, pickup and arrow sites are the ones to add to the allocation tests.
- The pickup event fires less often than today, as on Paper.
- Left out: `BlockDamageAbortEvent`, which Paper fires from the same class; no top-level class of the target plugin jars names it (nested jars were not scanned).

## Compared with the reference projects

By design, not read for this document: hybrids that carry CraftBukkit inherit its sites. Adopted: the same decision points. Avoided: replacing the bodies of `playerTouch` and `placeNewPlayer`, and Paper's reuse of the dead player object, which would break mods that listen to `PlayerEvent.Clone`.
