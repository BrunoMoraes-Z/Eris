# ADR-021: Bundled spark profiler

- Status: **implemented** (accepted by the user 2026-12-20; implemented 2026-12-20, see "Implementation status" at the end). The user approved every recommendation in "Needs the user": the copy in `mods/` wins and the bundled copy steps aside; bundled spark on by default with the background profiler seeded off; the parity sentence amended as in section "Parity"; corresponding source attached to each Eris release (the user owns the legal confirmation); plugin frames unattributed in profiles for the first release.
- Date: 2026-12-19
- Relates to: ADR-001 (GPL-3.0), ADR-002 (in-process boot, `--fml.*` arguments), ADR-007 (plugin class gate), ADR-011 (third-party policy), ADR-014 (permission bridge), ARCHITECTURE sections 4, 7.4, 10
- Number: 017-019 are reserved in the index (017 is cited by ADR-011 as the remapper), and 020 is ADR-020 (items and inventories), so this ADR takes 021.

Evidence tags: **[verified]** read at the cited source or file on 2026-12-19; **[inferred]** not re-read. spark source references use commit `509aa7ac42023a536bc173bbe3ce75ef600c71c1` of `lucko/spark` (the last commit before the 1.10.124 build, see 2.2); FML references use branch `1.21.1` of `neoforged/FancyModLoader` (ADR-002 records FML 4.0.45; the branch was not diffed against that exact tag).

## Context

User decision (2026-12-19): follow Paper and bundle spark as the built-in monitor and profiler (TPS, MSPT, health, GC, heap, sampling profiler), in place of the old `/timings`. Constraint: the modpack Eris runs may already contain the spark mod; then the bundled copy must step aside with no duplicate-mod failure, no second `/spark`, one instance only.

Priority is mod stability, then performance, then plugin compatibility. A bundled tool must never alter what a mod sees.

## Findings

### 1. Licence

- spark is GPL-3.0; `LICENSE.txt` is the GPLv3 text; the `HEADER.txt` file header grants "version 3 of the License, or (at your option) any later version". The `spark-api` submodule is MIT (`spark-api/LICENSE.txt`). The mod's own metadata says `license="GPLv3"`. **[verified]** [README](https://github.com/lucko/spark/blob/master/README.md) section License; the jar's `META-INF/neoforge.mods.toml`.
- Eris is GPL-3.0-only (ADR-001). GPL-3.0-or-later code may be redistributed inside a GPL-3.0 work. Shipping the unmodified spark jar as a separate file inside the Eris jar (loaded as its own mod, not linked into Eris classes) is aggregation or at most a compatible combination; either way the result is covered by GPLv3. Eris never forks or edits the jar.
- The spark mod jar shades other code: async-profiler natives (`spark-native/{linux/amd64,linux/aarch64,macos}/libasyncProfiler.so`), bytebuddy, ASM, protobuf, adventure, bytesocks client (relocated under `me.lucko.spark.lib.*`, per `spark-neoforge/build.gradle`). The 1.10.124 jar contains no `LICENSE` or `NOTICE` file. **[verified]** jar listing, and `spark-neoforge/build.gradle` `shadowJar` relocations. Their licences (Apache-2.0, BSD-3, MIT) are compatible with GPLv3 **[inferred]**; whether async-profiler or bytebuddy ship a NOTICE that must travel with a binary is **not verified**.
- Obligations we take on (ADR-011 tier policy): create `docs/THIRD-PARTY.md` (it does not exist yet; ADR-011 requires it with the first third-party row) with: file, origin URL, upstream commit, SHA-256, licence, and the shaded components above. Ship a `THIRD-PARTY-NOTICES` resource in the Eris jar with the spark copyright line, the GPLv3 pointer and the corresponding-source location. GPLv3 section 6 requires the corresponding source of the binary we convey: because upstream has no `v1.10.124` tag (tags are `v1.10`, `v1.9`, ... **[verified]** `gh api repos/lucko/spark/tags`), the pointer is the commit hash plus a copy of the source archive attached to each Eris release (simplest compliance; section 6(d) allows a third-party server only with clear directions we then must keep working). **Needs a lawyer or the user to confirm**, as in ADR-011.

### 2. Which spark artifact

#### 2.1 Candidates

| Artifact | What it is | Fit |
|---|---|---|
| **spark NeoForge mod** (`spark-<v>-neoforge.jar`) | `@Mod("spark")`, registers `/spark` on the Brigadier dispatcher, permission nodes through NeoForge `PermissionAPI`, tick hook on `NeoForge.EVENT_BUS`, thread dumper on the server thread, class attribution by mod module name | Profiles mods and the same JVM (plugins appear as ordinary frames). Ready-made for FML. |
| `spark-paper` (what Paper embeds) | Bukkit `CommandSender`/`Server` binding with `PaperClassLookup` and `PaperScheduler` seams; Paper pins `me.lucko:spark-paper:1.10.191` on `main` | Needs the Paper API in the platform side and Eris to feed tick events and class lookup. More work, better plugin attribution, loses mod attribution unless composed. |
| spark Bukkit plugin | `BukkitSparkPlugin` | Wrong layer: it runs in the isolated plugin layer (ADR-007) and cannot see mod classes. |

#### 2.2 Pinned version (recommended): spark 1.10.124 NeoForge

- Modrinth lists `1.10.124-neoforge` (2025-02-23) as the newest build for Minecraft 1.21.1; all later NeoForge builds target 1.21.4+ (`1.10.138` for 1.21.5 up to `1.10.201` for 26.4). **[verified]** `api.modrinth.com/v2/project/spark/version?loaders=["neoforge"]`.
- File: `spark-1.10.124-neoforge.jar`, 3 642 581 bytes, Modrinth sha1 `9430cc2ab64ff89d698be593769fb9f9ee4efae6`, sha512 `f86ce34f2759c69df82578c397ff55b666c84626229a98f598458b960c21b38c95d6bfef4772af7f963c4f4868e5e2d9aef6b99c1d51bab55bf45e0e6e6b5ed4`, URL `https://cdn.modrinth.com/data/l6YH9Als/versions/v5qtqRQi/spark-1.10.124-neoforge.jar`. **SHA-256 `647e8a81afbe414dba1df4ba15fd06c5d32d4cb544e68828405e8e074c2e16db`**, computed locally on `local/atm10-eris/mods/spark-1.10.124-neoforge.jar`, whose sha512 prefix `f86ce34f...` equals Modrinth's. **[verified]** (the full sha512 comparison was truncated to 40 hex characters; the build must recompute all hashes when it downloads).
- Source commit: the jar was built 2025-02-23 11:35; the commit immediately before is `509aa7ac42023a536bc173bbe3ce75ef600c71c1` (2025-01-15, "Fix standalone attach on Windows"), the next commits (`d885e27` 11:47, `cccd483` 12:10) postdate the build. **[inferred from timestamps]**; confirm with `javap` on `NeoForgeClassSourceLookup` and a diff of the classes before recording it as the corresponding source.
- The mod declares `[[dependencies.spark]] modId="neoforge" versionRange="[20,)"` and `loaderVersion="[2,)"`. **[verified]** jar's `neoforge.mods.toml`. Upstream `master` has moved to NeoForge 26.x and Java 25 (`spark-neoforge/build.gradle`), so it cannot be built from `master` for 1.21.1.
- Not in scope: building spark from source. We ship the upstream binary, hash-pinned.

#### 2.3 How Paper does it (reference) **[verified]**

- Paper `main`: `io.papermc.paper.SparksFly` (path `paper-server/src/main/java/io/papermc/paper/SparksFly.java`); dependency `me.lucko:spark-paper:1.10.191` in `paper-server/build.gradle.kts`. The pinned reference jar of Eris's differential tests, `paper-1.21.1-133.jar` (sha256 `39bd8c00...`), embeds `META-INF/libraries/me/lucko/spark-paper/1.10.119-SNAPSHOT/`, so build 133 bundles spark too (the source branch for 1.21.1 no longer exists in the repo, so the class itself was not read at that build).
- Switches (read on `main`; same behaviour assumed for 133, **[inferred]**): `paper-global.yml` `spark.enabled` (default true) and `spark.enable-immediately` (default false); system property `-Dpaper.preferSparkPlugin=true`.
- Plugin handling is the **inverse** of "plugin wins": `FileProviderSource` refuses to load a plugin whose name is `spark` and main class is `me.lucko.spark.bukkit.BukkitSparkPlugin` and logs `The spark plugin will not be loaded as this server bundles the spark profiler.`, unless `paper.preferSparkPlugin` is set. With the property, the bundled one is skipped when the plugin is enabled; otherwise the bundled command is registered only if no `spark` command exists.
- Paper supplies spark with `PaperClassLookup` (loads a class by name through plugin class loaders) so plugin frames are attributed. spark's own `PaperClassSourceLookup` reads `PluginClassLoader.plugin` reflectively.

### 3. What FML does with two jars of the same mod id

**[verified]** FancyModLoader `1.21.1`: `ModDiscoverer.discoverMods` runs every `IModFileCandidateLocator`, then `UniqueModListBuilder.buildUniqueList` (`loader/src/main/java/net/neoforged/fml/loading/UniqueModListBuilder.java`).

- Root candidates are grouped by `moduleName()`, which is the file's first mod id (`ModFileInfo.moduleName()` returns `getMods().get(0).getModId()`). For each group `selectNewestModInfo` sorts by mod version descending and keeps the first, logging only at DEBUG ("Found N mods for first modid ..., selecting most recent"). **No crash, no WARN.** Equal versions: the sort is stable, so the earlier-discovered file wins, which depends on locator order.
- A crash (`fml.modloadingissue.duplicate_mod`) happens only when, after that selection, a mod id still appears twice, i.e. a second `[[mods]]` entry of another file reuses the id.
- JarInJar (`JarInJarDependencyLocator`, `JarSelector.detectAndSelect`) selects among nested jars by group, artifact and version range, then a second `UniqueModListBuilder` pass again keeps the newest silently. A nested spark would lose or win by version, never by origin.
- `ModsFolderLocator` takes `*.jar` files of `mods/`, sorted by lower-case file name. `MavenDirectoryLocator` takes the coordinates of `--fml.mods` (comma separated, `withValuesSeparatedBy(",")`, **[verified]** `FMLServiceProvider`) from the `--fml.mavenRoots`.

Consequence: leaving it to FML would mean "newest version wins, silently, maybe the bundled one over the pack's pinned copy". That breaks the requirement that the pack's own copy and config stay in charge. The decision must be taken **before** FML runs.

### 4. spark at runtime (1.10.124) **[verified]** (source at the commit above)

- `NeoForgeSparkMod` (`@Mod("spark")`) listens to `ServerAboutToStartEvent`, then `NeoForgeServerSparkPlugin.enable()` registers `/spark` on `server.getCommands().getDispatcher()` and on `RegisterCommandsEvent`. The literal has no `.requires`, so every player sees it in the tree; the permission is checked inside the executor.
- Permissions: `PermissionGatherEvent.Nodes` registers `PermissionNode<Boolean>("spark", <command primary alias>)` for every spark command plus `spark.all` (node names such as `spark.profiler`, `spark.tps`, `spark.healthreport`, `spark.gc`, `spark.heapdump`, `spark.activity`; the exact list comes from `getCommands()`), default resolver: singleplayer owner or op level 4; the console is always allowed. The check calls `PermissionAPI.getPermission(player, node)` directly.
- Idle behaviour: `SparkPlatform.enable()` registers a tick hook (`ServerTickEvent.Pre`, plus a tick reporter on the Post side), starts `PingStatistics` and `CpuMonitor`, creates a 4-thread scheduled pool. **At spark's defaults a server also starts the background profiler**: `BackgroundSamplerManager` is enabled by default for `PlatformInfo.Type.SERVER`, logs `Starting background profiler...`, and the engine is async-profiler where supported (linux amd64/aarch64, macOS) and otherwise the Java sampler at a 10 ms interval (`AsyncProfilerAccess`: other OS/arch logs an INFO line and falls back; Windows is therefore on the Java sampler). On first start it writes `config/spark/config.json` with `backgroundProfiler`. So "no cost until a profiler runs" is **false** at the defaults and true only with `"backgroundProfiler": false`. The local ATM10 pack already carries `config/spark/config.json` with exactly that (`local/atm10-eris/config/spark/config.json`).
- Class attribution: `NeoForgeClassSourceLookup` is hard-coded in `NeoForgeSparkPlugin.createClassSourceLookup()`: it answers only for classes whose loader is `TransformingClassLoader`, with the module name. There is no extension point in the mod.
- API: `me.lucko.spark.api.*` (MIT `spark-api`) is inside the mod jar; `SparkPlatform.enable` calls `SparkApi.register(api)` (static `SparkProvider`). The Bukkit plugin additionally registers the `Spark` service in the `ServicesManager` (`BukkitSparkPlugin.registerApi`).
- The local ATM10 pack (468 jars) ships `spark-1.10.124-neoforge.jar`, sha512 prefix equal to Modrinth's. Only that jar declares `modId="spark"` and no ATM10 jar nests spark under `META-INF/jarjar`. **[verified]** scan of `local/atm10-eris/mods`.

## Options

### Delivery

- **(a) JarInJar inside the platform jar.** Rejected: FML would then choose by version, not origin (section 3); it cannot be made conditional at runtime; and nested files are not individually inspectable.
- **(b) Hashed download at first boot.** Rejected as default: an extra network dependency for the first boot, an offline server cannot start the profiler, and the jar is only 3.6 MB. May return as a variant if size matters.
- **(c) Embedded, extracted and passed as a second `--fml.mods` coordinate by the bootstrap, only when `mods/` has no spark. Recommended.** It is the mechanism the platform already uses (`EmbeddedPlatform`, `PlatformExtractor`, `NeoForgeServerLauncher` adds `--fml.mavenRoots`/`--fml.mods`, ADR-002). No locator, no FML internals, no reflection.
- **(d) A custom `IModFileCandidateLocator`.** Not needed; keep for later only if the bootstrap-time scan proves insufficient (ADR-002 rule).

### Version policy when the user ships spark

1. Newest wins (FML's own behaviour).
2. Bundled always wins (would require hiding or ignoring a jar in `mods/`; the rules forbid touching what the pack provides and it breaks `neoforge.mods.toml` and config expectations).
3. **`mods/` wins whatever its version. Recommended.**

For 1.21.1 the choice is moot today: 1.10.124 is the newest spark that exists for this line, so a user copy can only be equal or older. The policy matters for later versions and is stated now.

### Parity

1. `eris.toml` switch, default on, with a strict parity comparison for switch-off. **Recommended.**
2. A test-only profile without spark: leaves a gap between what is tested and what ships.
3. Allow-list of exact spark log lines: needed anyway for the default-on comparison, but not a policy by itself.

## Decision (proposed)

1. **Artifact.** Bundle the unmodified spark 1.10.124 NeoForge jar, hash-pinned (SHA-256 above), embedded in the distribution jar next to `eris-platform.jar`, extracted by the bootstrap to `.eris/runtime/maven/me/lucko/spark/1.10.124/spark-1.10.124.jar` (a synthetic Maven coordinate `me.lucko:spark:1.10.124`; FML reads the mod id from the jar, not the coordinate), verified against the pinned hash at every start like the platform (ARCHITECTURE section 7.2).
2. **Step-aside rule (bootstrap, before launch).** The bootstrap scans `mods/*.jar` (the same files `ModsFolderLocator` takes) as ZIPs with JDK APIs and reads `META-INF/neoforge.mods.toml` (also `META-INF/mods.toml`) for a `[[mods]]` entry with `modId = "spark"`, by content and not by file name. If one is found, the bundled coordinate is **not** added to `--fml.mods` and the bootstrap logs one INFO line: `spark mod found in mods/ (<file>, <version>): the bundled spark <v> is not used.` Otherwise it adds the coordinate and logs `bundled spark <v> enabled` (one line, listed in the allow-list). The user's copy wins whatever its version; `mods/` is never edited. If the scan itself fails (unreadable jar, parse error) the bundled copy is not offered and one WARN names the file: the safe default is no second instance.
   - Port change: `LaunchRequest` carries a single `PlatformEntry`; it becomes a list of entries (platform plus optional spark). This is a bootstrap port change and goes through `eris-architect` review.
   - Residual risk: another source of a `spark` id that is not a plain `mods/` jar (a mod that nests spark through JarInJar, an extra locator from a third-party mod). FML then falls back to its own rule (newest silently, section 3), still without a crash unless the id is a secondary `[[mods]]` entry. Documented, not special-cased. No ATM10 jar nests spark.
3. **Switch.** `eris.toml` `[spark] enabled = true` (default on, as Paper's `spark.enabled`). Off means the bundled jar is neither extracted nor passed, identical to the official command line. A user copy in `mods/` is unaffected by the switch.
4. **Defaults of the bundled copy.** If `config/spark/config.json` does not exist, the bootstrap seeds it with `"backgroundProfiler": false` (the ATM10 file is the evidence this is an accepted setting) and never touches an existing file. spark then does not start the background sampler, logs no `Starting background profiler...` line, and idle cost is the tick hook, the ping and CPU monitors and the idle thread pool. Enabling it is a user edit of spark's own file. **Needs a measurement** (`Atm10PerfTest`/`perfTest` idle MSPT with and without the bundled copy) before the status becomes accepted; budget stays "within noise of official NeoForge".
5. **Plugins.**
   - One instance rule: the plugin loader (descriptor parse in `plugin-runtime`) refuses a plugin whose name is `spark` and main class is `me.lucko.spark.bukkit.BukkitSparkPlugin`, with one INFO line modelled on Paper's, whether the instance is the bundled copy or the pack's mod. There is no "prefer the plugin" variant: the Bukkit plugin runs in the isolated layer and cannot profile mod frames (ADR-007). If a user wants it anyway, `-Deris.sparkPlugin.allow=true` may be added later; not proposed now.
   - API exposure: spark's API classes live in the game layer, and ADR-007's gate blocks them. A copy of `spark-api` in the plugin layer would break class identity and `SparkProvider.get()` would be empty. Proposal: amend ADR-007 so the gate also delegates exactly the package `me.lucko.spark.api.` to the game-layer loader **only when a spark mod is loaded** (bundled or not). Verify before accepting that `spark-api` references no Minecraft types (it depends on jspecify only, `spark-api/build.gradle`) and that `Spark`/`SparkProvider` load through the platform's loader. Optionally register the `Spark` service in Eris's `ServicesManager` as the Bukkit plugin does. Plugins that declare `depend: [spark]` or `softdepend: [spark]` must see "spark" as present (a synthetic enabled plugin entry or a dependency rule); needs the paper-plugin-engineer's design.
   - Attribution of plugin frames in profiles: not available out of the box. The mod's lookup is hard-coded to `TransformingClassLoader`, and plugin classes are loaded by Eris's own `PluginClassLoader` (`dev.brms.eris.plugin.loader`), so samples from plugin code carry class names but no plugin name. Unverified: whether the async path's `ClassFinder` can resolve classes from the plugin loaders at all (Paper adds `PaperClassLookup` for that). Options for later: (i) accept as a documented gap (recommended for the first release); (ii) an Eris-owned thin `SparkPlugin` host built on `spark-common` with a composite lookup (heavy: `spark-common` is not published, `me.lucko:spark-common` answers 404 on Paper's repository, so we would have to build it from source and maintain a fork of the platform glue); (iii) a Mixin on `NeoForgeSparkPlugin.createClassSourceLookup` (a Mixin into a third-party mod: allowed only with the Mixin policy of section 8.3 and a hard dependency on the pinned version, so it is applied to the bundled copy only).
6. **Permissions (ADR-014).**
   - spark nodes are MOD-owned nodes in `PermissionGatherEvent.Nodes`, queried by spark through `PermissionAPI.getPermission`. A NeoForge permission handler (FTB Ranks style or any handler installed through `PermissionGatherEvent.Handler`) already receives them. The Eris bridge's MOD adapter lists them in `getRegisteredNodes()`, so `hasPermission("spark.tps")` from a plugin answers through the MOD provider (ADR-014 point 5).
   - **Gap:** a plugin permission manager (LuckPerms) granting `spark.profiler` does not reach spark, because spark asks the active NeoForge handler directly and ADR-014 point 6 routes only Eris-registered plugin nodes through `eris:bridge`. The stated requirement ("plugins manage mod permissions") needs point 6 extended so that `eris:bridge` also answers MOD-owned boolean nodes through `FOR_MOD_NODES` (MOD first, PLUGIN next, DEFAULT last). This is an ADR-014 amendment, owned by `neoforge-platform-engineer`, with spark as its first real test. Until then the documented behaviour is op level 4 plus whatever the active NeoForge handler says.
   - Default and visibility: op level 4, console always allowed, command visible in the tree to everyone (spark's own design); Eris's dispatcher substitution (ADR-014 A.8) still converts the `/spark` literal, which keeps its original requirement as the default.
7. **Parity and cost.**
   - "Eris without plugins equals official NeoForge" is amended: with `[spark] enabled = true` the bundled spark is part of Eris. Comparisons: (a) `[spark] enabled = false` against official NeoForge: strict, unchanged, including the allow-list of ARCHITECTURE section 10; (b) `enabled = true` against official NeoForge **with the same pinned spark jar in `mods/`**: only the discovery text (`locator: {maven libs}` instead of `{mods folder locator ...}`) and the one Eris INFO line differ, which proves spark itself adds nothing that the real mod does not. Allow-list additions for the default profile: the `Found mod file "spark-1.10.124.jar"` line, the `spark 1.10.124 (spark)` mod-list entry, the `bundled spark ... enabled` line, the `/spark` command nodes in the command-tree counts and the `spark.*` permission nodes (Atm10Test already corrects the FTB Ranks count for `/eris`).
   - This amendment of the parity sentence in CLAUDE.md and ARCHITECTURE section 4 is a **user decision** (see below); this ADR does not edit those files.
   - Idle cost: measured, not assumed (decision point 4). The documented components are the per-tick listeners and the monitor threads; the background sampler is off by the seeded config.
8. **Updates.** The pinned version, URL, SHA-256 and source commit live in `versions/mc-1.21.1/release.json` next to the platform entry (`ReleaseManifest` change, reviewed by `eris-architect`) and in `docs/THIRD-PARTY.md`. A bump is a PR that changes all of them together, re-runs the tests below and the ATM10 parity, and cites the Modrinth version page. A scheduled CI job (nightly) may check Modrinth for a newer `neoforge` build whose `game_versions` contain 1.21.1 and open an issue; it never bumps by itself. No newer 1.21.1 build exists today.

## Tests and acceptance

1. **Bundled loads (system test, `DistributionContentsTest` + new `SparkBundledTest`):** the jar contains the pinned hash; first boot reaches `Done (`, `spark` appears once in the mod list, `spark tps` runs from the console, no WARN/ERROR; `ClientJoinTest` with the bundled spark (the vanilla client joins and `/spark` is in the command tree).
2. **Step aside (system test):** pinned jar placed in `mods/` (also a renamed copy, e.g. `foo.jar`, to prove detection by content): the bundled coordinate is not passed, one INFO line says so, one `spark` in the mod list, one `/spark`. A copy with `.jar.disabled` does not count.
3. **Plugin (system test, `test-plugins`):** a fixture `plugin.yml` named `spark` with the Bukkit main class is skipped with the INFO line; a second fixture plugin with `depend: [spark]` loads and `SparkProvider.get()` returns the instance (after the ADR-007 amendment).
4. **Parity:** the two comparisons of decision 7 in `ParityTest`; `Atm10Test` with the pack's own copy (ATM10 has spark 1.10.124 in `mods/`, so the bundled one must be absent: this is the real-world step-aside test, plus one run on a stripped pack to prove the bundled copy works against 468 mods).
5. **Perf:** `Atm10PerfTest` and `perfTest` idle MSPT, bundled vs official with the same jar in `mods/`; and one run with `backgroundProfiler` true to record the cost of the default.
6. **Permissions:** unit test of the node list; fixture test with a LuckPerms-style plugin granting `spark.tps` (after the ADR-014 amendment) and a mod permission handler.
7. **Unit:** the `mods/` scanner (valid TOML, `modId` in a second `[[mods]]`, malformed jar, no `neoforge.mods.toml`, name trick), in `bootstrap-core` (pure logic) with the port for reading jars faked.

## Ownership

| Part | Owner |
|---|---|
| `ReleaseManifest` entry, embedding, extraction, hash check, `LaunchRequest` list, `mods/` scanner, config seeding, `eris.toml` `[spark]`, THIRD-PARTY and notices | `server-loader-engineer` (`bootstrap-core`, `bootstrap`, `versions/*/boot`, `distribution`) |
| Permission amendment (`eris:bridge` for MOD-owned nodes), parity of commands and nodes, any Mixin on the spark class lookup | `neoforge-platform-engineer` |
| Refusing the spark plugin, `depend: [spark]`, `ServicesManager` registration, the ADR-007 gate amendment for `me.lucko.spark.api.`, `test-plugins` fixtures | `paper-plugin-engineer` |
| Parity profiles and allow-list, perf measurement, ATM10 runs, `SparkBundledTest` | `stability-perf-engineer` |
| ADR review, `bridge-api`/port/`ReleaseManifest` contracts, ARCHITECTURE and CLAUDE.md edits after acceptance | `eris-architect` |

## Consequences

- The distribution jar grows by about 3.6 MB; first boot extracts one more file.
- One more third-party binary to track, with a source obligation (section 1 of Findings).
- The boot path gains a read-only scan of `mods/`; its failure mode is "no bundled spark", never a failed boot.
- `/spark` exists on every server with the switch on; names such as `spark` become reserved for plugin command registration (the existing "plugin never overrides a mod command" rule of ARCHITECTURE section 9.4 already handles the clash).
- Mixin and class-loading rules are untouched: spark is an ordinary mod from FML's point of view; the Eris platform adds no code that references spark classes.

## Implementation status (2026-12-20)

Verified at the source while implementing:

- **Jar.** The jar downloaded from the Modrinth CDN matches the full sha512 of `api.modrinth.com/v2/version/v5qtqRQi` (`f86ce34f...b5ed4`), sha1, size 3 642 581 and SHA-256 `647e8a81...16db`; the build repeats the SHA-256 and size check against `release.json` on every download.
- **Source commit confirmed.** The jar's `version="1.10.124"` is a literal in `neoforge.mods.toml` (no placeholder). spark derives the patch number from `git describe --tags` (`build.gradle` `determinePatchVersion`: the count after the tag). `gh api repos/lucko/spark/compare/v1.10...509aa7ac` gives `ahead_by: 124` and `...d885e27` gives 125, so 1.10.124 is exactly `509aa7ac42023a536bc173bbe3ce75ef600c71c1`. The inference by timestamps is replaced by this.
- **FML arguments.** `FMLServiceProvider` (branch `1.21.1`): `--fml.mods` and `--fml.mavenRoots` both use `withValuesSeparatedBy(",")`, and `ModsFolderLocator` takes files whose lower-cased name ends in `.jar`, sorted by lower-cased name. Eris passes one `--fml.mavenRoots` (distinct roots) and one `--fml.mods a,b`; with the platform alone the arguments are unchanged. `.mods.toml` is scanned as well as `neoforge.mods.toml`.
- **Listener order.** spark registers its API in a `ServerAboutToStartEvent` listener (registered in its mod constructor on `NeoForge.EVENT_BUS`) and `PluginService` enables plugins on the same event at the same priority, so the plugins would see an empty `SparkProvider` unless spark's constructor runs first. **[verified]** FancyModLoader `1.21.1`: `ModLoader.constructMods` uses `dispatchParallelTask`, which constructs mods **in parallel** on the loading pool, each mod's future waiting only for the futures of `LoadingModList.getDependencies(mod)`; `ModSorter` builds those from the dependency graph including ordering edges (`case AFTER -> topoGraph.putEdge(target, self)`). Without an edge the order would be a race. The platform's `neoforge.mods.toml` therefore declares an optional, ordering-only dependency on `spark` (`ordering = "AFTER"`): when spark is present Eris is constructed only after spark's constructor completed (deterministic, not luck); when spark is absent an optional dependency logs nothing (strict parity test). Tested by `SparkBundledTest` (`SPARKUSER service=true same=true`).
- **Port change.** `LaunchRequest.platform` (`Optional<PlatformEntry>`) became `platforms` (`List<PlatformEntry>`); `ReleaseManifest` gained a separate optional `spark` entry (`BundledMod`) that is deliberately not part of `components()` or `fingerprint()` (an existing lock stays valid). New ports: `ModsFolder` (fake and directory implementations, one contract suite).
- **Scope of the refusal.** The spark plugin is refused and `depend: [spark]` is satisfied only when a spark mod is loaded (`ModList.isLoaded("spark")` at plugin start): with `[spark] enabled = false` and no spark in `mods/`, the Bukkit spark plugin loads as any other plugin. There is no `Plugin` object for spark: `getPlugin("spark")` is null, as on Paper where the bundled spark is not a plugin. The `Spark` service is registered with a stand-in owner (a `Plugin` proxy named `spark`), because `SimpleServicesManager.unregisterAll` dereferences every registration's plugin.
- **Test profile.** The test harness writes `eris.toml` with `[spark] enabled = false` into every server it creates unless asked otherwise (`TestEnvironment.newServer(name, props, true)`), so the existing comparisons stay strict (profile a); `ParityTest.bundledSparkMatchesOfficialNeoForgeWithTheSameJarInMods` is profile (b).

- **Measured cost (2026-12-20, `SparkPerfTest`, stress set, 3 interleaved runs per variant, Windows, 3 GB heap, 5 `neoforge tps` samples per run after a 20 s settle).** Eris with `[spark] enabled = false` against Eris with the bundled spark (seeded config, background profiler off): boot 20.83 s against 20.10 s (-0.72 s); idle MSPT 0.288 +/- 0.014 ms against 0.354 +/- 0.046 ms, i.e. +0.066 ms (+23 % relative, tiny in absolute terms) against an allowance of 0.1205 ms: `PerfBudget` PASS. With `backgroundProfiler: true` (the Java sampler on Windows): boot 21.17 s, idle MSPT 0.313 +/- 0.034 ms, not distinguishable from the other two with n = 3 (the run-to-run spread is as large as the difference); recorded, not gated. The sample is small: treat the MSPT figure as "within the budget, cost not zero", and re-run with `-Deris.perf.runs=5` before quoting it.
- **Re-run with 5 runs per variant (2026-12-20, after the review fixes, machine shared with other builds so the spread is wide).** Boot 19.61 +/- 2.97 s (spark off), 21.42 +/- 3.81 s (bundled), 22.03 +/- 3.22 s (bundled, `backgroundProfiler: true`); idle MSPT 0.277 +/- 0.102, 0.341 +/- 0.174 and 0.333 +/- 0.084 ms. Budget: PASS, boot +1.81 s against 2.0 s allowed, MSPT +0.063 ms against 0.250 ms allowed. The three variants are not statistically distinguishable at this spread (standard deviations are as large as the differences); the boot margin is thin, so re-measure on a quiet machine before quoting it.
- **Quiet-machine re-run, 5 runs per variant (2026-12-20, `SparkPerfTest -Deris.perf.runs=5`, stress set, nothing else running at the start): PASS.** Boot 18.95 +/- 1.66 s (spark off), 20.41 +/- 1.98 s (bundled), 20.18 +/- 1.51 s (bundled, `backgroundProfiler: true`); idle MSPT 0.243 +/- 0.009, 0.252 +/- 0.013 and 0.319 +/- 0.018 ms. Bundled against off: boot +1.45 s (allowed 3.21 s by the Student-t rule), MSPT +0.009 ms (allowed 0.020 ms). The background profiler variant costs about +0.07 ms (+30 %) idle on Windows: recorded, not gated, which is why it stays off by default.
- **ATM10 boot gate with the noise guard (2026-12-20, `Atm10PerfTest`, 5 rounds, an M4 test server was running on the same machine):** boot 85.06 +/- 9.25 s official, 84.21 +/- 9.52 s Eris (-0.86 s); the 95 % noise of the difference is +/-16.5 s, above the 4 s limit, so the boot is not judged (test skipped, report "NOT JUDGED"). Idle MSPT 0.855 +/- 0.097 against 0.889 +/- 0.092 ms: +0.034 ms, allowed 0.166 ms, PASS.
- **ATM10 (468 mods, ships spark 1.10.124 in `mods/`), 2026-12-20, `Atm10Test`, 37 min: PASS.** The bundled copy stepped aside in the Eris and the Eris + plugin runs (the exact INFO line once, no `bundled spark` line, one `spark 1.10.124 (spark)` in the mod list, nothing extracted to `.eris/runtime/maven/me`). Boot 98.5 s official, 93.6 s Eris, 84.6 s Eris + hello plugin; idle MSPT 1.239 +/- 0.456, 1.107 +/- 0.156 and 1.130 +/- 0.286 ms; soak MSPT 0.909, 0.980 and 1.066 ms; Eris boot against official: 0 extra, 0 missing, 0 new problems; vanilla join refused identically. A run on a stripped pack (the bundled copy against 468 mods) was **not** done.
- **Review fixes (2026-12-20, after architect and reviewer).**
  - *Build graph.* The pinned jar is fetched by a leaf project `:third-party:spark` (`fetchSpark`, hash and size from `release.json`) that exposes two outgoing configurations, `sparkJar` (the jar) and `sparkApi` (the API classes). `:distribution`, `:versions:*:paper` (compile-only), `:test-plugins` and `:testkit` consume them; paper no longer calls `evaluationDependsOn(':distribution')`. `me.lucko:spark-api` exists only as `0.1-SNAPSHOT` on Paper's repository (a moving snapshot last updated 2025-09), which cannot be tied to 1.10.124, so the API classes are still cut out of the pinned jar, now in the shared project. `ci.yml` and `nightly.yml` cache `local/cache/spark` (the hash is recomputed on use).
  - *Permission silence (ADR-014 Amendment B).* A handler that returns the node's default when it has no entry (FTB Ranks) made `modAnswer` treat silence as an explicit answer and beat a plugin grant. The rule "equal to the node default means no opinion" now applies to every node, not only ours (`NodeAnswers.explicit`, unit-tested). Consequence, documented: an explicit entry equal to the default cannot be told apart from silence; the chain then continues to the plugin providers and ends at the default provider. The active handler cannot be switched inside a GameTest server, so the silent-handler rule is a unit test and the GameTest `pluginManagerGrantsRealSparkNodes` covers the chain with real spark node names.
  - *Gate prefixes.* `plugin-runtime` has no spark name: `BuiltIn` carries the API prefixes (`sharedPrefixes`) and the platform supplies `me.lucko.spark.api.`.
  - *Scan hardening.* `DirectoryModsFolder` reads entries with a bounded read (descriptor 4 MiB, nested jar 64 MiB): anything larger is an `IOException`, so a zip bomb or a huge descriptor is `Failed`, and `ModScan` also contains any `Error`. A spark nested through JarInJar (`META-INF/jarjar/metadata.json`, up to two levels, 64 jars per level, read in memory) is detected and steps the bundled copy aside. Multi-line TOML strings (`'''`, `"""`) are skipped as a whole, so they cannot fake a `[[mods]]` header or a `modId`.
  - *Service owner.* The `Plugin` stand-in now answers `getName`, `getDescription`/`getPluginMeta` (a real `PluginDescriptionFile`), `getLogger`, `getServer`, `getDataFolder` and `isEnabled`.
  - *Stale runtime copy.* After a spark bump, the old `.eris/runtime/maven/me/lucko/spark/<old>/` jar stays on disk. It is harmless (only the coordinate in `release.json` is passed to FML) and is not cleaned.
  - *Coverage of the shipped default.* `SparkBundledTest` (including `bundledSparkWithPluginsBootsFiveTimesInARow`, no `eris.toml`, to catch a race in the AFTER construction order), the bundled `ParityTest`, `DistributionContentsTest` and `SparkPerfTest` run with spark on. The stripped-ATM10 run of the bundled copy is on the release checklist (`docs/RELEASE-CHECKLIST.md`).
- **Scan cost.** `ModScan` over the 468 ATM10 jars (spark sorts late, so almost every jar is opened): 626 ms cold-ish, about 235-260 ms warm, once per boot, against a boot of about 75 s. Not optimised.

Not done, as decided: plugin frames stay unattributed in profiles; the nightly Modrinth check is not added.

## Needs the user

1. **Who wins when the pack already has spark.** The request words lean toward "the bundled one is not considered when the mod loader finds spark" (pack wins). This ADR recommends exactly that, for every version, because the alternative (bundled newer wins) needs hiding a jar in `mods/`.
2. **Default on.** Confirm `[spark] enabled = true` by default, with the background profiler seeded off. Spark's own default (background profiler on) costs a continuous sampler.
3. **Amend the parity sentence** ("Eris without plugins equals official NeoForge") as in decision 7; changes CLAUDE.md and ARCHITECTURE section 4.
4. **Source-offer route** (release asset vs third-party server) and the legal confirmation of section 1.
5. **Plugin attribution in profiles**: accept the gap for the first release, or pay for an Eris-owned host (option ii).

## Still to verify

- Source commit of 1.10.124 (diff or `javap`), and that the full sha512 matches Modrinth's.
- FML 4.0.45 tag against branch `1.21.1` for `UniqueModListBuilder` and `ModsFolderLocator`.
- Whether `.mods.toml` (legacy name) is still read by FML 21.1 and must be scanned.
- Async-profiler and bytebuddy notice obligations.
- `spark-api` has no Minecraft types; class identity through the ADR-007 gate.
- Idle MSPT and boot time with the bundled copy; log lines spark prints at enable with the seeded config (expected none above DEBUG besides the mod-list entry).
- Behaviour of `/spark` with `eris:bridge` and a plugin permission manager (decision 6).
- Whether Paper 1.21.1 build 133 matches `main` on the `paper.preferSparkPlugin` and config keys.
