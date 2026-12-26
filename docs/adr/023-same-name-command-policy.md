# ADR-023: Same-name command policy

- Status: **Accepted** (decided by the project owner 2026-12-20; reviewed by `eris-reviewer` and `eris-architect`)
- Date: 2026-12-20
- Relates to: ADR-014 (permission bridge, command nodes A.8), ADR-021 (bundled spark, ADR-014 Amendment B), ARCHITECTURE 8.2
- Note: `config/eris/commands.toml` is a file of its own for now; the keys move into an `[commands]` table of `eris.toml` once that loader exists.

## Context

A plugin command can have the name of a command that is already registered. Eris used to keep the first command and log a WARN, so EssentialsX's `/gamemode`, `/ban`, `/clear`, `/enchant`, `/xp` and `/return` never ran, unlike on Paper.

## Decision

A plugin command whose label collides with an existing root command follows the origin of that command: a **vanilla** command (registered by Minecraft itself) yields to the plugin, as on Paper; a **mod** command (anything registered after Minecraft, NeoForge's own commands included) keeps its name for the sake of mod stability, and the plugin command stays reachable as `plugin:label`. Both defaults can be switched in `config/eris/commands.toml`. This replaces the old rule that vanilla and mods always win (ARCHITECTURE 8.2, which logged `Plugin command /x was not registered`). It is a refinement of the command hook of A.8, not a change of the permission model, so it is recorded here and not as a new ADR; the architect decides whether it needs its own number.

### 1. What Paper does (verified with `javap` on `paper-1.21.1.jar` build 133 and its API jar)

- `CraftServer.setVanillaCommands` is an empty method: vanilla commands are not in the Bukkit command map but in the Brigadier dispatcher, and the Bukkit map is a view of that dispatcher (`BukkitBrigForwardingMap`).
- `Commands.<init>` ends by adding, for every root child, a `minecraft:<name>` literal that copies the command and requirement of the end of the redirect chain and redirects to it. Vanilla requirements without a permission check get `minecraft.command.<name>`.
- `SimpleCommandMap.register(label, command, isAlias, prefix)` always puts `prefix:label`, and takes the bare label unless an existing entry is not `canBeOverriden()`. `VanillaCommandWrapper.canBeOverriden()` is `true`, `Command.canBeOverriden()` is `false`: a plugin takes a vanilla label (and a plugin alias takes it too), but never another plugin's.
- `BukkitBrigForwardingMap.put` calls `removeCommand(label)` on a root node (a method of Paper's Brigadier fork) and adds a `BukkitCommandNode`: a literal that runs the command, with one greedy `args` child whose suggestions call `Command#tabComplete`. `/minecraft:gamemode` therefore still reaches vanilla, `/essentials:gamemode` reaches the plugin, and nothing is logged.
- Paper does not restore the vanilla command when the plugin is disabled; Eris does (below).
- `commands.yml` aliases (`SimpleCommandMap#registerServerAliases`) are a separate mechanism and are not part of this change.

### 2. Design

1. **Origin.** `CommandsMixin` gets a second `@WrapOperation` (`require = 1`) on the `EventHooks.onCommandRegister` call of `Commands.<init>` (verified in the 21.1.268 sources: the last statement before `setConsumer`). Before the call it runs `ErisRootNode.seal()`: the labels present then are Minecraft's. A listener at `RegisterCommandsEvent` HIGHEST would not be exact, because another mod may listen earlier. `OriginRegistry` also records that a mod added a node at or below a sealed label after the seal (`touch`): a vanilla label that a mod extended counts as a mod's (Occultism merging into `/debug`), so a plugin never hides subcommands a mod added. `ownerOf(label)` answers `NONE`, `VANILLA` or `MOD`; an unsealed tree (kill switch off, or a hand-built dispatcher) answers `MOD` for everything, so the safe rule applies. `OriginRegistry` did not record origins before; it recorded originals and copies only.
2. **Overlay, not mutation.** Brigadier has no node removal and reflection on it is forbidden, so `ErisRootNode` carries a volatile immutable overlay (label to node). `getChild`, `getChildren` and `getRelevantNodes` answer from it first, and `rawChild` bypasses it; `OriginRegistry.insert` uses `rawChild`, so a mod's registration never merges into a plugin node. With an empty overlay each override is one volatile read and the stock call. The shadowed node is never touched; unregistering the plugin command drops the overlay entry (`BrigadierCommands.dropStale`) and the tree is the stock tree again, which a GameTest proves by identity and by the client tree. Child order follows stock Brigadier 1.3.10 (a `LinkedHashMap`, verified with `javap`): a shadowed node keeps its place, extra labels follow. The census and `permissionNodes()` walk `ErisRootNode.allChildren()` (registered children plus overlay), so a shadowed command keeps its `command.<path>` subtree in the `PermissionAPI` registration and the bridge registry, which run after the plugins enable.
3. **Fallback names.** *Replaced by [Amendment A](#amendment-a-minecraftlabel-for-every-vanilla-command).* For an overlaid label the overlay also holds `minecraft:<label>` (`mod:<label>` when a mod's command was replaced, an opt-in) with Paper's shape: command and requirement of the end of the redirect chain, a redirect to it. Only overlaid labels get one: adding them for every vanilla command would change the tree of a server with no plugins. This is a known difference to Paper's client tree.
4. **Permissions.** The overriding plugin node is an Eris node whose path is `<plugin>:<label>`, so the bridge asks `command.<plugin>:<label>`, the same node as its `plugin:label` way in. The `minecraft:<label>` alias asks the node of the vanilla command it leads to, `command.<label>`, and the vanilla subtree keeps `command.<label>.<sub>`. Denying one never denies the other. The plugin's own Bukkit permission is still checked by the plugin when the command runs.
5. **Configuration.** `config/eris/commands.toml`, read once when the plugins start (never created; absent means the defaults; no `ModConfigSpec`, which would create and log a file on a server with no plugins):

   ```toml
   plugin-overrides-vanilla = true   # Paper's behaviour
   plugin-overrides-mod = false      # mod stability first
   ```

   A value that is not a boolean, or a file that does not parse, gives the default for that key and one warning. The `[commands]` table of a future `eris.toml` is the intended home once that loader exists.
6. **Logging.** An override of a vanilla command logs nothing, as on Paper. A refused collision (mod, or vanilla with the switch off) logs one INFO line per label and run naming the owner and the `plugin:label` way in, instead of the old WARN. An opt-in override of a mod command logs one INFO line.
7. **Reload.** In `/reload` the new dispatcher is built and `RegisterCommandsEvent` fires first, and the functions of the data packs compile their commands afterwards (verified in `ReloadableServerResources`: the `Commands` are built in the constructor, `ServerFunctionLibrary` parses with that dispatcher as a reload listener). So the event only adds the plugin commands that shadow nothing; the overlays are published at the end of the reload (`OnDatapackSyncEvent` without a player, on the main thread), and a function compiled by a reload binds to the vanilla node exactly as one compiled at boot, before the plugins enable. A mod or datapack that parses a command line at run time (`performPrefixedCommand`, KubeJS `runCommand`, FTB Quests command rewards) reaches the plugin command, as the owner's decision says; the shipped ATM10 pack content (`kubejs`, `config/ftbquests`, datapacks) uses none of the 22 labels EssentialsX shadows (`neovitae`, `advancement`, `tick`), mod jars were not scanned. Scoping the override to player-typed input is the option if a pack needs it.
8. **Parity.** With no plugin nothing changes: the seal copies the root's label names once per `Commands` construction, the overlay is empty, no node is added. The kill switch `eris.command-nodes=false` leaves the stock dispatcher, where origin is unknown and the mod rule applies to everything.

### 3. Known gaps

- **Visibility (resolved).** `CommandHandler#testPermissionSilent(CommandSenderBridge)` (default method, `true`; a `bridge-api` addition reviewed by `eris-architect`) is ANDed into the requirement of every plugin command node, shadowing or not, and the Paper binding answers it from `Command#testPermissionSilent`, as Paper's `BukkitCommandNode` does (javap-verified). A non-op no longer sees `/gamemode` in the sent tree and cannot parse it; a plugin that throws leaves the command visible. A provider grant on the node still wins, as for every Eris node.
- **Plugin against plugin.** `CommandBridge#register` now keeps the first registration of a label (it replaced the previous one), as Paper does; the later plugin's `plugin:label` still works.
- **Argument completion (resolved).** The greedy `args` child asks `CommandHandler#complete` ([ADR-041](041-plugin-command-argument-completion.md)); the origin rules above decide whose completions a label gives.
- **Bukkit side.** `ErisServer#dispatchCommand` goes straight to the `SimpleCommandMap`, so `Bukkit.dispatchCommand(sender, "gamemode x")` reaches the plugin even when a mod owns the name on the Brigadier side. A client-typed line follows the rule above. Aligning the two is a `versions/*/paper` change.
- **`commands.yml` aliases** are not implemented.

### 4. Tests

`SameNameOverlayTest` and `CommandPolicyTest` (unit); `SameNameCommandGameTests` (live server): origin seal by the Mixin, plugin beats vanilla through the Brigadier path (`dispatcher.execute`, the line a client sends), `/minecraft:gamemode` really runs vanilla, the namespaced way in, label completion, the client tree with and without the plugin, restore by identity on unregistration, separate permission nodes, a redirect (`xp`), mod beats plugin, both config switches through the real file, and the new dispatcher after `/reload`. System test: `EssentialsDifferentialTest#aClientTypedGamemodeReachesEssentialsOnPaperAndOnEris` sends a `chat_command` packet.

ATM10 (468 mods, `mixin.debug.verify`): `Atm10PluginsTest` passes with FTB Ranks counting 4939 command nodes with and without plugins (the second `CommandsMixin` target coexists with FTB Ranks' own Mixin on `Commands.<init>`); `Atm10Test` shows no extra line and no new problem in the Eris boot against official NeoForge, with one line that comes and goes (`Astral Sorcery: Finished loading patreon effects.`): it is logged only when the mod's own daemon thread downloads `https://hellfiredev.net/rewards.json`, which also fails on official NeoForge (1 of 13 saved official boots), so the MODPACK profile now masks exactly that line (`LogNormalizer`).

### 5. Consequences and contract changes

- `CommandBridge#register` keeps the first registration of each name (it used to replace it), as Paper does; the contract is spelled out in its Javadoc and covered by `CommandBridgeContract` in `bridge-api`.
- When the first owner A is disabled while B stays enabled, B does not receive A's bare label: `Command#unregister` on Paper only clears the command's own entries (javap), so Eris does the same and B keeps its `plugin:label`. `theFirstPluginKeepsALabel` covers it.
- `CommandHandler#testPermissionSilent` hides a plugin command from a sender the plugin refuses, in the tree and in parsing, for plugin nodes only; a provider grant (`canUse`) still wins. It is asked only from the plugin node's own requirement, never by the A.8 permission walk, and every sender type (player, console, command block, function) has a bridge wrapper.

## Amendment A: `minecraft:<label>` for every vanilla command

Replaces decision 3. A real server showed that the console answered "Unknown or incomplete command" to `minecraft:fill`, `minecraft:op`, `minecraft:difficulty` and `minecraft:gamerule` unless a plugin shadowed the label. Paper adds `minecraft:<name>` for every root child at the end of `Commands.<init>`, and server owners, scripts and plugins rely on it.

1. **What gets a name.** While the plugin binding exists, the overlay holds `minecraft:<label>` for every label sealed as vanilla's, shadowed or not, with the shape of `ErisRootNode#alias` (command and requirement of the end of the redirect chain, a redirect to it, the permission node of the target). A name the registered tree already holds is left alone. A vanilla label that a mod extended has one too, and it reaches what the mod added; `ownerOf("minecraft:x")` is the owner of `x`. Commands of mods and NeoForge get none, which differs from Paper's "every root child". The `mod:<label>` of an opted-in mod override stays as before.
2. **When.** Published when the bridge is complete and again at the end of every `/reload`, followed by a resend of the command tree even when no label is shadowed. Never from `RegisterCommandsEvent`, so the functions of the data packs compile against the plain tree. A function or data pack that writes `minecraft:<label>` therefore still fails to load, as on NeoForge and unlike on Paper. Closing the bridge publishes an empty overlay.
3. **Parity.** A server without plugin jars never creates the bridge: no node, no listener, the stock child lookups. With plugins the client's command tree and the vanilla `/help` list the extra names, and a mod that reads the parsed root literal of such a line sees `minecraft:<label>`. The cost is paid on command parsing and tree sending only, none per tick.
4. **Configuration.** `spigot.yml commands.send-namespaced` (`[spigot.commands] send-namespaced`, ADR-032) is still only reported to plugins: `false` does not hide the names from the client's tree.
5. **Tests.** `SameNameCommandGameTests`: the console runs and parses the names with no plugin command, every sealed label has one, a redirect (`tp`) runs, a non-operator is refused, a mod's addition is reached, the names return after a reload and `close()` restores the earlier tree.
