# ADR-070: Events by family: inventory, enchantment, world, border, server, command, packet, raid, profile, vehicle

- Status: Accepted as a design by `eris-architect`. Track C (the contracts) is implemented, see "Contracts as landed", as are tracks K, S, W, V, B, M, R, A, U, E, N and L, see "Track K as landed", "Track S as implemented", "Track W as landed", "Track V as implemented", "Track B as built", "Track M as built", "Track R as implemented" and "Track A as implemented", see also "Track U as implemented" and "Track E as implemented", see also "Track N as implemented", see also "Track L as implemented", see also "Track T as implemented", "Track P2 as implemented" and "Track X as implemented"; the other tracks' hooks are not fired yet. The Java below is the design text, `bridge-api` is what compiles
- Date: 2026-12-28
- Relates to: ADR-009 (threads, Amendment H), ADR-016 (fake players), ADR-020 (inventories), ADR-031 (final cancel), ADR-041 (completion), ADR-050 (weather), ADR-062 (vehicles), ADR-067, ADR-068 (plugin worlds), ADR-069 (recipes, command list, ping, game events)
- Evidence: **[read]** in the decompiled Paper 1.21.1 build 133, its API jar, the NeoForge 21.1.268 sources or this repository. **[scan]** a heuristic search of the Mixins of the 76-mod test pack; it can miss a target named by a string. **[to verify]** for the implementer. Nothing here was run

## The 68 rows

The coverage report lists 68 concrete events of these families as not fired (abstract classes are not counted).

| Result | Count | Events |
|---|---:|---|
| Designed here | 54 | the tables below |
| Designed in ADR-069 | 2 | `AsyncPlayerSendCommandsEvent` (its track 2), `PaperServerListPingEvent` (its track 4) |
| Never created by Paper as that class [read] | 5 | `CommandRegisteredEvent` (nothing uses `BukkitCommandWrapper`), `InventoryEvent`, `PrepareInventoryResultEvent`, Destroystokyo's `PrepareGrindstoneEvent` (Paper creates the Bukkit subclass), `ServerListPingEvent` (Paper creates `PaperServerListPingEvent`). Except for the first two, listeners are reached through the subclass, which shares the handler list |
| Deferred | 7 | last table |

## Rules for all tracks

1. Every hook is a `HookPoint` that defaults to `none()`. The Mixin's first instruction reads one static field; the payload is built only while a plugin listens. No hook has a `[plugins.veto]` key.
2. Main thread only, except the two of Amendment H. A site that a mod can reach from another thread (loot, game events) checks the thread and asks nobody elsewhere.
3. Eris asks after every mod. What a mod refused stays refused and is not asked about (ADR-031).
4. Player hooks are for real players (ADR-016).
5. **Subscribe on the list the event really uses [read].** `CraftItemEvent` and `SmithItemEvent` use the list of `InventoryClickEvent`; the `Prepare*` results that of `PrepareInventoryResultEvent`; `FurnaceSmeltEvent`, `FurnaceStartSmeltEvent` and `FurnaceExtractEvent` those of `BlockCookEvent`, `InventoryBlockStartEvent` and `BlockExpEvent`; both vehicle collisions that of `VehicleCollisionEvent`.
6. A handler that changes the same thing from inside its event (grid, border, rule) does not fire it again: one depth guard per site.
7. A stack from a plugin is copied before it enters a slot. No stack object is ever in two places.

## Inventory and enchantment

### Before the events: P1 and P2

- **P1, station types.** `ErisInventory#declaredType` knows no station key, so a workbench, anvil or smithing table answers `CHEST` **[read]**. P1 adds the keys and the typed inventories and views (`CraftingInventory`, `AnvilInventory` with `AnvilView`, `SmithingInventory`, `GrindstoneInventory`, `StonecutterInventory`, `LoomInventory`, `CartographyInventory`, `EnchantingInventory`, `MerchantInventory`), for the CraftBukkit facade too, which shares the choice. `MenuTopContainer` also gets the enchanting and merchant menus. It keeps comparing exact classes: a mod's subclass has its own slots.
- **P2, the player's own 2x2 grid.** Its view has the player's inventory as the top; Paper has a crafting inventory of 5 slots. This changes what every click listener sees (`getClickedInventory`, `convertSlot`), so it is a track of its own with a differential of clicks in the own screen.

Track 0 of ADR-069 (item loss and the order of the close event) is merged (4f915559).

### Contracts

```java
/** MenuHooks: prepare(), enchantOffers(), enchant(), tradeSelect() */

/** A station computed its result. The platform wrote it into the result slot of station() first and
 *  reads that slot again after the hook, so the plugin's inventory and event agree. */
public final class MenuResult {
    enum Kind { CRAFTING, ANVIL, SMITHING, GRINDSTONE, STONECUTTER, LOOM, CARTOGRAPHY }
    PlayerBridge player(); OpenView view(); Kind kind(); int resultSlot();
    InventoryBridge station();      // holds resultSlot: top of view, or the player's craftingGrid()
    Optional<String> recipeKey();   // crafting: the recipe that matched now, never the last one
    boolean repair();
}
public final class EnchantOffers {  // offers(): 3 places, writable, null for none
    record Offer(String enchantmentKey, int level, int cost) {}
    PlayerBridge player(); OpenView view(); BlockRef table(); LiveStack item(); int bookshelves();
}                                   // cancellable
public final class Enchanting {     // enchantments(): key to level, writable; levelCost() writable
    PlayerBridge player(); OpenView view(); BlockRef table(); LiveStack item(); int button();
    Optional<String> hintKey(); int hintLevel();   // from enchantClue/levelClue, clue -1: empty
}                                   // cancellable
public final class TradeSelect { PlayerBridge player(); OpenView view(); int index(); } // cancellable
/** InventoryBridge gets four @MainThread defaults, for the views outside events too
 *  (OpenView keeps its three components):
 *  Optional<AnvilState> anvil(): cost and item cost (both writable), rename text;
 *  Optional<MerchantBridge> merchant(): trades (read only), trader entity(), selected index;
 *  Optional<EnchantState> enchanting(): seed (writable), 3 offers (read as a copy, written whole);
 *  Optional<String> recipeKey(): crafting and smithing, the recipe matching the inputs now.
 *  PlayerBridge gets Optional<InventoryBridge> craftingGrid(): 5 slots, result then grid. */

/** FurnaceHooks: burn(), startSmelt(), smelt(), extract(), brewFuel(), brew(). All with BlockRef. */
FurnaceBurn    { LiveStack fuel; int ticks; boolean burning; boolean consume; cancelled }
FurnaceStart   { LiveStack source; RecipeInfo.Cooking recipe; int totalTicks }
FurnaceSmelt   { LiveStack source; RecipeInfo.Cooking recipe; ItemSnapshot result; cancelled }
FurnaceExtract { PlayerBridge player; ItemSnapshot item; int amount; int experience }
BrewFuel       { LiveStack fuel; int power; boolean consume; cancelled }
Brew           { InventoryBridge stand; int fuel; List<ItemSnapshot> results /* 3 */; cancelled }

// RecipeDirectory (ADR-069), one more method: converts one recipe, not the whole list
@MainThread Optional<RecipeInfo> byKey(String key);
```

A furnace payload carries its recipe as `RecipeInfo.Cooking` built from any `AbstractCookingRecipe`, a mod's subclass included. It is for the event only and does not enter `all()`, so the rule of ADR-069 for mod recipes holds.

### Events

| Event | Site | Cancel and edits | Items at risk, and the rule |
|---|---|---|---|
| `PrepareItemCraftEvent` | `CraftingMenu#slotChangedCraftingGrid`, before the result is stored; exact `CraftingMenu` and `InventoryMenu` | Result. It must reach `setRemoteSlot` and the packet too | **A copy, see below.** A result over an empty grid is dropped: it would be free |
| `CraftItemEvent` | Binding: a click on slot 0 of a crafting top whose recipe matches becomes this event instead of the plain click, as on Paper | As the click | None new. A recipe that cannot be converted gives the plain click |
| `PrepareAnvilEvent`, `PrepareSmithingEvent` | `ItemCombinerMenu#slotsChanged` after `createResult()`, and `AnvilMenu#setItemName` after it. Not inside `createResult`: it returns early when a mod gives the output | Result, anvil cost and item cost; then `broadcastChanges` | A mod that cancelled `AnvilUpdateEvent` is not asked about: `onAnvilChange` answered false and the result is empty. False with a result is a mod's own output, and plugins are asked. A result while all inputs are empty is dropped. Smithing gives nothing without a matching recipe (`mayPickup`), as on Paper |
| `PrepareGrindstoneEvent`, `PrepareResultEvent` | `GrindstoneMenu#slotsChanged`; `StonecutterMenu`, `LoomMenu`, `CartographyTableMenu` where they set the result | Result | Same |
| `SmithItemEvent` | Binding, slot 3 of a smithing top with a result | As the click | None new |
| `EnchantItemEvent` | `EnchantmentMenu#clickMenuButton`: the value of `getEnchantmentList` in that lambda only (`slotsChanged` calls it too) | List and level cost. Cancel is an empty list: the game then takes nothing. As on Paper the cost only decides whether the player may enchant (above his level, outside creative, is a cancel); the levels taken stay button + 1 | `setItem` with another item is ignored; edits of the given stack count |
| `PrepareItemEnchantEvent` | `EnchantmentMenu#slotsChanged` lambda, before `broadcastChanges` | Offers; cancel clears them | None. Not fired for an item that cannot be enchanted (Paper fires it cancelled) |
| `TradeSelectEvent` | `handleSelectTrade`: conditions on `setSelectionHint` and `tryMoveItems`, one decision for both | Cancel, then resend the menu | None: nothing moved yet |
| `FurnaceBurnEvent` | `serverTick`: value of `getBurnDuration`; the `isLit` test after it for "do not consume" | Ticks 0 is the cancel: nothing is consumed. Asked again each tick, as on Paper | None. A cancel resets the progress; Paper freezes it |
| `FurnaceStartSmeltEvent` | `serverTick`, before `cookingProgress++` when it is 0 | Total time, **at least 1**: the game tests `==`, so 0 never ends | None |
| `FurnaceSmeltEvent` | `burn`: its `canBurn` value (cancel) and its `assemble` value (result) | Result | **Loss:** `burn` takes the input even when the result does not fit. A result that does not stack with the output slot, or goes over its limit, counts as a cancel |
| `FurnaceExtractEvent` | A note of player, item and amount around `awardUsedRecipesAndPopExperience` in `FurnaceResultSlot`; the amount given to `ExperienceOrb.award` | Experience, not below 0. Once per recipe, as Paper | None. `BlockExpEvent` of a broken furnace is another family |
| `BrewingStandFuelEvent` | `serverTick`: the blaze powder test (cancel), the 20, the `shrink` | Power 0 to 127 (saved as a byte). Power 0 consumes nothing | None |
| `BrewEvent` | `doBrew`: value of `onPotionAttemptBrew`, only when no mod answered true | Cancel answers true before anything is taken; three results | Results beyond three are ignored |

**The copy in the crafting grid [measured, fixed in track F0].** When no recipe matches, `RecipeManager#getRemainingItemsFor` returns the stacks of the grid themselves. `ResultSlot#onTake` takes one from the place and then grows the same object by its own count: a place with 16 items holds 30 after one craft. The game never gets there, because without a recipe there is no result. A plugin's own result gets there. It is reachable **today**, because a plugin can already write slot 0 of a workbench. Rule: while plugins run, when the list holds the grid's own stacks and no recipe matches, the remaining items are empty. It ships first, as a fix with a GameTest that fails today (track F0). Forbidding such results is not an option: Eris has no `addRecipe`, so this is how plugins make custom recipes.

**Where Eris differs from Paper.** Paper build 133 has the same `onTake` and the same answer without a recipe, and duplicates too: 16 in one place reads 30 after the click on both Paper and an unfixed Eris. Eris reads 15 (`CraftRemainderDifferentialTest`); duplicating items is not behaviour to copy. The fix is in `ResultSlot#onTake`, so it covers the placed and the plugin-opened table and the 2x2 grid. A menu of a mod that overrides `onTake` (the Twilight Forest uncrafting table) keeps its own behaviour.

**Differences to record.** The game lets a player take an anvil result only when the cost is above 0; Paper also at 0. Eris does not loosen it. `setMaximumRepairCost` and `bypassEnchantmentLevelRestriction` stay unsupported.

**Not asked:** menus of mods (AE2 and Refined Storage terminals, backpack crafting), mod furnaces with a tick of their own, and automatic crafting. Mod furnaces that extend `AbstractFurnaceBlockEntity` and use its tick are asked.

**Cost.** Furnace and stand sites run once per item, not per tick, except a refused fuel. The grid sites run per grid change; `byKey` keeps the first craft from converting every recipe.

## Chunks, entities of chunks and packets

```java
/** ChunkHooks: load(), unload(), entitiesLoad(), entitiesUnload(), playerChunk() */
record ChunkLoaded(ChunkBridge chunk, boolean newChunk) {}
record ChunkUnloading(ChunkBridge chunk) {}
record ChunkEntities(ChunkBridge chunk, List<EntityBridge> entities) {}
record PlayerChunk(PlayerBridge player, ChunkBridge chunk, boolean sent) {}
```

| Event | Site | Rule |
|---|---|---|
| `ChunkLoadEvent`, `ChunkPopulateEvent` (new chunks, right after) | NeoForge `ChunkEvent.Load` only **notes** the chunk. Delivered in `LevelTickEvent.Post` of that level and in `ServerTickEvent.Pre` | NeoForge documents deadlocks for a listener that touches the world here, and Eris had such hangs. A chunk that is gone or not full by then is dropped, and its unload stays silent. Up to one tick late, but before the chunk is sent in that tick. Block populators do not run |
| `ChunkUnloadEvent` | The lambda of `ChunkMap#scheduleUnload`, where `isReadyForSaving()` answered true and `pendingUnloads` still holds this holder; the chunk is offered through the existing "unloading chunk" of `McWorld` | **Not** NeoForge's `ChunkEvent.Unload`. There the holder has already left `pendingUnloads` and the chunk is not saved, so a handler that loads it again reads old data from disk: items lost or copied. At this site the same holder comes back and the unload does not happen. Its finished future survives, so the game posts no second `Load` **[read]**: when the holder has left `pendingUnloads` after the hook, the platform queues the load itself. Asked only for a `LevelChunk` whose load was announced. A plain read must not revive it, or it never unloads |
| `setSaveChunk(false)` | | Ignored, one log line per plugin: it would throw away the data of mods |
| `EntitiesLoadEvent` | `PersistentEntitySectionManager#processPendingLoads`, after the status becomes `LOADED`; same queue, after the load of its chunk | The list is read at delivery |
| `EntitiesUnloadEvent` | Head of `processChunkUnload`, only with status `LOADED`: any other status may be tried again | If the handler made the chunk visible, answer false so that the entities are not stored and removed under a loaded chunk |
| `PlayerChunkLoadEvent` | `ChunkWatchEvent.Sent` | |
| `PlayerChunkUnloadEvent` | `PlayerChunkSender#dropChunk`, after the packet | Not `ChunkWatchEvent.UnWatch`, which also comes for chunks never sent. The `Chunk` never loads anything |

Cost: one object per chunk and listener, none without listeners. Chunk loaders of mods are not affected: no ticket is added or refused.

## World and border

```java
// WorldHooks: save(), timeSkip(), spawnChange(), gameRule(), loot(), gameEvent()
record WorldSaving(WorldBridge world) {}
TimeSkip       { WorldBridge world; Cause NIGHT_SKIP|COMMAND|CUSTOM; long amount (writable); cancelled }
record SpawnChanged(WorldBridge world, LocationRecord previous) {}
GameRuleChange { WorldBridge world; Optional<CommandSenderBridge> sender; String rule, value (writable); cancelled }
LootFill       { WorldBridge world; String tableKey; Optional<InventoryBridge> container; Optional<EntityBridge> entity, killer;
                 LocationRecord at; float luck; List<ItemSnapshot> items (writable); boolean plugin; cancelled }
WorldGameEvent { WorldBridge world; String eventKey; LocationRecord at; Optional<EntityBridge> source; int radius (writable); cancelled }
// BorderHooks: center(), size(), finish()
BorderCenter   { WorldBridge world; double oldX, oldZ, newX, newZ (new writable); cancelled }
BorderSize     { WorldBridge world; boolean moving; double from, to (writable); long millis (writable); cancelled }
record BorderFinish(WorldBridge world, double from, double to, double millis) {}
```

| Event | Site | Rule |
|---|---|---|
| `WorldSaveEvent` | Head of `ServerLevel#save` when saving is on | NeoForge's `LevelEvent.Save` comes after the save; Paper's event before |
| `TimeSkipEvent` | Night: value of `EventHooks#onSleepFinished` in `ServerLevel#tick`, and a condition on `wakeUpAllPlayers`. `/time`: `setDayTime` in `TimeCommand`. Plugins: `McWorld` | A cancelled night leaves the players asleep, as on Paper. Dimensions that share the overworld's time are asked, but their write does nothing, as in the game |
| `SpawnChangeEvent` | `ServerLevel#setDefaultSpawnPos`, after a real change | |
| `WorldGameRuleChangeEvent` | `setFromArgument` in `GameRuleCommand#setRule`; plugins: `McWorldWrites#setGameRule` | Rules are shared by all dimensions, so once per change, with the world of the sender. A value that does not parse changes nothing |
| `LootGenerateEvent` | `LootTable#fill`: value of `getRandomItems`, so after the loot modifiers of mods | Cancel is an empty list. Server thread only: world generation may fill containers elsewhere. Block and mob drops do not pass here. Lootr has a Mixin on `LootTable` and fills per player **[scan]**; test with it |
| `GenericGameEvent` | `ServerLevel#gameEvent` after `onVanillaGameEvent` allowed it; the radius in `GameEventDispatcher#post` | Every step and block change passes here, so last, with an allocation test. After ADR-069 track 5, which adds the `GameEvent` registry. A radius a plugin changed is kept between 0 and 64; one it did not change stays, also a mod's larger one |
| `WorldBorderCenterChangeEvent`, `WorldBorderBoundsChangeEvent` | Head of `WorldBorder#setCenter`, `setSize`, `lerpSizeBetween`, cancellable | The border does not know its world: look it up by identity, only while a plugin listens. An unknown one (a client's, a plugin's) is not asked. The overworld's border repeats a change on the others through `DelegateBorderChangeListener`: ask for the outermost change only. Not while a world loads its settings |
| `WorldBorderBoundsChangeFinishEvent` | `WorldBorder$MovingBorderExtent#update`, when it returns another extent | Runs only while a border moves |

## Server, command and completion

```java
/** ServerHooks (new, on ServerInfoBridge): tickStart(), tickEnd(), reloaded(),
 *  whitelistToggle(), whitelistEntry(), whitelistCheck() */
record TickStart(int tick) {}   record TickEnd(int tick, double millis, long nanosLeft) {}
record Reloaded(boolean byCommand) {}   record WhitelistToggle(boolean enabled) {}
WhitelistEntry { ProfileData profile; boolean added; cancelled }
WhitelistCheck { ProfileData profile; boolean enabled, operator; boolean allowed; String messageJson }  // last two writable
// CommandBridge
UnknownCommand { CommandSenderBridge sender; String line; String messageJson (writable, null: say nothing) }
// PlayerHooks
Suggestions    { PlayerBridge player; String line; int start, length; List<Entry(text, tooltipJson)> (writable); cancelled }
```

| Event | Site | Rule |
|---|---|---|
| `ServerTickStartEvent`, `ServerTickEndEvent` | `ServerTickEvent.Pre` (before the plugin scheduler) and `.Post`; listeners registered only while a plugin listens | Time left follows the server's tick rate. One small event per tick |
| `ServerResourcesReloadedEvent` | After the reload finished, in a task (`tell`), with the cause noted in `ReloadCommand` | Same signal clears the recipe list of ADR-069 |
| `WhitelistToggleEvent` | Head of `PlayerList#setUsingWhiteList` | |
| `WhitelistStateUpdateEvent` | `StoredUserList#add` and `remove(K)`, `UserWhiteList` only | A mod that edits the list is asked too. Loading the file is not |
| `ProfileWhitelistVerifyEvent` | Value of `isWhiteListed` in `PlayerList#canPlayerLogin` (`DedicatedPlayerList` overrides the method itself), only during the call of the configuration phase | NeoForge calls `canPlayerLogin` twice per login, Paper once **[read]**. Asking in both could let a player in and refuse him later. The second call is where Eris fires `PlayerLoginEvent`; `LoginFlow` holds back a refusal of the first (verified and fixed for the whitelist, see "Track S as implemented"). May let in or refuse. Profile and IP bans are separate checks and stay |
| `ServerExceptionEvent` | Binding, in the failure boundary, scheduler, command and enable paths | An exception from its own listener is only logged |
| `BroadcastMessageEvent` | Binding: `Server#broadcast` and `broadcastMessage` collect the recipients, ask, then send components | Asynchronous when called off the server thread |
| `UnknownCommandEvent` | `Commands#finishParsing`, conditions on both `sendFailure` calls, one decision | Unedited: both game messages go out as today. Every syntax error passes here, as on Paper |
| `AsyncPlayerSendSuggestionsEvent` | `handleCustomCommandSuggestions`, the `send` in `thenAccept`. An answer given by `AsyncTabCompleteEvent` is offered by the binding itself, on the thread of ADR-009 Amendment F | ADR-041 put it off because the plugin layer has its own Brigadier. A neutral list solves that; the binding builds the `Suggestions`. Unedited: the game's packet goes out. When a mod completes on another thread, hop to the server thread |

## Raids, profiles and vehicles

```java
/** RaidHooks: trigger(), wave(), finish(), stop(). RaidBridge is a view by id; gone: last values. */
RaidTrigger { RaidBridge raid; PlayerBridge player; cancelled }
record RaidWave(RaidBridge raid, Optional<EntityBridge> leader, List<EntityBridge> raiders) {}
record RaidFinish(RaidBridge raid, List<PlayerBridge> winners) {}
record RaidStop(RaidBridge raid, Reason PEACE|TIMEOUT|FINISHED|UNSPAWNABLE|NOT_IN_VILLAGE) {}
/** ProfileHooks, any thread (ADR-009 Amendment H): lookup(), fill(); each fired before and after. */
ProfileLookup { Phase BEFORE|AFTER; String name; Optional<ProfileData> answer (writable before) }
ProfileFill   { Phase BEFORE|AFTER; ProfileData profile (writable) }
// VehicleHooks
record VehicleTick(EntityBridge vehicle) {}
VehicleHitEntity { EntityBridge vehicle, other; cancelled }
record VehicleHitBlock(EntityBridge vehicle, BlockRef block, Vec3d velocity) {}
```

| Event | Site | Rule |
|---|---|---|
| `RaidTriggerEvent` | `Raids#createOrExtendRaid`, after `getOrCreateRaid`, before the raid enters the map; only when Paper asks (not started, or room for more omen) | Cancel removes the omen and returns null, which the method already may |
| `RaidSpawnWaveEvent` | `Raid#tick`, right after the call of `spawnGroup` | Supplementaries adds raiders at the end of `spawnGroup` **[scan]**; from the caller they are included. List and leader come from the raid's own wave data |
| `RaidFinishEvent` | `Raid#tick`, after the status became `VICTORY` or `LOSS`, at the end of that branch | Winners: online heroes who are not spectators |
| `RaidStopEvent` | `Raid#tick`, before each `stop()` | The reason comes from the state (difficulty, `isOver`, time, village), not from the order of the calls. The game rule that disables raids stops them without an event |
| `PreLookupProfileEvent`, `LookupProfileEvent` | `GameProfileCache#lookupGameProfile` around `findProfilesByNames`, and `McProfiles` | At the game's call sites: a Mixin on authlib may be skipped silently (8.3) |
| `PreFillProfileEvent`, `FillProfileEvent` | `SkullBlockEntity` around `fetchProfile`, and `McProfiles` | A profile that comes back with textures skips the request |
| `VehicleCreateEvent` | Binding, from the spawn hook. It replaces `EntitySpawnEvent` for vehicles, as on Paper; today they get the wrong event **[read]**, so the test whether anybody listens changes too | A cancel uses the refusal that already gives the item back |
| `VehicleUpdateEvent` | The tick listener of `ErisVehicleMoves` | Every vehicle, every tick, only while a plugin listens |
| `VehicleEntityCollisionEvent` | Conditions on `startRiding` and on both `push(this)` calls in the cart's tick (there the player, golem or other cart is the one that pushes), and the head of `AbstractMinecart#push` and `Boat#push`, cancellable | One question per contact: the depth guard keeps cart against cart from asking twice. Not in `canCollideWith`, where Paper also fires: it runs for every collision test |
| `VehicleBlockCollisionEvent` | `Entity#move`, inside the branch for a horizontal collision | Every entity passes `move`, but only one that hit a wall reaches the check |

## Deferred

| Event | Reason |
|---|---|
| `HopperInventorySearchEvent` | NeoForge moves items through item handlers before the game's search, and vanilla chests have one **[read]**. An inventory a plugin puts there would be ignored, or need Eris to move the items itself. Hot path; no target plugin uses it. `InventoryMoveItemEvent` covers protection |
| `LootableInventoryReplenishEvent` | Fires only with Paper's own refilling chests, off by default. Eris does not have them |
| `MapInitializeEvent` | Needs `MapView` and renderers, which the binding does not have. A design for maps comes first |
| `StructuresLocateEvent` | Needs the structure registry for plugins, mod structures included; locator mods search from other threads |
| `AsyncStructureSpawnEvent`, `AsyncStructureGenerateEvent` | On world generation threads, with transformers over a limited region. A slow or failing handler would stop generation, where Eris had hangs |
| `GS4QueryEvent` | Needs one more thread for plugins; the query port is off by default and no target plugin listens |

## Tracks

Contracts first, in one commit. Then small tracks, each with a platform and a binding half. "Tests" always means GameTests plus one differential against Paper, and an idle check in the allocation test for a hot site.

| Track | Events | Needs | Accepted when |
|---|---:|---|---|
| **F0** Crafting copy | 0 | nothing, first | A GameTest that fails today: result written into slot 0, 16 items in one place, one craft leaves 15 |
| **C** Contracts | 0 | nothing | Also lands the types of ADR-069 section 2 (`RecipeDirectory`, `RecipeInfo`, `GameBridge#recipes()`), which the furnace payloads use; its track 3 then only implements them. All hooks, payloads and fakes, defaults `none()`; thread test lists Amendment H |
| **P1** Station types and views | 0 | C | Type, size and class of every station against Paper, facade included |
| **P2** Own 2x2 grid | 0 | P1 | Click differential in the own screen; clicks in other windows unchanged |
| **S** Server, whitelist | 8 | C | Exception inside its own listener; unlisted player let in; tick numbers |
| **K** Chunks and packets | 7 | C | A handler that loads the neighbour does not hang. **Items in a chest are the same** after unload handlers that read, write and load the chunk. An unload never comes without its load; chunks still unload |
| **W** World and border | 7 | C | One border event for all dimensions; none at start; cancelled night |
| **R** Raids | 4 | C | Each stop reason; a cancelled trigger leaves no raid in the save |
| **V** Vehicles | 4 | C | Refused boat gives its item back once; mod carts |
| **U** Unknown command, suggestions | 2 | C | Unedited text and packet equal those of official NeoForge |
| **B** Fuel, brewing, extract | 4 | C | **Item counts** before and after each cancel and edit |
| **A** Anvil, smithing, grindstone, other results | 5 | C, P1 | **Item counts**; AE2 and Create both change these menus **[scan]**; a mod's veto stays; rename |
| **E** Enchanting | 2 | C, P1 | Lapis, levels and item unchanged after a cancel |
| **T** Trade | 1 | C, P1 | Item counts; Easy Villagers still trades |
| **X** Crafting | 2 | C, P1, P2, F0, ADR-069 track 3 | **Item counts** for click, shift-click, number key, drop, close and disconnect, with and without a recipe, and for a remaining item (bucket) |
| **M** Smelting | 2 | C | Result that does not fit; total time 0; a mod's recipe class |
| **L** Loot | 1 | C | With Lootr; cancel; edited list |
| **G** Game event | 1 | C, ADR-069 track 5 | Allocation test; cancel |
| **N** Profiles | 4 | C | From the server thread (`op name`) and a worker; the answer of a plugin sends no request |

- **At once:** F0 and C. After C: P1, and S, K, W, R, V, U, B and M, all independent. After P1: P2, A, E, T and ADR-069 track 3; then X. L, N and G fill gaps.
- **Suggested order of value:** F0, C, P1; then K, B, S, W; then A, X, E; then the rest.
- Coding runs in parallel, tests one Gradle run at a time per machine. Shared files (`PlatformHooks`, `PaperBinding`, `FiredEvents`, `FakeBridge`, `eris.mixins.json`) are resolved by whoever merges second. After F0 and C land, no track edits `bridge-api` without the architect.

## Contracts as landed (track C)

Where the text above was silent or would not compile. The second list is for `eris-architect` to review.

Changed to compile: nested types (`MenuResult.Kind`, `EnchantOffers.Offer`) are public; `GameBridge#recipes()` is a default that answers an empty directory (since ADR-071 track I7 the platform answers `byKey` for crafting recipes); `RecipeInfo.Smithing#group()` answers an empty string.

Chosen here:

- Accessors: `InventoryHooks#menus()` and `#furnaces()`; `WorldHooks#chunks()`, `#border()` and `#raids()`; `ServerInfoBridge#hooks()`; `ProfileBridge#hooks()`; `CommandBridge#unknownCommand()`; `PlayerHooks#suggestions()`; `VehicleHooks#tick()`, `#hitEntity()` and `#hitBlock()`.
- Station views hang on `InventoryBridge`, not on `OpenView` (architect review). After the menu closes `AnvilState`, `MerchantBridge` and `EnchantState` answer the last values and their writes do nothing. `MenuResult#station()` covers the player's own screen, whose view has no top.
- `RaidBridge`: the members of `org.bukkit.Raid` without its boss bar and persistent data; only the omen level is written. `MerchantTrade` is `MerchantRecipe` without `ignoreDiscounts`, which the game has no field for. `AnvilState`, `MerchantBridge` and `EnchantState` hold what section "Contracts" lists. At `trigger()` the raid is not yet in the world's map: the view holds the raid itself.
- `CookingKind` and `Phase` are enums of their own.
- Writable: what the tables name. In `GameRuleChange` only `value`; in `BorderSize` only `to` and `millis`; in `Suggestions` the entries and, through `range(start, length)`, the replaced range, which must lie in the line; `ProfileLookup#answer` is ignored in the `AFTER` phase.
- Setters clamp a changed value and leave the current one alone, and no constructor clamps: burn ticks and experience at 0 or more, total time at 1 or more, brewing power 0 to 127, game event radius 0 to 64. `Brew#results()` and `EnchantOffers#offers()` are lists of fixed size 3, and their constructors refuse any other size.
- The furnace and brewing payloads name their position `block`. `MerchantTrade#ingredients` are the base ones: demand, special price and multiplier are carried apart.
- No payload has an "edited" flag. For `UnknownCommand`, `Suggestions` and the whitelist message the platform compares with its own copy, and the binding writes back only what the plugin changed, never a value that only went from JSON to a component and back.
- `BorderSize#moving` is how the change started; after the hook an instant change with `millis` above 0 becomes a move.

Not covered or open: `StonecutterView` has no contract; the pickup and collision flags of `VehicleEntityCollisionEvent` are not carried (track V found that the server never reads them, see "Track V as implemented"); `recipeKey` may name a recipe that `RecipeDirectory#byKey` does not know.

## Station types and views as landed (P1)

- The type comes from the menu type key **and** the number of slots: a mod's subclass of a station menu keeps the vanilla menu type while `MenuTopContainer` (exact classes) leaves its containers apart, and stays `CHEST`.
- As Paper's `CraftResultInventory` (read in the build 133 jar), the contents, searches and `addItem` of the anvil, smithing table, grindstone, stonecutter, loom and cartography table cover the inputs only; the crafting inventory includes its result, as `CraftInventoryCrafting` does.
- A station's `holderBlock` is the block it stands on, or where the player stood when a plugin opened it. The fields behind the three state views are access transformer entries, no Mixin.
- As on Paper (differential), empty slots of a crafting inventory's `getContents` are air stacks, so `firstEmpty` is -1 and `addItem` only tops up stacks; the holder of a crafting window is its player, and of the other block stations a `BlockInventoryHolder` of the block (the player's position for a plugin-opened one), an enchanting table included; a trading window stands where the trading entity does.
- `MaximumRepairCost` is read as 40 and not written; `StonecutterView` and `LoomView` members and `getRecipe()` with a matching recipe throw (the crafting table's answers since track X).

## Track S as implemented

The eight events are fired. Verified against the Paper 1.21.1 build 133 jar and the NeoForge 21.1.268 sources:

- **The login flow did not hold back a whitelist refusal by itself.** It postponed the first check only while `player.login` had a subscriber. It now also does while `server.whitelistCheck` has one; without that, a plugin that listens only to `ProfileWhitelistVerifyEvent` could never let anyone in. The check of the configuration phase is the only one that asks (`LoginFlow#check`), and the hook is `PlayerList#canPlayerLogin`'s call of `isWhiteListed`, so a ban is never lifted and the IP bans and the player limit are still asked. Paper asks in the same place and order.
- **Refusal message.** The event's default is the game's translatable `multiplayer.disconnect.not_whitelisted`; Paper's is the `spigot.yml` text. A message a plugin sets replaces it and `PlayerLoginEvent` sees `KICK_WHITELIST` with it.
- **Ticks.** NeoForge counts the tick before `ServerTickEvent.Pre`, so start and end carry the same number as on Paper. The listeners exist only while a plugin subscribes. The time left follows the tick rate (Paper subtracts from a fixed 50 ms and counts its catch-up time, which the game does not have).
- **`ServerExceptionEvent`.** Reported where Paper reports: event handlers, tasks of the server thread (Paper reports none of the asynchronous ones), enabling and disabling, and commands typed on the console or RCON. `Bukkit.dispatchCommand` and `tabComplete` report through the API's own command map. A player's command does not report on Paper (Brigadier), so it does not here. `onLoad` and plugin messaging are not reported.
- **`BroadcastMessageEvent`.** Only the `Server#broadcast` and `broadcastMessage` overloads. While a plugin listens, the binding collects the recipients and sends components itself; otherwise the platform's broadcast is unchanged, legacy text included.
- **Known differences:** a failure raised while a `ServerExceptionEvent` is being delivered is not reported again, whatever raised it (Paper skips only failures of that event's own listeners); an empty kick message of the whitelist event falls back to the game's (Paper only on null); commands lower the name of an unknown offline player, as the game does and Paper does not; the reason argument of a ban message showed differently in a differential (Paper none, Eris the reason), so that step is covered by the GameTest alone.
- **Not covered here:** `ServerListPingEvent` (ADR-069); the unknown-command and suggestion events are track U's.

## Track W as landed

World state and border events (7), compared with Paper by `WorldStateDifferentialTest`. Where the code differs from the tables above:

- The border changes are `@WrapMethod`, not a cancellable `@Inject`: values can be edited, and the guard has to cover the listeners that repeat a change on the other dimensions.
- The finish event is delivered at the end of `WorldBorder#tick`, after the extent was replaced, not inside `MovingBorderExtent#update` (the type is not accessible). A move a listener starts there is kept; Paper overwrites it.
- A move edited to 0 ms stays a move: listeners of the border get a 0 ms lerp and the finish event follows on the next tick, as on Paper build 133 [read]. An instant change given a duration becomes a move and is asked about a second time, as on Paper.
- The border of a dimension that repeats another's move has no finish event of its own.
- A plugin's game rule write is asked in `McWorld#setGameRule` (the binding no longer builds the event itself), with no sender.
- `WorldBorder#reset` writes the center before the size, the order of Paper's `applySettings`.

## Track V as implemented

The four events are fired. Verified against the Paper 1.21.1 build 133 jar (`javap`) and the NeoForge 21.1.268 sources:

- **`VehicleCreateEvent`** comes from the spawn hook for every entity of the kinds `MINECART`, `BOAT`, `CHEST_BOAT` and `VEHICLE`, in Paper's order (a living `Vehicle` such as a pig stays `CreatureSpawnEvent`), and replaces `EntitySpawnEvent` for them. A plugin that listens only to it subscribes the hook, which also arms the existing item refusal (ADR-044): boat and minecart items and dispensers keep the stack. A mod's own vehicle item that does not go through those calls uses the item up, as it already did with `EntitySpawnEvent`.
- **`VehicleUpdateEvent`** shares the listener of the move hook. The position of a move is read before its handlers, as on Paper. Eris fires both after the entity's tick; Paper fires them inside the cart's and the boat's tick, before the collisions of that tick. Every `VehicleEntity` is asked, a mod's included; Paper only has carts and boats.
- **`VehicleEntityCollisionEvent`** is asked where Paper asks: in `AbstractMinecart#push` after the passenger test (not at the head, which would ask about passengers and non-contacts), around the two `super.push` calls of `Boat#push`, and in the cart's tick before `startRiding` and before both `push(this)` calls. The push that the cart's tick causes is not asked again, so cart against cart is one question where Paper asks twice. NeoForge's minecart collision handler is one static value for all carts: while a mod registers one, the direct `AbstractMinecart#push` is not asked for any cart; the cart's tick still asks.
- **A contact that only blocks is not asked.** A moving minecart stops against a pushable entity in its `canCollideWith`, before the two overlap. Paper asks there too and a refusal lets the cart pass through; Eris, as designed above, does not hook it, so the entity still blocks. Seen in the differential with a cart rolling towards a pig. Hooking it only while a plugin listens would close the gap: a choice for `eris-architect`.
- **The pickup and collision flags are not needed.** No class of the server reads `isPickupCancelled` or `isCollisionCancelled` (searched in all 8601 classes of the patched jar): only `isCancelled` counts.
- **`VehicleBlockCollisionEvent`** comes from `Entity#move`, with Paper's block (the vehicle's, one step towards where it was stopped; air is not reported) and the movement as it was asked for. It fires after `stepOn`, a few lines later than Paper. Paper also fires it for living `Vehicle`s (horses, pigs); the contract limits the hook to `VehicleEntity`, so Eris does not.
- **Subscriptions.** Both collision events share the handler list of `VehicleCollisionEvent`, so a listener of one subscribes both hooks.
- **A handler that removes a new entity refuses it**, as Paper's add does, so the item that placed it is kept. An arrow of a bow or crossbow removed this way is spent, as on Paper (a cancel still refunds it), and the bow is not worn. A projectile a dispenser shot is spent too. An entity sent to another dimension by the handler is not treated as refused.

Follow-ups:

- **Minecarts blocked by an entity** (above). A safe design: wrap the `getEntityCollisions` call of `Entity#collide` for minecarts and ask after the iteration. Never hook `canCollideWith` itself: it runs while the entities are iterated, and a handler there causes a `ConcurrentModificationException`.
- A boat that a collision handler removes is still boarded in that tick.
- A handler that sends a new entity to another dimension leaves the removed original in the first level (this was so before track V).
- After a cancelled `VehicleCreateEvent` for a joining player's saved ride, which Eris does not honour, the handle the plugin got answers `isValid()` false.

## Track B as built

Where the hooks differ from the text above, or add to it. Checked against the Paper 1.21.1 build 133 bytecode.

- `FurnaceBurn#burning()` is not "whether the furnace lights". Paper sets the burn time either way; `false` only skips the consumption and the change mark. Eris does the same, so the Javadoc of the contract should be corrected by `eris-architect`.
- A fuel or burn event whose handler replaced or removed the fuel or the input, or broke the block, is treated as refused: the tick had read both before. A furnace or stand removed during a hook is not written back into the world. A brew whose ingredient slot was replaced or emptied by the handler, or whose stand data the handler reloaded, is refused. So is a smelt or a brew whose answer cannot be read after the handlers ran (a result the game cannot build).
- A place of `Brew#results()` that no plugin changed is brewed by the game from what it holds after the event.
- A take of no items fires no `FurnaceExtractEvent`, as on Paper; the `BlockExpEvent` Paper fires instead belongs to another family.

## Track M as built

- `FurnaceStartSmeltEvent` hooks the `canBurn` of `serverTick` when the progress is 0. The total time shown is the furnace's current one; Paper recomputes it from the recipe there, which differs only when the two were already apart. A handler that replaces or removes the input, or breaks the furnace, makes the tick count as "cannot cook".
- `FurnaceSmeltEvent` hooks the `canBurn` and the `assemble` of `burn`. After a plugin that keeps the result, `canBurn` is asked again; a changed result must stack and fit, else the smelt is cancelled. The result shown is the assembled one, not `getResultItem` as on Paper's patched `burn`; a mod that changes the value of `assemble` in `burn` still has its change applied to an unedited result, which the event does not show.
- The follow-up of track B is done: `NoPluginAllocationGameTests` measures a furnace tick that runs every smelting hook and an idle stand tick, against the figures with the Mixins left out (328 and 0 B/call).

Follow-ups from the review of tracks B and M, not done:

- `ErisItemMeta#addTo` with `ignoreLevelRestriction` accepts an enchantment level above 255, which the game's codec rejects when the stack is built. Paper keeps at most 255 (`ItemEnchantments.Mutable#set` takes the minimum, read in the 1.21.1 jar).
- A hook failure is logged once per hook name, so later failures of the same hook, from other causes too, are silent.
- A cooking recipe that cannot be described as a `RecipeInfo.Cooking` skips the event.
- Reliquified Artifacts injects at the head of `burn` and returns early for the Everlasting Beef, so that item fires no `FurnaceSmeltEvent` and a plugin cannot cancel it.

## Track R as implemented

The four raid events are fired. Verified against the Paper 1.21.1 build 133 jar and the NeoForge 21.1.268 sources, compared by `RaidDifferentialTest`:

- **Trigger.** A cancellable `@Inject` at the first `Raid#isStarted` of `createOrExtendRaid`, because NeoForge puts a new raid in the map before the omen check. Asked on Paper's condition: the raid has not started, or it is running and has room for more omen. A refusal removes the omen and returns null, so a new raid is never saved. Fake players are not asked about (ADR-016); a trigger raised from inside the event asks nobody.
- **Wave.** Wraps the call of `spawnGroup` in `Raid#tick`. The list is the raiders of the wave, in the order they were made; the leader is the raid's own.
- **Finish.** The defeat right after the status write, since that path can leave `tick` early; the victory at the `setDirty` that ends the running branch, after the heroes were rewarded and not inside the loop over them. Winners are the heroes who are players in the raid's world and not spectators.
- **Stop.** Wraps every `stop` call of `tick`. The reason is read from the state, in this order: celebration over (`FINISHED`, also in peaceful), peaceful, 48000 ticks, no village before the first wave, otherwise no place to spawn. `Raids#tick` stopping a raid for `disableRaids` raises nothing, as on Paper.
- **Raiders in the binding.** `EntityShape.RAIDER` (`ErisRaider`, `CraftRaider`), so a pillager or ravager is a `Raider` in every event. A mod's raider has no API type and the contract of this track carried no raider flag: the raid events and `Raid#getRaiders` wrap it as a `Raider` of its own, and elsewhere it stays a `Monster`. Amendment A decided otherwise and is implemented: a mod's raider is a `Raider` everywhere.

Where Eris differs from Paper:

- For a ravager with a rider Paper's list holds the ravager twice and never the rider; Eris lists each raider once.
- A wave without a leader has a null `getPatrolLeader` (Paper throws while building the event).

`Raider`'s own members (wave, raid, patrol, celebration) are implemented by Amendment A. Not covered: `Raid#getBossBar` and its persistent data, and `World#getRaids`, `getRaid` and `locateNearestRaid` (`WorldBridge` has no access to raids) throw `UnsupportedOperationException`. As on Paper, `Raids#tick` walks the map while raids raise wave, finish and stop events: a handler that created a raid in the same world there would break that walk; no registered command does so (`/raid` exists only where GameTests are enabled).

## Track K as landed (chunks and packets)

All seven events fire. Deviations from the table and what it left open, for `eris-architect`:

- **A load of a chunk that is not full by delivery time waits** instead of being dropped: the game posts no second `Load` for it, so a dropped one would be lost for good. A chunk that was unloaded is dropped, and its unload is silent.
- **The offered chunk is findable by the game too.** While `ChunkUnloadEvent` runs, `ChunkHolder#currentlyLoading` holds the chunk, `ChunkMap#getVisibleChunkIfPresent` answers its holder and `ServerChunkCache#hasChunk` answers true. Without this a read through `getBlockEntity` revives the chunk on every unload (it would never unload), and a changed block entity would not mark the chunk unsaved, so the change would be lost. `Chunk#load` in the handler answers true and does not keep the chunk, as the existing "unloading chunk" never adds a ticket.
- **`EntitiesUnloadEvent` is asked before `processUnloads` walks `chunksToUnload`**, over a copy of it, because a handler that loads any chunk changes that set. The saves ask at the head of `processChunkUnload`.
- Loads are delivered for the level at the end of its tick and for all levels at the start of the next, only what was noted before the delivery started, so a handler that loads a neighbour walks one chunk per delivery.
- No `ChunkUnloadEvent` for the chunks still loaded when a plugin world closes (the world is detached first) or while the server stops.
- **A handler that reads what it is asked about does load it again**, a neighbour included (a double chest across a chunk border), so asking is limited to what Paper's default `delay-chunk-unloads-by` (10 s, 200 ticks) gives there. The entities of a chunk are asked at most once in 200 ticks and stay loaded meanwhile. A chunk that is loaded again, or taken back a second time, within 200 ticks of being asked about gets a ticket for 200 ticks. In Paper 1.21.1 build 133 `EntitiesUnloadEvent` comes from `LevelChunk#unloadCallback` while the chunk itself unloads, after the chunk was saved and before its entities are (read in the jar; a read from that handler was not run on Paper). A handler that reads across a chunk border still keeps both chunks loaded, asked far less often.
- **A holder that left `pendingUnloads` is not queued for unload again**, once a chunk listener was seen. A handler that reads a neighbour revives a holder whose unload is queued; while a generation task claims it, the game's lambda queues itself again, and a full save drains that queue with no time limit, so `save-all flush` never returned. The lambda of a revived holder can remove nothing, and a later drop queues a new one. Without plugins the game's behaviour is kept. The question stays inside the queue loop, where the holder can still be taken back.
- The maps of past questions are pruned at most once per 100 ticks, because a scan per insert made a mass unload quadratic.
- A save inside those 200 ticks (autosave or `save-all flush`) stores and removes such hidden entities without asking again. Chunks already loaded before a plugin listened fire no load, but do fire unload, as on Paper.
- Open follow-ups: a handler that revives a chunk whose entities were already asked about can leave the entity events unpaired; a teleport inside `PlayerChunkUnloadEvent` is overwritten by the tracking view the game is still applying.
- `Chunk#isEntitiesLoaded` still answers `isLoaded()`: the bridge has no view of the entity load status (the contracts are frozen).

## Track A as implemented

`PrepareAnvilEvent`, `PrepareSmithingEvent`, `PrepareGrindstoneEvent`, `PrepareResultEvent` (stonecutter, loom, cartography table) and `SmithItemEvent` are fired. Checked against the Paper 1.21.1 build 133 jar (`javap`) and the NeoForge 21.1.268 sources. Where the code differs from the tables above, or adds to them:

- **The event of a click comes when the game is done with the items.** While a player's click runs, a change of the open station is only noted; it is asked before the game acts on the click (what a click handler changed), after every `quickMoveStack` of the click and at its end. **No result is taken while the event is owed:** a double-click that collects from an input leaves the result in its slot. Paper asks from inside the change, also between the inputs a take consumes, where a handler that closes the window gets those inputs back although the take still counts on them (a copy), and a handler that writes the anvil's item cost changes what this take consumes. So a take asks once, with the inputs consumed. Changes outside a click (a rename, a plugin's write, a recipe button) are asked at once.
- A shift-click also ends when a handler, window still open, left nothing used up (it put the item back, or refilled the inputs of a result): the game repeats while the slot holds the same item, so it would move and ask without end.
- After a handler closed the window the platform neither drops nor resends anything (what the binding still writes goes into the discarded result slot), and the shift-click that was running ends there: a repeat would move items into the closed menu and lose them.
- **Sites.** As designed: the anvil and smithing table in `ItemCombinerMenu#slotsChanged`, the anvil also in `setItemName`; the grindstone, stonecutter, loom and cartography table in `slotsChanged`. The stonecutter and loom are also asked when a recipe button sets the result, where Paper is silent, so a refused result cannot be had by picking it again. The loom says nothing without a banner and a dye, as on Paper.
- **The cartography table** computes its result again when its result container changes, which a click on the slot does. Paper removed that call; while a plugin listens Eris skips it, or a refused or edited result would be back on the next click.
- **What is written.** The event's result, when the handler changed it. When it did not, a direct write of the result slot is taken back, as on Paper, unless the handler also changed an input: then the slot holds what the game computed for the new inputs (Paper would put the old result back over inputs that are gone). The change a handler makes is not asked about again (rule 6). A result over empty inputs is dropped.
- After a listener ran, the whole menu is sent again: the client computes a result of its own.
- A stack written into a station by a plugin is limited as one written into the player's inventory (99, or what it held): a number key moves it there as it is.
- **Mod vetoes:** a cancelled `AnvilUpdateEvent` or `GrindstoneEvent.OnPlaceItem` with an empty result is not asked about. Only the vanilla menu classes are asked, as for the views of P1.
- Clicks on the result and inputs of these six stations now report the slot types `RESULT` and `CRAFTING` (they reported `CONTAINER`).
- `MenuResult#recipeKey` is empty and `repair` false for these kinds.
- Paper fires `PrepareSmithingEvent` twice for one change of the smithing table; Eris once, so the only event of a refused result still shows it as offered.
- Without a result Paper's anvil cost reads -1 (its `DEFAULT_DENIED_COST`); Eris keeps the game's value, which is 0.
- A handler that sets a result for every change makes a shift-click repeat until an input is used up, without asking the slot again whether it may be taken, as on Paper.
- **Mixins of the test pack on these menus** (read in the jars, not run together): AE2 (anvil `createResult`), Create (smithing `createResult` and `onTake`), Supplementaries (grindstone `createResult` head, cartography), Moonlight (grindstone, loom and cartography `quickMoveStack`), Refined Storage and GeckoLib (`doClick`), Deeper Darker (`stillValid`), Lootr (comparator output). None overwrites or redirects a call Eris injects on, and all their result changes happen inside the methods Eris asks after. A grindstone result a mod sets at the head of `createResult` is asked about.

Follow-ups, found in review and not fixed:

- A menu that a mod wraps (`player.containerMenu` is not the menu that runs `quickMoveStack`) is not asked. Its shift-click repeats as in the game (fixed after review: it stopped after one move).
- A mod that calls `quickMoveStack` itself, outside a click, gets the event from the middle of its take.
- A first listener registered inside a click handler installs the hook during the click, which has no scope: its events come from inside the slot changes of that one click.

## Track U as implemented

`UnknownCommandEvent` and `AsyncPlayerSendSuggestionsEvent` are fired. Verified against the Paper 1.21.1 build 133 jar (the only classes that construct either event are `Commands` and `ServerGamePacketListenerImpl`) and the NeoForge 21.1.268 sources, compared by `CommandEventDifferentialTest`:

- **Unknown command.** `@WrapWithCondition` on both `sendFailure` calls of `Commands#finishParsing`. The plugin is asked once, at the first call, with Paper's single message (red; the error, a line break, the context), built from the game's two. Left alone, the game sends its two messages as without plugins; changed, the replacement goes out as Paper sends it (without the red of a failure, nothing to a silent source) and the second is held back. Server thread only; a command whose source is a fake player asks nobody.
- **`Bukkit.dispatchCommand`.** Paper parses a line its command map does not know, so the event fires there too. Eris now hands such a line to the game while a plugin listens (and only then); the method still answers false. With no listener the sender is told nothing, where Paper always sends the message.
- **Suggestions of the game, mods and plugin commands.** The consumer of the `thenAccept` in `handleCustomCommandSuggestions` is wrapped, not the `send` inside it, so plugins see the list before the limit of 1000, as on Paper, and an untouched list reaches the game's own code. A mod that completes on a thread of its own hops to the server thread while a plugin listens.
- **Suggestions of `AsyncTabCompleteEvent`.** The platform offers them, not the binding (the text above), on the same completion thread: the binding cannot express a changed range or order through `PlayerTabComplete`.
- **Payload.** `cancelled` starts true for an empty list, as on Paper. Left that way and still empty, the game's empty packet goes out (Paper sends nothing; the client shows no difference). Tooltips the plugin keeps stay the game's own objects; a `Message` of a plugin's own reaches the client as plain text.
- **Not covered:** the plain and legacy serializers of the plugin layer do not translate the game's keys, so `UnknownCommandEvent#getMessage()` answers keys such as `command.unknown.command` where Paper answers English. `MessageComponentSerializer` has no provider, so a plugin reads a tooltip through `Message#getString` only. Paper filters namespaced suggestions when `spigot.yml` says so; Eris has no such setting.

## Track E as implemented

`PrepareItemEnchantEvent` and `EnchantItemEvent` are fired. Checked against the Paper 1.21.1 build 133 bytecode (`EnchantmentMenu`) and the NeoForge 21.1.268 sources, compared by `EnchantDifferentialTest`. Where the code differs from the tables above, or adds to them:

- **Sites.** The offers: before the `broadcastChanges` of the `slotsChanged` lambda, so after every `EnchantmentLevelSetEvent`, which mods use to change the levels. The enchant: the value of `getEnchantmentList` in the `clickMenuButton` lambda only. Only the vanilla `EnchantmentMenu` class is asked, real players, server thread.
- **The offers of a click come when the game is done with the items**, as the station results of track A do. `quickMoveStack` calls `slotsChanged` before it empties the slot it took from: a handler that closed the window there would get its item back into a slot that is wiped next. The enchanting table has a handler of its own, so listening to it changes nothing at the other stations.
- **Offers.** As on Paper the event's offers are written after it, over direct `setOffers` writes, and cancel clears them. When the handler changed the item itself, the offers the game computed for the new one stay. Nothing is written after the window closed.
- **The enchant takes nothing** when the event is cancelled, the map is empty, the cost is above the player's level outside creative, or the game could no longer use the stacks it holds: the window was closed, the player died or left, the item slot no longer holds that item (another object of the same item and count that can still be enchanted counts: a station view writes a copy), or the lapis slot holds less than `button + 1` lapis outside creative. Paper goes on with the stacks it read before the event: with the window closed by the handler it took the levels and no lapis (seen on build 133).
- **Lapis is taken from what the slot holds after the event**, so a plugin that refills the slot in the handler pays with the new stack; on Paper the old, detached stack pays and the refill is kept whole.
- A map whose levels are all 0 or less is not empty: as on Paper the levels and lapis are taken and nothing is added (a book becomes an enchanted book without enchantments).
- An untouched map leaves the game's own list, in its order; an edited one reaches `applyEnchantments` and `PlayerEnchantItemEvent` of mods. As on Paper the event fires also when the game's list is empty.
- The item of both events is the game's own stack, so edits through it count.
- `setItem` on `EnchantItemEvent` is ignored, as the table above says, and so is a change of the item's type through the event's stack (the enchant takes nothing). Paper takes the new stack.
- `PrepareItemEnchantEvent` is not fired for an item that cannot be enchanted; Paper fires it cancelled, also right after an enchant.
- **Not covered:** `openEnchanting` is still not there, and tables of mods, subclasses included (Apothic-style), are not asked.

## Track N as implemented

The four profile events are fired. Verified against the Paper 1.21.1 build 133 jar and authlib 6.0.54 (`javap`) and the NeoForge 21.1.268 sources, compared by `ProfileDifferentialTest` (online mode on both servers, against a stand-in for Mojang's services on the machine).

- **Lookup.** `GameProfileCache#lookupGameProfile` wraps the call of `findProfilesByNames`, and `McProfiles#lookup(String)` goes through the same code. A plugin that answers with a UUID gets the profile given to the game under the asked name, with no request and no `LookupProfileEvent`; a failed request fires nothing after. The name is the one asked for: `get` lowers it before the request, so it is carried past that.
- **Fill.** Paper fires these only where a player head resolves its skin (`SkullBlockEntity`, through `PaperMinecraftSessionService#fetchProfile(GameProfile, boolean)`). `Bukkit.createProfile(...).complete()` and `update()` use the `fetchProfile(UUID, boolean)` overload, which raises nothing, so **`McProfiles#lookup(UUID)` fires no fill event**, unlike the table above. A profile that has textures after `PreFillProfileEvent` sends no session request and fires no `FillProfileEvent`.
- **The profile of a name lookup.** Paper passes the profile a name lookup found on to the fill; NeoForge passes only its id. A thread-local carries it into the worker, so `PreFillProfileEvent` has the name, and textures given in `PreLookupProfileEvent` send no session request. The handler is installed while a plugin listens to either hook, for that reason. A head with an id alone has an empty name, as on Paper.
- **Names and properties.** Paper refuses a name the game cannot encode (longer than 16 characters, or outside printable ASCII without space) where a plugin builds a profile (`createAuthLibProfile`), and so do `createProfile` and `setName`; game data is not checked. The platform checks again in the fill, keeping the given name and taking the id and properties, and takes at most 16 properties: otherwise the head would throw when its chunk is sent or its item saved.
- **Worker pool.** Fill handlers of a head run on `Util.backgroundExecutor`, the pool world generation uses, so a slow handler delays it.
- **Failures.** A failure of the hook machinery is logged once per server run, without its stack trace; later ones are silent.
- **Threads.** Both hooks fire on the thread that asks (ADR-009 Amendment H): the server thread for a command, a worker for a head. A failure of the hook machinery lets the lookup go on, with one request at most. authlib's objects are copied only when a plugin changed something, so an untouched skin keeps its signature.

Where Eris differs from Paper:

- In offline mode Paper asks Mojang for no name, so raises neither lookup event; the game NeoForge runs does ask, and Eris raises them there.
- Property edits in `LookupProfileEvent` are lost: the contract takes no answer after the lookup (a gap for `eris-architect`).
- `ErisPlayerProfile#completeFromCache` and `complete` still do not look up a name over the network (ADR-054), so they raise no lookup event where Paper's blocking completion does.
- A head already resolved by id is kept in the game's cache under its id alone; Paper keys that cache by id and profile. So for up to 10 minutes after its last use, textures a plugin gave for an id also show on heads with that id alone, and a head of an id already cached takes no textures from a later lookup answer and raises no fill event.
- `OldUsersConverter`, which converts name-based files of old servers at startup, asks the repository itself and raises nothing.
- Heads loaded from a world with an id and a name, or with properties, are already resolved and raise nothing, on both.

## Track T as implemented

`TradeSelectEvent` is fired. Checked against the Paper 1.21.1 build 133 bytecode (`handleSelectTrade`) and the NeoForge 21.1.268 sources, compared by `TradeSelectDifferentialTest`. Where the code differs from the tables above, or adds to them:

- **Sites.** `@WrapWithCondition` on `setSelectionHint` and `tryMoveItems` of `handleSelectTrade`, one decision. So the event comes after the game's `stillValid`; Paper fires it before, also for a window that is no longer valid.
- **Asked** for the exact class `MerchantMenu`, real players, server thread, any index the client sends. Not asked again for a selection made from inside the event, which runs as the game would.
- **After the event** the selection is refused when it was cancelled, the window is no longer the player's (closed, or closed and reopened for the same villager, where the old menu is valid again and would swallow the payment), it is no longer valid, the player is dead or disconnected, or the trader was removed by the handler. A refusal resends the player's current window. A hook that fails goes on only if the same checks pass.
- **Not covered:** mod subclasses of the merchant menu. `getMerchant()` answers since ADR-071 track W1.
- The site runs once per client packet, so it has no allocation measurement; the `@Share` flag costs one small object per trade a client picks, also with no listener.

## Track L as implemented

`LootGenerateEvent` is fired, compared with Paper build 133 by `LootDifferentialTest`. Checked against the build 133 jar (`javap` of `LootTable#fillInventory`, `CraftEventFactory#callLootGenerateEvent`, `CraftLootTable#convertContext`) and the NeoForge 21.1.268 sources.

- **Site.** A `@WrapOperation` on `getAvailableSlots` in `LootTable#fill`, not the value of `getRandomItems` as the table above says: the loot modifiers have run and the container is not yet touched, which is where Paper asks. A refused fill returns no slots without reading any. With an empty list at the earlier site the slots would still be read, and reading one rolls a table the handler had put back, inside the same call, without end.
- **What is asked.** Every `fill` on the server thread: the unpacking of block and minecart containers (hoppers included) and any call of a mod. Nothing off it, nothing for a table without a key (built in code), for an unknown level or a context with no position.
- **Items.** A list the handler left alone is the game's own list and objects. In an edited one, an entry left alone is still the game's object, used once; every other entry is a new stack, all built before the list is touched, so an item that cannot be built leaves the rolled loot (logged once). A stack over 99 is split into stacks of its maximum size, at most one per slot of the container. Paper puts it as it is, and the container cuts it to its stack limit (`limitSize` in `setItem`), so the rest is lost there.
- **Holder.** The container's own block state or entity, so a double chest asks once per half with that half's `Chest`, as Paper. A container that is neither (a mod's own inventory) has no holder.
- **A broken container.** An unopened chest rolls its table while it drops its contents, after the block is gone: a refusal leaves only the block. Paper hands out the chest state of the block entity as the holder; the binding has no typed state for a block that is gone and gives a plain `BlockInventoryHolder` (position and inventory). For a `Chest` there, `LootFill` would have to carry the block type (contract gap, for `eris-architect`).
- **Destroyed inside the handler.** The loot goes into the removed container and is lost, as on Paper; nothing is copied.
- **Guard (rule 6).** By container, held until the free slots are read: a handler that puts the table back, whether it reads a slot itself or the game does right after, rolls it once without being asked again; another container is asked.
- **Lootr** (1.11.38.128, run in review): it fills each player's inventory through `LootTable#fill`; the event is asked per player, and a refusal and an edit work. Its filters run afterwards, on the edited list (after a refusal they have no slot to put anything in). No other mod of the test pack injects into `fill`.
- **Not covered:** `LootTable#fillInventory` and `populateLoot` for plugins still throw, so `plugin` is always false.

## Track X as implemented

`PrepareItemCraftEvent` and `CraftItemEvent` are fired. Checked against the Paper 1.21.1 build 133 jar (`javap`: `CraftingMenu#slotChangedCraftingGrid`, `CraftEventFactory#callPreCraftEvent`, `handleContainerClick`) and the NeoForge 21.1.268 sources, compared by `CraftingDifferentialTest`. Where the code differs from the tables above, or adds to them:

- **Site.** The end of `CraftingMenu#slotChangedCraftingGrid`, which the crafting table and the own menu share, after the game stored and sent its result (the table above says before). The plugin changes the result in slot 0 and the menu is sent again.
- **A mod's writes are asked afterwards.** A slot changed outside a click, a recipe book placement and a plugin's own write is owed: asked by a server task once the work that changed it is done, or at the next click on that menu, whichever comes first; until then the result cannot be picked up. This holds for every asked menu, the stations of track A and the enchanting table included. A recipe viewer's transfer (JEI) takes all ingredients first and inserts them one by one; asked at the first insert, a handler that closed or reopened the window lost the rest. A rename and a recipe button are still asked at once. A mod that fills the grid of an open window (or of the own screen) and takes the result in one go gets no result while a plugin listens. A menu the plugins would not be asked about (not open, or a fake player's) is not held; one filled before it is opened is still noted and asked. A press of an enchanting button asks what is owed before it acts, and a handler that closes the window there ends the press.
- **Dead players.** A player a handler killed takes nothing more: the shift-click ends and the click in hand is dropped. The game's death does not close an open window; Paper's does, but keeps repeating a shift-click in the own grid.
- **Once per take.** As the station results of track A, the event of a click comes when the game is done with the items, and so does that of a recipe book placement. Paper asks once per item a take moves; a placement it asks once at the crafting table and once per change in the own grid (`InventoryMenu#slotsChanged` has no placing check, read with `javap`). `RecipeBookMenu#handlePlacement` opens the same scope as a click.
- **Shift-click.** It repeats while the grid changes; a grid left as it was ends it (stacks are compared, because a remaining item can keep the number of items).
- **Own grid.** Asked also while another window is open, as on Paper.
- **Empty grid.** A result a plugin gives over an empty grid is dropped, as designed; Paper keeps it.
- **`CraftItemEvent`** replaces the click event of slot 0 when the grid matches a recipe the listing can describe; otherwise it is a plain click, a plugin's own result over no recipe included, as on Paper. Clicks in a crafting table now report the slot types `RESULT` and `CRAFTING`.
- Real players, vanilla `CraftingMenu` and `InventoryMenu` only; nothing inside a chunk promotion (ADR-071). Mod terminals are not asked (choice 3).
- A listener of another result event installs the same hook, which then does the click scope for the crafting grids too; the binding does nothing for a kind nobody listens to.

**Counting (ADR-071 choice 1).** A listener of Destroystokyo's `PrepareGrindstoneEvent` or of `PrepareInventoryResultEvent` alone arms the hook and is called through the subclass (`MenuEventsTest`), so both are in `FiredEvents`.

## Consequences

- `bridge-api`: seven small hook interfaces (`MenuHooks`, `FurnaceHooks`, `ChunkHooks`, `BorderHooks`, `RaidHooks`, `ServerHooks`, `ProfileHooks`), additions to `WorldHooks`, `VehicleHooks`, `PlayerHooks`, `CommandBridge`, `InventoryBridge` and `PlayerBridge`, and four views (`RaidBridge`, `AnvilState`, `MerchantBridge`, `EnchantState`). No change to the bootstrap ports or `ReleaseManifest`.
- With all tracks and ADR-069, 56 of the 68 rows are fired.
- Cancellable `@Inject` is used only at the head of methods that return nothing or may refuse (border, push, whitelist, raid, entity unload), where no value can be changed instead.
- The reference hybrids were not read for this ADR. Those that carry CraftBukkit inherit its sites; Eris leaves the chunk sites of the two platforms apart because the chunk systems differ.

## Choices for the owner

Work can start with the defaults.

1. **Counting the five classes Paper never creates.** Default: the report leaves them out of the total, with a note. The other way is to count the three that reach their listeners through a subclass as done.
2. **`setSaveChunk(false)`.** Default: ignored, because it throws away the data of mods in that chunk. The other way follows Paper; some "resource world" plugins use it.
3. **Crafting in mod terminals** (AE2, Refined Storage, backpacks). Default: plugins are not asked, so a plugin that forbids a recipe does not stop it there. Asking needs a follow-up per mod.

## Amendment A: the members of `Raider` (2026-12-29, accepted by `eris-architect` with changes)

Status: implemented (platform and binding). Read in `CraftRaider` of Paper 1.21.1 build 133 and in `Raider`, `PatrollingMonster` and `Raid` of NeoForge 21.1.268. Nothing was run.

**Contract.** `EntityBridge#raider()` answers a `RaiderBridge` with all fifteen members of Bukkit's `Raider`. `CraftRaider` calls one public method of the game for each, NeoForge has the same methods, so no Mixin and no access transformer is needed.

**A mod's raider is a `Raider` everywhere.** `raider()` is present for every entity whose game class is the game's `Raider` or a subclass, and that is the flag track R lacked.

- Nothing is lost: the game's `Raider` is a `Monster`, and so is Bukkit's. It follows the rule for mod horses and carts (ADR-057 section 7): known by the game class, never by the name.
- One entity no longer has two kinds of wrapper, a `Raider` in a raid event and a `Monster` elsewhere.
- No `EntityKind` constant: `raider()` already answers the question, and a second flag could disagree. The binding gives an entity with an added or unknown type the shape `RAIDER` when `raider()` is present; vanilla types keep the interface of their API class. `ErisObjects#raider` then only covers an entity that is not a raider and can go.
- The default is empty and does not throw, because the binding asks while it wraps any entity.

**Threads.** Writes and `raid()` are server thread only, `raid()` because the `RaidBridge` it hands out is. The other reads are racy snapshots.

**What the writes do not do**, as on Paper: `setRaid` and `setWave` write a field of the raider and leave the raid's own lists alone. The Javadoc names the later effects (a saved raid is joined on load, a raider without a raid may rejoin, a raid may not see the death of a raider whose wave was changed). Eris does not repair them: a plugin that moves raiders gets Paper's result.

**For the binding.** Paper's argument checks stay there (`wave` and `ticks` not negative, a patrol target in the same world). `getCelebrationSound` must not answer null, and `Sound` has no constant for a mod's sound: for such a key, and for an empty answer, it returns `ENTITY_PILLAGER_CELEBRATE`. Only the answer to the plugin is replaced, the game still plays the mod's sound. A new known difference.

**Acceptance.** GameTests: every member on a vanilla raider and on a mod's, read back from the game object; a gone raider; `setRaid(null)` on a raider of a running raid, which goes on and ends. Binding: a mod's raider is a `Raider` from `getEntities`, in a damage event and in a raid event; with the facade on and off. Differential against Paper: each member after each setter. When both halves land, `docs/compatibility/events.md` and `known-differences.md` follow.

## Track P2 as implemented

The view of the player's own screen has the own crafting inventory (5 slots: result, then the 2x2 grid) as its top and the player's inventory below. No `bridge-api` change: `OpenView.top()` stays empty for the own screen (menu type key null) and the grid is `PlayerBridge#craftingGrid()`, now implemented by the platform.

**Paper's behaviour** (read in Paper build 133 with `javap`): `InventoryMenu#getBukkitView` is a `CraftInventoryView` over a `CraftInventoryCrafting`; `CraftAbstractInventoryView#convertSlot` maps raw 5-8 to 39-36, 36-44 to 0-8 and 45 to 40; `getSlotType` is RESULT for 0, CRAFTING for 1-4, ARMOR for 5-8, CONTAINER up to 35, QUICKBAR above; `getType` answers CREATIVE in creative mode; `countSlots` is 46. No `InventoryOpenEvent` is fired for the own screen; `InventoryCloseEvent` is, when the client closes it, and not on a quit (`PlayerList#remove` closes only another menu). `handleSetCreativeModeSlot` sends this view with its own slot types (OUTSIDE with raw -999, ARMOR 5-8, CONTAINER below 36, QUICKBAR above).

**Which view a click gets.** The platform sends the player's inventory as the top of a click whenever the menu has no container. Only an open view with an empty top and a null menu type key is the own screen; a mod's menu without a container (an unregistered type now reads `eris:unnamed`) keeps the previous view and slot numbers.

**Changes for plugins.** `getClickedInventory`, `getSlot`, `getCurrentItem`, `setCurrentItem` and `getInventory` now answer in the own screen as on Paper. Before, raw slots were converted as if nothing were above them, so a listener read and wrote the wrong slot there.

**Known differences.**
- A slot a mod appends to the own menu (raw 46 and above) belongs to no inventory: it reads null and cannot be written.
- A plugin cannot open the crafting inventory as a window: `openInventory` answers null and `openInventory(InventoryView)` of the own view does nothing, where Paper closes the current window and returns to the own menu.
- A machine player (ADR-040) has no crafting grid and keeps the previous view.
- `CraftItemEvent` and the crafting events are track X.
- `InventoryCreativeEvent` is still fired when the packet's stack equals the slot's, which Paper skips.
- In every other window a click outside has the click type `WINDOW_BORDER_LEFT` or `WINDOW_BORDER_RIGHT` where Paper answers `LEFT` or `RIGHT`. This is older than this track; the own screen answers as Paper.
- `CraftingInventory#getRecipe` answers since ADR-069 track 3, as at a crafting table.

The click differential is `OwnScreenDifferentialTest`; the item counts across close, quit and respawn are in `OwnGridGameTests`.
