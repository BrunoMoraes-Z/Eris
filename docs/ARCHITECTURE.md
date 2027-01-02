# Eris — Architecture

> Status: **draft v4 (pre-implementation)** · Date: 2026-12-19
> Open-source Java project, started as a learning project, aiming for production use.
> groupId `dev.brms` · base package `dev.brms.eris` · main artifact `eris-<mc>-<version>.jar`

---

## 1. Overview

Eris is a **hybrid Minecraft server distribution**: a single server jar that runs **NeoForge mods** and **Paper plugins** together. It belongs to the same lineage as MCPC+, Thermos, Crucible, Magma, Mohist, Youer and Arclight.

Administrators run Eris like any other server:

```
java -Xmx8G -jar eris-1.21.1-0.1.0.jar nogui
```

What sets Eris apart within that lineage:

1. **No source patches.** No decompiled fork of vanilla or NeoForge. Hybrid behaviour is injected at load time with Mixin (the Arclight route, not the Magma/Mohist/Youer route). This keeps each port cheaper and means no Mojang code is distributed.
2. **Plugin layer written from scratch** against the **public Paper API**, instead of porting CraftBukkit. A `bridge-api` separates the Paper API from game classes.
3. **NeoForge pinned per release.** Every Eris version is built and tested against one exact NeoForge version. Nothing is resolved to "latest" at runtime.
4. **One folder per game version** (`versions/mc-1.21.1`, later `versions/mc-26.1`), so ports are fast.

Non-negotiable priority: **mod stability → performance → plugin compatibility**. An Eris server without plugins must be indistinguishable from official NeoForge in game behaviour, in tick cost, and in log severity: no changed behaviour and no new WARN/ERROR. Eris's own informational lines (INFO only, listed in section 10) are allowed. The bundled spark profiler (ADR-021) is the one exception: with `[spark] enabled = false` Eris matches official NeoForge exactly; with it on, the baseline is official NeoForge with the same pinned spark jar in `mods/`. Eris's injections (Mixins, access transformers, event listeners) stay installed with or without plugins, so there is one code path and consistent results; with no plugins and no permission provider they must not change behaviour and must exit early.

### Target

| Item | Value |
|---|---|
| Minecraft | 1.21.1 (reference modpack: ATM10) |
| Loader | NeoForge 21.1.x, exact version pinned per release (current candidate: 21.1.268, FML 4.0.45) |
| Plugin API | Paper API 1.21.1 (`paper-plugin.yml` and `plugin.yml`) |
| Java | 21 (required by 1.21.1; the whole jar runs on it) |
| Next version | 26.1 (Stage 3; NeoForge 26.1.x exists and runs on Java 25) |
| Build | Gradle multi-project, Groovy DSL |

## 2. Reference projects

| Project | Approach | What to study |
|---|---|---|
| **Arclight** (branch `FeudalKings`: 1.21.1 / NeoForge 21.1.264; default branch: 26.1.2) | Mixin over NeoForge + CraftBukkit | In-process boot, first-boot install, how it enters FML, mod conflicts |
| **Youer** (MohistMC, NeoForge 21.1.268) | Fork of NeoForge with source patches | Build-time capture of launch args, single-jar distribution |
| **Mohist** (1.21.1 runs on **Forge** 52, not NeoForge) | Source patches over Forge | Historical maintenance lessons only |
| **Magma** | Source patches over Forge | Maintenance lessons across versions |
| **Thermos / Crucible / MCPC+** | Source patches (1.7.10) | Compatibility and stability history |
| **Paperclip** | Jar that downloads vanilla and patches it | Legal model: the jar holds no Mojang code |

Studying is not copying. Third-party code only enters through an ADR that records its licence and origin. Arclight and Youer are GPL-3.0; Eris reimplements from behaviour, it does not copy.

## 3. Non-goals

- Fabric, Quilt or any other loader.
- Source patches on vanilla or NeoForge; distributing Mojang code.
- Plugins that rely on **NMS or CraftBukkit** (`net.minecraft.*`, `org.bukkit.craftbukkit.*`) until Stage 2 decides otherwise (ADR-004). Bytecode remapping of Spigot-mapped plugins is the one exception, track L1 (ADR-017): per-jar, for NMS-granted plugins only, with the mapping file fetched on the operator's machine and never shipped.
- Gameplay-changing optimisations (Paper-style) in Stage 1.
- Folia, Velocity, BungeeCord; web panel; multi-instance management. (`eris.toml` `[proxy]` flags are served to plugins only; Eris performs no proxy forwarding, ADR-032 Amendment A.)

## 4. Principles

1. **Mods come first.** The hybrid layer must not add errors, warnings or behaviour changes to a mods-only server.
2. **Zero cost when idle, one code path.** Injections are installed always, never conditionally, so a server has a single behaviour. Without plugins (and without a registered permission provider, ADR-014) every hook returns on its first instruction, changes nothing and no Paper object is created.
3. **NeoForge event before Mixin.** Mixin only where there is no event, and in the least invasive form (section 8.3).
4. **A plugin failure never takes down a mod or the server.**
5. **Prepare separately from execute.** What to download and verify is computed by pure functions; network, disk and processes sit behind ports.
6. **Vertical before abstract.** Code moves into a shared module only once it exists in two real versions.
7. **Dependencies point inwards** (section 6.2). Minecraft code is confined to `versions/`.
8. **Touch as few internals as possible.** Use public NeoForge/FML/JDK APIs and arguments. Every unavoidable internal access lives in one small, tested class.
9. **Always measure.** Every phase has a performance budget enforced by tests.
10. **Verify, don't assume** (section 15).

## 5. How the server starts

```
java -jar eris-1.21.1-x.y.z.jar nogui
│
├─ 1. Bootstrap (plain Java, inside the jar; Main-Class + Launcher-Agent-Class)
│     banner · checks Java 21 · reads eris.toml · checks .eris/lock.json
│     first boot / invalid runtime:
│        downloads Mojang server.jar and the pinned NeoForge installer (hashes embedded at build time)
│        runs the installer in a short-lived child process (ADR-002) → libraries/ and patched server jar
│        verifies generated files against reference hashes recorded at build time
│     extracts the embedded Eris platform to .eris/runtime/
│
├─ 2. NeoForge launch, same JVM and same process (ADR-002)
│     replays the unix_args.txt captured at build time:
│        grafts the 8 module-path jars into the boot layer (one isolated class)
│        applies --add-opens/--add-exports via Instrumentation.redefineModule
│        sets the -D properties (legacyClassPath, ignoreList, libraryDirectory, ...)
│     appends --fml.mavenRoots/--fml.mods so FML loads the Eris platform
│     calls cpw.mods.bootstraplauncher.BootstrapLauncher.main(args)
│
├─ 3. FML loads the Eris platform alongside the mods in mods/
│     Eris Mixins applied · hooks registered (inactive) · /eris available
│
└─ 4. ServerAboutToStart → plugin-runtime loads plugins/ → server reaches "Done ("
```

### 5.1 FML integration (ADR-002)

- **Same process (decided).** The server runs in the bootstrap's JVM. The only child process is the NeoForge installer, once, on first install or repair, because it calls `System.exit` on failure.
- **Boot layer graft (decided, unavoidable).** BootstrapLauncher 2.0.2 and securejarhandler 3.0.8 require their modules in `ModuleLayer.boot()`. Without `-p` on the command line, the only known way is to graft them into the boot layer through JDK internals, as Arclight and Youer do. In Eris this lives in a single class in `versions/<mc>/boot`, is reimplemented rather than copied, and has a canary test per JDK version. The F1 spike first confirms that no public-API alternative works and records the result.
- **Opens/exports** go through `Instrumentation.redefineModule` (public API, via `Launcher-Agent-Class`), not through `implAddOpens`.
- **Platform entry (proposed, confirm in F1).** The platform is an ordinary mod jar under `.eris/runtime/maven/`, loaded with FML 4.0.45's public `--fml.mavenRoots`/`--fml.mods` arguments. It stays out of `mods/` and needs no custom locator.
- **Forbidden:** reflection or `Unsafe` on ModLauncher, FML, Mixin, Brigadier or `JarContents` internals. This is what makes Arclight fragile with mods.

This coupling changes between NeoForge versions, so it lives in `versions/<mc>/boot`.

## 6. Repository layout

```
eris/
├─ settings.gradle  build.gradle  gradle.properties
├─ gradle/libs.versions.toml
├─ build-logic/                      # convention plugins (Groovy)
│  └─ src/main/groovy/
│     ├─ eris.java-conventions.gradle      # toolchain 21, -Xlint, tests, ArchUnit
│     ├─ eris.neoforge-conventions.gradle  # ModDevGradle
│     └─ eris.distribution-conventions.gradle
├─ eris-meta/                        # build-generated version, branding, banner
├─ architecture-rules/               # shared ArchUnit rules, run by every module (F0)
├─ bootstrap-core/                   # pure bootstrap domain
├─ bootstrap/                        # jar Main-Class: prepares and launches
├─ bridge-api/                       # game ↔ plugin contracts, no MC and no Paper
├─ plugin-runtime/                   # plugin engines, no MC and no Paper
├─ versions/
│  └─ mc-1.21.1/
│     ├─ boot/                       # NeoForge 1.21.1 launch: captured args, boot-layer graft
│     ├─ platform/                   # runs in-game: Mixins, hooks, bridge, /eris
│     └─ paper/                      # Paper API 1.21.1 on top of the bridge
├─ distribution/                     # assembles eris-<mc>-<version>.jar
├─ test-plugins/                     # Paper fixture plugins
├─ testkit/                          # boots real servers and compares
├─ benchmarks/                       # JMH
├─ docs/  (ARCHITECTURE.md, PORTING.md, adr/)
└─ .claude/agents/
```

### 6.1 Modules

| Module | Responsibility | Depends on | Phase |
|---|---|---|---|
| `eris-meta` | `ErisVersion` (build-generated resource), banner, name and branding; `dev.brms.eris.meta.config`: `ErisConfigFile` (the one reader and line-preserving writer of `eris.toml`), `ErisConfigDefaults`, `ErisConfigTemplate` (the commented default file), ADR-032 | nothing | F0, ADR-032 |
| `architecture-rules` | ArchUnit rule set and `architectureCheck` entry point, applied to every module by `eris.java-conventions` so rules are never copy-pasted | ArchUnit only | F0 |
| `bootstrap-core` | Records and sealed types: pinned components, prepare plan, lock, checksums, errors with exit codes; `ErisSettings` (the bootstrap's keys of `eris.toml`) | `eris-meta` | F1 |
| `bootstrap` | Jar main: Java check, config, downloads, verification, installer, extraction, launch | `bootstrap-core`, `eris-meta` | F1 |
| `versions/mc-1.21.1/boot` | Captured launch args, boot-layer graft, `BootstrapLauncher` call, platform arguments | `bootstrap-core` | F1–F2 |
| `versions/mc-1.21.1/platform` | Mixins, hooks, `bridge-api` implementation, `/eris`, plugin lifecycle | `bridge-api`, `plugin-runtime`, `eris-meta`, NeoForge + MC | F2 |
| `bridge-api` | `GameBridge`, `PlayerBridge`, `WorldBridge`, `CommandBridge`, `TickSource`, `HookPoint<E>` | nothing | F4 |
| `plugin-runtime` | Descriptors, dependency graph, class loaders, event bus, scheduler, failure boundary | `bridge-api` | F4 |
| `versions/mc-1.21.1/paper` | Paper API `Server`, `Player`, `PluginManager`… on top of the bridge | `bridge-api`, `plugin-runtime`, `paper-api` | F4 |
| `distribution` | Packs everything and embeds the pinned-component list with hashes | all of the above | F1 |
| `test-plugins`, `testkit` | Fixtures, system tests, perf budgets | — | F1+ |
| `benchmarks` | JMH benchmarks of the idle hot paths and the allocation gate (profile `CORE`: `bridge-api` and `plugin-runtime` only) | `bridge-api`, `plugin-runtime`, JMH | F3+ |

### 6.2 Dependency rules

```mermaid
flowchart LR
  bootstrap --> bootstrap-core
  bootstrap --> eris-meta
  bootstrap-core --> eris-meta
  boot["versions/mc-X/boot"] --> bootstrap-core
  plugin-runtime --> bridge-api
  paper["versions/mc-X/paper"] --> plugin-runtime
  paper --> bridge-api
  platform["versions/mc-X/platform"] --> plugin-runtime
  platform --> bridge-api
  platform --> eris-meta
  paper --> eris-meta
```

- `bootstrap*`, `bridge-api`, `plugin-runtime` and `eris-meta` do not import Minecraft, NeoForge or Paper.
- `versions/*/paper` imports the Paper API, **never** Minecraft: it compiles in seconds and is tested against a fake bridge.
- Only `versions/*/platform` touches Minecraft and NeoForge game classes; only `versions/*/boot` touches the NeoForge boot mechanism.
- Nothing that runs in-game depends on `bootstrap`.
- Rules are enforced with ArchUnit (`architecture-rules`, run by every module's `check`), not just documented. The profile follows where the module lives: `CORE` (everything else), `BOOTSTRAP` (`bootstrap`, `bootstrap-core`), `VERSIONED` (`versions/*/platform`, `paper`) and `VERSIONED_BOOT` (`versions/*/boot`). Enforced today: no Minecraft/NeoForge/Paper packages outside `versions/`; no `dev.brms.eris.mc*..` outside `versions/`; no `dev.brms.eris.bootstrap..` outside the bootstrap modules and `versions/*/boot`; no Lombok; everything under `dev.brms.eris`. Each rule has a failing-fixture test. F4a added: `PAPER_BINDING` (`versions/*/paper`: no `net.minecraft`, `net.neoforged`, `cpw.mods` or non-Brigadier `com.mojang`; no `platform`/`boot` packages) and `PAPER_FIXTURE` (`test-plugins`: Paper API only) profiles, plus `bridge-api` must not import `dev.brms.eris.plugin..`.

### 6.3 Per-version strategy

- Porting to 26.1 = copy `versions/mc-1.21.1` to `versions/mc-26.1`, change the pinned versions, fix what no longer compiles and run the same suite. Whatever repeats and proves stable moves into the shared modules (ADR-005).
- One distribution jar per game version. No runtime adapter selection.
- Each folder declares the toolchain of its version (21 for 1.21.1, 25 for 26.1); outside `versions/`, `--release 21`.
- `docs/PORTING.md` records the steps and pitfalls of every port.

## 7. Bootstrap

### 7.1 Usage

```
java [-Xmx...] -jar eris-1.21.1-x.y.z.jar [nogui] [server args]
```

Eris-specific options use a prefix so they never collide with server arguments:

- `--eris-prepare-only`: download, install and verify, then exit (Docker images, CI).
- `--eris-verify`: check the runtime against the lock and exit.
- `--eris-no-platform`: start official NeoForge without the Eris platform (parity-test baseline, and "is Eris the problem?" diagnostics).
- `--eris-no-banner`.

EULA: same behaviour as vanilla (creates `eula.txt` with `false` and stops). Eris never accepts the EULA on the user's behalf.

### 7.2 Integrity

- The Eris build embeds the pinned-component list: URL, size and hash of `server.jar` (Mojang SHA-1), of the NeoForge installer (Maven `.sha1`), and of the files the installer generates.
- The installer profile declares no output hashes, so the build measures them from a reference install. Whether the installer output is deterministic is still to be measured (section 15). If it is not, the non-deterministic files fall back to trust-on-first-use recorded in the lock.
- At boot, everything is checked against that list. A mismatch is an error with its own exit code, never a warning.
- `.eris/lock.json` records the prepared state; later boots do a fast check (size and timestamp; full hash with `--eris-verify`).
- Parallel downloads on virtual threads, per-host connection limit, content-addressed cache in `.eris/cache/`.
- The installer runs with `--offline` only when every input it needs is local. Measured in F1a: the installer also downloads about 100 libraries and a mirror list, none of which the release pins yet, so the bootstrap never passes `--offline` today. Pinning and caching the libraries (they are all listed in the installer's `install_profile.json` and `version.json`, with hashes) is the follow-up that makes a repair fully offline. Until then, **repairing an interrupted or partial install needs network access** (a boot with a fully prepared runtime never does).
- Download hardening: every download is capped at the pinned component size and aborted as soon as it is exceeded; stale `*.part`/`*.tmp`/`*.eris-tmp` files in `.eris/cache/` and next to placed files are deleted at the start of each boot; the installer child process is killed (with its descendants) on interrupt or after a 15-minute timeout (`InstallerFailed`).
- Platform jar: the distribution embeds `eris-platform.jar` and `eris-platform.properties` (`version`, `sha256`, computed at build time). Every boot (unless `--eris-no-platform`) ensures `.eris/runtime/maven/dev/brms/eris/eris-platform/<v>/eris-platform-<v>.jar` has that hash and rewrites it atomically otherwise; a build without an embedded platform starts like `--eris-no-platform` and prints one `[Eris]` line saying so. A fully prepared boot prints only the banner and, unless `[spark] enabled = false`, the one bundled-spark line below.
- Bundled spark (ADR-021, `docs/THIRD-PARTY.md`): the distribution embeds the unmodified spark 1.10.124 NeoForge jar as `eris-spark.jar`; its URL, size, SHA-256 and upstream commit are pinned in `release.json` (`spark`, outside the lock fingerprint) and the build refuses a jar that differs. Before launch the bootstrap reads `eris.toml` (`[spark] enabled`, default true), scans `mods/*.jar` by content (`neoforge.mods.toml`/`mods.toml`, `modId = "spark"`) and either prints `[Eris] INFO spark mod found in mods/ (<file>, <version>): the bundled spark <v> is not used.` (the pack's copy wins whatever its version), or extracts the jar to `.eris/runtime/maven/me/lucko/spark/<v>/`, seeds `config/spark/config.json` with `backgroundProfiler: false` only when the file is absent and prints `[Eris] INFO bundled spark <v> enabled`. A scan that fails prints one WARN and offers nothing. `--eris-no-platform` drops spark too. FML gets one `--fml.mavenRoots` and one comma-separated `--fml.mods`.
- Placing the pinned `server.jar` at `libraries/net/minecraft/server/<mc>/server-<mc>.jar` (the install profile's `serverJarPath`) makes the installer skip its own download of the Mojang jar ("Considering Minecraft server jar" is followed directly by "Downloading libraries"). Verified by running the real installer.
- In F1a every generated file is trust-on-first-use: the lock records SHA-256 of everything under `libraries/` after the first install. Reference hashes measured at build time remain open (section 15).

### 7.3 Server layout

```
<server>/
├─ eris-1.21.1-x.y.z.jar
├─ eris.toml                 # all Eris settings, one commented file (ADR-032), created on first start: spark, plugins, commands, libraries, bukkit
├─ eula.txt  server.properties
├─ mods/  plugins/  config/  world/  logs/  crash-reports/
├─ libraries/                # generated by the NeoForge installer
└─ .eris/                    # cache, lock, extracted platform (runtime/maven/...),
                             # plugin-libraries/ (what plugins download, ADR-026; created on first use)
```

### 7.4 Ports

| Port | Real | Test |
|---|---|---|
| `ArtifactDownloader` | `HttpClient` + virtual threads | in-memory fake |
| `InstallerRunner` | official NeoForge installer in a short-lived child process | fake that produces the expected tree |
| `ServerLauncher` | in-process launch (ADR-002) | fake that emits scripted log lines |
| `Clock` / file system | default / `Path` | fixed clock / jimfs |

Fakes and real implementations run the same contract suite.

### 7.5 Domain (as implemented in `bootstrap-core`)

All types are in `dev.brms.eris.bootstrap.core` and are pure (no I/O).

```java
record Checksum(Algorithm algorithm, String hex)            // SHA1 (Mojang, Maven) or SHA256 (lock)
record PinnedComponent(String id, URI source, long size, Checksum checksum, String relativePath)
record ReleaseManifest(String minecraft, String neoForge, int javaMajor,
                       PinnedComponent serverJar, PinnedComponent installer,
                       List<String> trackedRoots)            // fingerprint() identifies the release
record Lock(String release, Instant preparedAt, List<LockedFile> files)
record PrepareState(Optional<Lock> lock, Set<String> missingFiles, Set<String> modifiedFiles,
                    Set<String> cachedComponents, boolean installerInputsCached)
sealed interface PrepareStep { Download, Place, RunInstaller(installer, offline), RecordLock(roots) }
record PreparePlan(ReleaseManifest release, List<PrepareStep> steps)
PreparePlanner.plan(release, state)                          // pure: fresh, valid, missing, corrupted, changed release
abstract sealed class ErisException { UnsupportedJava 10, InvalidServerDirectory 11, UsageError 12,
    NetworkFailure 20, ChecksumMismatch 21, RuntimeNotPrepared 22, InstallerFailed 30,
    LauncherNotFound 40, LaunchFailed 41 }
```

Deviations from the original sketch, found while implementing F1a:

- `ReleaseManifest` has named `serverJar` and `installer` components instead of a `components` list, and no `erisVersion` (the data file is version-independent; the version comes from `eris-meta`) and no `capturedLaunchArgs` (the captured `unix_args.txt` belongs to `versions/*/boot`, F1b, so `bootstrap-core` stays free of NeoForge knowledge).
- `PrepareStep.Verify` and `ExtractPlatform` are replaced by `Place` (cache to `relativePath`) and `RecordLock`; platform extraction arrives with F2. A locked file that changed is not a step: the planner throws `ChecksumMismatch`, so it is never repaired silently. A locked file that is missing is repaired by installing again.
- `ErisException` has nested subclasses and more cases (codes above); `1` and `2` are left to the JVM.
- Release data is a JSON file (`versions/mc-1.21.1/release.json`) packed into the jar as `eris-release.json`. JSON is read and written by a small reader in `bootstrap-core` instead of Jackson: the bootstrap's classes stay on the application class path while NeoForge runs in its own layer, so it carries no third-party dependency.
- Ports are `ArtifactDownloader` (one URL to one file; parallelism and the per-host limit live in the caller, so they are tested once), `InstallerRunner` and `ServerLauncher`. Clock is `java.time.Clock`; the file system is the default one on a temporary directory, not jimfs, because hashing, atomic moves and the installer child process need a real one.
- The lock fast check is: size differs means modified; time differs means re-hash (equal hash is accepted); same size and time is trusted. `--eris-verify` always hashes.

## 8. In-game platform (`versions/<mc>/platform`)

### 8.1 Lifecycle

```
FML loads the platform        → Eris Mixins applied; hooks registered (inactive)
FMLCommonSetup                → one-line log with the Eris version; metrics
ServerAboutToStart            → if plugins/ holds a jar: extract the plugin layer, ServiceLoader finds the
                                binding, GameBridge created; discover → load → enable (graph order)
                                (NeoForge registries are already frozen: see 9.1)
                                if plugins/ is absent it is created empty (dedicated server, as Paper);
                                if it has no jar: nothing else happens, nothing is logged
first tick                    → plugin scheduler runs on ServerTickEvent.Pre (registered on first use)
ServerStopping                → disable in reverse order; scheduler drained with a timeout
```

Implemented in F4b (`PluginService`): the lifecycle listeners are the only plugin-related listeners an idle server has; the bridge registers its NeoForge listeners (login, logout, chat, commands, tick) only when it is created.

**Commands and `RegisterCommandsEvent` (verified in NeoForge 21.1.268).** The event is posted from the `Commands` constructor (`EventHooks.onCommandRegister`), which `ReloadableServerResources` runs while the world is loaded, before the `MinecraftServer` exists and therefore before `ServerAboutToStartEvent` (posted from `DedicatedServer.initServer`, `GameTestServer.initServer`). Plugins enable after the dispatcher is built, so plugin commands are registered dynamically into `server.getCommands().getDispatcher()`, and the client command tree is resent to online players. `/reload` builds a new `Commands` (on a worker thread: `ReloadableServerResources` constructs it in a `CompletableFuture` continuation) and fires the event again, so every live plugin command is registered again from the event, at `EventPriority.LOWEST` so that mods' literals are already present and are left alone (Brigadier merges a node onto an existing one and keeps the existing `requires`). Brigadier has no node removal and reflection on it is forbidden: each label has one permanent node that delegates to a platform-owned map, and `requires` turns false once the plugin unregisters it. A label that already belongs to a vanilla or mod command is never replaced (Brigadier would overwrite its executor); the plugin command stays reachable as `plugin:label`.

### 8.1.1 Bundled spark (ADR-021)

spark is an ordinary mod from the platform's point of view and the platform never references its classes. Three things touch it: `neoforge.mods.toml` declares an optional, ordering-only dependency (`AFTER`) so Eris is constructed after spark and its `ServerAboutToStart` listener runs after spark registered the API; `PluginService` checks `ModList.isLoaded("spark")` and then (a) shares `me.lucko.spark.api.` through the plugin-layer gate (ADR-007 amendment) and (b) tells the plugin runtime that spark is built in, so the Bukkit spark plugin is refused with `The spark plugin will not be loaded as this server bundles the spark profiler.`, `depend`/`softdepend: [spark]` are satisfied and the `Spark` service is registered; `eris:bridge` answers spark's mod-owned `spark.*` nodes through the permission chain (ADR-014 amendment B). With no spark mod, none of this runs.

### 8.2 Commands and branding

- `/eris version` (Eris, MC, NeoForge, Paper API, Java), `/eris plugins`, `/eris status` (time per plugin per tick, counted errors).
- Paper's `/version` (`ver`, `about`) and `/plugins` (`pl`), and their `bukkit:` forms, answer with Eris data. They are the only commands of Bukkit's own map that reach the dispatcher (an explicit list; Bukkit's `reload` never does, so vanilla `/reload` stays). They hold in the dispatcher what the map gives them: a plugin command or a `[commands.aliases]` entry that takes one of the labels in the map takes it in the game too. As on Paper, a `plugin.yml` command named `version` or `plugins` does not replace them, nor does one of its aliases take a name of theirs from a `plugin.yml` command (the plugin keeps `plugin:name`); a `plugin.yml` command whose own name is one of their aliases (`about`) takes it. A mod that owns one of the names keeps it, also with `plugin-overrides-mod` on. Like the rest of the plugin runtime they exist only when there is a plugin.
- `bukkit.command.help`, `bukkit.command.plugins` and `bukkit.command.version` default to everyone, `bukkit.command.reload` to operators (Paper's `CommandPermissions`). They are declared under `craftbukkit` after the plugins, where Paper declares them: a plugin's definition or an early `permissions.yml` (`[permissions]` of `eris.toml`, the default) wins, a late one is skipped, as for the vanilla nodes.
- Differences from Paper: `/version` answers at once on the server thread instead of looking up updates on another thread (no "Checking version, please wait..."), and says that Eris checks none; `/plugins` is Bukkit's flat list, not Paper's grouped one; the `bukkit.broadcast`, `bukkit.broadcast.admin` and `bukkit.broadcast.user` permissions are not declared.
- Same-name plugin and vanilla or mod commands: see the "Plugin command names" paragraph in 9.4 (ADR-023). Its `config/eris/commands.toml` is folded into `[commands]` of `eris.toml` on the first start (ADR-032).
- The brand sent to clients (F3 screen) stays NeoForge's by default, so client mods that inspect it are not confused (to verify; configurable in `eris.toml`).

### 8.3 Mixin policy

- Order of preference: **NeoForge event → MixinExtras (`@WrapOperation`, `@WrapWithCondition`, `@ModifyExpressionValue`) → `@Inject`**. MixinExtras 0.5.5 ships inside NeoForge 21.1.268.
- Forbidden: `@Overwrite`, `@Redirect`, coremods, broad access transformers.
- Every Mixin has `require = 1`, a comment stating target and reason, and a test proving it was applied.
- Every handler starts with `if (!hook.active()) return;`.
- Ordering against other mods comes from the Mixin config `priority`, not from registration order (configs passed by FML argument register after mod configs). Eris Mixins use non-invasive wrapping so that they chain with other mods regardless of order. F1/F2 test this against a fixture mod that targets the same method.
- The `testkit` boots with `-Dmixin.debug.verify=true` against ATM10; a conflict with a pack mod is a blocking bug.
- `ServerStopMixin` wraps the `ServerChunkCache.tick` call of the `stopServer` loop (a stop with chunk generation still running can spin forever in vanilla: unbounded `unloadQueue` drain, and the chunk tasks that release the generation reference are skipped once `haveTime()` is false). It acts only while plugins run (`PlatformHooks.STOP_LOOP`, on from plugin start to `ServerStopped`); without plugins it calls the original with the original arguments. Regression reproducer: `WorldsDifferentialTest`.
- The dispenser Mixins (ADR-027) are all MixinExtras and act only while a plugin runtime is open (`DispenserMixinSupport.handler()` is null otherwise). `DispenserMixin` wraps the `DispenseItemBehavior#dispense` call of `DispenserBlock#dispenseFrom` and `DropperBlock#dispenseFrom` and posts `BlockDispense` before the behaviour runs; `ProjectileDispenseBehaviorMixin` is the only touch of `ProjectileDispenseBehavior#execute` (wraps `addFreshEntity` to record the dispenser, `asProjectile` and `shoot` to apply a plugin's item and velocity edits); `DefaultDispenseItemBehaviorAccess` is an invoker interface so a cancelled dispense still plays the behaviour's own click and animation. Static scan of the ATM10 pack (every Mixin class listed by the 438 Mixin configs of the 468 jars): no pack Mixin targets `ProjectileDispenseBehavior#execute` or the `dispense` call; Farmers Delight (`@Inject` with `CAPTURE_FAILHARD` at `getDispenseMethod`, which cancels for its cutting board and so bypasses `BlockDispense`) and Irons Spellbooks (`@Inject` at the head and tail of `dispenseFrom`) are the only ones that inject into `dispenseFrom`. An ATM10 boot under `-Dmixin.debug.verify=true` (`MixinAuditTest`) has not been run for these Mixins yet.
- World-protection hooks (ADR-039; the platform side of fire, fluids, buckets and hoppers is implemented, the rest is contracts) never use `@WrapOperation` or a cancellable `@Inject`: they change a boolean or number the game already tests (`@ModifyExpressionValue`, `@ModifyReturnValue`, `@WrapWithCondition` on a call whose result is unused), so an idle site allocates nothing before C2 either. The fire Mixins (`FireBlockMixin`, `FluidPlaceMixin`, `SmallFireballFireMixin`, `LightningBoltFireMixin`, `ExplosionFireMixin`, `FlintAndSteelFireMixin`, `FireChargeFireMixin`) act only while a plugin listens (`FireMixinSupport`). MixinExtras decides a `@WrapWithCondition` before any `@WrapOperation` of the same call is entered, whatever the priorities (order probe against the shape of Supplementaries' wrap of the fire spread `setBlock`), so a refused spread runs no mod wrapper. Value hooks differ: a `@ModifyExpressionValue` of a higher Mixin priority runs earlier, so the fire ones also set the injector `order` (100) to run after mods' hooks of the same value; a `@ModifyReturnValue` of a higher priority runs later.
- Fluids and buckets (ADR-039): `FlowingFluidMixin` asks before the flow down and each side flow of `FlowingFluid` and ends the spread after a refused down flow; `FluidPlaceMixin` also covers formation (the value `EventHooks#fireFluidPlaceBlockEvent` returns); `BucketItemMixin` asks at the last guard of `BucketItem#use`, real players only; `PlacementContextMixin` notes, right before `CommonHooks#onPlaceItemIntoWorld` posts the place event, which hand and stack the item use took (`PlacementFrames`, so `BlockPlace` names them), and while plugins are asked about a powder snow placement the player holds the full bucket again, as on Paper, where the event comes before the exchange (ADR-039 section 3). They act only while a plugin listens (`FluidMixinSupport`). Not seen: a fluid with spreading code of its own (not extending `FlowingFluid`, or overriding `spread`), a mod's own fluid interaction that sets the block itself, mod pipes, pumps, tanks and machines that place or take fluid, a bucket that overrides `use` without calling `super`, milking and catching a mob with a bucket. A bucket clicked on a cauldron is asked in the cauldron helpers (ADR-071 track B4), powder snow included, which Paper does not ask about.
- Exception to the active check (ADR-019): the hooks that save and load an entity's plugin data test the data itself, not whether plugins run. Plugins are disabled before the last save, so a switch would lose data at every stop. An entity without plugin data loads and saves as on official NeoForge. The same holds for block entities, whose hooks also keep the data out of client packets (Amendment A, not implemented yet).
- Duck interfaces (`@Unique` + interface) keep the Paper object inside the entity instead of global maps.
- **Prove every Mixin applied.** A Mixin whose target class is not loaded by ModLauncher's `TransformingClassLoader` (for example a library in the boot layer such as Brigadier) is skipped silently: `require = 1`, `"required": true` and `-Dmixin.debug.verify=true` report nothing. Every Mixin therefore ships with a GameTest asserting `MixinAudit.isApplied("<MixinSimpleName>")` (see `ErisGameTests.mixinApplied`). A Mixin without that test is not accepted.

### 8.4 Client compatibility

The platform is a server-side mod and must never make a client without Eris refuse to join. Verified at the source (NeoForge 21.1.268, FML 4.0.45) and by test:

- FML 4.0.45 has no `displayTest` in `ModInfo`; the mods.toml `side` of a dependency only says where that dependency applies, not that clients must have the mod.
- The join check is network negotiation (`NetworkRegistry.initializeOtherConnection` for clients that send no NeoForge channels, `initializeNeoForgeConnection` for NeoForge clients). It compares registered payload ids, versions and the `optional` flag, never mod ids. A vanilla client is refused only when some registration is non-optional.
- The platform registers no payloads, no registry entries and no extensible enums, so negotiation succeeds for vanilla and plain NeoForge clients. Rule for every platform feature: a payload registered by Eris is always `optional()`, and a new synced registry entry needs an ADR.
- `ClientJoinTest` (testkit) proves it: a minimal protocol 767 client joins official NeoForge and Eris with the same packet trace, and the server status advertises nothing Eris-specific.
- Plugin messaging (ADR-037, Amendment B): outbound, Eris encodes only its own payload class and sends it only on a channel the client announced in `minecraft:register` and no mod answers for. Inbound, it takes a message only where the game would discard it, after the vanilla codecs, NeoForge's registry and every mod's injection had their say, and only on a channel a plugin listens on. It never registers a payload with NeoForge and caches no ownership, so a mod's channel wins however and whenever the mod registers it. Eris adds no channel limit of its own: NeoForge's `maxAdhocChannelLimit` is the bound.

## 9. Paper plugins

### 9.1 Scope

- **Stage 1 (F4), basic injection:** `paper-plugin.yml` and `plugin.yml`, bootstrap/loader/lifecycle, commands through Brigadier (native to MC), sync and async scheduler, join/quit/chat events, basic `Player`, Adventure.
- **Paper bootstrapper:** on Paper it runs before registries exist. In Eris, F4 supports only command registration in the bootstrapper; modifying registries is out of scope because NeoForge freezes them earlier. Moving the bootstrapper into NeoForge's registration phase is an ADR-004 topic.
- **Stage 2, fine-tuning:** coverage driven by real plugins (LuckPerms, EssentialsX…), permissions, inventory, world, differential tests Paper vs Eris.
- Out: NMS, CraftBukkit, Paper internals.

### 9.2 `bridge-api`

- Identity through `UUID` and stable keys, never through MC objects.
- Explicit thread contract on every method (`@MainThread`/`@AnyThread`, checked by tests that scan the whole package). `@AnyThread` on a read means a racy snapshot as Paper gives; mutations are `@MainThread`; violations throw Paper's `Asynchronous <op>!` ([ADR-009](adr/009-threading-model.md)).
- Every hook fires on the server thread except two: `PlayerHooks#preLogin()` (ADR-009 Amendment A) and `PlayerHooks#tabComplete()` (Amendment F, a small pool of its own for completion requests). Amendment G adds `ServerInfoBridge#ping()`, on a small pool of its own (implemented). Amendment H adds the profile lookups, on the thread that makes the lookup (designed, not implemented). The pre-login hook runs on a bounded daemon pool that exists only while a plugin listens to `AsyncPlayerPreLoginEvent`, never on the network or server thread, and `ThreadContractTest` keeps the set of off-thread hooks closed. The login, pre-login and kick hooks are subscribed lazily, only while a plugin listens to the matching Paper event, and change the vanilla login flow only then.
- Game objects (`PlayerBridge`, `EntityBridge`, `WorldBridge`, `ChunkBridge`) are identified by UUID or key and expose an opaque `nativeHandle()` (`@MainThread`, `null` when gone, never cached; platform and CraftBukkit layer only). Off the server thread a wrapper answers the object the platform pushed to it last (`RetainedWrapper`, ADR-009 Amendment J).
- What one kind of mob has beyond an entity is a small view per game class (`HorseBridge`, `RaiderBridge`, `SlimeBridge` and the others), not more methods on `EntityBridge`. New members have silent defaults (ADR-071, "Mob data").
- `ChunkBridge#capture` gives an immutable copy of a chunk for reading on any thread. It never generates a chunk ([ADR-022](adr/022-blocks-and-player-state.md) Amendment E).
- Grows only on demand from the Paper binding.

### 9.3 `plugin-runtime`

- **Descriptors:** parsed into Eris records; graph with topological ordering and cycle detection.
- **Class loaders:** one per plugin; parent = the plugin layer (9.5); plugins see each other only through declared dependencies (ADR-007).
- **Events:** copy-on-write arrays per type; invokers built with `LambdaMetafactory`; allocation-free dispatch when there are no listeners.
- **Scheduler:** per-tick queue on the server thread; async on a bounded platform-thread pool (no virtual threads on Java 21 because of `synchronized` pinning; revisit on 26.1 / Java 25). At shutdown it follows Paper's `waitForAsyncTasksShutdown` ([ADR-009](adr/009-threading-model.md) Amendment C): while submitted tasks still wait for a thread the pool grows in steps, a thread that cannot be started never stops the plugins from being disabled, no task is interrupted, the server waits up to 5 s and names the plugins whose tasks are still running, and counts those that never started; tasks of the Paper `AsyncScheduler` are not waited for. A plugin disabled while the server runs gets the same growth before `onDisable`, and on a dedicated server a task that outlives the wait keeps the drivers and the plugin layer. The two waits can hold the world save back for up to 7 s, plus the time spent in `onDisable`, so a container needs a stop timeout well above Docker's default 10 s. Paper's scheduler cancels a task still pending since the last tick; Eris runs every submitted task.
- **Failure boundary:** every call into a plugin is caught, timed and counted; the plugin is disabled past a threshold.

### 9.4 Hybrid semantics (ADR-008)

Paper events are fired from NeoForge events wherever those exist, from one bridge listener per event at NeoForge `LOW` (`LOWEST` for death), registered with `receiveCanceled=true` (ADR-028). A plugin's cancellation is applied to the NeoForge event through the official path and is **final** (ADR-031): a gated MixinExtras wrap on the `post` call inside the NeoForge hook method re-asserts it after every listener has run, so even a `LOWEST` mod cannot undo it, and the client is resynced when it tried. Plugin value edits are final too (ADR-031 Amendment A, owner decision 2026-12-21), in safe forms: a mod that zeroes damage keeps its veto, a mod's explicit deny beats a plugin allow, drops a mod adds survive. Status: the cancel and deny finality, damage, chat, break XP, explosion list, teleport destination and, since ADR-031 Amendment B, drop contents are final. Plugins now see the drops: `BlockHooks#dropItems()` (Bukkit `BlockDropItemEvent`, player breaks only) hands them an indexed list with removal, replacement and addition, fired from the same `BlockDropsEvent` as the break, and for a creative or wrong-tool break (no `BlockDropsEvent` exists) from a wrap of `ServerPlayerGameMode#destroyBlock`, with an empty list. A plugin's removals, replaced stacks and additions survive a later mod, and drops a mod added stay; cancelling the drop event empties the list and leaves the experience alone. `setDropItems(false)` keeps the cancel of `BlockDropsEvent` (loot and `spawnAfterBreak` skipped, no drop event, as Paper) and pops the experience itself. For V5, `PlayerInteract` carries a tri-state seeded from the event; the game reads `!= FALSE`, so a plugin ALLOW needs no verdict bit, only a plugin deny is applied, a mod's explicit deny stays, and the `interact` value key has no effect; `LivingDamageEvent.Pre` and reduction modifiers keep their last word. `[plugins.veto]` in `eris.toml` (`blocks`, `interact`, `entities`, `inventory`, `chat`, `world`, default true) switches a domain back to the ADR-028 behaviour, and `[plugins.veto.values]` (`blocks`, `interact`, `entities`, `damage`, `chat`, `world`, default true) switches value finality per domain. Mob targets are decided after every mod and need no veto key (ADR-052, designed, not implemented). The wraps use `require = 0` so a mod that replaces one of those `post` calls cannot stop the boot; a wrap that did not apply is reported with one WARN at server start. A mod's cancellation is delivered to plugin listeners with `ignoreCancelled=false` already marked cancelled, as on Paper, and is sticky: a plugin cannot un-cancel it, later plugins keep reading `isCancelled()==true` and nothing the plugins write to a vetoed event is applied. A plugin's `EventPriority` orders plugins among themselves and never outranks a mod. The payload of a cancelled event is built only when some plugin listener has `ignoreCancelled=false`. Where there is no NeoForge event, the Mixin hook follows the same documented order. **Movement domain (ADR-030, same rule decided at the move site):** for player movement, teleport and dimension change a plugin's cancel is authoritative over mods: it is decided at the move site (`ServerGamePacketListenerImpl#teleport`, `ServerPlayer#changeDimension`, and the movement packet handlers) after every NeoForge event has run, so a `LOWEST` mod cannot undo it; a mod's own cancel is still sticky and a plugin cannot force a teleport a mod denied.

**World-protection domain (ADR-039; fire, fluids, buckets and hoppers are implemented with their Bukkit events, the other topics are pending).** Fire, fluid flow and formation, buckets, hopper moves and pickups, hangings, object damage and typed commands are also decided at the action site, after every mod had its say, so a plugin's cancel is final there without `FinalVerdicts` and has no `[plugins.veto]` key. NeoForge's `FluidPlaceBlockEvent` ignores a cancel, so it is never used to refuse anything. World-driven hooks fire for every source, player-driven ones for real players only (ADR-016). Mod pipes that call item handlers directly are not covered.

**Entities changing blocks (ADR-045; implemented for mobs and falling blocks with their Bukkit events, projectiles and boats are pending).** Mob griefing, door breaking, trampling, projectiles that break blocks and falling blocks follow the same rule: decided at the action site after every mod had its say. `EntityMobGriefingEvent` names no block, so it stays the mods' veto and is not a source; `LivingDestroyBlockEvent` and `FarmlandTrampleEvent` are used through the result of their hook methods, which also covers mod mobs that post them.
**Player action domain (ADR-043; game mode, food level and health regain are implemented with their Bukkit events, the other topics are pending).** Game mode, food level, health regain, item consume, beds, shearing and fishing follow the same form: Eris asks the plugins about the result of NeoForge's own event method where one exists (game mode, healing, bed entry) and at the action site elsewhere, so a cancel is final and has no `[plugins.veto]` key, and a change a mod stopped fires nothing. A plugin may let a player sleep against the game's refusal, never against a mod's.

**Items and death drops (ADR-044).** `ItemSpawnEvent` comes from the entity spawn hook, which stays silent for loaded entities and for ones that change dimension. Merge and despawn are decided at the action site. The death event of a mob fires at the result of `CommonHooks#onLivingDrops`, after every mod, with the drops that really fall. The one of a real player fires at the result of `CommonHooks#onLivingDeath`, when the death is certain and the inventory still full, because grave plugins store it there. The platform then brings the inventory into line with the plugins' drop list, and the game and the mods drop it as always. Items a plugin asks to keep against the game's rule fall; none is lost or copied by Eris.

**Weather and entity state (ADR-050, designed, not implemented).** Lightning is decided in the entity join listener, so it follows the mod veto rules above. Weather, combust, tame, conversions and creeper power are decided at the action site after every mod, like the world-protection domain, and have no `[plugins.veto]` key.

**Mob targets (ADR-052).** Plugins are asked about the event that `CommonHooks#onLivingChangeTarget` returns, so a cancel is final and a change a mod stopped fires nothing. An unchanged target, a plugin's own `setTarget` and a target restored on load are silent, because GriefPrevention takes back its mark on every target event that is not `TEMPT`.

**Boss bars (ADR-053).** Bukkit, keyed and Adventure bars are one `BossBarBridge` over the game's own boss events, without a Mixin. Viewers are matched by UUID, because the game makes a new player object at each respawn.

**Inventory stacks (ADR-049).** A stack a plugin takes from an inventory holds the game's stack object, as on Paper, through the opaque `LiveStack` of `bridge-api`, so a plugin that saves, clears and restores an inventory without cloning keeps the items. When a mod replaces the stack in a slot, the plugin's view keeps the old one and can no longer write to that slot. In a container that adapts another storage the view is a copy.

**Entity persistent data (ADR-019; implemented).** `Entity#getPersistentDataContainer` is stored as on Paper, in the root compound `BukkitValues` of the entity's saved data, so worlds move between the two. It stays through dimension changes, respawns and death, and crosses the bridge as binary NBT.

**Block entity persistent data (ADR-019 Amendment A; implemented).** `TileState#getPersistentDataContainer` of signs, chests and hoppers is stored as on Paper, in the root compound `PublicBukkitValues` of the block entity. The platform keeps the data of every block entity, also without plugins, and never sends it to clients.

**Entity calls (ADR-051).** Nearby entities, age, passengers, loot tables, origin and creating an entity before adding it go through `bridge-api`, so they do not need the CraftBukkit facade. The binding uses them; the new methods still throw by default until the platform implements them. An entity's origin is recorded only while plugins run, under Paper's keys.

**Bans (ADR-054).** Plugins write profile and IP bans into the game's own lists, so `/ban`, `/pardon`, the JSON files and the login check agree with them. A name is resolved without the network on the server thread. When the server cannot tell who holds a name, it asks Mojang in the background, applies the ban when the answer arrives and logs every outcome.

**World writes and redstone (ADR-055).** Biomes, chunk refresh, game rules, power queries, experience and the world folder go through the game's own methods on the server thread. Game rules are shared by all dimensions, as NeoForge keeps them, not per world as on Paper. A test holds the facade's `CraftPlayer` to every default method that `ErisPlayer` overrides.

**Player audience (ADR-056).** Adventure's action bar, titles, sounds and tab list texts reach the client as JSON components, and `Bukkit.getServer()` is an audience of the console and the players. `World#playSound` goes through the game's own method, so a mod can change or stop the sound. A test names every `Audience` default that still does nothing.

**Entity types and biomes of mods (ADR-057, tracks 1 and 2 implemented).** Plugins will see each one as a real `EntityType` or `Biome` constant with its own key, instead of `UNKNOWN` and `CUSTOM`. The two Paper API classes are changed when Eris is built and ask the binding for the extra constants while they initialise, so no enum is changed at run time. `EntityTags`, which fills sets by constant name and checks their size, is changed too, so a mod's entity name cannot break it. A mod's horses and minecarts will be recognised by the game class of the first entity seen, never by name and never by creating one (ADR-057 section 7). The platform implements the contract that will let plugins use them as `AbstractHorse` and `Minecart` (section 8, `HorseBridge` and `MinecartBridge`); carts are `Minecart` for plugins, and `AbstractHorse` is still to come (track 5 step 4): Paper's cart settings are kept on the cart, apart from NeoForge's own limits, and a horse's inventory is asked from the live horse on every operation, because the game replaces its container. `Material` gets the same treatment for mod items and blocks (ADR-029 Amendment A; only its saved-data rules are implemented, no constant exists yet).

**Scoreboards (ADR-058; tracks T1 to T3 are implemented).** The main scoreboard is the game's own, shared with mods and `/scoreboard`. It is offered to plugins only after the game has read the saved one, because an earlier write could make the game discard it. A plugin's private scoreboard is an object of the platform that sends only to its viewers, so mods never take its teams for the server's. Difficulty, world spawn and game rules are shared by all dimensions, so a plugin changes difficulty and spawn through the overworld only; PvP can be set per dimension.

**Vehicles and riding (ADR-062; damage and destruction implemented).** Vehicle damage, destruction, mounting and dismounting are decided at the action site after every mod, for mod vehicles too, which are known by their game class. A plugin cannot refuse a dismount that must happen (a removed mount, logout, a dimension change), unlike on Paper. Vehicle movement comes from NeoForge's entity tick event, registered only while a plugin listens.

**Portals and growth (ADR-064; platform side implemented, bindings and G3 pending).** Portal travel is asked before a portal is searched or built on the other side, and a portal is asked before its first block. Trees and bone meal grow into NeoForge's own block capture and are put back before plugins are asked, so plugins see the world as it was and may remove single blocks. All of it is decided after every mod and has no `[plugins.veto]` key.

**Projectiles and potions (ADR-065; implemented on the platform side, bindings pending).** A hit is decided on the result of NeoForge's impact event. As on Paper, refusing a hit on an entity lets the projectile fly on, and refusing one on a block only keeps the block from reacting. A refused bow shot costs no ammunition. Potion effects are still applied by the game's own code.

**Entity and world method batch (ADR-066, contracts only).** Entity state, attributes, combat, ray traces, particles and dimension facts go through public game methods, without a new Mixin or new saved data; what Paper keeps in fields it adds to the game stays unsupported. Ray traces load no chunk; `hasLineOfSight` between two entities is the game's own check and may. A plugin's forced chunk is written only when the mark changes, because a call that changes nothing makes the game forget earlier marks (section 15). Plugin chunk tickets (Amendment A) are held by plugin name in a record of the platform, are never saved, end with the plugin and keep an otherwise empty world ticking, as on Paper.

**Second method batch (ADR-072, contracts only).** State that plugins set and the game does not know (persistence, collision, awareness, visibility by default) is only a second condition beside the game's and the mod's own answer, so it can forbid but never force; invisibility alone holds until the plugin takes it back. It is saved under Paper's names, only when it differs from the default. What only one client shall see goes through `ClientBridge`. A spawn by class is allowed for a type when its own setters answer. Data that plugins read before they remove an entity (an arrow's item, a dropped item's owner, a falling block's state) is the game's own or missing, never a neutral value (Amendment A).

**Pickup, mining, server commands and login place (ADR-067, contracts only).** A block the game destroys, the start of mining, item and arrow pickups, console, RCON and command block commands and the place of a player who logs in are decided at the action site after every mod. A plugin's respawn asked for while the player is still dying waits until the death is finished, unlike on Paper, so no item is lost or doubled.

**Worlds created by plugins (ADR-068, designed, not implemented).** `createWorld` will add a level of Eris's own class to the server's level map while it runs, with an existing dimension type, so clients need nothing new. It is not registered as a dimension: official NeoForge never sees it, and the plugin loads it again at each start, as on Paper. It uses the server's own generator instance, so mod biomes and structures are in it, and its own folder in Paper's layout. Only such worlds can be unloaded, never a mod's dimension. A failed unload keeps the world's plugin chunk tickets.

**Statistics, recipes, command list and ping (ADR-069; the command list and the server ping are implemented, statistics and recipes are contracts).** Offline statistics are read from the player's file on the calling thread. Recipes are listed read-only; a mod's own recipe class is shown as a special recipe, never as a plain one, so a plugin that crafts from the list cannot copy or strip items. The commands a client is told can be shortened by plugins, which is not a permission. The server ping is the third hook off the server thread and keeps whatever a mod adds to the answer.

**Events by family (ADR-070, contracts only).** Station, furnace, chunk, world, border, server, raid, profile and vehicle events are decided after every mod, like the other action-site domains, and have no `[plugins.veto]` key. An edit that would lose or copy items counts as a refusal. Plugins hear of a loaded chunk only after the game has finished loading it, and of an unload while the same chunk can still come back, so a handler can neither hang the server nor read old data. Menus and machines of mods with code of their own are not asked. A mod's raider will be a `Raider` everywhere, known by its game class (Amendment A).

**Plugin command names.** A plugin command whose bare label is already taken follows the origin of the existing command (ADR-023). A vanilla command (registered by Minecraft itself, known because `CommandsMixin` seals the root labels right before `RegisterCommandsEvent`) yields to the plugin, as on Paper: `/gamemode` reaches EssentialsX, `/minecraft:gamemode` still reaches vanilla, and unregistering the plugin command brings vanilla back untouched (the node is shadowed by an overlay on `ErisRootNode`, never removed). A mod command (anything registered after the seal, NeoForge's own included) keeps its name; Eris logs one INFO line per label and the plugin command stays reachable as `plugin:label`. `config/eris/commands.toml` (`plugin-overrides-vanilla`, default `true`; `plugin-overrides-mod`, default `false`) switches both. While the plugin binding exists every vanilla label also answers to `minecraft:<label>`, as on Paper (ADR-023 amendment A). With no plugin nothing is shadowed and no node is added. Registration and unregistration touch the live dispatcher and the player list, so calls from any thread other than the server thread are queued to the server thread (`server.execute`); calls on the server thread (the normal case, `onEnable`) run inline.

**Plugin command arguments (ADR-041).** The `args` node of a plugin command asks `CommandHandler#complete` on the server thread, after the command's requirement passed, and the binding answers with `Command#tabComplete` and, for players, `TabCompleteEvent`. The label follows the policy above, so a mod-owned label completes as the mod's command. A completer that throws is logged and never counts towards disabling its plugin.

**Listener registry (ADR-042).** Bukkit's `HandlerList` is the only registry of plugin listeners. `ErisPluginManager` registers a `RegisteredListener` per handler and dispatches from `event.getHandlers()` as Paper does, each call through the plugin's failure boundary; the runtime drops a cleaned-up plugin's listeners through `ListenerRegistry`. Eris cannot see a plugin's own `HandlerList` calls, so the binding reconciles the platform hooks against the lists once a second.

**Permissions (ADR-014).** The first defined answer wins, for plugin-owned, unregistered and mod-owned nodes (commands included) alike: explicit plugin answer, mod provider, default (the expanded `plugin.yml` default, the mod node's own default or the command's real requirement), operator status for unregistered nodes. A permission plugin therefore governs where it has an opinion and a permission mod decides where it has none (owner decision 2026-12-22). This reaches `Player#hasPermission` and command gates always, and a mod's direct `PermissionAPI` query only when the operator selects the `eris:bridge` handler. A `plugin.yml` default is never an explicit answer. The same holds for players whose permissible a plugin such as LuckPerms replaced, and the `SimplePluginManager` fields are the live permission registry (Amendment D). While plugins are present, a vanilla command with no explicit answer follows Paper's default for `minecraft.command.<name>` instead of the game's level: `/list` and `/random` become operator commands and every operator may use every vanilla command. Mod commands, and servers with no plugin jar, keep the game's rule (Amendment F, owner decision 2026-12-23).

**Mods and plugins (ADR-027).** A mod's explicit veto through its own NeoForge event is respected (for example `LivingChangeTargetEvent` on a plugin's `setTarget`). Eris never refuses a plugin write merely because the target is modded: through the Paper API plugins can set targets, switch AI off, move and replace blocks, spawn particles and edit mod entities, always through the game's public methods so the mod sees the change.

**Mod machines (ADR-040, partly implemented).** A machine's commands follow the operator list and are logged. Its own `Player` object is not handed to plugins yet: in events and as the sender of a command a fake player is still the player object it was before, and player-driven hooks still skip it, until plugins are asked about machines (track M7). Then, while a plugin of `[machines] protection-plugins` is enabled, those plugins alone are asked: a machine with its owner's UUID has that player's rights in the claim, any other identity is refused until the claim owner trusts its UUID (`/eris fakeplayers` lists them). A fake player that a mod uses while the real player is provably acting (his click, his projectile) is judged as that player. The machine is a separate `Player` object, never the owner's: offline, no operator, no permission, no messages. Only a refusal is applied. Machines that name no player (Create drills, pipes) cannot be asked about. For commands the game's rule holds: a machine with an operator's UUID has his level at the moment it runs one, and no permission provider is asked. While plugins run, commands of mod blocks are written to the server log at INFO, with repeats counted (ADR-040 section 6).

**JUL output (WorldGuard slice).** With plugin jars present the binding routes the JUL root logger to the server log, as Paper does (`DedicatedServer#initServer` installs `ForwardLogHandler`, checked in the build 133 bytecode). Records that reached the JDK `ConsoleHandler` of the root, which printed them on stderr in the JDK's two-line format, now reach log4j under the record's logger name (a cached log4j logger per name), and only `INFO` and above, exactly the levels the console handler passed, so nothing becomes more visible (`CONFIG` to `FINEST` stay hidden and never reach `debug.log`). Only the JDK `ConsoleHandler`s are displaced: a handler a mod added stays; the bridge is removed and the displaced handlers are put back when the binding closes. On a server without plugin jars nothing is installed and JUL behaves as on plain NeoForge.

### 9.5 Class layers

- **Game layer (FML):** `eris-meta`, `bridge-api`, `plugin-runtime` and `platform`.
- `eris-meta` is also packed into the plugin layer as its own jar: the parent gate serves only `dev.brms.eris.bridge.*` and `dev.brms.eris.plugin.*`, and `ErisConfigFile` is a stateless utility, so the binding reads and writes `eris.toml` through a private copy (ADR-032).
- **Plugin layer (Eris class loader):** Paper API, Adventure, snakeyaml and the other dependencies, the Paper binding and the plugins. It delegates to its parent only `dev.brms.eris.bridge.*`, `dev.brms.eris.plugin.*` and the JDK (plus `me.lucko.spark.api.` while a spark mod is loaded, ADR-007 amendment).

Plugin libraries therefore never compete for versions with mod libraries. A plugin's own libraries (`libraries:` in `plugin.yml`, a `loader:` class) are a third tier below the plugin, resolved with Maven Resolver in the plugin layer into `<server>/.eris/plugin-libraries/`, outside every lock root and apart from NeoForge's `libraries/` (ADR-026, ADR-007 amendment). (Arclight needs package filters and jar-in-jar hacks precisely because it skips this separation.) The final shape comes from the F4a spike and ADR-007.

As built in F4b:

- **Parent filter.** `PluginLayerLoader` (`plugin-runtime`) has a gate as parent: `dev.brms.eris.bridge.*` and `dev.brms.eris.plugin.*` go to the game-layer loader; every other name is tried only on the JDK **platform class loader**, then on the layer's own jars, else `ClassNotFoundException`. The platform loader was meant to see JDK modules only; observed on real servers (2026-12-22, awaiting an architect's decision), it also resolves some boot-layer modules, so every plugin can see `cpw.mods.securejarhandler`, `cpw.mods.bootstraplauncher`, `JarJarFileSystems` and all of ASM, while ModLauncher, FML, Mixin and nightconfig stay hidden, as is Minecraft without a grant. No prefix guessing: `java.*`, `javax.*`, `jdk.*` and `sun.*` (Guava needs `sun.misc.Unsafe`) are visible because they are JDK classes, while jsr305's `javax.annotation` and `javax.inject` are not JDK classes and come from the layer's own jars, never from the game layer's copy. Resources are not delegated.
- **Packaging.** The paper module collects the binding jar and the resolved runtime jars of paper-api 1.21.1 (Adventure, Guava, Gson, snakeyaml, Brigadier, bungeecord-chat, fastutil, joml, ASM, slf4j-api, log4j-api, the Maven resolver chain, ...) except the game-layer projects, writes `layer.sha256`, and the platform embeds that directory as data files under `eris/plugin-layer/`. At `ServerAboutToStart`, and only when `plugins/` has a jar, `LayerFiles` extracts them to `<server>/.eris/runtime/plugin-layer/` (hash check, temp file plus atomic move, stale jars removed). A warm boot re-hashes the files (about 53 MB since ADR-026 added the drivers and the resolver transport, only when plugins exist) and writes nothing.
- **Service.** `dev.brms.eris.plugin.PluginBinding` (in `plugin-runtime`) is implemented by the Paper binding (`PaperPluginBinding`, `META-INF/services`) and loaded with `ServiceLoader.load(PluginBinding.class, layerLoader)`. The platform never references a Paper class.
- **Context class loader.** `FailureBoundary` sets the thread context class loader to the layer loader around every call into a plugin (event handlers, tasks, lifecycle, commands) and restores it afterwards.

## 10. Performance

- **Budgets (provisional, gated in the nightly CI, `.github/workflows/nightly.yml`):**
  - Eris without plugins vs official NeoForge: MSPT difference within noise (target < 1%); boot at most +2 s after the first preparation.
  - Event dispatch without listeners: 0 allocations (JMH `-prof gc`).
  - Boot with a prepared runtime: fast check, no network.
- **How each budget is gated:**
  - *Allocation, every build:* `IdlePathsAllocationTest` (`benchmarks`, part of `check`) drives the idle benchmark classes (hook guard and fire with no subscriber, event bus `hasListeners`/`post` with no listener, `FailureBoundary` success path, idle `Scheduler` tick) through `com.sun.management.ThreadMXBean#getThreadAllocatedBytes`: a 10 M-call warm-up, then 5 rounds of 1 M calls; a path fails only when every round exceeds 1 B/op (a real regression allocates at least 16 B/op per call; one stray allocation cannot fail the build) and the message lists all rounds. A negative control proves the meter sees an allocating path.
  - *Allocation, nightly:* `./gradlew :benchmarks:allocationGate` runs the same paths under JMH with the GC profiler (`gc.alloc.rate.norm`) and fails above 0.01 B/op, NaN included (the profiler measures below 0.001 B/op on the idle paths). The gate also fails when any benchmark of an explicit expected list did not run, or an unlisted one did (so the `subscribers=0`/`listeners=0` pinning cannot silently change), and `AllocationControl` allocates on purpose: the gate fails if it does *not* report at least 8 B/op, so a blind measurement cannot pass. Output: `benchmarks/build/reports/benchmarks/allocation-gate.{json,md}`.
  - *Boot and idle MSPT, nightly:* `PerfBudget` (`testkit`, unit-tested with injected numbers) judges the interleaved runs of `:testkit:perfTest` (5 runs per mode in the nightly). Boot: the budget is `mean(Eris) - mean(official) <= 2 s`, judged with the same Student-t noise: FAIL when `delta - t * SE_diff > 2 s`, when `delta > 4 s` (hard ceiling, whatever the noise) or when `min(Eris) - min(official) > 2 s` (minimums resist load spikes); PASS when `delta <= 2 s` and the noise is at most 4 s, or the whole interval is inside the budget; otherwise the interval straddles the budget and the run is INCONCLUSIVE (the test is skipped with a message, never passed on noise). MSPT: `mean(Eris) - mean(official) <= max(t * SE_diff, 1 % of mean(official))`, where `SE_diff = sqrt(SE_official^2 + SE_eris^2)` (SE: standard error of the mean over the runs) and `t` is the two-sided 97.5 % Student-t quantile with `df = min(n_official, n_eris) - 1` (4.30 at 3 runs, 2.78 at 5; table up to 30 df, 2.042 beyond). "Noise" is therefore the 95 % interval of the difference of the means; the 1 % term is the budget's target and binds only when the runs are quieter than that. There is no absolute floor. Fewer than 3 runs per mode is rejected, not judged (the standard error would be meaningless). Output: `testkit/build/reports/system/perf-budget.{json,md}` (`atm10-perf-budget.*` for ATM10).
  - GitHub-hosted runners are shared machines. The nightly perf job fails on a real budget breach (no `continue-on-error`) and writes its markdown verdict to the step summary even then, but a red perf nightly must be re-measured on a quiet machine (and the spread in the JSON inspected) before anyone acts on it; the official-vs-Eris comparison inside one job is what keeps the gate meaningful.
- **Tools:** JMH (`benchmarks`, plain JMH with annotation processing, `./gradlew :benchmarks:jmh [-Pjmh.include=<regex>]`, results in `benchmarks/build/reports/benchmarks/jmh.json`; compiled by `build`, never run by `check`), JFR on `testkit` boots, spark for manual analysis. The benchmarks use `bridge-api` and `plugin-runtime` only (profile `CORE`); the Paper binding's `HandlerList` dispatch (ADR-042) is not benchmarked there because the module may not depend on the Paper API; `HandlerListAllocationTest` (paper module, `allocationTest` task) holds its allocation budget.
- **`testkit` (package `dev.brms.eris.testkit`):** boots the distribution jar as a child JVM (harness only; the product never does, ADR-002), waits for `Done (`, sends console commands, stops with `stop`, and normalises logs (no timestamps, thread names, absolute paths, durations, UUIDs; stack traces cut to two lines). System tests are never part of `check`:
  - `./gradlew :testkit:systemTest`: `ParityTest` (official, Eris, `--eris-no-platform` on the same runtime), `MixinAuditTest` (`-Dmixin.debug.verify=true`, `/eris status`), `StressTest` (pinned Modrinth mod set, `testkit/src/main/resources/fixtures/stress-mods.tsv`), `ClientJoinTest`, `DistributionContentsTest`.
  - `./gradlew :testkit:perfTest [-Deris.perf.runs=N]`: boot time and idle MSPT, official vs Eris, interleaved runs; numbers in `docs/BASELINE.md`.
  - `TestPackTest` (system) and `TestPackPerfTest` (perf): the test pack of `testkit/testpack` (a subset of ATM10 8.8, built with `:testkit:testPack`; every test with real mods runs on it and the full ATM10 returns at a later stage), opt-in with `-Deris.test.pack=<repo>/local/testpack` (a directory holding two server directories, `official` and `eris`; skipped when unset, so CI is unaffected). Official uses the pack's own installer and `user_jvm_args.txt`; Eris gets the same JVM arguments. `TestPackTest` compares the boots (parity), tries a vanilla-protocol join, soaks `-Deris.pack.soakMinutes` (default 10) with `neoforge tps` sampling, and repeats the Eris run with the hello plugin. `TestPackPerfTest` interleaves `-Deris.perf.runs` rounds (use 5) for the boot and idle-MSPT budget. Numbers: `docs/BASELINE.md`.
  - Differential tests (G10, `docs/PLUGIN-ROADMAP.md`): `HelloDifferentialTest` runs one `FixtureScript` (plugin jars plus console, join, chat and file steps) on a pinned Paper 1.21.1 reference and on Eris and compares the normalised observations step by step (report `build/reports/system/differential-<name>.md`). `PaperReference` pins build and SHA-256 in `fixtures/paper-reference.properties`, downloads the jar into `local/systemtest/cache/paper` at test time (never committed or shipped, ADR-011), verifies the hash on every use and accepts the Paper EULA only in the `local`/`build` test directories. Servers use an OS-chosen free port, never 25565. A new plugin scenario (Vault, PlaceholderAPI) is a new script plus its jars.
  - Test servers live in the gitignored `local/systemtest`; the harness writes `eula=true` there only and refuses any directory not named `local` or `build`. Each launch mode gets its own directory warmed up in that mode, because a world remembers the mods that saved it.
- **Parity definition (log parity):** parity means no new WARN/ERROR, no changed game behaviour and the same tick cost as official NeoForge. Eris's own INFO lines are allowed and are the allow-list below (plus the command-tree nodes the platform adds). Injections are never switched off to reach parity; they are installed always and exit early. `--eris-no-platform` remains the only true baseline.
- **Parity allow-list (platform loaded):** the discovery line `Found mod file "eris-platform-<v>.jar"`, the `Eris <v> (eris)` entry in the mod list, the one `platform loaded` line. The platform's Mixin config deliberately omits `compatibilityLevel`: setting it to `JAVA_21` makes Mixin log `Compatibility level set to JAVA_21`, a line official NeoForge does not print, and NeoForge 21.1's Mixin default already handles Java 21 class files (the Mixin applies under `-Dmixin.debug.verify=true`). The `ModLauncher running: args` line is masked because the arguments differ by design. Everything else, in either direction, fails the test.
- **Bundled spark profiles (ADR-021).** (a) `[spark] enabled = false` (the harness writes it into every test server by default) against official NeoForge: strict, the allow-list above and nothing else. (b) `enabled = true` against official NeoForge with the same pinned jar in `mods/` and the same seeded `config/spark/config.json` (`ParityTest.bundledSparkMatchesOfficialNeoForgeWithTheSameJarInMods`): additionally the spark `Found mod file` discovery line is set aside on both sides (its locator differs: `maven libs` against `mods folder locator`), and nothing else may differ; the `spark 1.10.124 (spark)` mod-list entry appears on both sides. The bootstrap's own `[Eris] INFO ...` lines are raw console lines before logging starts and are not part of the log comparison. A pack that ships spark (ATM10) makes the bundled copy step aside, so its comparison is unchanged apart from the one INFO line (`Atm10Test` asserts the step-aside: PASS on 2026-12-20).
- **Run-to-run noise of a real pack (ATM10).** A pack of 468 mods logs lines that differ between two boots of the same official server, so the normaliser (`LogNormalizer`, `LogParser`) masks them, each with its evidence in the Javadoc: identity hashes and hash-set orderings, durations spelled out or with a console-mangled "mu", the GraalVM polyglot engine's raw stderr block (parsed as RAW), recipe counts (they vary by a few between consecutive official boots), TerraBlender registration indices, KubeJS's repeated bindings line, Neo Vitae's identity-keyed dump, the random splash of `owo`, and events that name a network exception (a start-up download that times out depends on connectivity, not on the server). The one allow-listed difference of Eris itself is that FTB Ranks counts the four nodes of the `/eris` command tree (`Atm10Test` corrects the Eris count by exactly 4).
- **Modern Java where it pays off:** records, sealed types + pattern matching in `switch`, record patterns, sequenced collections, text blocks, virtual threads (bootstrap only), `HttpClient`. No preview features.

## 11. Banner

Printed by the bootstrap, before any NeoForge log line. ASCII only; can be turned off with `--eris-no-banner` or in `eris.toml`:

```
 _____ ____  ___ ____
| ____|  _ \|_ _/ ___|
|  _| | |_) || |\___ \
| |___|  _ < | | ___) |
|_____|_| \_\___|____/

 Eris 0.1.0 | Minecraft 1.21.1 | NeoForge 21.1.268 | Java 21.0.x
```

The version is never typed by hand: the build generates `eris-version.properties` from `gradle.properties` and `eris-meta` reads it. The NeoForge and JVM versions shown are the ones actually running.

## 12. Code conventions

- **Everything written into the project is in English:** code comments, Javadoc, README, docs, ADRs, commit messages, PR descriptions, log and error messages.
- **No Lombok.** Records, static factories, explicit constructors.
- Packages: `dev.brms.eris.<module>` (e.g. `dev.brms.eris.bootstrap.core`, `dev.brms.eris.bridge`, `dev.brms.eris.mc1211.platform`).
- Immutable by default; `Optional` only as a return type; no `null` in public APIs.
- **Logging:** the bootstrap has its own minimal output (Log4j2 does not exist yet); in-game, Minecraft's Log4j2 with an `eris` logger (used for attribution in the parity test).
- Libraries: Jackson (lock), a TOML parser (`eris.toml`), JUnit 5, AssertJ, jimfs, ArchUnit, JMH. The bootstrap keeps its dependencies minimal.
- Spotless (google-java-format, AOSP style: 4-space indent, 100 columns), and `-Xlint:all -Werror` outside `versions/`.
- SPDX header `GPL-3.0-only` in every source file (ADR-001).
- **Repositories:** `settings.gradle` uses `PREFER_PROJECT` because ModDevGradle adds project-level repositories (including a generated local one with the Minecraft metadata). The only exception to "repositories are declared in `settings.gradle`" is `:versions:*:platform`; the root `build.gradle` fails the build if any other project declares one.

## 13. Multi-agent work

### 13.1 Agents (`.claude/agents/`)

| Agent | Domain | Modules owned |
|---|---|---|
| `eris-architect` | Phases, ADRs, contracts, dependency rules | `docs/`, approval of `bridge-api` |
| `server-loader-engineer` | Bootstrap, runtime preparation, FML integration, launch, distribution | `bootstrap*`, `versions/*/boot`, `distribution`, `eris-meta` |
| `neoforge-platform-engineer` | Mixins, NeoForge events, mod compatibility | `versions/*/platform` |
| `paper-plugin-engineer` | Paper API, plugin loading, class loaders, events, scheduler | `plugin-runtime`, `versions/*/paper`, `test-plugins` |
| `mc-internals-investigator` | Read-only research on MC, NeoForge, Paper and reference projects | notes in `docs/` |
| `stability-perf-engineer` | Parity, stress, benchmarks, crash reports | `testkit`, `benchmarks` |
| `eris-reviewer` | Independent validation before commit; complex debugging | none (read-only) |

Model policy: engineers run on Sonnet (implementation); `eris-architect`, `mc-internals-investigator` and `eris-reviewer` run on Opus (design, research, validation).

### 13.2 Rules

- **Contract before implementation:** changes to `bridge-api`, ports or `ReleaseManifest` go through `eris-architect`.
- **One track, one owner, one worktree.**
- **Review before commit:** every track is validated by `eris-reviewer`, which runs the build and tests itself.
- **Definition of done:** unit and contract tests green, architecture rules green, the phase's system test green, performance budget met, docs/ADRs updated.
- **Findings are documented:** third-party behaviour goes into section 15 or `PORTING.md`, with sources.

### 13.3 Parallel tracks

```
F0 ──┬── F1 bootstrap + boot spike ──── F2 platform ──── F3 stability ──┐
     └── F4a plugin-runtime + Paper binding against a fake bridge ──────┴── F4 integration
```

## 14. Risks

| Risk | Impact | Mitigation |
|---|---|---|
| Boot-layer graft breaks on a new JDK (it broke for Youer on JDK 27) | High | Single isolated class; canary test on JDK 21, 24, 25 and EA builds; Java version checked at startup |
| Fragile FML integration | High | Public `--fml.*` arguments only; no reflection on FML/ModLauncher/Mixin; system test comparing effective args with official `run.sh` |
| Eris Mixins conflicting with mods | High | NeoForge event before Mixin; MixinExtras; Mixin audit against ATM10 |
| Plugin class loading inside FML | High | F4a spike; ADR-007 |
| Library conflicts between plugins and mods | High | Isolated plugin layer (9.5) |
| Paper API surface | High | Scope per phase; real plugins; differential tests |
| MSPT regression | High | Zero-cost hooks; budgets with gates |
| NeoForge boot mechanism changes in 26.1 | Medium | `versions/*/boot` per version; investigation before the port |
| Non-deterministic installer output | Medium | Measure in F1; trust-on-first-use fallback recorded in the lock |
| Installer behaviour or format changes | Low | Version pinned per release; contract tests |

## 15. Open verification points

Investigated on 2026-12-19 (details and sources in ADR-002):

- [Verified] Arclight (NeoForge 21.1.264) and Youer (NeoForge 21.1.268) start NeoForge in the same process: they replay `unix_args.txt` at runtime, graft the module-path jars into the boot layer through JDK internals, and call `BootstrapLauncher.main`.
- [Verified] `unix_args.txt` for 21.1.268 is available as `data/unix_args.txt` inside the installer; capture it at build time.
- [Verified] Installer flags: `--installServer`, `--offline`, `--debug`, `--skip-hash-check`, `--mirror`. The install profile declares no output hashes. `SimpleInstaller` calls `System.exit(1)` on failure.
- [Verified] MixinExtras 0.5.5 ships (jar-in-jar) inside `neoforge-21.1.268-universal.jar`; Mixin is `sponge-mixin 0.16.4+mixin.0.8.7`.
- [Verified] `--fml.mavenRoots` accepts absolute paths: `MavenDirectoryLocator` (FancyModLoader branch `1.21.1`, `loader/src/main/java/net/neoforged/fml/loading/moddiscovery/locators/MavenDirectoryLocator.java`) resolves each root with `FMLPaths.GAMEDIR.get().resolve(root)`, and `Path.resolve` of an absolute path returns it unchanged. The mod file is `<root>/<MavenCoordinate.toRelativeRepositoryPath()>`, i.e. `group/with/slashes/artifact/version/artifact-version.jar`. A missing file is a modloading issue, not silence. Verified on the branch source, not the exact 4.0.45 tag.
- [Verified] FML 4.0.45 offers `--fml.mavenRoots`, `--fml.mods`, `--fml.mixinConfig`; argument-registered Mixin configs are added after mod configs.

Verified in the F1b boot spike (2026-12-19, NeoForge 21.1.268, details in ADR-002):

- [Verified] No public-API alternative to the boot-layer graft works (a child layer cannot satisfy BootstrapLauncher, which hard-codes `ModuleLayer.boot()` as parent).
- [Verified] Minimal graft: public `ModuleLayer.defineModules` for the `Module` objects, plus `BuiltinClassLoader.loadModule` and the boot layer's `cf`/`nameToModule` fields, reached through `redefineModule` opens of `java.base`. Boots on JDK 21, 23 and 25 with output identical to the official launch. JDK 25 prints securejarhandler's own `sun.misc.Unsafe` warning.
- [Verified] `redefineModule` applies `--add-opens`/`--add-exports` on grafted modules without warnings.

Verified in F1a (2026-12-19, by running the real installer 21.1.268 on JDK 21):

- [Verified] `server.jar` for 1.21.1: `https://piston-data.mojang.com/v1/objects/59353fb40c36d304f2035d51e7d6e6baa98dc05c/server.jar`, 51627615 bytes, SHA-1 `59353fb40c36d304f2035d51e7d6e6baa98dc05c` (`version_manifest_v2.json` to `downloads.server`). The installer: 6992416 bytes, SHA-1 `616fbe33217edd12e7a74b0264176efa831a1cdd` (`.sha1` file on maven.neoforged.net, matches the downloaded file).
- [Verified] A pre-placed `libraries/net/minecraft/server/1.21.1/server-1.21.1.jar` makes the installer skip the Mojang download. `java -jar installer --installServer .` in a temporary directory finished in about 20 s with a warm network; the installer also fetched `neoforged.net/mirrorlist.json` and about 100 libraries, reusing local copies from `~/.m2` and `~/.minecraft` when their checksum matched.
- [Verified] The install produces 101 files under `libraries/` besides the placed `server.jar`, including `libraries/net/neoforged/neoforge/21.1.268/unix_args.txt` and `win_args.txt` (not in the server root; `run.sh`/`run.bat` are written to the root).
- [Open] Determinism of installer output across machines is still unmeasured; F1a records trust-on-first-use hashes only.

Verified in F3 (2026-12-19, NeoForge 21.1.268 on JDK 21, by `testkit` system tests):

- [Verified] Official and Eris boots of the same runtime log the same lines except the platform's allow-list (section 10); `--eris-no-platform` differs in nothing.
- [Verified] Mixin applies with `-Dmixin.debug.verify=true`: `/eris status` reports `MinecraftServerMixin -> net.minecraft.server.MinecraftServer`, no Mixin WARN/ERROR.
- [Verified] A protocol 767 client without Eris joins an Eris server exactly like official NeoForge (section 8.4).
- [Verified] A world saved by Eris and booted on official NeoForge logs one WARN (`mods have version differences that were not resolved: eris (...) -> MISSING`); an official world booted by Eris logs nothing new. This is NeoForge's own world-mod-list check, not an Eris fault.

Verified in F3/F4 on the real ATM10 server pack 8.8 (2026-12-19, `Atm10Test`, `Atm10PerfTest`, numbers in `docs/BASELINE.md`):

- [Verified] The pack's bundled installer is `neoforge-21.1.268-installer.jar` with SHA-1 `616fbe33217edd12e7a74b0264176efa831a1cdd`, identical to `release.json`.
- [Verified] ATM10 (468 mods) boots to `Done (` on Eris with the pack's own JVM arguments, runs a 10 minute soak without new errors, and the boot log equals official NeoForge's except the platform allow-list and the four `/eris` command nodes counted by FTB Ranks. No Mixin failure, no crash report.
- [Verified] Boot 75.5 s against 74.6 s official (5 interleaved rounds, +0.8 s, budget +2 s); idle MSPT 0.672 against 0.666 ms.
- [Verified] The hello plugin on top of ATM10 boots and soaks for 10 minutes with only its own log lines added.
- [Verified] A vanilla-protocol client is refused identically by official NeoForge and Eris (the pack needs client mods); a join with a modded client was not exercised.
- [Verified] `MinecraftServer#runServer` builds the server status after `initServer` returns, that is after the `Done (` line (bytecode of the 21.1.268 server jar), so a status ping in that tens-of-milliseconds gap gets a closed connection on official NeoForge and on Eris alike. `ClientJoinTest` hit it on roughly half of the Eris runs and none of the official ones, so it now retries the ping for a few seconds instead of racing the window.
- [Open] Player-driven load (a connected modded client, chunk generation, entity ticking) is not covered by the idle soak.

Verified in the performance-gate work (2026-12-19, JMH 1.37, details in `docs/BASELINE.md`):

- [Verified] JMH 1.37 is the latest release on Maven Central; plain annotation processing (`jmh-generator-annprocess`) works with Gradle 9.9.4 and the configuration cache, so the `me.champeau.jmh` plugin was not needed.
- [Verified] With no subscribers, no listeners and no scheduled tasks, `SimpleHookPoint`, `EventBus#post`, `FailureBoundary` and the `Scheduler` tick allocate under 0.001 B/op under `-prof gc` (JMH reports the key `gc.alloc.rate.norm`); the gates fail on an injected allocation (a copy in `hasSubscribers` tripped `IdlePathsAllocationTest`).
- [Open] The nightly workflow has not run on GitHub-hosted runners yet; the Linux paths of the harness (`unix_args.txt`, headless `ClientJoinTest`, installer) are covered by code but not exercised on Linux, and runner-to-runner timing noise is unmeasured.
- [Open] The Paper binding's `callEvent` wrapper and `ErisHooks` (platform) are not benchmarked: `benchmarks` may not depend on the Paper API or Minecraft.

Still open (F1 spike):

- Canary on JDK 24 and EA; final-field mutation policy of JDK 26+.
- Platform through `--fml.mavenRoots`/`--fml.mods`: stays out of `mods/`, how it shows in the mod list and crash reports, `[[mixins]]` and `priority` applied.
- Determinism of installer output (two clean installs, compare SHA-256); `--offline` with a pre-filled cache.
- Paper API 1.21.1 coordinates and dependency licences.
- Brand sent to clients and its effect on client mods.
- 26.1: redo the boot investigation (Java 25, NeoForge 26.1.x boot mechanism, Paper API state) before the port.

Known behaviour inherited from vanilla (2026-12-25, seen on a real server):

- [Verified] Forced chunks can be lost after a restart ([MC-143952](https://mojira.dev/MC-143952)). In Minecraft 1.21.1 `ServerLevel#setChunkForced` sets the dirty flag of `chunks.dat` to the result of the last call, so a `forceload add` or `remove` that changes nothing discards the pending save of earlier marks. Official NeoForge 21.1.268 has the same code and Mojang fixed it in 25w02a. Eris does not touch this storage and does not patch it. Workaround: run `save-all flush` after a successful `forceload add`.

## 16. Phases and acceptance criteria

### Stage 1: stable mods and basic plugin injection (1.21.1)

| Phase | Delivery | Acceptance |
|---|---|---|
| **F0** Foundation | Multi-project build, convention plugins, version catalog, CI, ArchUnit, `eris-meta` with banner and generated version, `LICENSE` | `gradlew build` green; architecture rules tested |
| **F1** Bootstrap | Single jar prepares and starts NeoForge 1.21.1 **without the platform**, in the same process; integrity; boot spike (ADR-002) | Reaches `Done (`; second boot downloads nothing; a corrupted file fails with its own exit code; logs equivalent to official `run.sh` |
| **F2** Platform | Eris platform loaded through `--fml.*` arguments; one minimal Mixin with a test; `/eris version` | Log parity with official NeoForge: no new WARN/ERROR |
| **F3** Stability | Full ATM10; Mixin audit; crash summary; budgets | ATM10 runs N minutes with no new errors; MSPT within budget |
| **F4** Basic plugins | Minimal `bridge-api`, `plugin-runtime` and Paper binding; `test-plugins` | Fixture plugin: bootstrap, enable, Brigadier command, scheduled task, join/quit/chat; ATM10 + plugin stays stable |

### Stage 2: plugin fine-tuning

| Phase | Delivery | Acceptance |
|---|---|---|
| **F5** Coverage | API driven by real plugins | Target plugin list works; differential tests Paper vs Eris |
| **F6** Hybrid semantics | Cross cancellation mod ↔ plugin | ADR-008 scenarios covered |

### Stage 3: second version

| Phase | Delivery | Acceptance |
|---|---|---|
| **F7** 26.1 | `versions/mc-26.1` | Same suite green; `PORTING.md` updated |

## 17. Decisions

### Accepted

- Eris is a single-jar hybrid server distribution.
- NeoForge only; exact version pinned per release.
- Injection through Mixin; no source patches.
- Plugins: public Paper API, implemented from scratch; NMS/CraftBukkit out of the initial scope.
- groupId `dev.brms`, package `dev.brms.eris`. No Lombok. Java 21. Everything in the repository in English.
- One distribution jar per game version.
- Gradle with Groovy DSL, plain Java.
- Licence GPL-3.0 ([ADR-001](adr/001-license.md)).
- NeoForge runs in the bootstrap's JVM and process; the installer runs once in a short-lived child process ([ADR-002](adr/002-in-process-boot.md)).

### Open (ADRs in `docs/adr/`)

| ADR | Topic |
|---|---|
| 002 (part) | Confirm the boot mechanism and the platform entry in the F1 spike |
| 004 | Paper API scope per phase; bootstrapper and registries; NMS/CraftBukkit policy |
| 005 | Per-version strategy: copy-and-diverge + promotion into shared modules |
| 007 | Plugin class loading inside FML |
| 008 | Hybrid event semantics |
| 009 | Threading model (accepted, [ADR-009](adr/009-threading-model.md)) |
| 010 | Mixin policy |
| 024 | Legacy API class rewrite for plugins built before 1.21 ([ADR-024](adr/024-legacy-api-class-rewrite.md), accepted) |
