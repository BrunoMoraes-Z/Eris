# ADR-069: Offline statistics, recipe listing, command list, server ping and game events

- Status: Accepted as a design by `eris-architect`; track 0, track 3 (see "Track 3 as implemented") and track 4 (see "Track 4 as implemented", 2026-12-31) are built and section 3 is implemented; of the rest the recipe types of section 2 exist in `bridge-api` (ADR-070 track C), the hooks and payloads of sections 3, 5 and 6 and `BlockBridge#gameEvents()` exist too (ADR-071 track C). Nothing fires or serves sections 5 and 6 yet, and the method of section 1 is not in `bridge-api`
- Date: 2026-12-28
- Relates to: ADR-009 (threads, Amendment G below), ADR-014 (command nodes), ADR-016 (fake players), ADR-022 (workstation menus), ADR-029 (mod materials), ADR-031 (final cancel), ADR-036 (Paper identity), ADR-041 (completion), ADR-067 (server commands)
- Evidence: **[read]** in the decompiled Paper 1.21.1 build 133 and its API jar, the NeoForge 21.1.268 sources, the decompiled plugin jars of `test-plugins/service-plugins.properties`, or this repository. **[run]** seen on a server. **[scan]** the class files of the 76-mod test pack, nested jars included. **[to verify]** for the implementer

## Context

EssentialsX 2.21.0 uses offline statistics, a recipe listing and six events that Eris does not offer. An engineer proposed `offlineStatistic(UUID, statTypeKey, valueKey)`, `recipes()`/`recipesFor(ItemSnapshot)` and the hooks `commandTree`, `ping`, `advancementDone`, `recipeClick` and `receiveGameEvent`. WorldEdit's argument completion was reported as missing because Eris does not say it is Paper.

Three findings change the picture.

**1. WorldEdit completes its arguments on Eris today, without a Paper identity [run].** WorldEdit answers from `AsyncTabCompleteEvent` only on Paper, but its commands also implement `Command#tabComplete` (`DynamicPluginCommand`), which Eris calls since ADR-041. The measurement of 2026-12-28 used a player who was not an operator:

- `op ErisBot` ran before the bot joined. On an offline-mode server the game still asks Mojang for the name first (`GameProfileCache#lookupGameProfile`), found a real account called ErisBot, and made that UUID the operator. Paper does not ask when the server is offline **[read]**.
- With the bot's own UUID in `ops.json` and identity still off, `//set sto`, `//set 50%sto`, `//replace stone dir` and `//walls oak_log[` give the start, length and texts Paper gave.

**2. Workstation windows opened by a plugin lose items on Eris [read, not run].** `McMenus#workstation` builds the menus with `ContainerLevelAccess.NULL`, whose `execute` does nothing. `CraftingMenu` computes its result and gives the grid back on close through that access. So EssentialsX `/workbench` shows no result, and what is left in the grid is deleted when it closes. The anvil and the other stations return their inputs the same way.

**3. A working `/recipe` can copy items [read].** It puts the ingredients in a workbench window. There are four ways out:

| Way out | What protects it on Paper | On Eris |
|---|---|---|
| Click in the window | EssentialsX cancels the click | the same |
| Close the window | EssentialsX empties the grid in `InventoryCloseEvent`, which Paper fires **before** `removed()` | fired **after** it, from NeoForge's `PlayerContainerEvent.Close`. Harmless only because of finding 2 |
| Click in the recipe book | `PlayerRecipeBookClickEvent` is cancelled. `ServerPlaceRecipe#clearGrid` moves the grid into the inventory otherwise | EssentialsX registers that listener only when `PaperLib.isPaper()`, which is false. The command turns itself on when the event **class** exists, which is true |
| A mod's own packet | there are no mods | JEI's recipe transfer (`BasicRecipeTransferHandlerServer`, in the test pack) empties the grid into the inventory without a click event. It does ask `Slot#mayPickup` |

`/recipe` fails today because `getRecipesFor` throws. Offering the listing alone would open the hole.

## What Paper does [read]

| Feature | Behaviour |
|---|---|
| `OfflinePlayer#getStatistic` | Online: the live counter. Offline: reads `stats/<uuid>.json` on the calling thread, every time |
| `recipeIterator`, `getRecipesFor` | Every recipe in `byType` order, converted on each step. `getRecipesFor` filters by material and durability |
| `AsyncPlayerSendCommandsEvent` | Fired on a pool with the player's Brigadier tree, then again on the server thread with `hasFiredAsync` true |
| `PlayerCommandSendEvent` | After it, on the server thread, with the root labels. Labels taken out are removed; labels added are ignored |
| `PaperServerListPingEvent` | On the network thread, always marked asynchronous. A cancel closes the connection. The answer is built from the event |
| `PlayerAdvancementDoneEvent` | In `PlayerAdvancements#award`, before the rewards, for every advancement, recipes included. The chat message can be changed or removed |
| Paper's `PlayerRecipeBookClickEvent` | In `handlePlaceRecipe`, after the menu checks; recipe and "make all" can be changed. Bukkit's event of the same name follows only when it has listeners |
| `BlockReceiveGameEvent` | In `VibrationSystem.Listener#handleGameEvent`, after `canReceiveVibration`, already cancelled when that said no |

## Decisions

| Feature | Decision | Value | Risk for mods |
|---|---|---|---|
| Offline statistics | **Changed:** on `OfflinePlayerDirectory`, any thread, read only | `/playtime` of an offline player, `/balancetop` | none, only reads a file |
| Recipe listing | **Changed:** one list, no `recipesFor`; blocked by track 0 | `/recipe`, `/condense` | item copies, see section 2 |
| Command list | **Changed:** labels only, one hook for both events | EssentialsX hides commands a player may not use; WorldEdit | low |
| Full command tree (LuckPerms) | **Deferred** | only hints drawn by the client; `/lp` completion already matches Paper | high: argument types of two Brigadier copies |
| Server ping | **Approved** with a thread of its own | vanished players stay out of the count and the list; every MOTD plugin | low |
| Game event at a block | **Approved**, last | sculk sensors do not betray vanished players | a busy path |
| Recipe book click | **Deferred**, replaced by a guard | none on Eris: EssentialsX does not register it | low |
| Advancement done | **Deferred** | none: nothing in the EssentialsX jar creates its listener | medium |
| WorldEdit identity | **Stays off**, nothing to build | | |

Every hook does nothing until a plugin listens: the Mixin's first instruction reads one static field. None has a `[plugins.veto]` key.

### 1. Offline statistics

```java
// OfflinePlayerDirectory
/** A statistic of any player, 0 when the player, the type or the value is unknown. */
@AnyThread
int statistic(UUID uuid, String statTypeKey, String valueKey);
```

- **On the directory, not on `OfflinePlayerBridge`,** because a lookup there is main thread only, and `/balancetop` reads one player after another from an async task. A trip to the server thread per player (ADR-009 Amendment D) would cost up to a tick each.
- Online: the live counter. Off the server thread the player comes from the bridge's own list, not from the maps of `PlayerList`, and `StatType#contains` is asked before `get`, because `get` creates the entry in a plain map. No entry means 0. `PlayerBridge#statistic` has this race today and gets the same fix. Offline: the file, read on the calling thread.
- **Do not build a `ServerStatsCounter`.** Its constructor fills the maps of `StatType` with a plain `computeIfAbsent`, a race with the server thread, and logs a warning for every statistic of a removed mod. Parse the JSON, run the game's data fixer when `DataVersion` is older, and look up the two keys.
- Never add an entry to `PlayerList#stats`: the player would get it at the next login.
- The game does not write the file atomically. A file that does not parse is read once more, then counts as 0.
- Writing for an offline player stays unsupported. No target plugin does it, and it can collide with a login.

### 2. Recipe listing

```java
// GameBridge
@AnyThread RecipeDirectory recipes();

public interface RecipeDirectory {
    /** Every recipe Bukkit can show, in the game's order. Same list until the recipes change. */
    @MainThread List<RecipeInfo> all();
}

public sealed interface RecipeInfo {
    String key();
    String group();
    ItemSnapshot result();

    record Shaped(String key, String group, String category, ItemSnapshot result,
            int width, int height, List<Ingredient> ingredients) implements RecipeInfo {}
    record Shapeless(String key, String group, String category, ItemSnapshot result,
            List<Ingredient> ingredients) implements RecipeInfo {}
    record Cooking(String key, String group, String category, ItemSnapshot result,
            CookingKind kind, Ingredient input, float experience, int ticks) implements RecipeInfo {}
    record Stonecutting(String key, String group, ItemSnapshot result, Ingredient input)
            implements RecipeInfo {}
    record Smithing(String key, ItemSnapshot result, Ingredient template, Ingredient base,
            Ingredient addition, boolean trim) implements RecipeInfo {}
    /** A crafting recipe whose code decides; the result may be empty. Bukkit: ComplexRecipe. */
    record Special(String key, String group, String category, ItemSnapshot result)
            implements RecipeInfo {}

    /** No choices: an empty place. Exact: the components count, not only the item. */
    record Ingredient(List<ItemSnapshot> choices, boolean exact) {}
}
```

- **No `recipesFor`.** Paper filters the whole list by material and durability; the binding does the same over `all()`, and serves `getRecipe(key)` from a map over it.
- **A typed record only for the game's own classes**, compared with `getClass()`, never `instanceof`. A mod's subclass may copy the contents of a backpack or damage a tool. `/condense` pays the result out without running the recipe, so such a recipe must not look like a plain one. A mod's crafting recipe becomes `Special`; `/condense` skips those.
- **Recipes of other mod types** (machines) are left out: Bukkit has no type for them.
- **Ingredients.** `Ingredient#isSimple` gives materials, as on Paper. Any other ingredient (a component or a mod's own test) is `exact`, with full snapshots. Flattened to a material, `/condense` would take plain items for it. One that lists no items makes the recipe `Special`.
- **Mod code runs during the conversion.** Each recipe is converted on its own; one that throws is left out, with one log line per load of the recipes.
- **Cache.** The list is built on first use and kept until `getOrderedRecipes()` answers another collection, or a data pack reload **[to verify: that a mod which replaces recipes in place changes the collection]**. `/condense` walks all recipes once per kind of item, so building per call is not acceptable on a large pack.
- `addRecipe`, `removeRecipe`, `clearRecipes` and `Iterator#remove` stay unsupported (M6).

**Before the listing is switched on** (track 0, no contract change except one line of Javadoc). Both steps land in one commit: the first alone turns the loss of today into a copy for every plugin that shows items in a workbench.

1. Workstation menus get an access whose `execute` runs at the player's level and position while `evaluate` stays empty. The nine menus read for this ADR work through `execute`, and `stillValid` answers true when `evaluate` is empty, so no Mixin is needed.
2. `InventoryClose` fires at the head of `ServerPlayer#doCloseContainer`, before `removed()`, as on Paper. NeoForge's event still reaches mods where it does today. A handler that closes or opens a window from inside the event must not make it fire twice for the same menu.

**Guard for the grid.** The platform notes the open menu when a plugin writes an item into its crafting grid through the API. While the note stands, items leave the grid only through the plugin API or through a click that plugins were asked about:

- `handlePlaceRecipe` does nothing for that menu and sends it again. `ServerPlaceRecipe#clearGrid` never asks `mayPickup`, so it needs its own check.
- The noted grid slots answer false to `mayPickup` outside such a click. This stops JEI and every mod that asks. The answer is changed at `Slot#mayPickup`, which mods override, so the implementer checks that the grid's plain `Slot` is the one reached **[to verify]**.
- A mod that takes items without asking needs a site in `platform.compat` before the listing is enabled with it. JEI is the only recipe viewer or grid tool in the test pack; other packs have more.

The note ends with the menu. The checks are active only after such a write.

This is stricter than Paper, where a click in the recipe book copies the items unless the plugin cancels it. Turning Paper identity on for EssentialsX was the other way. It is carried only by an exact jar hash (ADR-036), so any other version would keep the hole, and it would move teleports to other code paths.

### 3. Command list

```java
// PlayerHooks. Main thread.
@AnyThread default HookPoint<PlayerCommandList> commandList() { return HookPoint.none(); }

/** The root commands a player's client is about to be told. */
public final class PlayerCommandList {
    public PlayerBridge player();
    /** Unmodifiable, in the order of the tree, mods' and namespaced labels included. */
    public List<String> labels();
    /** Hides a label; one that is not in the list is ignored. */
    public void hide(String label);
    public Set<String> hidden();
}
```

- **Site:** `Commands#sendCommands`, after the tree of this player is built and before the packet. Hidden labels leave that copy through Brigadier's public `getChildren()`, never the dispatcher: hiding is not a permission, and the command still runs when typed.
- **The send is put off while a plugin listens.** The game sends the tree in `placeNewPlayer` before the player is in the player list, where plugins cannot look him up yet. The platform cancels that send and queues it with `tell`, once per player, as `CommandTreeResender` does. Paper sends from a later task too. The player is looked up again when the task runs. Fake players are skipped (ADR-016).
- A call from another thread is queued the same way.
- **The binding fires both events, once, on the server thread.** First `AsyncPlayerSendCommandsEvent` with a root made by the plugin layer's Brigadier, one plain literal per label, and `hasFiredAsync` false. Then `PlayerCommandSendEvent` with the labels of the start, as Paper. A label missing from either is hidden. EssentialsX listens to the first because its class exists, WorldEdit to the second.
- EssentialsX and commodore (its public source, not the copy LuckPerms downloads) both act on `isAsynchronous() || !hasFiredAsync()`, so one synchronous call is enough. It needs no other thread and keeps the `requires` of mods on the server thread.
- **Nodes a plugin adds or replaces are ignored**, without an error. A replaced label keeps the game's node. This is what LuckPerms does with `/lp`.

**Full tree, later.** It needs a neutral node (name, literal or argument, parser key and properties, "ask the server", children, redirect) and a table for every argument type. It starts when a plugin loses more than hints.

### 4. Server ping

```java
// ServerInfoBridge. Fires on a platform thread, not the server thread.
@AnyThread default HookPoint<ServerPing> ping() { return HookPoint.none(); }

public final class ServerPing {
    public enum Member { MOTD, ONLINE, MAX, HIDE_PLAYERS, SAMPLE, VERSION_NAME, PROTOCOL, ICON }
    public record Listed(UUID uuid, String name) {}
    /** The game's own answer: the start values. */
    public record Answer(String motdJson, int online, int max, boolean hidePlayers,
            List<Listed> sample, String versionName, int protocol, byte[] iconPng) {}

    public InetSocketAddress address();  // null for a connection without one
    public String hostname();            // of the handshake, empty when unknown
    public int port();                   // of the handshake, 0 when unknown
    public int clientProtocol();
    // Read and write: every component of Answer (iconPng null for none) and boolean cancelled
    public boolean edited(Member member); // differs from the start value
    public boolean edited();              // any member; a cancel is no edit
}
```

- **Where.** On `ServerInfoBridge` itself, not in `ServerHooks` (ADR-070), whose hooks all fire on the server thread.
- **Changed when the contract landed (2026-12-31):** the port was added, because Paper gives plugins the typed host only through `StatusClient#getVirtualHost`, an address with a port, while the event's `getHostname()` is empty **[read, API jar]**. `edited(Member)` was added, because one flag cannot say what to change.
- **Thread.** The API marks the event asynchronous, so Eris may not fire it on the server thread, and a slow listener must not hold the network thread. ADR-009 Amendment G adds this hook to the closed set, with a small pool under the rules of Amendment F.
- **Overflow closes the connection unanswered**, as a cancel does. Sending the game's answer would let a flood get past a plugin that hides players.
- **Site:** the `send` of `ServerStatusPacketListenerImpl#handleStatusRequest`, with the status that listener holds. The host and protocol come from the handshake and are noted only while a plugin listens.
- **Nothing edited:** the original packet goes out, the cached text included, so what a mod put there arrives.
- **Edited:** change only the edited members in the cached JSON and send that text. Building a new `ServerStatus` would drop `isModded` and any field a mod adds. A status without cached text is encoded first; that is the normal case, because the handshake listener passes none **[read, 21.1.268]**. Showing players that the answer left out writes both counts and the sample; a version that was missing is written whole.
- The version name starts as the game's, not Paper's "Paper 1.21.1".
- **Binding.** It fires `PaperServerListPingEvent`. `iterator()` walks a copy of the online players taken when the event is made; removing one lowers the count, unless a plugin set the count itself, and takes that player out of the sample too, as on Paper. `CachedServerIcon` does not exist in the binding yet and comes with this track.
- **Hidden players.** The event answers -1 for both counts while players are hidden **[read, API jar]**. The binding copies `shouldHidePlayers()` first and never writes that -1 back.
- **MOTD.** The binding compares components and writes `motdJson` only when a plugin changed it; a round trip through JSON can change the text.
- **Stale count.** The game's answer is refreshed every few seconds, the list of online players is live. Removing a player who just joined must not take the count below 0.
- **Order.** The pong waits for a status still on the pool (Amendment G, item 5).
- **Gap:** the ping of clients older than 1.7 (`LegacyQueryHandler`) does not ask plugins.

### 5. Game event at a block

```java
// BlockHooks. Main thread.
@AnyThread default HookPoint<BlockGameEvent> receiveGameEvent() { return HookPoint.none(); }
// BlockBridge
@AnyThread List<GameEventInfo> gameEvents();

/** Bukkit: BlockReceiveGameEvent. Cancelled: the listener does not hear it. */
public final class BlockGameEvent {
    public String eventKey();
    public BlockRef block();                 // where the listener is; a warden's position too
    public Optional<EntityBridge> source();
    public boolean cancelled();
    public void cancelled(boolean cancelled);
}
public record GameEventInfo(String key, int range, int vibrationLevel) {}
```

- **Site:** `@ModifyExpressionValue` on `canReceiveVibration` in `handleGameEvent`. It is reached only by a listener that is free and accepts this event.
- **Asked only when the game says yes.** Paper also fires when it said no and lets a plugin turn that round. Eris does not: the refusal may be a mod's, and it stays (ADR-031).
- **The registry comes first.** `org.bukkit.GameEvent` fills its constants from a registry the binding does not serve, so today the class fails when it is first used **[read; to verify]**. `gameEvents()` lists the frozen registry, mod events included, and is read on any thread.
- EssentialsX always registers this listener, so the site is active on every server that has it. It belongs in the allocation tests, and the payload is built only after the check.
- Deeper and Darker injects at the head of `handleGameEvent` **[scan]** and is not affected.

### 6. Deferred, with the shape to use

- **Recipe book click.** `PlayerHooks#recipeClick()`: player, recipe key and "make all" (both writable), cancel. Same site as the guard of section 2. It is added when a plugin that registers it on Eris needs it.
- **Advancement done.** NeoForge's `AdvancementEarnEvent` cannot carry it: it fires after the chat line, and only for advancements with a display. The site is `PlayerAdvancements#award`, before `rewards().grant`, plus the message inside the display lambda. Rewards can award another advancement in between, so the message must be kept per advancement. It also needs `Advancement` objects (criteria, display, parent, children). EssentialsX passes the event on only to its Discord add-on.

### 7. How Eris answers WorldEdit

Eris keeps telling WorldEdit that it is not Paper. Completion works without it (finding 1), and the database entry stays as it is. The cost is the "works better if you use Paper" block that WorldEdit logs at start.

The text in `docs/compatibility/plugins.md` was wrong and is corrected with this ADR. The lookup of `op <name>` on an offline-mode server is the game's own behaviour and stays; it is listed as a known difference. A test must make its bot an operator **after** it joined.

## Track 4 as implemented

- **Sites.** `ServerHandshakePacketListenerImplMixin` notes host, port and protocol on the new status listener. `ServerStatusPacketListenerImplMixin` wraps the `send` of `handleStatusRequest` and the whole of `handlePingRequest`. All of it is off (one static read) until a plugin listens. The pool and the edit are in `ErisPingHooks`.
- **Threads.** The payload is built on the event loop of the connection and fired on the pool; the outcome goes back to that event loop, which alone holds the pending mark and the held ping. No lock.
- **Unedited** answers are the game's own packet object. An edited one is the game's JSON with the edited members replaced; fields a mod added, inside `players` and `version` too, stay.
- **Events.** One `PaperServerListPingEvent`; `ServerListPingEvent` listeners hear it through the shared handler list. `Server#getServerIcon` and `loadServerIcon` came with it; the icon file is read at the first call, not at boot.
- **Differences from Paper.** The count starts from the game's status, up to 5 s old (Paper counts live); iterator removals do not take it below 0. The version name is the game's (`1.21.1`). The legacy (pre-1.7) ping asks no plugin. A `CachedServerIcon` of a plugin's own class is ignored (Paper throws). The host and port of a handshake that arrived while no plugin listened are unknown.
- **At the stop** plugins are disabled before the bridge closes, so a queued request that a pool thread takes up in between finds no subscriber and gets the game's answer (Amendment G, item 3). One still queued when the bridge closes, both threads being busy, is closed unanswered.

## Mods of the test pack [scan]

- No Mixin names `ServerStatusPacketListenerImpl`, `PlayerAdvancements` or `handlePlaceRecipe`.
- FTB Ranks has a Mixin on `Commands`, at the end of the constructor. Cupboard has one that names the class.
- JEI is the only recipe viewer or grid tool; its transfer is covered in section 2.
- Ars Nouveau and Twilight Forest have their own `handlePlacement`; the guard sits before it.

## Tracks

In this order. Each is small and has one platform and one binding half; 1, 2, 4 and 5 can run in parallel.

| Track | Content | Accepted when |
|---|---|---|
| **0** Bug first | Workstation access and the order of `InventoryClose` | First a GameTest that fails today and proves finding 2. Then GameTests with **item counts before and after**: a virtual workbench crafts; the grid comes back on close, disconnect and death; a close handler that empties the grid keeps it empty; a close or open from inside the handler; anvil and grindstone return their inputs |
| **1** Statistics | Section 1 | Read from another thread; old data version; statistic of a missing mod gives no log line; file missing or broken; live value online. `/playtime` and `/balancetop` against Paper |
| **2** Command list | Section 3 | A label hidden for one player only and still runnable; one packet per player at login; a mod's label; nothing changes with no listener. EssentialsX differential with a player who is no operator |
| **3** Recipes and guard | Section 2, **after track 0** | `/recipe` and `/condense` against Paper. **Item counts** around a book click, a shift-click, a drag, close, disconnect and death with the `/recipe` window open, and around JEI's transfer packet. A mod's subclass is `Special`; a component ingredient is exact; a recipe that throws is left out; a reload gives a new list |
| **4** Ping | Section 4 and Amendment G | Unedited bytes equal official NeoForge; `isModded` and an unknown JSON field survive an edit; cancel; overflow; stop with pings waiting; status and ping requests sent in one write get both answers, in order. Vanish differential |
| **5** Game event | Section 5 | A mod event has its key; a refusal stays; idle cost in the allocation test |
| **6** Tests | WorldEdit completion steps in `ClientEventsDifferentialTest`; `op` after the join in the scripts that act as an operator | 0 differences, identity off |

Shared files (`PlatformHooks`, `PaperBinding`, `FiredEvents`, `FakeBridge`, `eris.mixins.json`) are resolved by whoever merges second.

## Consequences

- `bridge-api`: one method on `OfflinePlayerDirectory`, one accessor and the recipe types on `GameBridge`, three hooks, one list on `BlockBridge`. No change to the bootstrap ports or `ReleaseManifest`.
- With no plugins there is nothing new but the static checks.
- A third hook leaves the server thread. The set stays closed.
- The reference hybrids were not read for this ADR. Those that carry CraftBukkit inherit its sites. Eris takes the same decision points and leaves out replacing `sendCommands` and `ServerStatusPacketListenerImpl` as a whole.

## Choice for the owner

Decided by the owner on 2026-12-28: the default is accepted, plugins may hide mod commands from suggestions.

**Hiding mod commands.** With the command list a plugin can also hide a mod's command from the suggestions of a player, as it can hide any other. The command still works when typed. Default: allowed, because the plugin was asked to do it and nothing in the mod changes. The alternative is to show plugins only the labels that no mod owns.

## Track 3 as implemented (recipes and guard)

`Server#getRecipe`, `getRecipesFor`, `recipeIterator` and `CraftingInventory#getRecipe` answer through `RecipeDirectory`; no `bridge-api` change. Checked against the Paper 1.21.1 build 133 jar (`javap`: `CraftServer`, `RecipeIterator`, the `toBukkitRecipe` methods) and the NeoForge 21.1.268 sources.

- **Listing.** As designed. The cache is keyed on the collection `RecipeManager#getOrderedRecipes` answers, which a reload and `replaceRecipes` change; a mod that changes recipes in place without replacing it is not seen. A recipe the API refuses to build is left out, with one log line, and a click on its result is a plain click. `getRecipesFor` builds only the recipes of the asked material. The three ingredients of the smithing recipes are access transformer entries. A mod's subclass of a cooking, stonecutting or smithing recipe is left out, as are recipe types of mods; one of a crafting recipe is `Special`. An ingredient that is not an empty place and lists no item (an empty tag included) makes a crafting recipe `Special` and leaves another recipe out.
- **Guard.** The note is on the grid (`TransientCraftingContainer`), not on the menu: it is set by any non-empty write of the plugin API into a grid slot and ends the moment the grid is empty, however it was emptied, because the player's own menu lives as long as the player. `Slot#mayPickup` answers false for a noted grid outside `AbstractContainerMenu#clicked` of a player, whether or not a plugin listens to clicks. The recipe book click is refused at the `RecipeManager#byKey` of `handlePlaceRecipe`, and the window is sent again. A write through the CraftBukkit NMS handle of the inventory is not noted.
- **Not covered:** `addRecipe` and the other writes, `getCraftingRecipe` and `craftItem` of the server, `Iterator#remove`. A mod that empties a grid without asking `mayPickup` is not stopped; JEI, the only one in the test pack, asks (**[to verify]** on a real client: its transfer was simulated by calls on the slot).

