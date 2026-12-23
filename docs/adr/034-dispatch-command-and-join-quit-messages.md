# ADR-034: `Server#dispatchCommand` for vanilla and mod commands, and the join and quit messages

- Status: **Accepted** (architect decision 2026-12-21; nothing here needs the owner)
- Date: 2026-12-21
- Relates to: ADR-008 (hybrid events), ADR-009 (threading), ADR-014 (permission bridge, A.8 command nodes), ADR-023 (same-name commands), ADR-028/031 (veto), ADR-032 Amendment A (`commands.yml` aliases), ARCHITECTURE 6.2, 8.2
- Evidence tags: **[verified]** read in this repository, in the NeoForge 21.1.268 sources jar of the Gradle cache, or with `javap` on `paper-1.21.1.jar` build 133 (from the paper engineer's report); **[to verify]** at implementation.

## Context

Two gaps found by the paper engineer.

**A. `dispatchCommand`.** `ErisServer#dispatchCommand` calls the plugin-only `SimpleCommandMap` **[verified]** (`ErisServer.java`), so `Bukkit.dispatchCommand(console, "tp a b")`, `give` and every mod command return `false` and do nothing. Paper's `CraftServer#dispatchCommand`: null checks, then `AsyncCatcher.catchOp` (ERROR log plus `IllegalStateException("Asynchronous Command Dispatched Async: <line>!")`), then `commandMap.dispatch`. The map is a `BukkitBrigForwardingMap`: every Brigadier root literal (mods and `minecraft:*` included) is a `VanillaCommandWrapper` with permission `minecraft.command.<name>`, `canBeOverriden() == true`, and `execute` returns `true` after `performPrefixedCommand` (also when the command fails or the permission check printed a refusal). Only a label that is in no map reaches the `Commands.performCommand` fallback, which returns `false`. `VanillaCommandWrapper#getListener` accepts Entity, the command-block kinds, rcon, console, proxied and feedback-forwarding senders and throws `IllegalArgumentException` for anything else.
Side effects today: `ErisServer#restart` dispatches `"stop"` **[verified]** and so does nothing; once dispatch works it really stops the server. ADR-023 section 3 "Bukkit side" is the same gap seen from the other end: `Bukkit.dispatchCommand` reaches a plugin while a typed `/x` reaches the mod that owns `x`.

**B. Join and quit messages.** In NeoForge 21.1.268 `PlayerList.placeNewPlayer` builds and broadcasts `multiplayer.player.joined` (broadcast at source line 220) **before** `players.add` (line 227), so the joiner never sees the line; `firePlayerLoggedIn` is the last statement (line 272) **[verified]**. Paper does `players.add`, fires `PlayerJoinEvent`, reads `joinMessage()`, broadcasts. Eris's `PlayerJoin` carries no message, and `PaperBinding#onJoin` builds a default for the event and drops whatever the plugin set **[verified]** (line 1041). Quit is the same gap: `ServerGamePacketListenerImpl#removePlayerFromWorld` broadcasts `multiplayer.player.left` (line 1213) and only then calls `player.disconnect()` and `PlayerList.remove`, whose first statement fires `PlayerLoggedOutEvent` (line 361) **[verified]**; the `PlayerQuitEvent` message is dropped the same way (`PaperBinding` line 1050). `removePlayerFromWorld` is also what `returnToConfiguration` calls (line 1535), so the quit path covers the config-phase round trip as well. EssentialsX sets both messages.

## Decisions

### A. Command dispatch

1. **One new method and three queries on `CommandBridge`** (`bridge-api`, all `@MainThread`):

   ```java
   /** True if a root command with the first word of commandLine exists (it was run), false if unknown. */
   @MainThread
   boolean dispatch(CommandSenderBridge sender, String commandLine);

   @MainThread
   CommandOwner ownerOf(String label);          // NONE, VANILLA, MOD, PLUGIN

   @MainThread
   java.util.Set<String> rootLabels();          // every root label, overlay and namespaced ones included; unmodifiable copy

   /** A sender that runs as callee and sends feedback to caller (Paper's ProxiedCommandSender). */
   @MainThread
   CommandSenderBridge proxied(CommandSenderBridge caller, CommandSenderBridge callee);
   ```

   `enum CommandOwner { NONE, VANILLA, MOD, PLUGIN }` is new in `bridge-api`. `CommandSenderBridge` gains `default SenderKind kind() { return SenderKind.OTHER; }` with `enum SenderKind { PLAYER, CONSOLE, COMMAND_BLOCK, COMMAND_BLOCK_MINECART, RCON, PROXIED, FEEDBACK_FORWARDING, OTHER }`. `SenderKind` is a fact the platform sets on the senders it creates; it carries no Minecraft type.
2. **Semantics of `dispatch`.** Takes the first space-separated word of `commandLine` as the label (no slash stripping, no lower casing beyond what the dispatcher does; Paper's `SimpleCommandMap#dispatch` behaviour **[to verify by the differential below]**). If the root label is known to the Brigadier dispatcher (the Eris overlay of ADR-023 included, so the owner a typed line would reach is the owner that runs) the platform calls `performPrefixedCommand` with a source built from the sender and returns `true`, whether the command succeeded, failed, or the sender lacked the requirement (Paper prints the refusal and returns `true`). An unknown label returns `false` and runs nothing; the platform does not call the `Commands.performCommand` fallback (Paper's fallback also yields `false`; skipping it avoids an "Unknown command" message that Paper's fallback path does not send to a Bukkit caller **[to verify]**). A command that throws is reported by the game as it is for a typed line; `dispatch` never rethrows it.
3. **Sender and source mapping** (platform, `versions/*/platform`). The platform builds a `CommandSourceStack` from the bridge sender, by `kind()`:

   | kind | source |
   |---|---|
   | PLAYER | the player's own `createCommandSourceStack()` |
   | CONSOLE | `server.createCommandSourceStack()` |
   | COMMAND_BLOCK, COMMAND_BLOCK_MINECART | the stack the platform stored in the sender it handed out when the block or minecart ran (the platform owns these senders; a plugin never builds one) |
   | RCON | the rcon source of the server (platform sender) |
   | PROXIED | the callee's stack, with the caller's feedback (`withCallback`); built only by `proxied(caller, callee)`, whose arguments must themselves map; otherwise `IllegalArgumentException` |
   | FEEDBACK_FORWARDING | the wrapped sender's stack, feedback forwarded as Paper's `FeedbackForwardingSender` does |
   | OTHER | `IllegalArgumentException("Unsupported sender: <name>")`, Paper's behaviour for an unmapped sender |

   The Paper binding maps the Bukkit `CommandSender` to its bridge sender (its wrappers already hold one) and passes it unchanged; it never builds a source itself, so `bridge-api` still names no Minecraft type (ARCHITECTURE 6.2). A Bukkit `ConsoleCommandSender` is `CONSOLE`; plugin-implemented senders are `OTHER`.
4. **Binding algorithm** (`versions/*/paper`, `ErisServer#dispatchCommand`), in Paper's order:
   1. `Objects` null checks (`sender`, `commandLine`);
   2. off the main thread: log ERROR and throw `IllegalStateException("Asynchronous Command Dispatched Async: " + commandLine + "!")`; never queued, because the result is a value (ADR-009 decision 2, class 1, guarded by Paper). The platform repeats the thread check (ADR-009 second line);
   3. `switch (bridge.commands().ownerOf(label))`: **PLUGIN** goes to the existing `SimpleCommandMap` path, so the plugin sees its real Bukkit sender and `label`; **VANILLA** and **MOD** go to `bridge.commands().dispatch(...)`; **NONE** returns `false`. A plugin that shadows a vanilla label (ADR-023) answers PLUGIN, a mod that keeps its label answers MOD: `Bukkit.dispatchCommand` and a typed `/x` now reach the same owner, closing the ADR-023 "Bukkit side" gap. `minecraft:tp` answers VANILLA, `plugin:x` answers PLUGIN.
   4. A `commands.yml` alias (ADR-032 Amendment A) expands to its target line first and runs through steps 3 again, so an alias whose target is a vanilla command reaches `tp`.
5. **Return values** (the contract, as Paper): `true` when the root label exists (including a refused permission and a failed command), `false` for an unknown label, `IllegalArgumentException` for an unmappable sender, `IllegalStateException` off the main thread, `NullPointerException`/`IllegalArgumentException` for nulls as Paper's `Validate`.
6. **Owner query and the Bukkit command views.** `rootLabels()` and `ownerOf` let the binding expose a `Command` wrapper for each non-plugin label in `getCommand`, `getKnownCommands` and `PluginCommand`-less lookups, as Paper's `BukkitBrigForwardingMap` does. The wrapper's `getPermission()` is `minecraft.command.<name>` for VANILLA (Paper's string, read by plugins); `testPermission` on it is answered by the node the platform actually enforces, `command.<label>` (ADR-014 A.8, ADR-023 section 4), through the existing alias between the two namespaces in `McPermissions`; if `McPermissions` has no such alias it is added in track 2 and a denied `command.<label>` must deny `minecraft.command.<label>` and the reverse **[to verify]**. A MOD wrapper reports `minecraft.command.<label>` too, as Paper wraps mod roots the same way. Wrappers are read-only views: `register`/`unregister` of one is refused with the same INFO line as ADR-023 section 2.6, never touches the Brigadier tree. `ownerOf` reads the ADR-023 `OriginRegistry`, so an unsealed tree answers MOD for everything (the safe rule).
7. **`ErisServer#restart`.** It no longer calls the plugin-only map. On the main thread it dispatches `"stop"` as console through step 4; off the main thread it queues exactly that call through `MainQueue` with one WARN (ADR-009 class 3: void, no value). Paper's own `restart` is callable from any thread, so queueing keeps that. Track 2 tests that `restart()` from a scheduler async task stops the server once.

### B. Join and quit messages

8. **Contract.** `PlayerJoin` and `PlayerQuit` become final classes in the `PlayerKick` style (same package, main-thread confined) and keep their one-argument constructor and `player()` accessor so existing callers compile:

   ```java
   public final class PlayerJoin {
       public PlayerJoin(PlayerBridge player)                         // default message: none (null)
       public PlayerJoin(PlayerBridge player, String defaultMessageJson)
       public PlayerBridge player();
       /** The line broadcast to everyone, joiner included, as a JSON component; null means no message. */
       public String joinMessageJson();
       public void joinMessageJson(String componentJson);             // null allowed
   }
   public final class PlayerQuit { /* same shape: quitMessageJson() / quitMessageJson(String) */ }
   ```

   Null is the only "no message" value; an empty or blank component is also treated as no message, as `PlayerKick#leaveMessageJson` does. `bridge-api` imports no Minecraft or Adventure type: the platform parses with the 1.21.1 codec, text that does not parse falls back to the default (as `sendComponent`, ADR-008).
9. **Binding.** `PaperBinding#onJoin`/`onQuit` build the default from `join.joinMessageJson()` (the platform's own default, so the `joined.renamed` variant and the display name survive), call the event, serialize `joinMessage()` back (`null` when the plugin set `null`), and write it with `joinMessageJson(...)`. Without listeners for the event the message is not touched.
10. **Platform flow, join** (`versions/*/platform`). With `PlatformHooks.JOIN.active()` (set when a binding subscribes; false with no plugins):
    1. `@WrapOperation` (`require = 0`, explicit `priority`, MixinExtras; the same style as the ADR-031 wraps) on the single `PlayerList.broadcastSystemMessage(Component, boolean)` call of `placeNewPlayer` (line 220 **[verified]**; the count of such calls in the method is checked by the track's start-up self check): when active, the call is not made and the component is stored as the player's pending join message (`ErisJoinState`, a main-thread map keyed by player UUID); when inactive the original runs, so a no-plugin server is byte for byte vanilla.
    2. The existing `PlayerLoggedInEvent` listener of `ErisHooks` (NORMAL priority, unchanged, fires after `players.add` at line 227 and after `addNewPlayer`, `initInventoryMenu` and attachment sync **[verified]**) builds `new PlayerJoin(player, pendingJson)`, fires the hook, then broadcasts the final message (if not null/blank) with `PlayerList#broadcastSystemMessage(msg, false)`. Because `players.add` has run, the joiner is in the list and receives the line, as on Paper.
    3. Safety net: an `@Inject` at `RETURN` of `placeNewPlayer` (`require = 0`) flushes a still-pending original message (listener not registered, hook threw, shutdown) so a message is never lost and the pending entry never leaks; `remove` clears it too.
    The hook fires from the event listener and not from a new Mixin site on purpose: plugins keep seeing the order they saw before (NORMAL, relative to other mods' `PlayerLoggedInEvent` listeners), and every mod that listens to `PlayerLoggedInEvent` still runs after the vanilla set-up exactly as before. What changes with plugins present is only when the line is delivered: it now comes at the moment of the Eris listener instead of before the packet sync, so a mod message sent by a HIGHEST-priority login listener can precede the join line. This is cosmetic and is the price of Paper's ordering (**[to verify]** on ATM10 with `Atm10PluginsTest`).
11. **Platform flow, quit.** The existing `ServerGamePacketListenerImplMixin` wrap (ADR-008, `require = 1`, **[verified]** it targets the same `broadcastSystemMessage` call of `removePlayerFromWorld`) is extended: the kick leave message (`ErisKickState`) still wins as the *default*; when `PlatformHooks.QUIT.active()` the call is not made and the chosen component is stored as the pending quit message (`ErisJoinState`, key player UUID). `ErisHooks#onQuit` (`PlayerLoggedOutEvent`, line 361: the player is still in the list, the connection still open) builds `new PlayerQuit(player, pendingJson)`, fires the hook, then broadcasts to every player except the leaver. A `RETURN` inject on `removePlayerFromWorld` flushes anything still pending (the connection never reached `remove`). With the hook inactive the original call runs unchanged. The kick path of ADR-008 is not duplicated: `PlayerKickEvent#leaveMessage` seeds the quit default, a `PlayerQuitEvent` handler may still override it (Paper lets `PlayerQuitEvent` have the last word **[to verify]**).
12. **`PlayerLoggedInEvent` ordering and mods.** No mod-visible event moves: `PlayerLoggedInEvent`, `OnDatapackSyncEvent`, and the packets sent by `placeNewPlayer` keep their order and timing. The only mod-visible difference is the delivery time of the join and quit chat line (decisions 10 and 11), and only with plugins. Mods that listen to the chat line (a `ClientChatReceivedEvent` on the client, or a server-side `ServerChatEvent`, which is not fired for system messages) see the same `ClientboundSystemChatPacket` with the same content when no plugin changes it. A chat mod that rewrites join messages by Mixin on `placeNewPlayer`'s broadcast keeps working because the original `Operation` is still called when the hook is inactive; with plugins present it sees the message at the wrapped call (its Mixin ran before ours if its priority is lower than ours) and the plugin's final text is what is delivered. Mods that replace the whole method (`@Overwrite`) make the wrap miss: `require = 0` plus the start-up check logs one WARN and the join line stays vanilla (never a crash).
13. **No-plugin parity (CLAUDE.md).** With no plugin binding loaded `JOIN` and `QUIT` are inactive: both wraps call the original, the `RETURN` injects return at the first line, `ErisJoinState` is never touched, `dispatch` is never called. `ParityTest` (the join/quit chat lines and packet order on a server with no plugins) must stay green. The wraps' `require = 0` is the ADR-031 pattern: a missing target degrades to vanilla.

### Consequences

- `bridge-api` changes: `CommandBridge` (+4 methods), `CommandSenderBridge` (+`kind()`), new `CommandOwner`, `SenderKind`, `PlayerJoin`/`PlayerQuit` (record to class, one-arg constructor kept). Review: this ADR is the review (CLAUDE.md quick rules).
- Behaviour change that plugin authors will see: `restart()` and `dispatchCommand("stop")` now stop the server; `dispatchCommand` of a mod command runs it.
- The joiner now sees their own join line when plugins are present (Paper parity); with no plugins they do not (official NeoForge parity).
- The Bukkit-side view of vanilla and mod commands appears in `getKnownCommands`: a plugin that iterates it for `Command` objects sees wrappers that cannot be unregistered.

### Differences from Paper that remain

The client command tree is the ADR-023 tree, not Paper's `BukkitCommandNode` tree. A command block or minecart runs through the platform sender; plugins cannot construct their own. The quit line goes to the remaining players only, as on Paper in effect.

## Tests

- `bridge-api`: `CommandBridgeContract` gains `dispatch`/`ownerOf`/`rootLabels` for `InMemoryCommandBridge` (known label true, unknown false, owner by registration); `ThreadContractTest` covers the new `@MainThread` methods and discovers `CommandOwner`/`SenderKind`; `PlayerJoinQuitTest` (null, blank, write-back).
- Platform unit and GameTests (`runGameTestServer`): console `dispatch("tp ...")` moves the entity and returns true; `give`; an unknown label returns false; a mod command runs; plugin-over-vanilla label reaches the plugin and `minecraft:<label>` reaches vanilla; a mod-owned label with a same-name plugin command reaches the mod (ADR-023 gap closed); async call throws with Paper's text; unmapped sender throws; a permission-denied sender gets the refusal and `true`; `restart()` from main and async stops the server once. Join: with a hook that sets a custom message, the joiner and a second player receive it once; with null, nobody does; with the hook inactive the vanilla line is delivered once at the vanilla time and the joiner does not receive it. Quit: same three cases, never to the leaver; a kick with a leave message seeds the quit default; the pending map is empty after join, quit, kick and a failed login.
- **System differential** (`EssentialsDifferentialTest` family, Paper build 133 against Eris): a test plugin (`test-plugins`) runs `Bukkit.dispatchCommand(console, ...)` for `tp`, `give` and an unknown label and logs `ran=`; the assertion is `ran=true/true/false` on Paper and on Eris, with the effect (entity moved, item given) checked in the saved world or by the player's state. A second differential has a test plugin set the join message (custom, then `null`) and compares what a scripted client receives: the joiner hears `multiplayer.player.joined` (or the custom text) on both servers, and the leaver case for quit.
- `ParityTest`, and `Atm10PluginsTest` with the 468-mod pack: no new warning, no ordering change of mod login events.

## Tracks

| Track | Owner | Scope | Acceptance |
|---|---|---|---|
| 1 | architect (this commit) | `bridge-api` stubs, ADR, README row, `FakeBridge`/in-memory test doubles compile | `./gradlew build` and `runGameTestServer` green |
| 2 | `neoforge-platform-engineer` | `CommandBridge` implementation in `versions/mc-1.21.1/platform`: sender mapping, `dispatch`, `ownerOf` via `OriginRegistry`, `rootLabels`, `proxied`, `SenderKind` on platform senders, platform thread check | platform unit tests and GameTests of section A pass, no new behaviour with no plugins |
| 3 | `paper-plugin-engineer` | `ErisServer#dispatchCommand` algorithm, command wrappers in `getCommand`/`getKnownCommands`, aliases, `restart`, permission alias check | binding tests; differential `ran=true/true/false` |
| 4 | `neoforge-platform-engineer` | join and quit: `ErisJoinState`, join wrap and `RETURN` injects, extend `ServerGamePacketListenerImplMixin`, `ErisHooks` broadcast, `JOIN`/`QUIT` hooks, start-up self check | GameTests of section B, `ParityTest` unchanged |
| 5 | `paper-plugin-engineer` | `PaperBinding#onJoin`/`onQuit` read and write back messages | binding tests, join/quit differential |
| 6 | `stability-perf-engineer` | differentials, `Atm10PluginsTest` run, parity | all green; report any ordering difference with mods |

Tracks 2 and 4 are independent, 3 depends on 2, 5 on 4, 6 on all.

## Needs verification

Paper's exact `SimpleCommandMap#dispatch` label handling (slash, case); whether Paper's `Commands.performCommand` fallback prints anything to a Bukkit sender; that `placeNewPlayer` has exactly one `broadcastSystemMessage` call; `McPermissions` alias between `minecraft.command.*` and `command.*`; quit message precedence between kick leave message and `PlayerQuitEvent`; join line order against high-priority mod login listeners on ATM10.

## Amendment A (2026-12-21): command permission names and the other sender kinds

Evidence: **[verified]** `javap` on `paper-1.21.1.jar` build 133, `VanillaCommandWrapper`.

### Facts

- `VanillaCommandWrapper#getPermission(node)` loops `while (node.getRedirect() != null) node = node.getRedirect()`, then returns `"minecraft.command." + stripDefaultNamespace(node.getName())`. So `tell` and `w` give `minecraft.command.msg`. The wrapper computes it from the **root node**. (Corrected 2026-12-23: the requirement check calls it with the node being tested, so a nested node with a level does have a Paper name; ADR-014 F.2.)
- `getListener` accepts, in this order: `Entity` (a `CommandMinecart` first, through the same `createCommandSourceStack`), `BlockCommandSender`, `RemoteConsoleCommandSender`, `ConsoleCommandSender`, `ProxiedCommandSender`, `FeedbackForwardingSender`, else `IllegalArgumentException`.
- Eris's gate is `command.<path>` (ADR-014 A.8), with an own node per alias (`command.tell`), and `McPermissions` has no relation to `minecraft.command.*`.

### Rulings

1. **Wrapper permission (2a): a bridge lookup, one method.** `CommandBridge#permissionTarget(String label)` (added, `@MainThread`): the root label after the redirect chain, namespace dropped, the label itself when no redirect or unknown. The binding builds `"minecraft.command." + permissionTarget(label)` for every VANILLA and MOD wrapper (decision 6). The platform implements it from the Eris tree (the ADR-014 A.8 nodes keep their redirect, `OriginRegistry` maps them). The string stays in the binding: `bridge-api` and the platform never name Paper's scheme.
2. **Alias between the two namespaces (2b): resolved in the permission layer, two directions, single hop, root labels only.** `minecraft.command.<x>` and `command.<x>` are two names for one gate when `<x>` is a root label (`<x>` is the Paper name, that is the redirect target; the Eris node of an alias keeps its own `command.<alias>`):
   - **Gate to Paper name (the enforcement direction, as on Paper where the vanilla `hasPermission` is Paper's node):** when the provider layer answers a root node `command.<label>` and no provider has an opinion, it asks the providers once more for `minecraft.command.<permissionTarget(label)>`. An explicit answer there decides; no opinion keeps the existing default. So a permission plugin that manages Paper's names denies or grants the real command.
   - **Query direction (what the plugin sees):** `McPermissions#has(subject, "minecraft.command.<x>")`, for a label `<x>` that is a root label, when no definition or provider answers that name, returns the real gate: the answer of `command.<x>` for the subject, defaults included, and for an online player `canUse` of the root node (so a vanilla level-0 command reads true for everyone, and an op-only one false for a non-op). Offline or unknown subject: the registered default of the node. A plugin's `hasPermission("minecraft.command.tp")` thus matches the real gate.
   - Since ADR-014 Amendment D.8 both names are asked family by family (plugin providers for both, then mod providers for both), so a plugin answer on either beats a mod answer on either.
   - The two lookups are **single hop and never recurse** into each other (the gate-to-name direction asks providers only, the query direction ends at the gate). No new node is registered, so no persisted-data change (ADR-014 consequences). (Superseded for vanilla commands by ADR-014 Amendment F: Paper's nodes and defaults are registered while plugins are present, and the default then replaces the level-0 rule for `/list` and `/random`.) No cost with no plugins: the extra provider lookup happens only on "no opinion" and only when the provider layer is on (ADR-014 A.8, the 45 ns path).
3. **Sender kinds (3): yes now, in the binding, for what the platform can already supply.** The platform already builds `RCON`, `COMMAND_BLOCK` and `COMMAND_BLOCK_MINECART` senders (`SenderSources#kindOf`); entities and the block position need two contract additions, both stubbed: `SenderKind.ENTITY` (non-player entity running a command), `CommandSenderBridge#entity()` (the entity of `ENTITY` and `COMMAND_BLOCK_MINECART`, else null) and `CommandSenderBridge#blockOrigin()` (world key and block coordinates of `COMMAND_BLOCK`, else null). The Paper binding maps by `kind()`:
   - `RCON` to a `RemoteConsoleCommandSender` wrapper (name `Rcon`, messages and permissions through the bridge sender, `isOp` as the console); `COMMAND_BLOCK` to a `BlockCommandSender` wrapper whose `getBlock()` is the block at `blockOrigin()`, name `@` unless the block is named (the command block name); `ENTITY` and `COMMAND_BLOCK_MINECART` to the existing entity wrapper, which must also be the `CommandSender` (`ErisEntity` already is one through `UnsupportedEntity`; `hasPermission` and `sendMessage` route to the bridge sender), the minecart as `CommandMinecart` where the wrapper exists, else as the entity;
   - the platform's `ENTITY` sender is built for a source whose `getEntity()` is not a player (`McSender`); a plugin command run by `/execute as @e run x` now reaches `onCommand` with that entity, as Paper.
   - Until these wrappers exist the binding keeps refusing the mapping with the plugin-visible message it has today (`PlayerOnly`-style), never a crash. No platform sender is ever built from a plugin object, so decision 3's rule stays: only platform senders map back.
   - Scope: **in this amendment** RCON and command-block wrappers and entity senders for plugin commands, which are visible to plugins today (a command block that runs a plugin command is an everyday Paper setup); out of scope: `CommandBlock` as a `BlockState` API, `ProxiedCommandSender` wrappers for the plugin's own proxies (decision 3 covers them), `FeedbackForwardingSender`.

### Instructions

- `neoforge-platform-engineer`: implement `CommandBridge#permissionTarget` (redirect chain through `OriginRegistry`, namespace dropped); the two directions of ruling 2 in the provider layer and `McPermissions` (tests: `tell`'s target is `msg`; a provider denying `minecraft.command.tp` denies `command.tp` for an op in parse, execute and the client tree; a provider denying only `command.tp` does not change `minecraft.command.tp` asked of a different subject; `hasPermission("minecraft.command.list")` is true for a non-op, `minecraft.command.ban` false; no recursion; no change with no providers; `/reload` safe); add `SenderKind.ENTITY` to `McSender#kind` for a non-player entity source and implement `entity()` and `blockOrigin()`.
- `paper-plugin-engineer`: use `permissionTarget` for the wrappers (`getPermission`, `testPermission`), add the RCON, block and entity sender wrappers and the mapping by `kind()` in `ErisObjects`/`SenderSupport`; tests with a fake sender of each kind through `onCommand`; extend the track 3 differential with a command-block case when the platform side lands.
- `stability-perf-engineer`: GameTest a command block and an `/execute as <zombie> run <plugin command>` reaching a test plugin with `BlockCommandSender` and an entity sender; `ParityTest` unchanged.

### Verification still needed

That the Eris tree keeps the redirect for every vanilla alias (`tell`, `w`, `teammsg`/`tm`); Paper's `BlockCommandSender#getName` for a command block (`@` or the custom name); `ProxiedCommandSender` ordering against `Entity` in a `/execute as` run.

## Amendment B (2026-12-21): a fresh sender from any entity

Evidence: **[verified]** `VanillaCommandWrapper#getListener` (Amendment A facts): an `Entity` maps through `CraftEntity.getHandle().createCommandSourceStack()`, with no "ran a command before" condition. Review findings on track 3: (1) `Bukkit.dispatchCommand(someZombie, "say hi")` runs on Paper and Eris refused it, because `ErisEntity` mapped only an entity it had been handed a sender for; (2) that remembered `McSender` wraps an old `CommandSourceStack` (position, permission level, feedback target) and was reused.

### Rulings

1. **One bridge method.** `@MainThread CommandSenderBridge CommandBridge#senderOf(EntityBridge entity)`, backed by `entity.createCommandSourceStack()`. For a player it returns that player's sender (the same kind and feedback as the player sender the binding already holds). `kind()` is `ENTITY` for a non-player, `COMMAND_BLOCK_MINECART` for a command minecart, `PLAYER` for a player, as `SenderSources#kindOf` already decides.
2. **Threading: main thread only**, like `dispatch`, to which it is the companion: `IllegalStateException` off the main thread with Paper's `AsyncCatcher` text (ADR-009 decision 1). The binding calls it inside `dispatchCommand`, which is already main-thread only, so no new cost or rule. Reading the stack touches level, position and permission level.
3. **Removed, dead or unloaded entity: still a sender, never null, no throw.** Paper does not check `isRemoved()` in `createCommandSourceStack()` or in `getListener`: the command runs at the entity's last position and level, and feedback goes nowhere visible. Eris matches that, because refusing would be a difference plugins can observe and would add a failure path to a call that works on Paper. The only `IllegalArgumentException` is for a bridge entity not backed by a game entity (a fake), the same message class as `dispatch`.
4. **Fresh every time; the binding drops the remembered-sender field.** `ErisEntity#commandSender` and its setter in `ErisObjects` are removed, and `toBridge` maps every `ErisEntity` (and `ErisPlayer`) through `senderOf(entity.entityBridge())`. No cache, no weak map: building a `CommandSourceStack` is a handful of field reads, and a stale one is a correctness bug (permission level and position drift, a removed feedback target). Mapping an entity back from a platform sender (`ErisObjects`, the `ENTITY` and minecart branch) still wraps `sender.entity()`, but stores nothing.
5. **Proxied senders**: unchanged; caller and callee each go through `toBridge`, so an entity caller or callee is now fresh too.
6. The stub is `default` and throws `UnsupportedOperationException`, so nothing breaks before the platform lands; a binding that meets it falls back to the Amendment A refusal text, never a crash.

### Instructions

- `neoforge-platform-engineer`: implement `CommandBridge#senderOf` in `BrigadierCommands`: main-thread check as `dispatch`; resolve the `EntityBridge` to the `Entity`; `createCommandSourceStack()` through `McSender` for a non-player; the player's existing sender path for a `ServerPlayer`; a removed entity still works; an unbacked bridge gives `IllegalArgumentException`. Tests: a zombie moved after two calls gives two senders with two positions (fresh); an op-level change shows in the next call; a removed zombie gives a sender and `/say` through it does not throw; a player gives `PLAYER`; off-thread throws.
- `paper-plugin-engineer`: delete `ErisEntity#commandSender` and the setter call in `ErisObjects`; `toBridge` calls `bridge.commands().senderOf(entity.entityBridge())` for `ErisEntity`; add `senderOf` to `FakeBridge` (record calls) and tests: a never-commanding entity dispatches, two dispatches build two senders, a removed entity still dispatches, an unsupported bridge gives the refusal text.
- `stability-perf-engineer`: add the tests below.

### Tests added to the plan

- **Alias end to end**, in `DispatchDrivePlugin`: the plugin registers a command, the server's `commands.yml` (ADR-032 Amendment A) has an alias whose target is that command and another whose target is a vanilla command (`tp`); the plugin runs `Bukkit.dispatchCommand(console, "<alias> ...")` and logs `alias=ran/ran`, and the differential asserts the same on Paper build 133 and Eris, with the effect checked (plugin handler got the expanded arguments; the entity moved).
- **Non-player entity**: the plugin spawns a zombie and runs `dispatchCommand(zombie, "say hi")` and `dispatchCommand(zombie, "tp ...")`, logging `entity=true`, the same on both servers.
- **Command-block differential, if feasible**: a world fixture (saved world in `testkit`) with a command block at a known position holding a plugin command (`/dispatchdrive cb`), powered by a redstone block placed by a scripted start-up step or by `setblock` through console after the plugin enables. The plugin handler logs `cb=BlockCommandSender name=@ x y z` and the assertion compares both servers. Feasible with the existing saved-world fixture as long as the command block is stored with `auto: 1b` (always active) or a scripted `setblock` of a redstone block; if neither works in the harness, fall back to the platform GameTest of Amendment A.

### Verification still needed

That `createCommandSourceStack()` on a removed entity does not throw on 1.21.1 (no check seen in the decompiled `Entity`; confirm at the source); that a player's sender from `senderOf` and the one from the join path are interchangeable in `McPermissions`.
