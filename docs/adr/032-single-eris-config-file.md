# ADR-032: One Eris config file in the server root; no `bukkit.yml`

- Status: Accepted (owner decisions of 2026-12-20, see "Owner decisions")
- Date: 2026-12-20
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
| `[plugins] nms-plugins` | array of string | `[]` | plugin-runtime | NMS grant list (ADR-013); replaces `nms-plugins.txt`. |
| `[plugins.veto] blocks, interact, entities, inventory, chat, world` | bool each | `true` | platform | A plugin's cancel is final per domain (ADR-031). |
| `[commands] plugin-overrides-vanilla` | bool | `true` | platform | ADR-023. |
| `[commands] plugin-overrides-mod` | bool | `false` | platform | ADR-023. |
| `[libraries] offline` | bool | `false` | platform -> binding | Use only `.eris/plugin-libraries` (ADR-026). |
| `[libraries] allow-insecure` | bool | `true` | platform -> binding | Allow non-local plain-HTTP repositories, as Paper does (ADR-026, owner decision 2026-12-20). |
| `[libraries] mirror` | string | `""` | platform -> binding | http(s) URL replacing Maven Central (ADR-026). |
| `[libraries] connect-timeout-seconds` | int | `10` | platform -> binding | ADR-026. |
| `[libraries] request-timeout-seconds` | int | `180` | platform -> binding | Owner decision 2026-12-20 (resolver default is 30 minutes). |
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
4. Failures (read-only directory, malformed old file) print one WARN, change nothing and the old file keeps being read for that start only.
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

## Tracks and acceptance

1. **server-loader-engineer** (`bootstrap-core`/`eris-meta`, `bootstrap`): `ErisConfigFile` (parse, typed getters, `set`), default-file writer with comments, migration, `ErisSettings` on top. Tests: parser table (comments, quotes, arrays, unknown keys, bad types -> `UsageError` for bootstrap keys); `set` keeps comments and order, replaces in place, inserts key and table, leaves file unchanged on failure; defaults-on-disk equal defaults-in-code; migration (old file present, key conflict, read-only dir, idempotent second start, `.migrated` rename); first-start with no files; Windows move.
2. **neoforge-platform-engineer** (`versions/*/platform`): switch `CommandPolicy`, `LibrarySettings`, veto reads. Tests: existing `SameNameCommandGameTests`/library tests re-pointed at `eris.toml`; veto defaults unchanged; no-plugin parity (`ParityTest`) green.
3. **paper-plugin-engineer** (`plugin-runtime`, `versions/*/paper`): delete the duplicate readers, `NmsGrants` on the new key, `setSpawnRadius` -> `[bukkit] spawn-radius`. Tests: set/get round trip (`getSpawnRadius` still the game value), file keeps comments, no `bukkit.yml` created, a plugin calling the setter under concurrent calls.
4. **stability-perf-engineer:** system test `ParityTest` and `SparkBundledTest` updated; a startup-time check that the config read adds no measurable cost.

Dependency rules (ARCHITECTURE 6.2) are unchanged: the shared class has no Minecraft, NeoForge or Paper import.

## Implementation notes, track 1 (server-loader-engineer)

**Placement: `eris-meta`, package `dev.brms.eris.meta.config`.** Checked against the rules: `bootstrap-core` is out (`noBootstrapImports` forbids `dev.brms.eris.bootstrap..` in the platform and the binding, and the class does file I/O); `eris-meta` is `CORE` profile, imports nothing, and no ArchUnit rule forbids `bootstrap-core -> eris-meta` or `paper -> eris-meta`. Two build edges are new: `bootstrap-core` has `api project(':eris-meta')`, and the paper binding has `implementation project(':eris-meta')` **and packs the `eris-meta` jar into the plugin layer** (the layer's parent gate serves only `dev.brms.eris.bridge.*` and `dev.brms.eris.plugin.*`, so without the copy the binding would not find the class at run time). The platform already ships `eris-meta` in the game layer. Two copies of a stateless utility in two layers are harmless; the class has no static state besides a write lock, which only serialises writes inside one layer's copy (the temp-file-plus-move write is still safe across copies).

**Public API (`dev.brms.eris.meta.config`):**

- `ErisConfigFile.read(Path)`, `parse(String)`, `empty()`: never throw for bad content; `problems()` lists lines that were skipped. `entries()`, `tableLines()`, `contains`, `raw`, `unknownKeys()`.
- Typed getters, two families per type (`Boolean`, `Integer`/`int`, `String`, `StringList`): `getX(table, key)` returns an `Optional` and throws `ErisConfigFile.TypeMismatch` for a present key of the wrong type (the bootstrap turns it into a `UsageError`); `getX(table, key, fallback)` never throws.
- Writing: `ErisConfigFile.set(Path, table, key, Value)` and `apply(Path, List<Edit>)` return `false` and log `SEVERE` on logger `Eris` when they change nothing; `edited(String, List<Edit>)` is the pure form. `Value.ofBoolean/ofInteger/ofString/ofStringList/ofRaw`.
- `ErisConfigDefaults`: one constant per key (the fallbacks readers must use). `ErisConfigTemplate.defaultText()` and `writeIfAbsent(Path)`: the commented default file.

**Behaviour fixed by the tests.** A missing file passed to `set` is created from the commented default, so `[bukkit] spawn-radius` lands in a documented file. A key inserted into an existing file brings the template comment for known keys. The bootstrap creates the file, migrates and warns about unknown keys in `ErisConfigSetup`, only when the platform is on (`--eris-no-platform`, `--eris-prepare-only` and `--eris-verify` write nothing). Until tracks 2 and 3 land, the platform and the binding still read the old files, which the migration renames: land the tracks together.
