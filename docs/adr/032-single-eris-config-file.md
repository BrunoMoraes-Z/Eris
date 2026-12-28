# ADR-032: One Eris config file in the server root; no `bukkit.yml`

- Status: Accepted (owner decisions of 2026-12-20, see "Owner decisions")
- Date: 2026-12-20
- Amendment A (same day): Bukkit/Spigot/Paper config views and keys, see the end of this file
- Relates to: ADR-017 (remap keys), ADR-021 (spark), ADR-022 Amendment C (`setSpawnRadius`; **changed here**), ADR-023 (`commands.toml`), ADR-024 (legacy rewrite), ADR-026 (`libraries.toml`), ADR-028/031 (`[plugins.veto]`), ARCHITECTURE 7.3 and 9.4
- Evidence tags: **[verified]** read in this repository; **[to verify]** at implementation.

## Context

Eris settings live in four places today **[verified]**:

| File | Keys | Read by |
|---|---|---|
| `eris.toml` `[spark] enabled` | bundled spark | bootstrap `SparkOffer` -> `ErisSettings.parse` (hand-rolled line parser, `TomlLines`) |
| `eris.toml` `[plugins] remap-spigot`, `remap-spigot-paper-jar` | ADR-017 | bootstrap `PaperMappingsProvider` (`ErisSettings`); binding `ErisToml.pluginsFlag` re-reads `remap-spigot` |
| `eris.toml` `[plugins] reflection-remap`, `legacy-api-rewrite` | ADR-017/024 | Paper binding only (`ReflectionRedirects`, `LegacyApiRewriter`, `ErisToml`), three more hand-rolled readers |
| `eris.toml` `[plugins.veto]` `blocks, interact, entities, inventory, chat, world` | ADR-031 | platform hooks |
| `eris.toml` `[plugins.veto.values]` `blocks, interact, entities, damage, chat, world` | ADR-031 Amendment A | platform `VetoSettings` |
| `config/eris/commands.toml` `plugin-overrides-vanilla`, `plugin-overrides-mod` | ADR-023 | platform `CommandPolicy` (FML/NightConfig) |
| `config/eris/libraries.toml` `mirror`, `connect-timeout-seconds`, `request-timeout-seconds`, `offline`, `allow-insecure` (the complete list, read from `LibrarySettings`) | ADR-026 | platform `LibrarySettings`, handed to the binding via `PluginBinding` |
| `config/eris/nms-plugins.txt` (one plugin name per line) | ADR-013 | plugin-runtime `NmsGrants` |
| `bukkit.yml` `settings.spawn-radius` (written only by `setSpawnRadius`, never read back) | ADR-022 C | `ErisServer#setSpawnRadius` via Bukkit `YamlConfiguration` |

Banner and metrics switches are named in ARCHITECTURE 7.3 and 9 but are not read by any code yet.

Problems: three files and two directories for one product, four copies of a TOML line parser (bootstrap, `ErisToml`, `LegacyApiRewriter`, `ReflectionRedirects`), and a `bukkit.yml` that Eris creates only as a side effect of one setter.

## Question and decision

The owner asks for one `eris.yml` next to `server.properties` holding everything Eris, including Bukkit-side options.

**Decision: yes to one file holding all Eris settings, yes to Bukkit-side options living in it, no to YAML. The file stays `eris.toml` (TOML).** `bukkit.yml` is not created and not read.

### Why one file: yes
Fewer places to look, one parser, one migration, one place where defaults are written and commented. Nothing here changes game behaviour: the file is data, read by code that already exists.

### Why TOML, not `eris.yml`
1. The bootstrap reads the file before NeoForge starts and must stay dependency-minimal (CLAUDE.md, ARCHITECTURE 14: "the bootstrap keeps its dependencies minimal"). It already parses TOML with ~60 lines and no library **[verified]**. YAML needs SnakeYAML (about 330 KB) in the bootstrap or a hand-written YAML subset, which is a worse trap than TOML's (indentation, anchors, `yes/no/on/off` as booleans, `1.10` as a float).
2. The platform side already reads TOML through FML's NightConfig, so the mod side needs nothing new; the Paper binding has Bukkit `YamlConfiguration` but must not be the only reader.
3. Every existing Eris user, test (`TestEnvironment`, `ParityTest`, `SparkBundledTest`, ...) and doc already says `eris.toml`; renaming costs a breaking change for nothing.
4. NeoForge mod authors and Eris's own config conventions (`neoforge.mods.toml`, `config/*.toml`) are TOML. Paper users who miss YAML are served by the plugin-visible side, which is unchanged: `plugins/<name>/config.yml`.

Cost of the alternative, for the record: SnakeYAML in the bootstrap (new dependency, shading, licence line in `THIRD-PARTY.md`) plus a comment-preserving writer. Not worth it.

### What a plugin can see of `bukkit.yml`
Plugins use `Bukkit`/`Server` API, not the file. WorldEdit's `SpigotConfig` probe is a class probe, not a file read; EssentialsX, WorldGuard, GriefPrevention, Vault and ChestShop read server state through the API **[to verify per plugin by grep of the released jars; the evidence here is from the Paper API surface, not from each plugin's source]**. Paper itself only backs these `Server` members with `bukkit.yml`: `getSpawnRadius` (not used for reads by Eris; ADR-022 C), `getAllowEnd`/`getAllowNether`-style flags, `getConnectionThrottle`, `getTicksPer*`, `getWarningState`, `getCommandAliases` (`commands.yml`). Eris answers each from game state or a fixed default today; this ADR gives them a home, it does not require them to exist.

A plugin that reads `bukkit.yml` directly as a file (rare, and unsupported by Paper's own contract) finds no file. If one turns up in the compatibility table, a generated read-only `bukkit.yml` view is a later, separate ADR. Not built speculatively.

## File layout (`<server>/eris.toml`)

Created on first start with every key present, at its default, each preceded by a comment. Unknown keys and tables are preserved and ignored (WARN once per unknown key under a known table). A missing key means its default.

| Table.key | Type | Default | Reader | Meaning |
|---|---|---|---|---|
| `[spark] enabled` | bool | `true` | bootstrap | Offer the bundled spark (ADR-021). |
| `[plugins] remap-spigot` | bool | `true` | bootstrap, binding | Remap Spigot-mapped plugins (ADR-017); `false` never fetches the Paper mappings. |
| `[plugins] remap-spigot-paper-jar` | string | `""` | bootstrap | Local Paper jar to read mappings from; relative to the server directory. |
| `[plugins] reflection-remap` | bool | `true` | binding | Reflection redirects (ADR-017). |
| `[plugins] legacy-api-rewrite` | bool | `true` | binding | Legacy API class rewrite (ADR-024). |
| `[plugins] essentials-nbt-createkit` | bool | `true` | binding | EssentialsX `/createkit` stores items as NBT (ADR-061). |
| `[plugins] create-worlds` | bool | `false` | platform | Plugins may create and unload worlds (ADR-068). Reserved until that is built. |
| `[plugins] nms-plugins` | array of string | `[]` | plugin-runtime | NMS grant list (ADR-013); replaces `nms-plugins.txt`. |
| `[plugins] paper-identity` | array of string | `[]` | platform -> plugin-runtime | Plugins told that the server is Paper (ADR-035 item 2); matched like `nms-plugins`. |
| `[plugins] nms-auto` | bool | `true` | binding | Decide the NMS grant from the curated database, then a bytecode scan (ADR-036); `false` means only `nms-plugins`. |
| `[plugins] nms-deny` | array of string | `[]` | binding | Never granted; wins over `nms-plugins` and the database (ADR-036). |
| `[plugins] paper-identity-auto` | bool | `true` | binding | Let the curated database turn the Paper identity on for a verified jar; never inferred from bytecode (ADR-036). |
| `[plugins] paper-identity-deny` | array of string | `[]` | binding | Never told it is Paper; wins over `paper-identity` and the database (ADR-036). |
| `[plugins.veto] blocks, interact, entities, inventory, chat, world` | bool each | `true` | platform | A plugin's cancel is final per domain (ADR-031). |
| `[plugins.veto.values] blocks, interact, entities, damage, chat, world` | bool each | `true` | platform | A plugin's value edit is final per domain (ADR-031 Amendment A). |
| `[commands] plugin-overrides-vanilla` | bool | `true` | platform | ADR-023. |
| `[commands] plugin-overrides-mod` | bool | `false` | platform | ADR-023. |
| `[libraries] offline` | bool | `false` | platform -> binding | Use only `.eris/plugin-libraries` (ADR-026). |
| `[libraries] allow-insecure` | bool | `true` | platform -> binding | Allow non-local plain-HTTP repositories, as Paper does (ADR-026, owner decision 2026-12-20). |
| `[libraries] mirror` | string | `""` | platform -> binding | http(s) URL replacing Maven Central (ADR-026). |
| `[libraries] connect-timeout-seconds` | int | `10` | platform -> binding | ADR-026. |
| `[libraries] request-timeout-seconds` | int | `180` | platform -> binding | Owner decision 2026-12-20 (resolver default is 30 minutes). |
| `[diagnostics] skin` | bool | `false` | platform `SkinDiagnostic` | Opt-in log of the skin data sent to each connection (presence and short hashes, never the values). Added 2026-12-26. |
| `[bukkit] spawn-radius` | int | absent (key commented out) | binding | The value `Server#setSpawnRadius` stores. Absent means "never set". |
| `[bukkit]` other keys | | none now | binding | Added by later ADRs only when a real `Server` member needs a stored value. |

Not added now: `banner`, `metrics` (no reader exists; each lands with its feature).

Rules:
- Bootstrap-time keys (`[spark]`, `[plugins] remap-*`) are the only ones the bootstrap reads; all others are read once when the platform or the binding starts, as today. Restart to apply, as today.
- **No-plugin parity:** every `[bukkit]` key is read only by the Paper binding, which does not start without plugins. A server with no plugins ignores the section; creating the file is the only effect, like `plugins/`.
- Defaults on disk equal defaults in code; a test asserts it.

## ADR-022 Amendment C: changed

`ErisServer#setSpawnRadius` no longer writes `bukkit.yml`. It writes `[bukkit] spawn-radius` in `eris.toml` through the one line-preserving editor (below). `getSpawnRadius` still answers the live game value, so the semantics Amendment C approved (no game mutation, no threading rule) are unchanged. ADR-022 gets a one-line pointer to this ADR.

## One reader, one writer

The four hand-rolled parsers collapse into one small class `ErisConfigFile` (parse to a flat `table.key` -> raw value map; typed getters with the fallback rule of `ErisToml`; `set(table, key, value)` that edits the file line by line). It is not premature: it replaces four existing copies **[verified]**. Placement: a pure-Java class with no Minecraft or NeoForge import; it must be reachable from `bootstrap-core`, the platform and the Paper binding. `eris-meta` is the candidate; the server-loader-engineer confirms the module dependency graph and ArchUnit rules allow it, otherwise it stays in `bootstrap-core` and the platform and binding gain that one dependency (architect review before merge).

`set` guarantees: the file is rewritten in a temp file then moved atomically; comments, blank lines and key order are untouched; an existing key's line is replaced in place (a trailing comment on that line is kept); a missing key is inserted at the end of its table, a missing table appended; any parse failure leaves the file unchanged and logs SEVERE. A hand-rolled TOML subset covers scalars, strings and flat arrays only; anything else is left alone, not interpreted.

## Migration

Auto-migrate once, no dual reading (two live sources for one key is the bigger stability risk; the project is pre-release):

1. First start: if `config/eris/commands.toml`, `config/eris/libraries.toml` or `config/eris/nms-plugins.txt` exist, the bootstrap (it runs first) appends the matching tables to `eris.toml`, creating it if absent. Existing keys in `eris.toml` win over the old file.
2. Each migrated file is renamed to `<name>.migrated` (never deleted) and one `[Eris] INFO migrated config/eris/<name> into eris.toml` line is printed.
3. A pre-existing `bukkit.yml` is left alone and never read. If it contains `settings.spawn-radius` the INFO line says it is ignored.
4. Failures (read-only directory, malformed old file) print one WARN, change nothing and leave the old file in place. **Amended after review:** nothing reads the old files any more (tracks 2 and 3 read only `eris.toml`), so the WARN says the old file's settings are NOT applied until it is fixed or copied into `eris.toml` by hand; the migration is retried at every start. The order is write `eris.toml` first, rename second, so a crash between the two loses nothing (the next start finds every key present, writes nothing and completes the rename). A name already taken by an older `*.migrated` is never overwritten: `*.migrated.1`, `.2`, ...
5. A server with no old files and no `eris.toml` just gets the commented default file.

The migration code and the old-file readers are removed after one release.

## Alternatives

- **`eris.yml` with SnakeYAML in the bootstrap.** Rejected above (dependency, writer cost, no behavioural gain).
- **Split: keep `eris.toml` for the bootstrap, add `eris.yml` for runtime.** Rejected: that is two files, the opposite of the goal.
- **Keep `bukkit.yml` as the store for Bukkit options.** Rejected: Eris would own a file whose format and keys are Paper's; users would expect the full Paper key set.
- **Generated read-only `bukkit.yml` view.** Deferred until a real plugin needs it.

## Reference projects

Arclight and Mohist ship their own `*.yml`/`*.conf` and still generate `bukkit.yml`; Magma and Youer do likewise. Adopted: one product file. Avoided: carrying Paper's file set (`bukkit.yml`, `spigot.yml`, `paper-*.yml`), which Eris does not implement.

## Impact

- `bootstrap-core`/`eris-meta`: `ErisConfigFile`, `ErisSettings` built on it, template writer, migration.
- `bootstrap`: first-start create and migration step before `SparkOffer`; unchanged order of log lines otherwise.
- `versions/*/platform`: `CommandPolicy`, `LibrarySettings`, veto reads switch to `[commands]`, `[libraries]`, `[plugins.veto]` of `eris.toml`.
- `plugin-runtime`: `NmsGrants` reads `[plugins] nms-plugins`; `LibraryConfig` unchanged (data comes through `PluginBinding`).
- `versions/*/paper`: delete `ErisToml` and the two inline readers; `setSpawnRadius` uses `ErisConfigFile#set`.
- Docs: ARCHITECTURE 7.3, 9.4 command paragraph and the `config/eris/*.toml` mentions, ADR-013/023/026 pointers, README config section.

## Risks

- A write during a config edit by the admin: the temp-and-move write can lose a concurrent hand edit. Mitigation: `setSpawnRadius` is rare; re-read immediately before writing.
- Windows: atomic move over an open file. Test on Windows (`ATOMIC_MOVE` fallback to replace).
- Comment-preservation is for the supported subset only; exotic TOML (multi-line strings, inline tables) is left untouched, not rewritten.

## Owner decisions (2026-12-20)

1. **Format and name:** TOML, as recommended: one `eris.toml` in the server root, next to `server.properties`. No YAML.
2. **Comments are part of the contract:** the default file Eris writes on first start carries a comment above every key and every table, stating what the key does, its type, the allowed values or range, the default, and an example where useful. A key added later must ship with its comment; the defaults-on-disk test also checks that every key in the written file has a comment line directly above it.
3. **`bukkit.yml`:** absent (the default), pending the plugin scan recorded under "Still to verify"; a generated read-only view is added only if a real plugin needs it.
4. **`nms-plugins.txt`:** folded into `[plugins] nms-plugins` (the default), migrated once like the other files.

**Amendment after review: `[plugins.veto]` is not written yet.** No code reads it until ADR-031 is implemented, and "a key is added when its reader exists", so the six keys are not in the default file; `ErisConfigDefaults` keeps their constants for ADR-031. The file also accepts a leading UTF-8 BOM (ignored on read, kept on write), keeps each line's own line end, and a table header the parser does not understand (`["spark"]`, `[[x]]`) makes `set` on that table fail instead of appending a duplicate.

## Tracks and acceptance

1. **server-loader-engineer** (`bootstrap-core`/`eris-meta`, `bootstrap`): `ErisConfigFile` (parse, typed getters, `set`), default-file writer with comments, migration, `ErisSettings` on top. Tests: parser table (comments, quotes, arrays, unknown keys, bad types -> `UsageError` for bootstrap keys); `set` keeps comments and order, replaces in place, inserts key and table, leaves file unchanged on failure; defaults-on-disk equal defaults-in-code; migration (old file present, key conflict, read-only dir, idempotent second start, `.migrated` rename); first-start with no files; Windows move.
2. **neoforge-platform-engineer** (`versions/*/platform`): switch `CommandPolicy`, `LibrarySettings`, veto reads. Tests: existing `SameNameCommandGameTests`/library tests re-pointed at `eris.toml`; veto defaults unchanged; no-plugin parity (`ParityTest`) green.
3. **paper-plugin-engineer** (`plugin-runtime`, `versions/*/paper`): delete the duplicate readers, `NmsGrants` on the new key, `setSpawnRadius` -> `[bukkit] spawn-radius`. Tests: set/get round trip (`getSpawnRadius` still the game value), file keeps comments, no `bukkit.yml` created, a plugin calling the setter under concurrent calls.
4. **stability-perf-engineer:** system test `ParityTest` and `SparkBundledTest` updated; a startup-time check that the config read adds no measurable cost.

Dependency rules (ARCHITECTURE 6.2) are unchanged: the shared class has no Minecraft, NeoForge or Paper import.

---

# Amendment A (2026-12-20): what plugins read of `bukkit.yml`, `spigot.yml`, `commands.yml`, `permissions.yml`, `paper-*.yml`

- Status: **Accepted** (owner rule, 2026-12-20: prefer `eris.toml` for everything; generate a file on disk only when evidence shows a plugin needs it; `eris.toml` is always the source of truth)
- Evidence: a dedicated study of Bukkit/Spigot/Paper config files (2026-12-20), cited below as "per the study (2026-12-20)"; its per-plugin permalinks are in the study report and are not copied here. **[verified]** here: `javap` on `paper-1.21.1.jar` build 133 and the defaults Paper generated in `local/systemtest/servers/diff-hello-paper/`.
- Relates to: ADR-014 (permission bridge), ADR-023 (same-name commands), ADR-011 (licence and code reuse), ARCHITECTURE 3 (non-goals: Velocity, BungeeCord), 6.2 (dependency rules)

## A.1 Findings that drive the decision

1. **Plugins do not read these files from disk.** Nearly every read goes through `Server.Spigot#getConfig`, `getBukkitConfig`, `getSpigotConfig` and `getPaperConfig`, each a `YamlConfiguration` (per the study (2026-12-20)). Paper's own wiring **[verified, javap on `CraftServer$5`]**: `getConfig` and `getSpigotConfig` return the static `SpigotConfig.config`; `getBukkitConfig` returns `CraftServer.configuration`; `getPaperConfig` returns `PaperConfigurations#createLegacyObject`, a merged in-memory tree whose world part sits under the literal key `__________WORLDS__________` (children `__defaults__` and one section per world; the constant is in the class file).
2. **Keys plugins actually read** (per the study (2026-12-20)): proxy detection (`settings.bungeecord`, `settings.velocity-support.enabled`, `proxies.velocity.enabled`) by Geyser, SkinsRestorer, AuthMe, LibreLogin, VentureChat; LibreLogin disables itself when one is true, and LibreLogin and OldCombatMechanics call the getters with **no null guard**. Also `messages.unknown-command`, `world-settings.*.entity-tracking-range.players` (InteractionVisualizer), `world-settings.*.hunger.regen-exhaustion` (OldCombatMechanics), `settings.attribute.*.max` (EliteMobs reads, raises and saves it). BedWars1058 writes `commands.send-namespaced` and saves `spigot.yml`. PaperTweaks and YVanish read `getPaperConfig()` under `__________WORLDS__________.<world>`.
3. **One real disk dependency:** PlotSquared writes `bukkit.yml` `worlds.<name>.generator` and Multiverse-Core reads it (per the study). It matters only once Eris supports custom world generators.
4. **Today these throw `UnsupportedOperationException` in `ErisServer`:** `getAllowEnd`, `getAllowNether`, `getConnectionThrottle`, `getSpawnLimit` and family, `getTicksPer*`, `getCommandAliases`, `getShutdownMessage`, `getIdleTimeout`, `getPermissionMessage`, `getWarningState` (called by `JavaPluginLoader` for `@Warning` events) and `spigot()` with its `get*Config`. This is the first work item of the paper track.

## A.2 Decision

1. `bukkit.yml`, `spigot.yml`, `commands.yml`, `permissions.yml`: **`eris.toml` only**. Eris neither creates, reads nor deletes them.
2. `paper-global.yml`: only `[proxy]` and `[messages]` live in `eris.toml`. `paper-world-defaults.yml`: ignored as a file; its values are served from memory only (A.5).
3. `bukkit.yml` `worlds.<name>.generator`: **read-write file, authoritative** (owner exception, A.11; ADR-033 Proposed). Not a generated view.
4. **Proxy support stays a non-goal (ARCHITECTURE 3).** The `[proxy]` keys are flags served to plugins and nothing more. Eris has no forwarding: enabling either one logs one WARN at start ("[Eris] proxy flag enabled but Eris performs no proxy forwarding; plugins will believe it does"). Both default to `false`, which is what makes LibreLogin and the others behave as on a standalone server.

## A.3 Final layout (adds to the table of ADR-032; existing rows unchanged)

"Effect": **served** = the value is returned to plugins and changes nothing in the game, vanilla or NeoForge (mod parity first); **acts** = changes plugin-side behaviour only. No key here changes a game rule. Names are kebab-case TOML; the YAML views of A.5 map them to the Paper path in the "View path" column. Defaults equal Paper 1.21.1's generated values **[verified]**.

| Table.key | Type | Default | Effect | View path (A.5) |
|---|---|---|---|---|
| `[bukkit] allow-end` | bool | `true` | served (the End stays as the game has it) | bukkit `settings.allow-end` |
| `[bukkit] connection-throttle` | int ms | `4000` | served | bukkit `settings.connection-throttle` |
| `[bukkit] shutdown-message` | string | `"Server closed"` | served (vanilla stop is untouched) | bukkit `settings.shutdown-message` |
| `[bukkit] deprecated-verbose` | `"default"`, `"true"`, `"false"` | `"default"` | acts: picks the `WarningState` that `getWarningState` returns | bukkit `settings.deprecated-verbose` |
| `[bukkit] update-folder` | string | `"update"` | served | bukkit `settings.update-folder` |
| `[bukkit] minimum-api` | string | `"none"` | served | bukkit `settings.minimum-api` |
| `[bukkit] spawn-radius` | int | absent (commented) | served (ADR-032 as is) | none |
| `[bukkit.spawn-limits] monsters, animals, water-animals, water-ambient, water-underground-creature, axolotls, ambient` | int | `70, 10, 5, 20, 5, 5, 15` | served | bukkit `spawn-limits.*` |
| `[bukkit.ticks-per] animal-spawns, monster-spawns, water-spawns, water-ambient-spawns, water-underground-creature-spawns, axolotl-spawns, ambient-spawns, autosave` | int | `400, 1, 1, 1, 1, 1, 1, 6000` | served | bukkit `ticks-per.*` |
| `[proxy] bungeecord` | bool | `false` | served, WARN when `true` | spigot `settings.bungeecord` |
| `[proxy.velocity] enabled` | bool | `false` | served, WARN when `true` | paper `proxies.velocity.enabled`, spigot `settings.velocity-support.enabled` |
| `[proxy.velocity] online-mode` | bool | `true` | served | paper `proxies.velocity.online-mode`, spigot `settings.velocity-support.online-mode` |
| `[proxy.velocity] secret` | string | `""` | served, never written back (A.4) | paper `proxies.velocity.secret`, spigot `settings.velocity-support.secret` |
| `[messages] no-permission` | string (MiniMessage) | Paper's generated text | served: `getPermissionMessage` | paper `messages.no-permission` |
| `[spigot] restart-script` | string | `"./start.sh"` | served | spigot `settings.restart-script` |
| `[spigot.messages] unknown-command, whitelist, server-full, outdated-client, outdated-server, restart` | string | Paper's generated texts | served (vanilla texts are not replaced) | spigot `messages.*` |
| `[spigot.commands] send-namespaced` | bool | `true` | served | spigot `commands.send-namespaced` |
| `[spigot.commands] replace-commands` | array of string | `["setblock","summon","testforblock","tellraw"]` | served | spigot `commands.replace-commands` |
| `[spigot.attribute] max-absorption, max-health, movement-speed, attack-damage` | float | `2048.0` each | served (vanilla attribute clamps still apply; Eris does not raise them) | spigot `settings.attribute.<maxAbsorption, maxHealth, movementSpeed, attackDamage>.max` |
| `[commands] ignore-vanilla-permissions` | bool | `false` | served (enforcement, if ever wanted, is an ADR-014 amendment) | bukkit `commands`-level key `ignore-vanilla-permissions` |
| `[commands] command-block-overrides` | array of string | `[]` | served | bukkit `command-block-overrides` |
| `[commands.aliases]` | free table: alias = array of string | `icanhasbukkit = ["version $1-"]` | **acts**, see A.6 | commands `aliases` |
| `[permissions] load-before-plugins` | bool | `true` | **acts**, see A.7 | paper `settings.load-permissions-yml-before-plugins` |
| `[permissions.nodes."<node>"] description, default` | string, string | `""`, `"op"` | **acts**, see A.7 | permissions `<node>.*` |
| `[permissions.nodes."<node>".children]` | free table: `"<child>" = bool` | none | **acts** | permissions `<node>.children` |

Notes:
- `[commands]` already holds `plugin-overrides-vanilla` and `plugin-overrides-mod` (ADR-023); the new keys join them.
- `allow-nether` and the idle timeout are **not** keys: `getAllowNether` and `getIdleTimeout` answer the live game value from `server.properties` (`allow-nether`, `player-idle-timeout`), as ADR-022 does for the spawn radius. One source per value.
- `[proxy.velocity] online-mode` defaults to `true` (Paper's value) because it is only served; the two enable flags are the ones that default to `false`.
- Open-ended tables (`[commands.aliases]`, `[permissions.nodes.*]`) are exempt from the "WARN once per unknown key" rule of ADR-032.
- Anything not in the table is not configurable. It is still **readable** from the in-memory views through fixed defaults (A.5). Promoting such a key into `eris.toml` needs evidence of a plugin that writes or depends on a changed value, recorded as a further amendment.

## A.4 In-memory writes by plugins

`getConfig().set(...)` followed by `save(...)` is routine (EliteMobs, BedWars1058; per the study). Decision:

1. Each of the four getters returns one process-wide `YamlConfiguration` subclass instance per view (`bukkit`, `spigot`, `paper`; `getConfig` and `getSpigotConfig` share the spigot one, as on Paper). `set` mutates memory only and is visible to every plugin until restart. Nothing reaches disk on `set`.
2. The subclass overrides `save(File)`, `save(String)` and `saveToString` is left alone. **`save` never writes a YAML file** (so no stray `spigot.yml` appears) and never throws. Instead it computes the keys of the view that are **mapped** in A.3 and whose value now differs from `eris.toml`, type-checks each (a wrong type logs one WARN and skips that key), and persists the rest through `ErisConfigFile#set` (line-preserving, comment-keeping, atomic, as specified above). Unmapped keys stay memory-only and are dropped at restart.
3. **Never written back:** the whole `[proxy]` table (a plugin must not flip a proxy flag or leak or overwrite a secret into `eris.toml`) and all of `[permissions]`. A write to them stays in memory and one INFO names the key.
4. Written values apply to the **served** value at once and to the next start for everything else. Because every written key is served-only, a write can never alter the game; a plugin that raises `settings.attribute.maxHealth.max` and finds vanilla still clamps it is the same outcome as on a NeoForge server without Eris.
5. `ErisConfigFile#set` is called under one lock (plugins may save from async tasks). A failure to write (read-only directory, parse error) is one WARN; the in-memory value stays.

## A.5 The views and the served defaults

- Binding-only (`versions/*/paper`, which may use Bukkit YAML). Built lazily at the first `spigot()` or `getBukkitConfig` call, so a server with no plugins builds nothing.
- Each view starts from a **fixed defaults tree** embedded in the binding jar as a resource (`served-defaults/bukkit.yml`, `spigot.yml`, `paper-global.yml`, `paper-world-defaults.yml`), then the mapped `eris.toml` keys overlay it. The fixed trees hold values only (numbers, strings, booleans, no comments, no code), taken from the files Paper 1.21.1 generated in `diff-hello-paper/`; they exist so that unguarded reads (LibreLogin, OldCombatMechanics) never meet `null` or a silent `0` where Paper has a real default. `paper-world-defaults.yml` is therefore **served, not read**: no such file is ever consulted. The licence position for copying generated default values is recorded under ADR-011 by the paper track (values are facts, no code is copied).
- World sections: `getPaperConfig` mirrors `createLegacyObject`: `__________WORLDS__________` with `__defaults__` plus one section per currently loaded world (a copy of the defaults); the spigot view mirrors `world-settings.default` plus one section per world the same way. This shape must be re-verified with `javap` (done for the getter wiring and the `__________WORLDS__________` and `__defaults__` constants; the exact nesting of the per-world sections is **[to verify]** with `createLegacyObject` bytecode or a Paper boot dump) before the test asserts it.
- Per-world values are identical for every world and not configurable (served only).

## A.6 `commands.yml` aliases

`[commands.aliases]` entries are loaded into the `CommandMap` as `FormattedCommandAlias` when the plugin runtime registers its commands, at the point Paper calls `registerServerAliases` (after the `POSTWORLD` plugins; **[verified]** in `CraftServer.enablePlugins` bytecode). `getCommandAliases` returns the table as `Map<String, String[]>`; `reloadCommandAliases` re-reads only `[commands.aliases]` from `eris.toml` and re-registers. The ADR-023 policy applies to an alias as to any plugin command: a label of a **vanilla** command yields to the alias when `plugin-overrides-vanilla` is true; a label of a **mod** command keeps the mod (the alias is skipped with one WARN) unless `plugin-overrides-mod` is true; an alias never replaces another plugin's command. Whether Bukkit's `registerServerAliases` itself skips a label that is already known is **[to verify]** with `javap` on `SimpleCommandMap` before coding; Eris's rule above wins either way. Alias targets are checked by the target commands' own permissions. The default `icanhasbukkit` alias is Paper's.

## A.7 `permissions.yml` and ADR-014

`[permissions.nodes."<node>"]` entries are registered with `PluginManager#addPermission` (so they are PLUGIN-owned nodes in the ADR-014 bridge, with `PermissionDefault` from `default` = `"true"`, `"false"`, `"op"`, `"not op"` and `children` as given). Paper reads `permissions.yml` before the `STARTUP` plugins when `load-permissions-yml-before-plugins` is true and after the `POSTWORLD` plugins otherwise **[verified]** (`CraftServer.enablePlugins` calls `loadCustomPermissions` at both points under that flag), so `[permissions] load-before-plugins` copies the flag and defaults to `true`.
- **ADR-014 coordination:** ADR-014 decision 4 registers `PermissionNode`s for plugin nodes known **before** `PermissionGatherEvent`. With `load-before-plugins = true` (the default) the toml nodes are known in time; with `false` they are runtime registrations and only PLUGIN providers and FTB-style adapters see them, as already documented there. No change to the bridge contracts.
- A node already registered by a plugin's `plugin.yml` or by a MOD owner keeps its owner: the toml entry is skipped with one WARN (never overrides a mod node). Whether `addPermission` throws on a duplicate is **[to verify]** (`SimplePluginManager`), and the code catches it either way.
- `children` and quoted dotted table names (`[permissions.nodes."essentials.fly".children]`) need quoted-segment support in `ErisConfigFile`; see A.9.

## A.8 Stray files

A `bukkit.yml`, `spigot.yml`, `commands.yml`, `permissions.yml`, `help.yml` or `paper-*.yml` that exists (migrated from a Paper server, or created by a plugin through `saveResource` or a raw `File`) is **ignored**: never read, never merged, never deleted, never created by Eris. At start, only if the Paper binding is running, one INFO names the ones present ("ignored; Eris settings live in eris.toml, see ADR-032 Amendment A"). Migration step 3 of ADR-032 extends to all of them.

## A.9 Tracks

Track 1 (`ErisConfigFile` and the default writer, server-loader-engineer) stays as specified and is in progress on another branch. This amendment adds **Track 5**, owned by **paper-plugin-engineer**, started **after Track 1 merges** (the engineer rebases first and reads Track 1's final API; names below are by role, not guaranteed spelling).

1. **Adding keys without breaking Track 1's tests.** The default file and the comment-coverage and defaults-on-disk tests must both derive from **one declarative registry** of key specs (table, key, type, default, comment, plus table-level comments and the free-form tables) in the shared pure-Java module Track 1 chose. Track 5 **only appends specs to that registry** (key, default constant, comment text together, one commit per table group); it does not touch the writer, the template mechanism or the tests. Every typed read in the binding uses the registry's default constant, never a literal. The existing tests then cover the new keys automatically: a spec without a comment fails the build, as does a written default that differs from the code default. The comment of each key states purpose, type, allowed values and default (owner decision 2 above). If Track 1 shipped a text template instead of a registry, the first step of Track 5 is a small architect-reviewed change that makes the template generated from the registry; Track 5 does not hand-edit a template.
2. **Free-form tables** (`[commands.aliases]`, `[permissions.nodes.*]`, their `children`) need registry support for "open table": a table comment, a commented-out example, and for aliases the one default entry with its own comment. They are exempt from the unknown-key WARN. If `ErisConfigFile` lacks quoted table segments or quoted dotted keys, Track 5 stops and asks for that extension in Track 1's class (no second parser in the binding; ADR-032's four-parsers problem must not return).
3. **Existing `eris.toml` files** are never rewritten to add new tables: a missing key means its default (ADR-032). The new tables appear only in newly created files. A "write the missing commented keys" command is left for later.
4. **Work order:** (a) make `ErisServer` stop throwing: `spigot()`, the four getters, `getAllowEnd`, `getAllowNether`, `getConnectionThrottle`, `getSpawnLimit` family, `getTicksPer*`, `getShutdownMessage`, `getIdleTimeout`, `getPermissionMessage`, `getWarningState`; (b) registry specs for `[bukkit*]`, `[proxy*]`, `[messages]`, `[spigot*]`, `[commands]`; (c) views and embedded defaults (A.5) and `save` write-back (A.4); (d) `[commands.aliases]`, `getCommandAliases`, `reloadCommandAliases` (A.6); (e) `[permissions]` (A.7); (f) stray-file INFO (A.8). `Spigot#restart` becomes a normal stop with one WARN (Eris cannot run `restart-script` reliably across wrappers; `restart-script` is served only).
5. **Tests:** every getter returns its default and its `eris.toml` override; the views contain the keys of A.1 with the right types and no `null`; the `__________WORLDS__________` shape (after the javap check); `set`+`save` round trip changes only mapped keys in `eris.toml`, keeps comments, writes no YAML file, never touches `[proxy]`; proxy flag `true` logs exactly one WARN; an alias over a vanilla label, over a mod label, over a plugin label (ADR-023 matrix); a `permissions.nodes` entry reaches `hasPermission` and the bridge, a duplicate is skipped with a WARN. A new `test-plugins` module `config-probe` performs the unguarded reads and the `set`/`save` calls of OldCombatMechanics, LibreLogin and EliteMobs style. No-plugin parity (`ParityTest`) stays green: nothing here runs without plugins.
6. **neoforge-platform-engineer:** no change expected; `CommandPolicy` (ADR-023) is consumed as is. **stability-perf-engineer:** startup-time check that the lazy views cost nothing with no plugins.

## A.10 Risks and still to verify

- A plugin that sees `proxies.velocity.enabled = true` behaves as if forwarding existed (broken auth). Mitigation: default `false`, the WARN, and `[proxy]` never written back.
- The embedded defaults can drift from a later Paper release; they are tied to 1.21.1 and regenerated per version (`versions/*/paper`).
- Per-world nesting of `createLegacyObject`, `SimpleCommandMap#registerServerAliases` skip rules and `SimplePluginManager#addPermission` duplicate behaviour: **[to verify]** with `javap` as marked above.
- `save` ignoring the target file is a deliberate deviation from `YamlConfiguration` semantics; a plugin that saves these objects and then re-reads the file it named finds no file (A.8). Not seen in the study.

## A.11 Owner exception: `bukkit.yml` `worlds` (2026-12-20, supersedes A.2 item 3 and part of A.8)

`eris.toml` is the source of truth for every setting **except one**: the `worlds` section of `bukkit.yml`. When that file exists it is **read-write and authoritative for `worlds.<name>.generator` and `worlds.<name>.biome-provider`**, because plugins (PlotSquared, Multiverse-Core) write it directly and the values change how a world is generated. Eris honours those writes and, when a plugin saves the bukkit view, writes only the `worlds` section back, preserving everything else. No other `bukkit.yml` key is read or written; A.8 "ignored" applies to the rest of that file. The design, Paper's verified reading path and the prerequisites are in ADR-033 (Proposed); the feature is future work, and until it exists the file is ignored with one INFO. A.4 item 2 is amended accordingly: `save` on the bukkit view writes the `worlds` section to `bukkit.yml` and everything else as before.

## Implementation notes, track 1 (server-loader-engineer)

**Placement: `eris-meta`, package `dev.brms.eris.meta.config`.** Checked against the rules: `bootstrap-core` is out (`noBootstrapImports` forbids `dev.brms.eris.bootstrap..` in the platform and the binding, and the class does file I/O); `eris-meta` is `CORE` profile, imports nothing, and no ArchUnit rule forbids `bootstrap-core -> eris-meta` or `paper -> eris-meta`. Two build edges are new: `bootstrap-core` has `api project(':eris-meta')`, and the paper binding has `implementation project(':eris-meta')` **and packs the `eris-meta` jar into the plugin layer** (the layer's parent gate serves only `dev.brms.eris.bridge.*` and `dev.brms.eris.plugin.*`, so without the copy the binding would not find the class at run time). The platform already ships `eris-meta` in the game layer. Two copies of a stateless utility in two layers are harmless; the class has no static state besides a write lock, which only serialises writes inside one layer's copy. Across the two copies the sibling `eris.toml.lock` file lock serialises the whole read-modify-write (5 s timeout, then the write fails and nothing is written); the temp-file-plus-move write only prevents torn files, not lost updates.

**Public API (`dev.brms.eris.meta.config`):**

- `ErisConfigFile.read(Path)`, `parse(String)`, `empty()`: never throw for bad content; `problems()` lists lines that were skipped. `entries()`, `tableLines()`, `contains`, `raw`, `unknownKeys()`.
- Typed getters, two families per type (`Boolean`, `Integer`/`int`, `String`, `StringList`): `getX(table, key)` returns an `Optional` and throws `ErisConfigFile.TypeMismatch` for a present key of the wrong type (the bootstrap turns it into a `UsageError`); `getX(table, key, fallback)` never throws.
- Writing: `ErisConfigFile.set(Path, table, key, Value)` and `apply(Path, List<Edit>)` return `false` and log `SEVERE` on logger `Eris` when they change nothing; `edited(String, List<Edit>)` is the pure form. `Value.ofBoolean/ofInteger/ofString/ofStringList/ofRaw`.
- `ErisConfigDefaults`: one constant per key (the fallbacks readers must use). `ErisConfigTemplate.defaultText()` and `writeIfAbsent(Path)`: the commented default file.

**Behaviour fixed by the tests.** A missing file passed to `set` is created from the commented default, so `[bukkit] spawn-radius` lands in a documented file. A key inserted into an existing file brings the template comment for known keys. The bootstrap creates the file, migrates and warns about unknown keys in `ErisConfigSetup`, only when the platform is on (`--eris-no-platform`, `--eris-prepare-only` and `--eris-verify` write nothing). Until tracks 2 and 3 land, the platform and the binding still read the old files, which the migration renames: land the tracks together.

## Track 1 sign-off (eris-architect)

**Ruling: option (b), with the tightening below. Two copies of `eris-meta` stay; the parent gate is not widened (rejects (a)); no `bridge-api` port is added (rejects (c)).**

Why (relies on ARCHITECTURE 6.1, 6.2, 7.3, 9.5 and `ParentPolicy.DEFAULT_SHARED_PREFIXES`):

- (a) would make `ErisConfigFile.set/apply` loadable from any plugin, so a plugin could rewrite `eris.toml` arbitrarily. The gate is the isolation contract of ADR-007; it stays `bridge.*`, `plugin.*` and log4j. The plugin-layer copy is visible to the binding only, and this is enforced, not assumed: the layer loader is a `URLClassLoader` over every layer jar and answers any class it holds, so the shared-prefix gate alone does not hide the copy. `PluginClassLoader` and `LibraryClassLoader` refuse every class under `dev.brms.eris.meta.` with `ClassNotFoundException` before they delegate to the parent (`ParentPolicy.hiddenClass`), and hide the matching resources (`getResource`, `getResources`, `getResourceAsStream`) under `dev/brms/eris/meta/`. The layer loader itself still serves the binding. `ParentPolicyTest` covers both the prefix list and the deny check.
- (c) is a larger `bridge-api` change for one utility, and the binding would still need to read the file, so it would not remove the copy. Premature (section 6.2: share only what exists twice and must be one).
- (b) fixes the real defect (lost update across copies) with no contract change.

**Static state audit of `eris-meta`.** `ErisConfigFile.WRITE_LOCK` is the only state that matters. `ErisVersion.CURRENT` is loaded from the copy's own class loader resource; both copies come from the same jar, so the values are identical. `Banner` and `BannerInfo` are pure. The constants in `ErisConfigDefaults` and the template are immutable. Rule: the plugin-layer copy must be the same build artifact as the game-layer copy (same `project(':eris-meta')`, never a separate version).

**Required code change to track 1 (server-loader-engineer).**

1. In `ErisConfigFile`, run the whole read-modify-write inside one critical section, `withWriteLock(Path file, ...)`: first the in-process `WRITE_LOCK` (kept, it serves callers inside one copy and avoids needless retries), then an OS lock on the sibling file `<file name>.lock` (that is `eris.toml.lock`, same directory), opened `CREATE, WRITE` and locked with `FileChannel.tryLock()`. The text to edit is read after the lock is held, not before. Used by `set`, `apply` and `applyOrThrow`; `edited(String, List)` stays pure.
2. Two copies live in one JVM and the JVM keeps one lock table for all of them, so a second `tryLock` from the other copy throws `OverlappingFileLockException` (it does not block). Treat that exception and a `null` result as "busy": sleep 10 ms and retry, up to 5 s in total. On timeout, behave like any failed write (`SEVERE` on logger `Eris` and `false`, or `EditFailure` for `applyOrThrow`); never write unlocked. Other `IOException` from creating the lock file also fails the write.
3. Never delete the `.lock` file (deleting it races and, on Windows, can fail while another process holds it). Create it with the same permissions as the directory allows; add `eris.toml.lock` to the default `.gitignore` text if the distribution ships one. Document it in the template header? No: it is not a user key, so only mention it in the README server-files list.
4. Windows: `FileChannel.lock` is mandatory for the locked byte range of the lock file only; `eris.toml` itself is never locked, so editors and readers are unaffected. Linux and macOS: advisory, which is enough because every Eris writer takes it. Readers stay lock-free; they see a whole file because the write is temp file plus atomic move. Verify that the move retries on `AccessDeniedException` (Windows, a reader holding the target open) a few times before failing.
5. Tests: (i) two class loaders, each loading its own copy of `eris-meta` classes from the jar or class directory with a parent that excludes `dev.brms.eris.meta.config`, run 200 `set` calls each on different keys concurrently; assert every key is present and the file parses; (ii) a held `FileChannel` lock from the test makes `set` return `false` after the timeout (use a short test timeout through a package-private setter or constant); (iii) an ArchUnit or unit test in plugin-runtime that `ParentPolicy.DEFAULT_SHARED_PREFIXES` contains no `dev.brms.eris.meta` entry.
6. Correct the track 1 note above: the static lock does not protect across copies; the file lock does. The sentence "the temp-file-plus-move write is still safe across copies" holds only for torn files, not for lost updates.

**Rules for tracks 2 and 3.**

- Track 2 (platform, `versions/*/platform`): may import `dev.brms.eris.meta.config.*` (`ErisConfigFile`, `ErisConfigDefaults`) only. No `bootstrap..` import (`noBootstrapImports`). Read with `read(path)` and the fallback getters, so a bad value never stops the server; write only through `set/apply`. No cached file text: re-read before deciding on a write. Do nothing and read nothing when the file is absent beyond using `ErisConfigDefaults`.
- Track 3 (paper binding, `versions/*/paper`): same imports, same API. The build edge is `implementation project(':eris-meta')` plus the packed jar in the plugin layer (already present). Plugin-visible surface: the binding may expose Bukkit-style views (`getSpawnRadius`, `setSpawnRadius`, the Amendment A views) and nothing else; it must never hand an `ErisConfigFile`, a `Path` to `eris.toml` or an `Edit` to plugin code, and `bukkit.yml` write-back is limited to the keys Amendment A lists.
- Neither track opens `eris.toml` by any other means (`Files.write`, a TOML library, `YamlConfiguration`). One writer API only.
- `bridge-api`, bootstrap ports and `ReleaseManifest` are unchanged by this ruling. `plugin-runtime` is unchanged (it must not import `eris-meta`).
- Tracks 2 and 3 start after the code change above merges, since both depend on the lock for `setSpawnRadius` and the write-back. They can start in parallel with each other.

## Implementation notes, Amendment A support (server-loader-engineer)

- **Canonical table form.** `Entry.table()`, `tableLines()`, `Edit.table` and the getters use one spelling: dotted segments, a segment written bare when it can be (`A-Za-z0-9_-`) and as a basic string otherwise, for example `permissions.nodes."essentials.fly"`. Any equivalent spelling is accepted as an argument (`permissions.nodes.'essentials.fly'`, `["spark"]` is `spark`). A missing table is appended in the canonical form, so a second `set` never duplicates it. Headers the parser still rejects (`[[x]]`, an unterminated header) keep failing `set` for that table.
- **Quoted keys.** A key that is not bare is read unquoted and written as a TOML basic string with `\`, `"` and control characters escaped. An empty key is an `EditFailure`.
- **Open tables.** `ErisConfigTemplate.OpenTable(prefix, comment, example, defaultKey, defaultValue)` registers a table whose keys and sub-tables the user chooses. The prefix, every table below it and every key in them are known (`unknownKeys` never reports them). The default file writes the table comment above the header, then the optional example lines and default entry; the comment-coverage test treats such entries as covered by the table comment. Specs are added to `ErisConfigTemplate.builtInOpenTables()`; none is registered by this track.

## Implementation notes, Amendment A track 5 (paper-plugin-engineer)

- **Verified against Paper 1.21.1 build 133 (javap).** `createLegacyObject` builds its root from `paper-global.yml`, then `__________WORLDS__________` holds `__defaults__` (`paper-world-defaults.yml`) and one section per loaded world that is that world's own `paper-world.yml` (only `_version` on a fresh server, not a copy of the defaults). The Eris view mirrors that. A.5's "a copy of the defaults" is superseded for the paper view; the spigot view keeps `world-settings.default` plus one copy per world. `load-permissions-yml-before-plugins` lives at `misc.load-permissions-yml-before-plugins` in `paper-global.yml` (A.3 and A.7 wrote `settings.`). `SimpleCommandMap.registerServerAliases` rejects a name with a space, skips an alias whose target's first word is unknown, removes an alias with no target and otherwise puts a `FormattedCommandAlias` over whatever the label held; Eris keeps those rules and never replaces another plugin's command. `SimplePluginManager.addPermission` throws `IllegalArgumentException` for a defined name; Eris catches it. `getSpawnLimit` and `getTicksPerSpawns` use two different messages for an invalid category (`... does not have a spawn limit.` and `... are not supported`).
- **Floats.** `ErisConfigFile` has no decimal numbers, so `[spigot.attribute]` keys are whole numbers (default 2048); the view serves them as doubles and a fractional write from a plugin is skipped with one WARN.
- **`getAllowNether`, `getIdleTimeout` and `setIdleTimeout`** use the live game values through `ServerInfoBridge` (ADR-022 Amendment D).
- **`[messages] no-permission`** is a commented-out key in the default file (Paper's text does not fit 100 columns); the default lives in `ErisConfigDefaults.MESSAGES_NO_PERMISSION`.
- Aliases are also offered to the game through the command bridge, where the platform applies ADR-023 for vanilla and mod labels; a plugin-owned label is checked in the binding. An alias target that only the game knows (a vanilla command) is not resolvable through `getCommand`, as on Paper's own `FormattedCommandAlias` path.
