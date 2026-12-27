# 🧱 NeoForge mods, libraries, permissions and infrastructure

[⬅ Progress dashboard](../PROGRESS.md)

## NeoForge mods

**Goal:** an Eris server without plugins behaves like official NeoForge (same game behaviour, no new warnings or errors, same tick cost), and with plugins mods keep working unchanged.

**Current stage:** Stage 1 (phases F0–F4) complete. NeoForge 21.1.268 runs unmodified in the same JVM; Eris adds one platform mod. Eris's injections stay installed with or without plugins (one code path) and exit early when nothing uses them.

| Measure | Value | Source |
|---|---|---|
| Mods in the largest pack verified | 468 (ATM10 server files 8.8) | `Atm10Test` (opt-in) |
| Popular mods in the automated set | 23 (Create, Mekanism, AE2, Ars Nouveau, ...) | `StressTest`, `stress-mods.tsv` |
| New WARN/ERROR lines vs official NeoForge, ATM10 boot | 0 (official logs about 707 on its own) | `Atm10Test` |
| Mixin conflicts | 0 | `MixinAuditTest`, `StressTest` |
| Eris Mixins declared / verified applied | 46 declared for production in `eris.mixins.json` (39 Mixins and 7 accessors; 18 more `OrderProbe*` entries exist only for GameTests). Verified applied: not re-measured here; the last recorded figure, 15 / 15, predates the later Mixins. Recorded gaps: the dispenser, inventory and `destroyBlock` Mixins had not been run on ATM10 (a static scan of the 468 jars found only Forbidden Arcanus with an `@Inject` into `destroyBlock`) | `eris.mixins.json`; `MixinAudit` GameTests, `Atm10Test`, `LoginPackConflictTest` |
| Boot time vs official, ATM10, 5 rounds | +0.8 s (budget +2 s) | `Atm10PerfTest` |
| Idle MSPT vs official, ATM10 | +0.006 ms, within noise | `Atm10PerfTest` |
| ATM10 boot gate noise guard | boot FAILS on `delta - noise > 2 s`, `delta > 4 s` or a minimum-to-minimum gap above 2 s, and is skipped only when the interval straddles the budget (ARCHITECTURE section 10); shared-machine run 2026-12-20: delta -0.9 s, noise +/-16.5 s, not judged, idle MSPT +0.034 ms (allowed 0.166 ms). **Owed: a quiet-machine ATM10 run that reaches a conclusive boot verdict** | `Atm10PerfTest`, `PerfBudgetTest` |
| ATM10 parity flakes | none left: patreon line masked; Iron's Lib timeouts masked on its own thread and logger; Twilight Forest game-rule race tolerated in `TestPackTest` and `TestPackPluginsTest` only in its exact forms: the two FTB Ranks nodes when the run's debug list lacks both names, and the `TreeMap` rotation `NullPointerException` from `TFGameRules`; an OutOfMemoryError at boot still fails, and names the race only when the output shows it (`Atm10Test` and `Atm10PluginsTest` green 2026-12-20; the current matching is unit-tested, not yet run on the pack) | `LogNormalizerTest`, `FtbRanksNodesTest`, `TwilightRuleRaceTest` |
| Test pack and GameTest flakes | fixed (2026-12-23): NeoForge version-check lines (per-mod start, status and failure) not compared in the modpack profile, as they depend on the network; a killed pack test is undone by the next `TestPack.prepare`, which takes back only what was recorded (a jar already there is never overwritten, a file changed since is moved aside); the profile-refresh GameTest counts tracking events per tracker. Unchanged: `sendsOfSeveralThreadsKeepTheirOrderBeforeTwoKicks` (its only saved failure is reproduced exactly by removing the server-thread drain of `ConfigSendQueue.disconnect`, so it is taken for a deliberate mutation run; 9000 rounds pass, 5000 of them under CPU load). Not reproduced, unchanged: JustDireThings listener order (the 76-mod pack does not log that error) | `LogNormalizerTest`, `PackFixtureStateTest`, `ProfileRefreshGameTests` |
| Allocation on idle Eris paths | 0 B/op | `benchmarks` (every build and nightly) |
| Real players tested | 1 (manual, ATM10 client, 20 TPS) | manual test 2026-12-19 |
| Operating systems in CI | Windows, Linux | `ci.yml`, `nightly.yml` |

The ATM10 figures above are full-pack measurements made with the tests named `Atm10*` at the time. Those tests are now `TestPackTest`, `TestPackPerfTest` and `TestPackPluginsTest` (`-Deris.test.pack`) and run on the 76-mod pack of `testkit/testpack`, which has no recorded baseline yet ([BASELINE](../BASELINE.md)). The full ATM10 returns at a later stage.

Done:
- [x] Single jar downloads, verifies and installs NeoForge, then boots it in-process.
- [x] Log parity with official NeoForge (`ParityTest`), Windows and Linux.
- [x] 23-mod set and the 468-mod ATM10 pack boot like official NeoForge; 10 minute soak, also with a plugin.
- [x] Boot and idle MSPT budgets gated nightly.
- [x] A vanilla client joins a mods-only server; a real ATM10 client joined and played.

Missing:
- [ ] Several players at once and heavy load (chunk generation, many entities, automation).
- [ ] Long runs (hours) on a modpack.
- [ ] Other modpacks besides ATM10 and the 23-mod set.
- [ ] A modded NeoForge client joining in an automated test.
- [x] Command census on the GameTest server (all nodes are Eris nodes, `/eris status` prints it).
- [x] Per-command permission nodes (ADR-014 A.8) verified on ATM10 (2026-12-20); see the census in the Permissions section.

## Plugin libraries and JDBC drivers

**Goal:** a Paper plugin that declares libraries, or brings its own `PluginLoader`, and one that expects the drivers Paper ships on its class path, work on Eris as on Paper 1.21.1 build 133 (ADR-026).

**Current stage (2026-12-20):** done and compared with Paper; ADR-026 is accepted after the architect review of the implementation.

- [x] `plugin.yml` `libraries:` (and `paper-skip-libraries`), `paper-plugin-loader:`, `paper-plugin.yml` `loader:` with `PluginClasspathBuilder`, `JarLibrary` and `MavenLibraryResolver`, Paper's log lines and lookup order (`PluginLibrariesDifferentialTest`: the same fixture plugins on Paper and Eris, 0 differences, including the failing library that leaves the other plugin enabled).
- [x] Downloads go to `<server>/.eris/plugin-libraries/`, never `libraries/`; the `[libraries]` table of `eris.toml` (an old `config/eris/libraries.toml` is migrated into it, ADR-032; mirror, `connect-timeout-seconds` 10, `request-timeout-seconds` 180, `offline`, `allow-insecure` true by default) holds the settings.
- [x] mysql-connector-j 8.4.0 (unmodified) and protobuf-java 3.25.1 next to sqlite-jdbc 3.46.0.0, same SHA-256 as Paper's `libraries.list`; registered with `DriverManager` through lazy shims before the first plugin loads (`DriverManagerGameTests`, `PluginLibrariesDifferentialTest`). Postgres is not shipped, as on Paper.
- Cost, measured 2026-12-20: layer +5.3 MB (mysql 2.5, protobuf 1.9, httpclient 0.8, the rest 0.1).
  - A server whose plugins declare no libraries is unchanged: 4 alternating boots of the hello plugin on the commit before this work and after it gave the same thread names (84 to 86 threads, the only difference is the JIT compiler thread count), 164.4 to 165.1 MB of heap after GC, 24 797 to 24 957 loaded classes and a `Done` time of 0.7 to 1.2 s on both; no `org.eclipse.aether`, `org.apache.http`, `com.mysql`, `org.sqlite` or protobuf class is loaded, `.eris/plugin-libraries` is not created and no slf4j notice is printed (`PluginLibrariesBootTest`).
  - A plugin with libraries served from the cache loads about 460 more classes (the resolver); the layer has a no-op slf4j provider (`slf4j-nop` 2.0.9), so no "no provider" notice is printed.
- Plugins load before the vanilla watchdog thread starts, so a download slower than `max-tick-time` does not trip it (a 70 s download with the default 60 s boots normally); a stalled repository fails only its plugin after `request-timeout-seconds`.
- Accepted differences from Paper (architect, 2026-12-20): each plugin's loader class runs in load order at plugin load, and a failing one shows as FAILED in `/eris plugins` with its dependents skipped (Paper runs all loaders at provider creation and drops the plugin); library visibility through direct dependencies only, not transitive ones; no bytecode-modifying library loader (the legacy API rewrite does not run over library jars); the `checkLibraries` flags of `loadClass` are ignored (one lookup path, same observable order).
- Hardening beyond Paper: a coordinate whose groupId, artifactId, version, classifier or extension contains `..`, `/`, `\`, `:` or a control character is refused, for `libraries:`, loader dependencies and POM-derived artifacts alike, and every resolved file must be inside `.eris/plugin-libraries`; only the plugin that asked fails.

## Permissions

**Goal:** plugins (LuckPerms, Vault-style) and any mod (FTB Ranks, a custom permission mod) manage the permissions of plugins, mods and every command (ADR-014).

**Current stage:** bridge, public mod API, NeoForge route, Bukkit side and per-command nodes merged and verified on the 468-mod ATM10 pack.

ATM10 command-node census (2026-12-20, `Atm10Test`, `Atm10PluginsTest`):

| Measure | Eris, no plugins | Eris, 3 fixture plugins + NMS grant |
|---|---|---|
| Nodes in the dispatcher | 4816, all Eris nodes | 4824, all Eris nodes (8 plugin command nodes) |
| Non-Eris (foreign) nodes by class | 0 | 0 |
| Kept stock redirects, desyncs | 1, 0 | 1, 0 |
| FTB Ranks `Loaded N command nodes` | 4939 (official 4935, plus the 4 `/eris` nodes) | 4939 (FTB Ranks builds its table before plugins enable) |
| `sendCommands` for a non-op, median of 200 (FTB Ranks active) | 1.5 ms | 1.3 to 1.6 ms (stock dispatcher: 1.8 ms; one boot per setting, p95 about 2 ms everywhere: no measurable cost) |

- The first census run found a real bug: Occultism hangs the node `register` returned for a merged `debug` under its own command, and Eris returned the merge survivor, so `/occultism debug` gained vanilla's `start`, `stop` and `function` (FTB Ranks counted 4943).
- Fixed in `ErisCommandDispatcher#register` and `OriginRegistry` (ADR-014 A.8.7.2a).
- The `sendCommands` timing is a one-off measurement with a fake non-op player on the server thread after start-up (a temporary hook, not committed), because a vanilla-protocol client cannot join ATM10.

Done:
- [x] One permission bridge with plugin, mod and default providers; explicit deny wins; ops never locked out by missing answers.
- [x] Public API for permission mods (`eris-permission-api`, [PERMISSION-MODS](../PERMISSION-MODS.md)).
- [x] NeoForge `PermissionAPI` route: plugin nodes registered as NeoForge nodes.
- [x] FTB Ranks as an optional adapter; nothing depends on it.
- [x] Thread-safe checks from any thread.

- [x] Bukkit permissions, attachments, `plugin.yml` nodes and Vault-style providers (M1).
- [x] Same-name command policy (ADR-023): a plugin command takes a vanilla name as on Paper (`/gamemode` reaches EssentialsX, `/minecraft:gamemode` stays vanilla, vanilla comes back untouched when the plugin is disabled), a mod command keeps its name, both switchable in `[commands]` of `eris.toml`; 9 unit tests, 3 policy tests, 8 GameTests, one differential against Paper.
- [x] A `command.<path>` node for every vanilla, mod and plugin command, with grant and deny: dispatcher substitution and conversion on every insertion into the command tree (ADR-014 A.8), client tree resend, census in `/eris status`; 39 GameTests. A `PermissionAPI` handler can grant commands but not deny them (use the Eris provider API to deny).

Missing:
- [ ] Release Maven repository for `eris-permission-api` (local publishing only today).
- [ ] `eris.toml` settings for provider order (a system property is the stopgap).
- [x] Vanilla commands follow Paper's permission defaults while plugins are present (ADR-014 Amendment F): a non-operator loses `/list` and `/random`, every operator gets every vanilla command whatever the operator level (one INFO line says so); compared with Paper build 133 by `VanillaPermissionDifferentialTest` and, with the real LuckPerms, `LuckPermsDifferentialTest`. The one known difference: an explicit denial also binds an operator.
- [ ] Residual command gaps, counted by the census: nodes inserted by reflection, third-party node classes, permission checks inside command bodies.

- Plugins and mods manage each other's permissions, any permission mod can plug in; every command node (mod and plugin) checked through the bridge; with plugins, vanilla commands follow Paper's permission defaults (operators get all of them, `/list` and `/random` close for non-operators)

## Bundled spark profiler

- Bundled (spark 1.10.124, ADR-021): `/spark` for TPS, MSPT, health and profiling, off with `[spark] enabled = false` in `eris.toml`; a spark mod in `mods/` wins and the bundled copy steps aside; plugins see its API and the Bukkit spark plugin is refused

## Infrastructure

- [x] CI on Windows and Linux; nightly system tests, performance budget and allocation gate.
- [x] Paper-vs-Eris differential test harness with a pinned Paper build.
- [x] Coverage report generated in every build.
- [x] `eris.toml` (ADR-032): created with comments on the first start; the old `commands.toml`, `libraries.toml` and `nms-plugins.txt` are migrated into it. Which of its keys are read was not audited for this update.
- [x] Bundled spark profiler (ADR-021): embedded and hash-pinned, steps aside for a spark mod in `mods/`, plugin API gate, `depend: [spark]`, permissions through `eris:bridge` (`SparkBundledTest`, `ParityTest`, bridge GameTest).
- [x] Shutdown with plugins that leave threads running: Eris ends the JVM after `/stop` as Paper does (`PluginShutdownTest`).
