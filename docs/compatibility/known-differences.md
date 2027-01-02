# ⚠️ Known differences and open items

[⬅ Progress dashboard](../PROGRESS.md)

**Powder snow at cauldrons is protectable (ADR-071, 2026-12-30).**

- Deliberate difference. Paper 1.21.1 build 133 raises no `PlayerBucketFillEvent` or `PlayerBucketEmptyEvent` for powder snow at a cauldron, so a stranger can scoop it from a cauldron in a GriefPrevention claim, or pour more onto it. Eris raises both events and GriefPrevention refuses. The pour event of powder snow carries `BlockFace.SELF`, so that the cauldron is judged whichever side was clicked.
- A water or lava pour into a powder snow cauldron also carries `BlockFace.SELF`, where Paper reports the clicked side: on Paper a stranger outside a claim can destroy the snow through the outer side of a cauldron on its edge.
- Scooping: while the event is being handled, `getBlockClicked().getType()` answers `POWDER_SNOW`, not `POWDER_SNOW_CAULDRON`, because GriefPrevention 16.18.5 never refuses a fill from a solid block. Everything else about that block, and `getBlock()`, is the cauldron.
- A cancel ends the click; a cancel for water or lava passes it to the block's default interaction, as on Paper.
- Kept: owner decision.

**Server list ping (ADR-069 track 4, 2026-12-31).**

- `getNumPlayers()` of the ping events starts from the game's answer, which is up to 5 s old; Paper counts live. A player removed through the iterator lowers it, never below 0.
- The version name is the game's (`1.21.1`), not `Paper 1.21.1`.
- Clients older than 1.7 get the game's answer: no plugin is asked.
- A plugin's own `CachedServerIcon` class is ignored; Paper throws. `server-icon.png` is read at the first call, not at boot.
- At a stop, a queued ping that a pool thread takes up after the plugins were disabled gets the game's answer; one still queued when the bridge closes is closed unanswered.

**Cancelled and re-entrant item drops (ADR-031 row 17, 2026-12-29).**

- A cancelled `PlayerDropItemEvent` returns the stack to the hand or the inventory, as on Paper build 133. Paper discards what does not fit (`addItem`'s leftover); Eris puts it on the free cursor of the clicked window, and otherwise leaves it in the world for that player only to pick up.
- The same holds for a dead or disconnecting player (without `keepInventory` for the dead one). What a creative client made up and cannot be given back is discarded, as on Paper.
- As on Paper, the cursor is already empty when a drop from a window is asked about, and `/give`'s pickup animation fires no drop event.

**Entities added while a chunk loads (ADR-044, 2026-12-31).**

- An entity a mod adds while a chunk is loading raises no spawn, strike, mount or dismount event; EntityAddToWorldEvent follows within about a tick.
- Paper build 133 does ask about entities added by code during a load.
- The same holds for what else a mod does from `ChunkEvent.Load`: no event is raised for the block it forms, ignites, destroys or primes, the fluid it makes flow, its explosion, damage, death (entity or player), effect, healing, fire, conversion, target change, teleport, hit on a hanging, vehicle or object, game mode change, inventory open or drop, portal, weather, world spawn or border change. Nor is the spawn place of a player joined from there asked. The change goes through as if no plugin listened and is not reported later, so a plugin cannot refuse it (ADR-071). Player actions are asked about as usual. Whether Paper raises these is not compared **[to verify]**.
- Nor is an event raised for what a mod does by running a block or entity tick or rolling a loot table there: fire, growth and decay, pistons, note blocks, dispensers, furnaces, brewing stands, hoppers, container loot, item merge and despawn, projectiles, fireworks, fishing bobbers, and what mobs do to blocks; nor for moving the world border. Flows that the post-processing of a new chunk starts are asked about.
- `InventoryCloseEvent` is raised, after the load: the menu is already removed, so what a crafting grid or station held is back with the player, and a menu without a container reads as the player's own screen. It comes before the player's death and `PlayerDeathEvent`. If a mod kills the player during that same load, before or after closing the menu, the event comes after the death: what a handler moves from the window to the player falls where the player lies, no more than left the window (the menu is removed by then, so only a container that keeps its contents has any), anything else it adds is discarded, and `PlayerDeathEvent` has not listed them. If a mod removes the player during that load, items the handler gives are lost, and items it takes from the player's inventory are still in the save.
- A handler that causes another such close each time is heard once a tick, not in a loop.

**Entity visibility in a chunk that was just force-loaded (2026-12-24).**

- NeoForge, and so Eris, promotes such a chunk a few ticks later, so a selector run at once does not find an entity summoned into it; Paper finds it immediately.
- Official NeoForge behaves like Eris.
- Kept: changing it would change behaviour against NeoForge.

**Flaky GameTest (2026-12-24, handled 2026-12-25).**

- A slow off-thread read ("Asynchronous block read timed out", 5 s limit) on a loaded machine no longer stops the GameTest server: the test fails, and asks again only when the server was stalled.
- **Superseded the same day (ADR-022 Amendment F):** off-thread reads have no time limit, as on Paper, so the tests no longer ask again.

**A teleported player and a client that stays still (2026-12-28).**

- After a plugin teleports a player, NeoForge (and so Eris) moves the player's chunk tickets when a movement packet arrives; Paper moves them at once.
- Until then the player is not ticked when the destination is outside the ticking range. A vanilla client sends the packet with the teleport confirmation, so a real player does not see it; a protocol bot that only confirms does (the testkit client answers as vanilla does).
- Kept: official NeoForge behaves like Eris.

**Another player's inventory (ADR-020, 2026-12-28).**

- `openInventory` of the player's own `PlayerInventory` is refused (returns `null`): the menu would show every slot twice and a shift click would merge a stack with itself. Paper opens it.
- A menu on another player's inventory closes when that player dies or quits.
- As on Paper, `getItem` and `setItem` of that view use the menu's raw slots (36 above the viewer's inventory), while `getInventory(raw)`, `convertSlot` and the clicked slot of the event count the top inventory's 41. So `getClickedInventory().setItem(getSlot(), ...)` on raw slots 36 to 40 writes the owner's armour and off hand, on Paper too.
- `InventoryView#countSlots` counts 36 slots for the player's inventory in every view; Paper counts 41.

**Workstation windows opened by a plugin (ADR-069 track 0, 2026-12-28).**

- The menu runs at the player's position, not at the `Location` given to `openWorkbench`, `openAnvil` and the others: an anvil opened over a real anvil does not wear it.
- With a plugin listening for `InventoryCloseEvent`, a player who dies with a menu open (any menu, not only these) has it closed at the death, after `PlayerDeathEvent` and the drops, as on Paper. A death a mod cancels (`LivingDeathEvent`) or a totem prevents leaves the menu open. A plugin cancelling `PlayerDeathEvent` is not supported, so the death goes on and the menu closes; Paper leaves it open. Without a listener the menu stays open as on NeoForge, and such a window drops its contents when the player respawns or quits.
- What the handler of that close moves from the window or the cursor to the player falls where the player lies, or stays with the `keepInventory` game rule and for a spectator. A plugin's `setKeepInventory(true)` with the rule off is not supported, so those stacks fall. Paper empties the inventory after the close, so there they are gone. They are not in the list of `PlayerDeathEvent` and a grave mod does not get them.
- No more falls, of each item with its components, than left the window while the handler ran. What a handler gives from elsewhere (its own storage, a new item, a saved inventory written back) is discarded, as on Paper, and so is what it takes from a result slot. A saved inventory written back by a handler that also takes equal items out of the window falls up to the number taken.
- A handler that gives the player copies of its window's stacks without taking them out of the window loses them at a death, as on Paper: nothing left the window, so nothing falls.
- A window that shows the contents of an item (a bag that stores them in its item components) can duplicate them at a death: if a keep or grave mod or plugin already took a copy of that item and a close handler moves the contents to the player, they fall and the copy still holds them. Measured with a simulated bag, not seen with a real mod.
- A `PlayerDeathEvent` handler that closes the window itself is heard at once, before the drops: what the close handler then puts in the inventory is discarded, as on Paper.
- `InventoryCloseEvent#getReason` never answers `UNLOADED` by itself: no window is closed when its chunk or entity unloads. A window opened by a plugin whose open it then cancels is closed with reason `PLUGIN`; Paper never opens it and raises no close.
- A window a plugin opens over a block's inventory is closed (`CANT_USE`) once the block is removed or the player is out of reach, also right after opening it for a distant chest. Paper leaves it open: it does not test a plugin's window for reach. Windows of `Bukkit.createInventory` stay open on both.
- When a client disconnects with a window open, `getReason` answers `DISCONNECT`. Paper often answers `CANT_USE`: its tick closes the window of a dead connection first.
- `closeInventory(Reason.TELEPORT)` closes a window only: with just the player's own screen open it raises no close (Paper raises one), and inside the open event of a window it leaves that window alone.
- A menu closed by anything else after the death took the drops still hands the handler the dead inventory, which the respawn discards (not with `keepInventory`).
- There is no `openEnchanting`.

**Station inventories and views (ADR-070 P1, 2026-12-28).**

- Types, classes, slots and `getContents` of the vanilla stations (workbench, anvil, smithing table, grindstone, stonecutter, loom, cartography table, enchanting table, trading) are Paper's, placed or opened by a plugin.
- `getRecipe()` of a crafting inventory answers the matching recipe, or `null` for one the listing cannot describe (see below); `getRecipe()` of a smithing inventory answers `null` without a recipe and throws `UnsupportedOperationException` with one.
- Not there: `StonecutterView` and `LoomView` members, `setMaximumRepairCost` (the getter answers 40), `bypassEnchantmentLevelRestriction(true)`, `Server#createInventory` of a station type. `getSelectedRecipe` is found by the shown result.
- `getHolder()` of a trading window is `null`: Paper answers the villager or wandering trader.
- A menu class a mod derives from a vanilla station keeps the type `CHEST`.
- The player's own screen has Paper's view: the crafting inventory (result and 2x2 grid) on top, its slot numbers and slot types (ADR-070 P2). `setCurrentItem`, or a write through the view, on a slot a mod appended to that menu (raw slot 46 and above) throws `IndexOutOfBoundsException`; such a slot reads `null` and belongs to no inventory.
- `openInventory` of the own crafting inventory or view opens nothing (Paper returns to the own menu). The crafting events are below.
- A click in an enchanting table, furnace or brewing stand has the slot type `CONTAINER` where Paper answers `RESULT`, `CRAFTING` or `FUEL`; the crafting table, anvil, smithing table, grindstone, stonecutter, loom and cartography table answer `RESULT` and `CRAFTING`.
- In every other window a click outside has the click type `WINDOW_BORDER_LEFT` or `WINDOW_BORDER_RIGHT` where Paper answers `LEFT` or `RIGHT`.

**Recipes and crafting (ADR-069 track 3, ADR-070 track X, 2026-12-31).**

- The recipe listing shows the game's own recipe classes. A mod's crafting recipe is a `ComplexRecipe`; recipes of mod types, and mod subclasses of cooking, stonecutting and smithing recipes, are left out. `addRecipe`, `removeRecipe`, `clearRecipes`, `resetRecipes`, `Iterator#remove`, `getCraftingRecipe` and `craftItem` are not supported.
- A crafting grid a plugin wrote into is guarded until it is empty: the recipe book does nothing for it and no item is taken from it outside a click. Paper moves the items back into the inventory unless a plugin cancels the book click, and recipe transfer mods take them.
- After a mod moved items itself (a recipe viewer's transfer), the prepare events come when the server has finished that task, not at each slot; the result of an open window or of the own screen cannot be picked up in between (a click or an enchanting button asks first; a window not open and a fake player are neither asked nor held; only code that takes the result of an anvil or smithing table without a click is not held). A prepare handler that writes into the grid gets the game's result for the new grid without being asked again. A player a handler killed takes nothing more from a shift-click.
- `PrepareItemCraftEvent` comes once per take or recipe book placement, after the items moved (Paper once per item a take moves, and per change while the recipe book fills the own grid). A result a plugin gives over an empty grid is dropped. While a plugin listens to a prepare event, a shift-click that leaves the grid as it was stops after that craft: a handler that refilled it, and also a mod recipe whose ingredients all remain.
- Menus of mods (terminals, backpacks) and mod subclasses of the crafting menus are not asked: a plugin that forbids a recipe does not stop it there.

**Enchanting table (ADR-070 track E, 2026-12-29).**

- `PrepareItemEnchantEvent` is not fired for an item that cannot be enchanted; Paper fires it cancelled. In a click it comes after the items moved.
- `EnchantItemEvent`: `setItem` and a change of the item's type are ignored. A handler that closes the window, or moves the item or the lapis out of their slots, refuses the enchant and nothing is taken; Paper still takes the levels. Lapis is taken from what the slot holds after the event, a refill included.
- Tables of mods, subclasses of the vanilla one included, are not asked.

**Trades and stations (ADR-071 track I6, 2027-01-01).**

- A trade a plugin replaces with one the payment does not cover is refused; Paper hands out the result for free.
- A recipe kept and edited after the event does nothing, because it is a copy; so is `getRecipe` of a merchant. `setTrade` with an unchanged recipe of the merchant is no replacement; with a changed one it is, and the use is not counted (Paper counts it on the offer).
- Editing the recipe of the event changes the merchant's offer, as on Paper; an edit that leaves it out of stock refuses that purchase, and an edited price the payment does not cover is refused with the ingredients unchanged.
- `PlayerPurchaseEvent` is raised for a mod's merchant too; Paper raises it for a plugin's own merchant only.
- A stonecutter or loom key the window does not offer leaves the player's pick.
- Only vanilla anvil, stonecutter, loom, beacon and merchant menus, and only real players' clicks, are asked.

**Trading (ADR-070 track T, 2026-12-29).**

- `TradeSelectEvent` is asked for the vanilla merchant menu only; a mod's subclass of it is not. It is not fired for a window that is no longer valid, nor again for a selection made from inside it.
- A handler that closes or reopens the window, removes the villager, kills or disconnects the player, refuses the selection: nothing moves and the window is resent.
- `event.getMerchant()` and `MerchantInventory#getMerchant()` answer (ADR-071 W1). The recipes of a villager or trader can be read only while a player trades with it (otherwise there are none); they cannot be written, and the recipes handed out are copies.
- A villager's `getInventory()` is the one it carries, and cannot be opened. A spawn by class of a villager, wandering trader or fish is refused. `isTrading()` and `getTrader()` throw off the server thread.
- Writing a villager's profession or type, or a tropical fish's pattern or colours, is ignored with one warning. Reading them, and a villager's level and experience, throws: an invented value could make a plugin that picks up and restores mobs destroy a trader or hand out another fish.

**Destroying and mining (ADR-067, 2026-12-27).**

- When the caller of `destroyBlock` asked for no drops, a cancel of `BlockDestroyEvent` and `setWillDrop(true)` are ignored (Paper applies both). The event still fires. Such callers, Create's wrench among them, hand out the items themselves and ignore the answer, so either would duplicate them.
- `BlockDestroyEvent` handlers that destroy blocks from inside the event are asked to a depth of 8; deeper destroys happen without an event (one warning).
- A `destroyBlock` inside a tree or fungus growth trial fires no `BlockDestroyEvent`: the trial is taken back and asked as `StructureGrowEvent`.
- Experience no plugin set is rolled again when the block drops, so it can differ from what `getExpToDrop` answered.
- Paper ends an insta-mine silently when `PlayerInteractEvent` denied the item; Eris breaks the block.
- `BlockDamageAbortEvent` is not fired.

**Picking up (ADR-067, 2026-12-27).**

- Outside the pickup events `Item#getItemStack()` is a copy, so an edit without `setItemStack` is ignored (Paper: a live view).
- A plugin that changes the stack while a mod posts the pickup event itself (a magnet) makes that pickup refused; the changed stack is picked up by the game's own touch.
- A mod that stores an item before plugins are asked (Sophisticated Backpacks, Industrial Foregoing's backpack, Occultism's familiar) takes it whatever they would answer, and Ars Nouveau's void jar runs after them and does not look at the answer.
- A player with infinite materials and a full inventory is asked (NeoForge takes the item from the ground even when nothing fits).
- A mod that posts `ItemEntityPickupEvent.Pre` itself (a magnet) is asked whatever the item's pickup delay says.
- A mod that stores items although the inventory is full is asked through `PlayerAttemptPickupItemEvent` only; Supplementaries' quiver takes arrows before `PlayerPickupArrowEvent`; a mod projectile that replaces `playerTouch` or `tryPickup` is not covered.
- A stack a plugin put on an arrow's event item that only partly fits is taken in part and the rest is lost, as on Paper.
- A mod's arrow is shown to plugins as an `Arrow`.

**Console, RCON and command block commands (ADR-067, 2026-12-27).**

- A command block's command that starts with two slashes and is left unchanged does not run, as on NeoForge; Paper strips both and runs it.
- A command a plugin rewrote is run by Eris itself, so another mod's wrapper of that one call does not see it. NeoForge's `CommandEvent` does.
- `RemoteConsoleCommandSender#getAddress` answers null.
- A component with a translation that a plugin sends to RCON is resolved by the game, so its colour codes are lost; Paper keeps them.

**Mod tools that take blocks down (ADR-067, 2026-12-27).**

- Paper has no mods, so there is nothing to compare: these are the places where Eris asks plugins for a mod.
- A sneak click with a wrench that takes a block down fires `BlockBreakEvent` first: Create (`wrench_pickup` blocks and the cart assembler), Applied Energistics 2, Mekanism, Powah, Refined Storage, Ender IO, and the backpack pickup of Sophisticated Backpacks. A cancel leaves the block and every item where they were. Only real players ask; a fake player does not (ADR-016). Mods see no `BreakEvent` they did not see before.
- One `BlockBreakEvent` per take-down, for the clicked block, as by hand. Someone allowed to break one end of a belt also takes the part inside a claim; the same holds for bounding blocks and the controller between crushing wheels.
- `getExpToDrop` edits have no effect. A handler that replaces the block stops the tool. `setDropItems(false)` removes the drops and not the contents: with a Create or Applied Energistics 2 wrench the mod takes what it would take (one part of a cable bus) without the block or part item, and still gives what was inside (cells, inventory items, chains, a copycat's material). With the other tools the block is removed without drops: containers spill, and contents kept in the item are lost, as in a normal break with drops off.
- Copycats, chain conveyors and tracks ask before the wrench hands anything out, once per click. Taking a copycat's material without sneaking fires `BlockBreakEvent` too, although the block stays; with `setDropItems(false)` the copycat is then removed without drops.
- A plugin that pays a whole block's drops itself, for a block of which the tool takes only a part, is paid again on the next click.
- The hooks are optional. A mod version that moved the code gets one warning (`Eris could not hook ...`) when a plugin listens to block breaks, and that tool is then not asked about. The check proves that the mod's class calls Eris, not that the mod still uses that method.
- An allowed take-down fires no `BlockPlaceEvent`, although NeoForge reports the removal as a placement: a cancel would restore blocks whose drops are already out. Neighbours that only change state, and whatever the click only empties, are part of it. Any other change in the same click is asked as before. For tools without a hook a plugin that cancels that event still gets the block back while the items are already given.
- Not asked, so only the plugin's refusal of the click protects, and the click reaches plugins first: Create's bracket removal and belt slicer; Create's bearing disassembly; Applied Energistics 2 crafting unit upgrades and the entropy manipulator; Ender IO conduit bundles (one conduit at a time); other mods' block-level right-click harvests (Occultism, Twilight Forest, Tombstone's flute, Farmer's Delight feasts and ropes); the Just Dire Things lawnmower ability.
- Not asked, and no refusal of the click stops it, because it runs on `RightClickBlock` before plugins are asked: slicing a cake with a Farmer's Delight knife, and Create's manual application recipes.
- A sneak-wrenched steam whistle extender loses a segment with no event and no item. Rotating a block with a wrench fires no plugin event. No plugin can stop it from Create's radial wrench menu (a packet), from another mod's wrench on a Create block, or from the Refined Storage and Applied Energistics 2 wrenches.
- Still open from ADR-040 and unchanged here: Create's drills and saws, the goo harvest of Just Dire Things, and Mekanism and Create writing a block after a refused place or break.

**Spigot layer (2026-12-27).**

- `Player.Spigot#respawn` called while the player is still dying, from `PlayerDeathEvent` for example, runs after the death is finished, not inside the event as on Paper, so no item is lost or doubled. It does nothing while the player is leaving, where Paper would still respawn.
- `PlayerSpawnLocationEvent`: the handler cannot teleport or message the player, who has no connection yet. As on Paper a saved vehicle is loaded into the chosen world at its saved position, and mounting it moves the player there. A chosen world that is not loaded keeps the game's place.
- As on Paper build 133, `World.Spigot`'s `isSilent` argument is ignored and `LightningStrike.Spigot#isSilent` is always `false`.
- `Player.Spigot#getRawAddress` answers `Connection#getRemoteAddress`; Paper answers the socket's raw address. The two differ only if something rewrites the remote address behind a proxy (not checked on Eris).

- Open: Paper rewrites plugins that name the old `org.spigotmc.event.entity.EntityMountEvent` and `EntityDismountEvent` (`Commodore`); Eris's rewriter does not, so such a plugin fails to load those classes. Neither event is fired yet.

**Kept by owner decision: `op` and `whitelist add` before a first join, offline mode.**

- In offline mode, `op` or `whitelist add` for a player who has never joined keeps NeoForge behaviour, which lowercases the name (and asks Mojang for premium names).
- For names with capitals or premium names the entry therefore does not match the joining player, as it would on Paper.
- Workarounds:
- `op`: run it again after the player's first join (manual run on 2026-12-23; no automated test).
- `whitelist add`: let the player join once with the whitelist off, then add them (inferred, not tested).

**Listener registry (ADR-042).**

- Listeners live in Bukkit's `HandlerList` (ADR-042), so `unregisterAll`, `getRegisteredListeners` and hand-made registrations work (`HandlerListDifferentialTest` against Paper).
- Known differences: a `RegisteredListener` a plugin registers by hand for a game event starts that event's platform hook within one second, not at once, and a hook whose last listener was removed through `HandlerList` switches off within one second (nothing is delivered in between).
- As on Paper, `registerEvent` hands an executor every event of the handler list, sibling classes included, so an executor that casts blindly to its class throws.

**World writes, redstone power and experience (ADR-055, 2026-12-25).**

- Biome writes (`World#setBiome`, `Block#setBiome`), `World#refreshChunk`, the block power queries, game rule writes with `WorldGameRuleChangeEvent`, `giveExp` with `applyMending`, the live world folder, and components (hex colours, hover, click) through every `sendMessage` overload.
- Covered by GameTests and binding tests; only the game rule writes have a differential against Paper (`WorldStateDifferentialTest`).
- Known differences: game rules are one set for all dimensions; an integer rule outside its range or text that does not parse is refused; `PlayerItemMendEvent` does not fire; the `ChatType.Bound` overloads send the bare component; nether and end folders are inside the level folder, and `Server#getWorldContainer` is not the parent of a world folder with a nested `level-name` or `--universe`.
- Action bar, titles, Adventure sounds and the component tab list, lost at that time, were fixed by ADR-056 (below).

**Action bar, titles, sounds and tab list texts (ADR-056, 2026-12-25).**

- Adventure's `sendActionBar`, `showTitle`, `sendTitlePart`, `clearTitle`, `playSound`, `stopSound` and the tab list header and footer now reach the client, with the BungeeCord and missing Bukkit forms, all of `World#playSound` and `Bukkit.getServer()` as an audience.
- Unit tests of the binding and the facade, the players and blocks GameTests and `spotlessCheck build` pass; coverage 1009 of 4696.
- No differential against Paper.

**Open items:**
- Argument completion of plugin commands (ADR-041) works, and `AsyncTabCompleteEvent` fires for players. `AsyncPlayerSendSuggestionsEvent`, `AsyncPlayerSendCommandsEvent` and the console's `AsyncTabCompleteEvent` and `TabCompleteEvent` are not fired. Paper's tab-spam kick and length limit are not enforced; a player with 8 requests waiting gets no answer to more.
- On an offline-mode server `op <name>` for a player who never joined takes the UUID of the Mojang account with that name, if there is one, so the player who joins is not the operator. That is the game's behaviour on official NeoForge too; Paper uses the offline UUID. Use `op` after the player joined.
- ProtocolLib on a user's Java 25: no action needed, fixed (see [ProtocolLib](plugins.md)).

**Modded entity types and biomes (ADR-057 track 1, 2026-12-25).**

- A mod's entity type and a mod's or datapack's biome have their own `EntityType` and `Biome` constants with the real key, in `values()`, `valueOf` and `Registry`.
- `EntityTags`, which Paper fills by constant name (`HORSES`, `MINECARTS`), stays as on Paper: a mod's name never puts its entity there (track 2 adds mod horses and carts by their game class, below).
- Horses and carts have their interfaces (track 5, below).
- This is meant to stop WorldGuard throwing on the spawn of a mod's mob and `//setbiome` failing over a mod biome; **not yet proven with real plugins** (track 3).
- Covered by unit and binding tests, one GameTest for the key lists, and the WorldEdit and WorldGuard differentials as regressions with no mod entries.
- Differences from Paper: datapack biomes get constants instead of `CUSTOM`; Gson writes `null` for an added constant; the class and flags of an added entity type are those of track 2, below.

**Facts and kinds of modded entity types (ADR-057 track 2, 2026-12-25).**

- `isAlive()` and `isSpawnable()` of a mod's constant are the game's answers, entity types have translation keys (vanilla ones too), and `getEntityClass()` is `LivingEntity` or `Entity` until a first entity of the type is seen, then that entity's interface.
- A mod's horse or minecart is in `EntityTags.HORSES` or `MINECARTS` from that moment, told by its game class (`EntityBridge#entityKind()`), never by its name; before it, the tags are Paper's.
- No entity is created to find out.
- Covered by GameTests on the platform and tests over a fake bridge; not run with real plugins or mods.

**Boats and vehicles (ADR-062 tracks V0 and V1, 2026-12-26).**

- `Entity#leaveVehicle` works; boats and chest boats, a mod's by its game class, are `Boat` and `ChestBoat`, any other mod vehicle is a `Vehicle`, and a thrown egg is an `Egg`.
- `getInventory()` of chest and hopper carts and of chest boats works outside an item transfer and follows the entity through a dimension change or a reload.
- `MinecartDifferentialTest` compares the members with Paper.
- Differences: a mod's wood answers `OAK`; the four boat speed settings are stored and have no effect (as on Paper) and last as long as the wrapper; `Egg#setItem` and the loot refill members are not supported; once the entity is gone its inventory is empty and refuses writes.
- Riding, lectern and egg events do not fire yet.

**Projectiles, eggs and falling blocks (2026-12-26).**

- `ProjectileLaunchEvent` (vanilla and mod projectiles; a refused bow or crossbow shot keeps the arrows and the durability, a refused trident its durability, a refused cast leaves nobody fishing), `PlayerEggThrowEvent` and, for eggs of real players only, `ThrownEggHatchEvent` (ADR-062 section 5), and `EntityChangeBlockEvent` of falling blocks at take-off and landing (ADR-045 M2), with a `FallingBlock` wrapper.
- Differences from Paper: a refused dispenser shot keeps the item (Paper empties the slot), and a refused bow or crossbow shot gives back what was taken.
- Gaps: a bow that overrides `ProjectileWeaponItem#shoot` gets no refund; a mod item that fires its own projectile and then shrinks its stack still loses it when the launch is refused; `ProjectileHitEvent`, `EntityShootBowEvent`, the potion, firework, arrow pickup and priming events and `EntityDropItemEvent` wait for `bridge-api` contracts.

**Vehicle damage and destroy (ADR-062 track V2, 2026-12-26).**

- `VehicleDamageEvent` (cancel, edited damage, the responsible entity as attacker) and `VehicleDestroyEvent` (a hit, a creative hit, a fall) fire for boats, minecarts and mod vehicles that use the game's `hurt`.
- A refusal keeps the vehicle, its contents and its riders.
- `VehicleEventDifferentialTest` compares them with Paper build 133, WorldGuard 7.0.12 and GriefPrevention 16.18.5 (a fall is covered by GameTests only).
- Difference: a vehicle a handler removes during either event is not damaged or destroyed further.

**Vehicle creation, tick and collisions (ADR-070 track V).**

- `VehicleCreateEvent` replaces `EntitySpawnEvent` for boats, minecarts and mod vehicles, as on Paper. `VehicleUpdateEvent`, `VehicleEntityCollisionEvent` and `VehicleBlockCollisionEvent` fire.
- `VehicleLifeDifferentialTest` compares them with Paper build 133.
- A handler that removes a new entity instead of cancelling refuses it, as on Paper: the placing item is kept. A shot is spent, from a bow or crossbow and from a dispenser (arrows, snowballs, fireworks, fire charges, splash potions), as on Paper; a cancel still keeps it.
- Differences: update and move fire after the entity's tick; a minecart merely blocked by an entity is not asked, so a refusal does not let it pass through; cart against cart is asked once; horses and pigs get no block collision event; a mod's minecart collision handler takes the question out of the direct push.

**Spawners, skulls, banners and signs (ADR-063 Amendment A).**

- `CreatureSpawner`, `Skull`, `Banner` and `Sign` states read and write these vanilla block entities only; `update` keeps mod attachments, `NeoForgeData` and plugin data.
- Spawner delays above 32767 are saved as 32767; the entity snapshot and potential spawn members of `CreatureSpawner` throw; `Skull#setOwner` asks no profile service; inline banner patterns are kept instead of dropped; a sign has no allowed editor and `getTargetSide` answers the front.
- `BlockStateMeta` answers a state for spawner, sign and shield items only.
- Off the server thread, `getState` of a spawner, skull, banner or sign throws as on Paper (a sign state was readable there before). Unlike on Paper, reading a live state (`getState(false)`) of these blocks there throws too.

**Minecarts (ADR-057 track 5, steps 1 and 2).**

- Every cart, a mod's by its game class, is a `Minecart` and a `Vehicle` with all of the interface's members; `spawn(location, Minecart.class)` spawns the plain cart.
- `MinecartDifferentialTest` compares the members on the seven vanilla carts with Paper build 133; mod carts are covered by tests over a fake bridge and the platform GameTests.
- Differences from Paper: the TNT cart is an `ExplosiveMinecart`, so protection plugins recognise it, but its fuse members, `ignite` and `explode` throw; a plain cart is not a `RideableMinecart`, and the furnace, spawner and command block carts are not their exact subtypes; `getDisplayBlock()` names the modern material, not the legacy one; `setDisplayBlock(MaterialData)` ignores the data byte, and a `LEGACY_` material whose modern name differs (`LEGACY_MOB_SPAWNER`) shows air where Paper converts it; a non-finite velocity factor is ignored; on rails the speed stops at the cart's own cap (1.2 by default); the Y velocity is held within the level height.
- Not tried with a real cart plugin or cart mod.
- Horses are below.

**Horses, platform (ADR-057 track 5 step 3, 2026-12-25).**

- `EntityBridge#horse()` answers for every `AbstractHorse`, mod ones included, with the maximum domestication and an inventory in Paper's layout (saddle, armour, chest) that asks the live horse on every operation.
- The open horse screen is that same view in events and `OpenView`; before, it was the bare container, one slot off from the chest on.
- `instanceof AbstractHorse` and `getHolder()` on that inventory are step 4, below.
- Covered by GameTests; not run with real plugins, mods or a client.

**Mob types and the beacon state (ADR-071 W2, with ADR-057 track 5 step 4).**

- Slime, magma cube, turtle, witch, warden, piglin, ender dragon, dragon fireball, sheep, strider, shulker, elder guardian, bat, evoker, illusioner, every `AbstractHorse` (a mod's by its game class, whatever its category) and skeleton horse have their own interfaces, and a beacon's state is a `Beacon`.
- `HorseDifferentialTest` compares, with Paper build 133 and with the CraftBukkit facade off and on, the members of the eight vanilla horses and their inventory, and each other type from a spawn, `World#getEntities` and `EntitySpawnEvent`.
- A read of these types' own members never throws: a protection listener that meets an exception lifts its protection. Where the bridge has a view (slime, sheep, shulker, piglin, dragon, orb, carried inventory, arrows in body) the answer is the game's; for what no contract carries, the answer is neutral. The writes with a view reach the game; the piglin's barter and interest lists are empty and their writes ignored with one warning. Other writes the bridge lacks still throw.
- Neutral answers: slime size 1 and wandering; sheep white and not sheared; shulker no colour, closed, attached down; dragon hovering, no boss bar, parts or battle; orb value 0, count 1, reason unknown; villager with an empty reputation and no restocks today; piglin and villager inventory with no slot (an added item is returned as a leftover); turtle's home its own place; warden calm; witch not drinking; bat not awake; evoker and illusioner no spell; elder guardian no laser; strider no boost, not shivering; zombified piglin no anger; fish school of one, not from a bucket, tropical fish white `KOB`; large and small fireball yield 1 and incendiary; TNT yield 4, fuse 80; beacon tier 0, no effects, not locked; end gateway no exit; trial spawner cooldown 36000, range 14, nothing tracked; breeding members of animals: not in love, no breed item.
- Answered for real: a strider's saddle, whether a piglin or zombified piglin is a baby, a beacon's custom name, a fireball's direction, acceleration and power (the velocity), a fish's bucket item, whether a trial spawner is ominous.
- Still throwing: `PiglinAbstract#getConversionTime` of one that is not converting and the zombified piglin's (as Paper), the dragon's podium, a trial spawner's two configurations, and the members every entity, living entity or mob shares that Eris does not implement.
- Differences: `Piglin#isAbleToHunt` answers what its name says (Paper answers the opposite); a piglin's inventory cannot be opened.
- A spawn by class works for the slime, magma cube, sheep, shulker, piglin and ender dragon, and is refused for the others of these types, which have setters that still throw (ADR-072); `spawnEntity` works for all. `Slime#setWander` has no effect yet.
- Differences from Paper: a horse, donkey, mule, llama, camel or zombie horse is an `AbstractHorse` only, not its own subtype; a vanilla guardian is not a `Guardian` (the elder is); `openInventory` with a horse's inventory opens nothing.
- GriefPrevention clears the inventory of an untamed horse on a right click, as on Paper; that now includes a mod's horse that carries items.

**World init, tags and watchdog for WorldEdit (ADR-059 tracks B and C, 2026-12-25).**

- `WorldInitEvent` fires before each world's load event, `Server#getTags` answers blocks and items, and fully granted plugins see `org.spigotmc.WatchdogThread`.
- Binding, loader and facade unit tests, 236 GameTests (`items`, `runtime`, `worlds`, `parity`) and `spotlessCheck build` pass; coverage 1022 of 4696, 79 events.
- The dedicated-server run of the watchdog (short `max-tick-time`) and a differential against Paper are not done; WorldEdit keeps its database verdict until track D (done, see [WorldEdit](plugins.md)).

**Legacy item data (2026-12-26).**

- `ItemStack#getData`, `setData` and `UnsafeValues#toLegacy` no longer throw for modern materials.
- **Scope decision:** Eris matches legacy and modern materials by name, plus 21 renames where a name alone would pick a wrong or no constant; it carries no conversion table, though Paper's holds hundreds of further entries.
- So `getData` and `toLegacy` answer `LEGACY_AIR` for many old items (coloured wool and other colour variants, logs and planks, golden and wooden tools among them), and **a plugin that rebuilds an item from that answer gets `AIR`**.
- The data byte is always 0.
- `setData` on a game stack of such a type drops the data; on a stack a plugin made itself (`new ItemStack`, Bukkit's own code) a specific data class such as `Wool` is still refused.
- `getDurability` of an empty game stack is 0, not Paper's -1.
- Covered by binding tests; not run with a real legacy plugin.
- `fromLegacy` ignores the data byte, so a variant kept there is lost (`LEGACY_LONG_GRASS` with data 1 or 2 answers `DEAD_BUSH`, where Paper answers `SHORT_GRASS` or `FERN`).

**Items on a real server (2026-12-25).**

- `Enchantment`, `PotionEffectType` and the other registry-backed API classes no longer fail when their first use goes through the registry.
- A spawn a plugin refuses now keeps the item where Paper keeps it (spawn eggs, boats, minecarts, thrown items, rockets, tridents, some dispenses).
- EssentialsX `/createkit` stores items as NBT by default (ADR-061).
- Known difference: a refused trident still loses a point of durability.

**Raiders and plugin chunk tickets (ADR-070 and ADR-066, Amendments A).**

- `Raider#getCelebrationSound` of a mod's raider whose sound has no `Sound` constant answers `ENTITY_PILLAGER_CELEBRATE`; the game still plays the mod's sound.
- A world without players, forced chunks or plugin chunk tickets stops ticking its entities after 300 ticks, as on official NeoForge; Paper's default keeps every world ticking. A world with a plugin ticket keeps ticking, as on Paper.
- A plugin chunk ticket asked of a world that is being unloaded is refused (`false`).

**Dispensers, vaults and blocks broken by blocks (ADR-071 track I5).**

- A refused `BlockDispenseArmorEvent` keeps the piece in the dispenser (Paper then drops it, asking again), and a cancelled vault `BlockDispenseLootEvent` keeps the key (Paper has used it).
- The item of `BlockPreDispenseEvent` is a copy: an edit of its amount does not reach the slot.
- A mod's dispense behaviour that dresses an entity through the game's helper raises `BlockDispenseEvent` and then `BlockDispenseArmorEvent`.
- `BlockBreakBlockEvent` is asked after the mods' drop events, and not at all when a mod cancelled them.

**Changes to a player at a respawn.**

As on Paper, what a plugin does to the inventory or the ender chest in `PlayerRespawnEvent` and `PlayerPostRespawnEvent` stays, and after a death experience, health, food and effects set in `PlayerRespawnEvent` are reset (experience stays with `keepInventory`).

- After a death without `keepInventory`, only what a handler gained reaches the new player: what it removed or moved of the items a mod had left in the dead inventory stays with the mod, and an edit of such an item (a rename, a repair) is not made. If the handler puts such an item elsewhere, for example into the ender chest, it exists twice: once there and once where the mod carries it over (measured with a simulated mod; no mod of the test pack is known to leave items there).
- With `keepInventory` and on the End return the handlers' edits are copied with the inventory, before the mods restore theirs.
- The held slot is kept through a death, as on Paper, only while a plugin handles `PlayerRespawnEvent` (or the event of a lost respawn point); otherwise it is the game's.
- A stack a handler put in a slot where a mod restored one of its own goes to another slot, or drops.
- An item a handler puts on the cursor goes to the inventory.
- `PlayerList#respawn` called for the same player inside a respawn handler loses the gift and lists the player twice; `Player#respawn` does nothing there.
- Attribute modifiers added by a handler after a death are lost, as attribute base values are not.

**Hands, stands, frames, pots, lecterns and books (ADR-071 track I1).**

- A handler that changes the hands, the slot, the stand, the frame, the pot or the lectern it is being asked about, or that kills the player, counts as a refusal (Paper goes on in part).
- A refused block pick resends the held slot (Paper sends nothing), and an impossible slot is left to the game.
- Machine players of mods raise none of these events; a mod's own lectern menu without a lectern block entity raises no page event, and an armour stand of a mod with its own entity type raises no manipulate event.
- A save or signature that a handler edited replaces the stack in the slot (Paper rewrites it in place).
- Lootr's item frames (`LootrItemFrame`) override `interact`, `hurt` and `dropItem` without calling the game's methods, so they raise no `PlayerItemFrameChangeEvent`.

**Player state events (ADR-071 track B5).**

- When the last sleeper gets up, Eris announces "0 of N sleeping" as the game and NeoForge do; Paper stays silent.
- For a target of several parts, such as the ender dragon, `PrePlayerAttackEntityEvent` names the parent; Paper names the part that was hit.
- A refused respawn point still plays the anchor's sound and is still counted by `/spawnpoint`.
- A mod that cancels an attack, or handles the left click itself, keeps `PrePlayerAttackEntityEvent` from firing.
- `PlayerAttackEntityCooldownResetEvent` is raised for the direct target of a melee hit only, not for sweep victims or projectiles. The client's swing resets the cooldown all the same, as on Paper.
- A mod's bed that has its own use code instead of `BedBlock`'s raises no `PlayerBedFailEnterEvent`, and an exploding bed raises no `PlayerBedEnterEvent`.

**Wear and totems (ADR-071 track I2).**

- Items of mods that take damage through their own `IItemExtension#damageItem` or their own code raise no `PlayerItemDamageEvent` for what they absorb.
- A trident or ender pearl that a handler breaks, empties or moves at the throw is not thrown.
- `PlayerItemBreakEvent#getBrokenItem` is a copy: changing it has no effect.
- A mod that saves an entity from death by its own means (the chorus totem of Artifacts) raises no `EntityResurrectEvent`.
- Details: ADR-071, "Track I2 as implemented".

## Mob data (ADR-071, piece G1)

- What a piglin, pillager, villager, wandering trader or allay carries cannot be opened as a window: the game keeps that container valid for ever, so the window would outlive the mob. Paper opens it and closes it when the mob unloads.
- Whether a slime wanders is not acted on yet: it answers `true` and a write does nothing.

**Experience orbs (ADR-071 piece G3).**

- A negative orb value is taken as 0 and a count below 1 as 1; Paper stores both.
- Two orbs a plugin gave different values do not merge.
- A value above 32767 is kept over a save only where a plugin wrote it; the game's own `Value` is then 32767, which is what a server without Eris pays. An orb of a Paper world with such a value loses it, as on NeoForge.
- The Clumps mod (not in the test pack, in ATM10) merges orbs into a map of its own and pays from it: a write to an orb it has already merged is ignored.

## Shot events (ADR-071, track I3)

- A trident kept with `setShouldConsume(false)` cannot be picked up and does not come back by Loyalty; on Paper the player can end with two.
- A handler that moves the thrown stack refuses the launch (Paper throws anyway).
- A cooldown a handler sets during an accepted pearl throw stays (Paper writes the pearl's own over it).
- A refused throw is still heard, and a trident's `PlayerItemDamageEvent` comes before the launch event.
- `PlayerReadyArrowEvent` is asked only by the game's arrow lookup; a mod weapon with its own search asks nobody.
- `CrossbowMeta`: a projectile with a count above 99 is stored with 99, the most the game's stack codec holds (Eris keeps the meta in that form; Paper keeps the stack until the item is written). Paper keeps the stack object given to `addChargedProjectile`, so changing it afterwards changes the meta; Eris takes a copy.

**Entities and blocks turned into items (ADR-071 track I4).**

- A refused `EntityDropItemEvent` loses the item as on Paper, but the code that dropped it still gets the item entity (Paper gets null), so a mod never receives a null it does not expect.
- A handler of a bucket, harvest, shear, name or placement event that changes the hand's stack or the block refuses the action; a bucket edited to nothing does too.

## Server settings and switches (ADR-072, piece C2)

- The data pack managers only read. `Datapack#setEnabled`, `refreshPacks`, `computeDisplayName`, sources, pack formats, required features and `isEnabledByFeature` throw: the bridge carries none of them. Hidden packs (a mod's packs inside the mod data pack) are not listed, and the repository is not read again by a call, so a pack added while the server runs appears after `/datapack list` or `/reload`. Paper's `CraftDataPackManager#getDataPacks` reads it on every call.
- `DataPackManager#getDataPack` of an unknown key answers null (Paper throws).
- The title of the game's own data pack stays a translation: `DataPack#getTitle` answers its key, Paper the English text.
- Found by this piece, not limited to it: in a plugin command typed at the console, a game or mod command given to `Bukkit#dispatchCommand` runs after that command, not inside the call, so its messages to a `createCommandSender` arrive later. Paper answers inside the call. Commands typed by players are not compared **[to verify]**.
- `setDefaultGameMode` changes the level data of the server's own worlds; a world a plugin created (ADR-068) keeps its mode, where Paper changes every world.
- `getEnabledDataPacks` and `getDisabledDataPacks` answer the server's packs for every world.
- `motd(Component)` keeps the 16 colours and the formats: the game stores a string, so hex colours, hover and click are lost.
- `getViewDistance` and `getSimulationDistance` answer the distance in use, Paper the one of `server.properties`; they differ only when a mod changes it.
- The switches (`setWhitelist`, `setMaxPlayers`, `setMotd` and the others) called off the server thread are applied on the next tick, with one warning. `savePlayers` is waited for, up to 10 seconds, after which the call returns with a warning and the save is made at the next tick; `shutdown` takes effect at once.
- `savePlayers` and `/save-all` from inside a logout skip a player whose quit save is already written.

## Animal events (ADR-071, track E1)

- [ ] A refused `EntityEnterLoveModeEvent` keeps the food (Paper uses it up before it asks). A horse, llama or camel that the food also heals, ages or tames still takes it.
- [ ] `TameableDeathMessageEvent` comes after the pet's `EntityDeathEvent`, where Paper asks before; a death that a mod cancels asks nothing.
- [ ] A handler that removes the bee or breaks the hive refuses the bee's entry; Paper stores it anyway.
- [ ] A handler that removes the animal, empties the hand or swaps the stack refuses the love or the dye.
- [ ] A handler that removes the child of a birth refuses the birth; Paper resets the parents and drops the experience.
- [ ] A dye colour of a mod has no `DyeColor` constant: no dye event. A pet death message a handler sets to null is not sent.
- [ ] Machine players (ADR-040) are asked about neither love nor dye, and are nobody's breeder.
- [ ] A mod animal that overrides `spawnChildFromBreeding`, `mobInteract` or `setInSittingPose` without reaching the game's method is not asked; a mod that calls `finalizeSpawnChildFromBreeding` directly is not asked.
- [ ] A child of a bred animal now says `BREEDING` in `CreatureSpawnEvent` (it said `DEFAULT`).

## Material enum extension (stage 2)

- [ ] ADR-029 (accepted with Amendment A): stage 2 of modded content is mandatory, not opt-in; `Material` changed at build time (Amendment A, 2026-12-25), `MaterialTags` isolated from modded constants, persisted name table, saved items kept when a mod is removed.
  - Brought forward by the owner on 2026-12-25 for WorldEdit; six tracks in Amendment A.
  - Track 1 (saved data) done: saved mod items keep their identity once constants exist, and stacks handed out by the binding, which could not be loaded back from YAML, now can.
  - Track 2 (constants) done on unit and binding tests with a fake bridge: mod items and blocks are `Material` constants, `MaterialTags` keeps Paper's members, `Tag.*` follows the data tags, names are kept in `.eris/material-names.tsv` and saved items survive the removal of their mod.
  - The GameTest server starts with the constants of the test mod's 9 entries; not yet tried with real mods and plugins (track 3).
  - Track 5 (states on demand) done for WorldEdit 7.3.9: a block's states are built when the block is first used and a `##tag` pattern above 50,000 states is refused; unit tests on the pinned jar and `WorldEditDifferentialTest` (7 scenarios, explicit grant).
  - On the 76-mod pack, console-driven, Mekanism, Sophisticated Storage and Farmer's Delight containers kept their contents through the edit commands and `//undo` (ADR-059, "Mod blocks with states on demand").
  - WorldEdit is granted by default; tracks 3, 4 and 6 open (no real client, and not the full track 6 run).

## Kick from an event handler (ADR-009 amendment I, 2027-01-01)

Paper removes a kicked player inside `Player#kick`. Eris, when the kick comes from an event handler, removes and saves the player after the action that raised the event:

- Until then `isOnline()` answers true, and `PlayerQuitEvent` is called after the handler returns, not inside `kick`.
- What the handler did not cancel still happens (a block is placed, an item picked up) and is in the saved data.
- A lethal hit with a kick in its damage handler goes on: the player dies, the items drop and the save is of the dead player. Paper's `die` returns for a removed player, so there the player keeps them. What Paper does for a kick from `PlayerDeathEvent`, raised after that check, is not compared **[to verify]**.
- `PlayerKickEvent` and its cancel behave as on Paper, and packets not yet dispatched are dropped (`shouldHandleMessage`). Chat or a command already queued on the server may still run [to verify]. A kick outside an event handler (a command, a scheduled task) is not affected.

## Player actions (ADR-072, piece B1)

- `Player#isConnected` answers what `isOnline` does: no bridge member tells a closed connection from a player still listed, so it is still true in `PlayerQuitEvent`.
- `Player#lookAt(Entity, ...)` sends the client the point where the entity is, not the entity itself.
- `Player#breakBlock` for the block whose `BlockBreakEvent` is running answers false and does nothing (Paper asks again). For another block it works as on Paper.
- `breakBlock` from inside a break handler goes 64 breaks deep; further ones answer false and break nothing, since no plugin could be asked about them. Paper has no such limit.
- `saveData`, `dropItem`, `breakBlock` and `sleep` do nothing once the quit save is written (a dismount handler of the quit, for one): Paper does them and can lose the mount or double the held stack.
- `Player#dropItem` does nothing and answers false for a dead player. A mod that cancels `ItemTossEvent` has taken the stack, as with the drop key.
- `sleep(location, true)` clears the game's reasons before the mods are asked; a mod's own refusal stands. A mod's bed counts as a bed.
- `setExperienceLevelAndProgress` and `calculateTotalExperiencePoints` use the curve of the game; a mod that changes the points per level is followed for the progress, not for the total.
- `setSpectatorTarget` with an entity that is gone does nothing.
- `Player#getPreviousGameMode` answers the game's field, which NeoForge (as vanilla) does not set when the mode changes: after a change it keeps what the player file held, often null. Paper sets it to the mode before the change.

**Reads of entities (ADR-071).**

- A listener that meets an exception does not cancel, so reads that are safe to answer do not throw. A value that could make a plugin destroy, hand out or unprotect something is never invented: those members throw until the bridge carries them.
- Answered truly: an armour stand's equipment, a hanging entity's attached face, a rocket's spawner (its owner), a player's scoreboard name and maximum fire ticks, `getArrowsStuck`, a rocket's ticks flown and life (its age), whether a player may pick a dropped item up (its delay is not 32767).
- Neutral, every entity: maximum fire ticks 1, no fixed pose, freeze ticking not locked, persistent, visible by default, no visual fire. Living entities: no collision exemptions, shield delay 5, collidable, friction not set. Mobs: aware.
- Neutral, by type: armour stand poses and rotations zero, no arms, base plate on, may move and tick; item frame not rotated; arrow knockback 0, no piercing, not critical, not shot from a crossbow, lifetime 0, no stored weapon, the arrow or trident hit sound; spectral arrow glow 200; trident has dealt no damage; falling block does not cancel its drop; dropped item may be picked up by mobs, health 5; creeper not ignited, fuse 0 of 30, radius 3; enderman not screaming or stared at; wither uncharged, no boss bar, no invulnerability, cannot use portals, no head target; snow golem with its pumpkin; pig no boost, carrot on a stick; rocket not attached, not at an angle, not detonated, ticks to detonate and maximum life 0; ender crystal no beam target, shows its bottom; area effect cloud particle `ENTITY_EFFECT`; fish hook unhooked, applies lure, bite chance 0.5, wait 100 to 600, lure 20 to 80 at 0 to 360 degrees, no time until a bite, sky and rain influence on; hopper cart enabled, no pickup cooldown; TNT cart not primed (fuse -1).
- Throwing until there is a contract, because of what a plugin does with the answer: an arrow's or trident's item, pickup status, damage, attached block and whether it is in a block; a trident's loyalty and glint; an item's owner, thrower and unlimited lifetime; whether an armour stand is visible, small, a marker, or has disabled or locked slots; whether an item frame is visible or fixed, and its drop chance; a painting's art; a creeper's charge and igniter (inside a `CreeperIgniteEvent` handler Paper answers the player with the flint and steel, and "nobody" would mislead a protection); a villager's profession, type, level and experience; a tropical fish's pattern and colours; what an enderman carries; a falling block's content before an event told it, and its damage to entities; a rocket's item and meta; the loot refill reads of container carts and chest boats.
- A charged creeper cannot be made (`Creeper#setPowered` is ignored with one warning). `Zombie#setVillager` throws, as on Paper.
- Still throwing because an invented answer could mislead a protection (`EntityReadsTest` holds the exact list): of every entity `isInvisible`, the rain, bubble column and powder snow reads, `getPose`, `getSpawnCategory`, `getEntitySpawnReason`, `getPistonMoveReaction`, `getAsString`, `getTrackedBy`, `getTrackedPlayers`, `isTicking`, `hasNoPhysics` and the swim sounds; of living entities the item in use, the movement inputs, the timers of arrows and stingers, the sounds, `getMemory`, `canUseEquipmentSlot`, `getCategory`, `getBodyYaw`, `getHurtDirection`; of mobs `getPathfinder`, `isAggressive`, `isLeftHanded`, `isInDaylight`, the head limits and the experience reward; and the dragon's podium.
- There is no `Zombie` type, so a plugin that casts a zombie to it fails (EssentialsX `/spawnmob zombie`).

## Movement states of mobs (ADR-071, track E2)

- A refused ignition by hand neither wears the flint and steel nor uses up the fire charge; Paper does both. A lit creeper loaded from disk raises no `CreeperIgniteEvent`.
- `EntityToggleGlideEvent` is not raised for a client that tried to start gliding and could not while not gliding (Paper raises it with `false`).
- `EntityPoseChangeEvent`, `EntityToggleSwimEvent`, `EntityToggleGlideEvent`, `HorseJumpEvent`, `CreeperIgniteEvent`, `PigZombieAngerEvent` and the enderman events are raised only for entities already in the world and never inside a chunk promotion.
- `EndermanAttackPlayerEvent` is not raised for a player a mod or the enderman mask already excluded (a carved pumpkin: Paper raises it, cancelled), nor for machine players.
- A mod that writes the gliding flag again after the game cleared it, every tick, makes the event repeat every tick while a plugin listens.
- `Entity#getPose` is not implemented; the pose is read from the event.
- A mod mob that lights its own fuse from its own `mobInteract` (Creeper Overhaul's creepers) does not light after a refusal, but its item is still worn or used up.
- Supplementaries' cannon writes the pose of its rider again at the end of the player's pose update: a player riding it raises two `EntityPoseChangeEvent`s a tick while a plugin listens.
- `PigZombieAngerEvent#setNewAnger` with a negative number gives 0.
- A creeper, zombified piglin, enderman or horse of a mod raises these events only when Eris gives it the matching Bukkit type.
- Details: ADR-071, "Track E2 as implemented".
