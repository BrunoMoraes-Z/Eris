# ADR-041: Argument completion of plugin commands

- Status: **Accepted** (architect decision 2026-12-23; nothing here needs the owner). Contract, platform and binding implemented; `TabCompleteDifferentialTest` passes against Paper build 133 with one known difference (vanilla permissions, below); review pending.
- Date: 2026-12-23
- Relates to: ADR-009 (threading), ADR-011 (reuse policy), ADR-014 A.8 (command nodes), ADR-023 (same-name commands), ADR-032 Amendment A (served config, aliases), ADR-034 (dispatch), ARCHITECTURE 4, 6.2, 9.2 to 9.4
- Evidence tags: **[verified]** read in this repository, in the decompiled `paper-1.21.1.jar` build 133 and its API jar, in the NeoForge 21.1.268 sources, or in the Brigadier 1.3.10 jar; **[to verify]** at implementation.

## Context

No plugin command completes its arguments on Eris. `BrigadierCommands#literal` builds the greedy `args` child without a suggestion provider, `CommandHandler` had no completion method, and no handler in the binding calls `Command#tabComplete` **[verified]**. Only the label completes. The client never even asks: it sends a request only for a node marked `ask_server`, which the game sets for a node that has a custom provider **[verified]** (`SuggestionProviders.safelySwap`).

A second gap hides behind the first: `Server#suggestPlayerNamesWhenNullTabCompletions()` is not implemented in the binding, so it throws `UnsupportedOperationException` from the generated stub **[verified]**. `Command#tabComplete` calls it, so every command without a completer would fail once completion is wired.

### What Paper 1.21.1 does [verified]

For a line a player is typing:

1. **Packet level, every command.** The network thread applies the tab-spam limit and a length check (both disconnect) and ignores the request when `tab-complete` in `spigot.yml` is negative. On a pool it fires `AsyncTabCompleteEvent` with the raw line. If a listener handled it, the answer goes out from there; if one cancelled it, nothing is sent; otherwise the main thread parses the line.
2. **Node level, plugin commands only.** The `args` child of a plugin command node splits the remaining text at every single space (empty words kept) and calls the four-argument `Command#tabComplete(sender, label, args, location)` with the source's position. No permission is checked again: the node's requirement (`testPermissionSilent`) already decided whether the line parses.
3. `PluginCommand#tabComplete` asks the `TabCompleter`, then an executor that is a `TabCompleter`, then falls back to `Command#tabComplete`. That fallback gives the names of the online players the sender can see that start with the last word, or nothing when the server setting is off. An empty list is an answer; only `null` falls back.
4. If `tabComplete` throws a `CommandException`, the sender gets a red "internal error" line and the server logs SEVERE. Any other exception escapes to the main thread's task runner. `PluginCommand` wraps everything its completer throws; other `Command` subclasses do not.
5. For players, `TabCompleteEvent` then fires synchronously with the whole line, the list (empty after an error) and the position. Cancelling it gives no completions; an edited list replaces the answer.
6. The completions replace the text after the last space. Paper does not filter them by prefix. Brigadier removes duplicates and sorts them.
7. **Packet level again.** `AsyncPlayerSendSuggestionsEvent` fires for every command, and an empty answer is not sent.

On the console, `AsyncTabCompleteEvent` and `TabCompleteEvent` fire for the whole line, and the Brigadier completion, the plugin's completer included, runs on the console thread.

### What NeoForge 21.1.268 does [verified]

`handleCustomCommandSuggestions` moves to the server thread, parses, asks the dispatcher and sends at most 1000 suggestions, an empty answer included. The console's `ConsoleCommandCompleter` parses and asks the dispatcher **on the console thread** and blocks on the future. In Brigadier, if one provider's future fails, the combined future never completes, so that console thread would wait for ever.

## Options

1. **A provider on the plugin's `args` node, answered by a new method of `CommandHandler`.** Paper's own shape. No Mixin, no listener, nothing exists without a plugin.
2. **Intercept the suggestion packet and answer plugin lines from the binding.** Needs a Mixin on a vanilla handler that runs for every command, bypasses the dispatcher (so ADR-023 ownership and ADR-014 gates must be repeated) and misses the console and `/execute ... run`. Rejected.
3. **Give the binding Brigadier's `SuggestionsBuilder`.** `bridge-api` may not name Brigadier (ARCHITECTURE 6.2), and the Brigadier of the plugin layer is another copy of the class (9.5). Rejected.

## Decision

Option 1.

### 1. Contract (`bridge-api`, landed with this ADR)

```java
// CommandHandler
@MainThread
default List<String> complete(CommandSenderBridge sender, CommandCompletionRequest request)  // List.of()

record CommandCompletionRequest(String label, String arguments, String buffer, LocationRecord position)
    String[] args();      // split at single spaces, empty words kept, a new array per call
    int replaceFrom();    // index in buffer of the word being typed
```

- `buffer` and `position` are in the request because `TabCompleteEvent` and the four-argument `tabComplete` need them.
- The split and the replaced range live in the record, tested once, so the platform and the binding cannot disagree.
- The result is plain text. Tooltips exist only in `AsyncTabCompleteEvent`, which is not in this slice (added for players by Amendment A).
- `CommandHandler` stays a functional interface, and a handler that does not override the method behaves as today.

### 2. Platform (`BrigadierCommands`)

1. `literal(label)` gives the `args` child a provider. It looks the label up in `live` on every call, as `run` does, so an unregistered label answers nothing and a label taken over by another plugin asks the new owner.
2. The provider builds the sender and the request from the context source and the builder: `buffer` is the builder's input, `arguments` its remaining text, `position` the source's level, position and rotation. It adds each non-null entry through `builder.createOffset(request.replaceFrom())`. No filter, no sort, no limit of its own.
3. **Threading.** On the server thread, where a player's request always is, it runs inline and returns a completed future. On any other thread (the console, or a mod that asks the dispatcher off-thread) it queues the whole step to the server thread, sender included, and returns that future, completed with no suggestions after 5 s. The limit keeps a caller from waiting for ever on a server that is stopping or blocked. The completer is therefore always on the main thread, which is stricter than Paper on the console.
4. **The future never fails.** Everything the handler or the conversion throws is caught, logged once per call with the label and answered with no suggestions. This protects the console thread and keeps an `Error` out of the packet handler.

### 3. Binding (`versions/*/paper`)

1. One package-private helper completes a `Command` for a bridge sender. All three handlers use it: `PaperPluginInstance` (commands of `plugin.yml`), `ErisCommandMap` (registered at run time) and `ServerAliases` (`[commands.aliases]`).
2. It calls the four-argument `Command#tabComplete` inside the plugin's `FailureBoundary#guarded`, so the call is timed, counted and gets the plugin layer as context class loader. A tripped or retired boundary answers nothing. A command with no owning plugin is called directly.
3. **A failing completer does not count as a plugin failure.** The helper catches every `Throwable` inside the guarded step, sends the red line and logs SEVERE as Paper does. A boundary trips after 10 failures in 60 s and disables the plugin, and completion runs on every keystroke: counting them would let any player switch off a protection plugin by typing into a broken completer. Such failures are in the log but not in the boundary's failure count. `plugin-runtime` does not change.
4. Eris's own log text names the label and the sender, never the arguments: they may hold a password (ADR-039 section 6). The message of the `CommandException` that Bukkit's `PluginCommand` builds does contain them, so for that exception the binding logs its cause and not the wrapper (Paper logs the wrapper). A message the plugin's own exception carries can still repeat what was typed.
5. If the sender is a player, `TabCompleteEvent` fires next, after an error too, with an empty list. Cancelled means no completions. It is skipped when nothing listens. Its listeners run under their own boundaries like those of every other event, so a **listener** that throws does count and can trip its plugin. That is the existing rule for every bridged event, kept on purpose; item 3 covers completers only.
6. `ErisServer#suggestPlayerNamesWhenNullTabCompletions()` answers the served `commands.suggest-player-names-when-null-tab-completions` of the Paper view (default `true`).
7. `ErisBrigadierCommand#tabComplete` (the read-only wrapper of a vanilla or mod command, ADR-034) returns an empty list. Without this, item 6 would make it offer player names for `/gamemode`.

### 4. Events

| Event | This slice | Reason |
|---|---|---|
| `TabCompleteEvent`, players | **yes** | Fires exactly at the call site of `tabComplete`; needs no hook |
| `TabCompleteEvent`, console | no | Paper fires it for the whole console line, vanilla commands included; needs a hook in the console completer |
| `AsyncTabCompleteEvent` | no, next slice (players: Amendment A) | Packet level, for every command, off the main thread. Needs a Mixin ahead of the switch to the server thread and an ADR-009 amendment, because it would be the second off-thread hook |
| `AsyncPlayerSendSuggestionsEvent` | no, with the one above | Packet level, for every command |
| `PlayerCommandSendEvent`, `AsyncPlayerSendCommandsEvent` | no | They edit the command tree sent to the client, not completions. Designed in ADR-069 |
| `PlayerChatTabCompleteEvent` | never | Deprecated and documented as no longer fired |

### 5. Permissions

The requirement of the command node decides, as on Paper: a line whose command the source may not use does not parse, so its completer is never asked. That covers the plugin's `testPermissionSilent` and a provider's decision on `command.<plugin>:<label>` (ADR-014 A.8). The completer has no second check. A request for the label itself (`/cs`) is different: stock Brigadier does not test children when it lists suggestions, while the Brigadier bundled in `paper-1.21.1.jar` build 133 skips a child that fails `canUse` **[verified]** (`CommandDispatcher#getCompletionSuggestions`). The client filters its own tree, so only a hand-made request shows the difference. `ErisLiteralNode#listSuggestions` therefore answers nothing for a plugin command (marked by `PluginRequirement`) the source may not use. A provider that denies only the `args` child hides it from the client's tree, but a hand-made request is still answered.

### 6. Same-name commands (ADR-023)

Completion follows the node, so it always comes from the command that would run:

- A mod-owned label completes as the mod's command. The plugin's completer answers `/plugin:label` only. Eris never adds a provider to a node it did not create.
- A vanilla label a plugin shadows completes as the plugin's command, `/minecraft:<label>` as vanilla. The overlay conversion copies custom suggestions **[verified]** (`OriginRegistry`), so an overlaid node needs nothing extra.
- When the plugin is disabled or after `/reload`, the nodes follow the existing rules; the provider holds no state.

### 7. No plugins

`literal()` runs only for a registered plugin command. Without plugins there is no provider, no new node, no Mixin, no listener and no change to the command tree sent to clients. With plugins, the `args` node is marked `ask_server`; that is the only change a client sees.

## Known differences from Paper

- Paper's tab-spam limit, length check and negative `tab-complete` are not enforced; the values stay served only (ADR-032 Amendment A). NeoForge has no limit either, but a completer can cost more than a vanilla parse. The packet-level slice decides this, because the limit belongs before the queue to the server thread.
- An exception other than `CommandException` is treated like one (message, log, event); on Paper it escapes.
- A `TabCompleteEvent` listener that throws 10 times in 60 s disables its plugin, the Eris rule for every event; Paper never disables a plugin for it.
- A null entry in the list is skipped; on Paper it makes the request fail.
- Console completions run on the main thread. The `testPermissionSilent` check made while the console line is parsed still runs on the console thread, as it does today and as on Paper.
- `CommandMap#tabComplete` for a vanilla or mod command gives nothing instead of the game's suggestions. A `CommandBridge` query is added when a plugin needs it (ARCHITECTURE 9.2).
- An empty answer is sent to the client, as NeoForge does; Paper sends nothing.
- Commands of the Brigadier lifecycle API are not supported on Eris at all, so neither are their suggestions.
- A hand-made request for a label still suggests commands of the game and of mods the source may not use, as NeoForge does; Paper filters those too (section 5).
- Seen by the differential and since removed: Paper gates `/random` behind `minecraft.command.random`, an operator default, so a non-operator gets no completions for `/minecraft:random`. Eris does the same since ADR-014 Amendment F, and `TabCompleteDifferentialTest` expects no difference.
- The differential sends its requests through the existing `Client` step of `FixtureScript`; no `Complete` step was added (track 4 above).

## Consequences

- `bridge-api`: one default method, one record. No change in `plugin-runtime`, `boot`, bootstrap or `ReleaseManifest`.
- A slow completer costs main-thread time per keystroke, as on Paper; the boundary counts it as a slow call.
- `AsyncTabCompleteEvent` is the next slice. A plugin that offers completions only there still gets none. (Done for players: Amendment A.)

## Tracks

| Track | Owner | Scope | Acceptance |
|---|---|---|---|
| 1 Contract | `eris-architect` (this commit) | `CommandHandler#complete`, `CommandCompletionRequest`, tests, this ADR | `:bridge-api:check` green |
| 2 Platform | `neoforge-platform-engineer` | Section 2, in `BrigadierCommands` only | GameTests below; existing command GameTests unchanged |
| 3 Binding | `paper-plugin-engineer` | Section 3, `TabCompleteEvent` in `FiredEvents`, fixture plugin `tabdrive` | Binding tests below |
| 4 Differential | `stability-perf-engineer` | `Complete` step in `FixtureScript`, request and answer in `MinimalClient`, `TabCompleteDifferentialTest` | 0 differences against Paper build 133; `ParityTest` green |
| 5 Review | `eris-reviewer` | Tracks 2 to 4; then the roadmap and progress rows | Approved |

Tracks 2 and 3 are independent and can run in parallel; 4 needs both. Track 2 can start now. Tracks 3 and 4 start after `events-fluid-binding` is merged, because it edits `FiredEvents`, `FakeBridge`, `MinimalClient` and `FixtureScript`.

## Tests

**`bridge-api`** (landed): the split, the replaced range, a new array per call, the default answer.

**Platform GameTests:**

- the request a handler receives for `/x `, `/x a`, `/x a  b` and `/plugin:x a`: label, arguments, buffer, position;
- the range and the texts of the answer; null entries skipped;
- the `args` node in the client tree carries the ask-server provider;
- a refused `testPermissionSilent`, or a provider's denial of the command, never reaches the handler;
- a shadowed vanilla label asks the plugin while `/minecraft:<label>` gives vanilla suggestions; a mod-owned label gives the mod's; both again after `/reload`;
- an unregistered label answers nothing;
- a handler that throws an exception or an `Error` gives a completed, empty future;
- a request from another thread runs the handler on the server thread and completes. The test polls the future instead of blocking the server thread.

**Binding tests (fake bridge):**

- `TabCompleter`; an executor that is one; `null` gives visible player names, or nothing with the setting off; an empty list stays empty; a `Command` subclass that overrides the four-argument method gets the position;
- a completer that throws 20 times gives 20 empty answers and the message, and the plugin stays enabled; a tripped boundary answers nothing;
- `TabCompleteEvent` with the right buffer; edited, cancelled, fired after an error, not fired for the console;
- all three handler sites; the wrapper of a game command gives an empty list.

**Differential, Paper build 133 against Eris.** The client sends the request packet (`0x0b`: id, line) and reads the answer (`0x10`: id, start, length, entries); ids counted in the 1.21.1 `GameProtocols` source **[verified]**. The observation is `start+length [texts]`. "No packet" on Paper and "empty packet" on Eris both read `none`. Paper handles requests on a pool, so answers may overtake each other: the client matches them by request id and sends one request at a time. If no answer comes within a quiet period, it sends a second request whose answer is known and records `none` only if the first is still unanswered a short time after the second one's answer. Steps, with a bot that is not an operator:

1. `TabCompleter`: first argument, second argument, after a double space;
2. executor as completer; no completer (player names); empty list;
3. alias and `plugin:label`;
4. a command the bot may not use, then the same after the permission is granted;
5. a throwing completer, 12 times, then a working command of the same plugin;
6. `TabCompleteEvent` that adds an entry, and one that cancels;
7. a plugin command that shadows a vanilla label, and vanilla `/minecraft:<label>`;
8. one EssentialsX command, as a real plugin.

A mod-owned label cannot be compared with Paper; the GameTest covers it.

## Needs verification

- That a command block's and an RCON sender's position map to a `LocationRecord` without loss (neither asks for completions today).
- Closed: the player-name fallback reads the served Paper view, which costs one `Files.readAttributes` of `eris.toml` per completion request that falls back (measured at about 22 microseconds on the development machine, Windows, under load). Accepted; no value is cached beyond the parsed file.

## Amendment A: `AsyncTabCompleteEvent` for players (2026-12-28, accepted by `eris-architect` with changes)

- The player half of the event deferred in section 4 is implemented (threading: ADR-009 Amendment F). The platform needs a Mixin at the head of `handleCustomCommandSuggestions`; it does nothing while no plugin subscribes.
- Outcomes are Paper's: handled with completions sends them (offset after the last space, whole numbers sorted as numbers, tooltips kept, at most 1000); handled with none sends nothing; cancelled sends nothing, handled or not; anything else goes to the game.
- Paper's tab-spam kick, length limit and `tab-complete` in `spigot.yml` stay unenforced, as in section "Known differences"; the pool's limits bound the work instead.
- Still not fired: the console's `AsyncTabCompleteEvent` and `TabCompleteEvent` (they need a hook in NeoForge's console completer), `AsyncPlayerSendSuggestionsEvent` (it carries a Brigadier `Suggestions`, and the plugin layer has its own Brigadier copy) and `AsyncPlayerSendCommandsEvent`.
- `CommandRegisteredEvent` is not a gap: Paper 1.21.1 build 133 constructs it only in `BukkitCommandWrapper`, and no class of that jar creates the wrapper **[verified, constant pools of every class]**. LuckPerms' command tree data goes through `AsyncPlayerSendCommandsEvent` (its commodore `PaperCommodore` listens to it).
