# ADR-026: Plugin libraries and JDBC drivers

- Status: accepted (architect review of the implementation, 2026-12-20)
- Date: 2026-12-20
- Relates to: ADR-001 (GPL-3.0-only), ADR-007 (plugin class loading, and its sqlite amendment), ADR-011 (licence and code reuse), ADR-021 (bundled spark, the precedent for a third-party binary and a licence confirmation owned by the user), ARCHITECTURE sections 4, 6.2, 7.2, 7.3, 9.3, 9.5
- Number: drafted as ADR-025 and renumbered to 026 at merge, because 025 is the entity owner, tamed and shooter contract proposal.
- Supersedes, once accepted: the sentence "Paper also ships `mysql-connector-j` 8.4.0; it is **not** added ..." in the sqlite amendment of ADR-007 (section "Amendment (2026-12-20, milestone M4 slice 2)"), and the sentence "The mysql connector Paper also ships is deliberately not included ..." in `docs/THIRD-PARTY.md`.

Evidence tags: **[verified]** read at the cited source on 2026-12-20 (Paper 1.21.1 build 133 is the reference server in `local/systemtest/paper-base`; extracted sources are in the investigator scratchpad); **[inferred]** not re-read, verify before relying on it.

## Context

User decision (2026-12-20): follow Paper for database drivers, for MySQL and for Postgres, and cover Paper's plugin library resolution as well. Priority: mod stability, then performance, then plugin compatibility (ARCHITECTURE 4).

### What Paper 1.21.1 does

- **Drivers.** Paperclip's `META-INF/libraries.list` lists `com.mysql:mysql-connector-j:8.4.0`, `com.google.protobuf:protobuf-java:3.25.1` and `org.xerial:sqlite-jdbc:3.46.0.0` as plain server class path libraries. There is no Postgres driver. **[verified]** `libraries.list` inside `local/systemtest/paper-base/paper.jar`. The drivers are unrelocated and carry `META-INF/services/java.sql.Driver` (mysql: verified in the jar). Plugin loaders have the server loader as parent, so plugins see the drivers.
- **`plugin.yml` `libraries:`.** Handled by `org.bukkit.plugin.java.LibraryLoader`, which is `@ApiStatus.Internal`. It builds a `DefaultServiceLocator` with `BasicRepositoryConnectorFactory` and `HttpTransporterFactory`, a session with `CHECKSUM_POLICY_FAIL`, `new LocalRepository("libraries")` (a path relative to the working directory), one repository `central` = `https://repo.maven.apache.org/maven2`, transitive resolution, and the log lines `[<plugin>] Loading N libraries... please wait` and `Downloading <url>`. Failure throws `RuntimeException("Error resolving libraries")` and the plugin does not load. **[verified]** `LibraryLoader.java`.
- **`paper-plugin.yml` `loader:`.** The class implements `io.papermc.paper.plugin.loader.PluginLoader#classloader(PluginClasspathBuilder)` and adds `ClassPathLibrary` instances: `JarLibrary`, `MavenLibraryResolver`, or its own. All are `@Experimental`. `MavenLibraryResolver` has no default repository, builds its resolver in its own constructor with the same connector/transport/checksum setup, and also hard-codes `new LocalRepository("libraries")`. **[verified]** `MavenLibraryResolver.java` (paper-api 1.21.1, public API class, so it runs inside the layer unless shadowed).
- **Loader topology** (investigator, build 133): the library `URLClassLoader` has the server loader as parent and is passed to the plugin class loader. Lookup order in the plugin loader: own jar and parent, then libraries, then global/dependency classes; `getResource(s)` consult the libraries too.
- **Shared directory.** Paper's `./libraries` is both the Paperclip server library directory and the plugin library cache, because nothing in Paper cares.

### What the 1.9.18 resolver does (the version Paper pins) **[verified]** in the `-sources` jars

- Defaults: `aether.connector.connectTimeout` = 10 000 ms, `aether.connector.requestTimeout` = 1 800 000 ms (30 minutes), HTTP retry handler count 3 (`ConfigurationProperties`). The transport sets both the socket timeout and the connection-request timeout from them (`HttpTransporter`).
- Under `CHECKSUM_POLICY_FAIL` a mismatch throws, and a download with no checksum file at all throws `Checksum validation failed, no checksums available` (`AbstractChecksumPolicy.onNoMoreChecksums`, `FailChecksumPolicy`). Maven Central publishes `.sha1` for everything, but a test repository without checksums fails.

### What Eris has today

- `libraries:` and `paper-plugin-loader:` are not parsed. `bootstrapper` and `loader` are parsed in `DescriptorParser` (the `PluginDescriptor` record has both fields) and never used. `PluginClassLoader` has no library hook.
- The plugin layer contains the paper-api runtime class path. `paper-api-1.21.1`'s pom declares only `maven-resolver-provider` 3.9.6, which brings `maven-resolver-api/spi/util/impl/named-locks` 1.9.18. The Gradle cache has no `maven-resolver-connector-basic`, no `maven-resolver-transport-http` and no `httpclient`, `httpcore` or `commons-codec` **[verified]**: Paper takes those from `libraries.list`, not from paper-api. So today `new MavenLibraryResolver()` in the layer fails with `NoClassDefFoundError`. Adding them is part of this work.
- The layer carries sqlite-jdbc 3.46.0.0 (in flight, ADR-007 amendment), as `runtimeOnly` of the Paper binding.
- NeoForge's directory: `<server>/libraries/` is generated by the NeoForge installer and is a **lock root**. `RuntimeInspector.recordLock` walks every file under the tracked roots and hashes it into `.eris/lock.json` (the sample lock in `local/systemtest/base/.eris/lock.json` lists every jar under `libraries/`). `PreparePlanner` fails on a modified locked file ("delete .eris/lock.json and libraries/ to reinstall") and reinstalls on a missing locked file, and a reinstall needs network (ARCHITECTURE 7.2). **[verified]** `RuntimeInspector.java`, `PreparePlanner.java`.

## Options

### Directory for plugin-downloaded libraries (item 3)

A. Share `<server>/libraries/` like Paper. Needs no shadow class, but plugin jars enter the lock whenever the lock is re-recorded (an Eris upgrade or a repair walks the whole root), a plugin jar later deleted by an operator reads as "missing locked file" and triggers a network reinstall of the game layer, and the documented repair advice ("delete libraries/") wipes plugin libraries. Same Maven coordinates as a NeoForge library (for instance gson) also share a file, so an operator action on one silently affects the other.
B. A separate directory outside every lock root and outside the game layer, `<server>/.eris/plugin-libraries/` (Maven layout, same as `libraries/`). Costs a shadow of `MavenLibraryResolver` (below).
C. Separate directory, and leave `loader:` plugins on `./libraries` because `MavenLibraryResolver` hard-codes it. Inconsistent: two caches, and the game layer touched anyway.

### How to serve `MavenLibraryResolver` (item 1, item 3)

X. Use the paper-api class unmodified. Cannot redirect the directory or apply a mirror (constructor hard-codes the local repository, `register` resolves inside the class); this forces option A or C.
Y. Ship a same-name replacement class in the Paper binding, ahead of paper-api on the layer class path. It is an ADR-011 Tier B derived copy (GPL-3.0, no Minecraft imports) with a provenance header, and delegates to the Eris resolver. Risk: ordering of jars, and drift against upstream (it is `@Experimental`).
Z. Strip the class out of the layer's copy of paper-api at build time and ship the Eris one. Deterministic, but the layer then holds a modified paper-api jar.

### Resolver placement (item 1)

1. Resolver in `plugin-runtime`: it would import `org.eclipse.aether.*` and `org.apache.maven.*`, which are neither Minecraft, NeoForge nor Paper (rule 6.2 permits it), but it adds a 3rd-party chain to the module the game layer loads.
2. A port `LibraryResolver` in `plugin-runtime` with the Maven Resolver implementation in `versions/*/paper` (the layer). The game layer never sees the resolver chain.

## Decision

### 1. Placement of each piece

| Piece | Module | Why |
|---|---|---|
| Descriptor fields `libraries` (list of `group:artifact:version` strings) and the legacy plugin loader class name in `PluginDescriptor` and `DescriptorParser` | `plugin-runtime` (`descriptor`) | Pure YAML, no third-party types. A coordinate is validated as `groupId:artifactId[:extension[:classifier]]:version` and rejected with a `DescriptorException` otherwise. The existing `loader` field (from `paper-plugin.yml`) is reused; the legacy `plugin.yml` loader key is verified at the source before it is parsed (note below). |
| Port `PluginLibraries` (`List<Path> resolve(plugin name, coordinates, repositories)`, thrown type `LibraryResolutionException`) and the immutable `LibraryConfig` record (directory, mirror, timeouts, offline, allow-insecure) | `plugin-runtime` (`loader`) | Option 2. `PluginClassLoader` takes an optional library `ClassLoader` (Decision 2); it never sees Maven types. Fake implementation for tests. |
| Maven Resolver implementation of the port, the `plugin.yml` `libraries:` path, the Paper API `PluginClasspathBuilder`/`ClassPathLibrary`/`LibraryStore` implementation, the `MavenLibraryResolver` replacement, the `JarLibrary` support | `versions/mc-1.21.1/paper` | Needs `org.eclipse.aether` and the Paper API types. They are Paper-binding concerns; the architecture rules for `PAPER_BINDING` already apply. |
| Reading `config/eris/libraries.toml` and handing a `LibraryConfig` to the binding | `versions/mc-1.21.1/platform` | Same place and style as `config/eris/commands.toml` (ARCHITECTURE 9.4); `bootstrap` is not involved (nothing in `.eris/lock.json` changes). |
| mysql-connector-j, protobuf-java (and sqlite-jdbc, already) | layer jars (`runtimeOnly` of the Paper binding) | Decision 6. Never a game-layer or `mods/` jar. |

Nothing here touches `bridge-api`, a bootstrap port or `ReleaseManifest`. The new port `PluginLibraries` is a `plugin-runtime` port: `eris-architect` reviews it with the track's PR.

Note: whether the legacy `plugin.yml` key `paper-plugin-loader:` exists in 1.21.1 `PluginDescriptionFile` is not verified in this ADR (the investigator listed it as "can also name"). The track starts by confirming it in the paper-api sources and drops that key if it is absent.

### 2. Loader topology and lookup order

```
JDK platform loader
  ^
PluginLayerLoader (Paper API, Adventure, drivers: mysql, sqlite, ...)   [parent gate as in ADR-007]
  ^
LibraryLoader(plugin P)   a URLClassLoader over P's resolved jars; parent = PluginLayerLoader
  ^ (consulted by, not parent of)
PluginClassLoader(P)      parent = PluginLayerLoader; additionally holds LibraryLoader(P)
```

- One library loader per plugin that declares libraries or a `loader:`; plugins with none get no extra loader (zero cost, one code path). Libraries are not shared between plugins, as on Paper: two plugins that resolve the same coordinates get two loaders over the same files.
- `PluginClassLoader.loadClass` order, matching Paper: own jar and parent (the layer), then `LibraryLoader(P)` (the existing `checkLibraries` flag becomes real), then dependency and global classes. `getResource` and `getResources` consult the library loader after the own jar and the parent.
- A library never sees the plugin's own classes (parent is the layer, not the plugin loader), as on Paper. `MavenLibraryResolver` and `JarLibrary` jars end up in the same one loader, in declaration order.
- Layer classes win over library classes (the parent is asked first). This is Paper's behaviour for the server class path, and it is the property that protects us: a plugin library cannot replace Adventure or the Paper API.
- The thread context class loader stays the layer loader around plugin calls (ADR-007). It is not switched to the library loader.
- A library loader is closed when its plugin is disabled (same `close()` path as the plugin loader).

### 3. Library directory: separate, `<server>/.eris/plugin-libraries/`

Option B, with `MavenLibraryResolver` served by option Y.

- Evidence: the lock walks `libraries/` (Context). Plugin jars in that root would be recorded into the lock on any re-record and turn a deleted jar into a game-layer reinstall that needs network, and the documented repair step would delete them. Mod stability beats the saving of one shadow class.
- `.eris/` is Eris-owned and already holds `runtime/`, `cache/` and `lock.json`. `.eris/cache/` is excluded: `StaleFiles` deletes stale `*.part`/`*.tmp` there at every boot (ARCHITECTURE 7.2), and the resolver uses its own temp names. The directory is outside every lock root, so the lock never contains it, and an operator can delete it freely (the next load downloads again).
- The directory and the `_remote.repositories` markers use the standard Maven layout, so a Paper `libraries/` can be copied in to prime an offline server (documented in the README of the feature).
- Option Y, in the details: the replacement `io.papermc.paper.plugin.loader.library.impl.MavenLibraryResolver` lives in the Paper binding jar and carries a provenance header (`Derived from PaperMC/Paper paper-api <path> @ <commit>, GPL-3.0; modified for Eris`, ADR-011 tier B condition 2) and a `docs/THIRD-PARTY.md` row. Its public surface is identical (`addDependency`, `addRepository`, `register`); the changes are the local repository path, the mirror, the timeouts, the checksum and insecure-URL policies and the offline switch, all coming from `LibraryConfig`. The layer class path orders the binding jar before paper-api, and a test asserts that `MavenLibraryResolver.class.getProtectionDomain().getCodeSource()` is the binding jar. Option Z is the fallback if that ordering proves fragile. Whether a full replacement is cheaper than option C is not measured; if the track finds the replacement is more than about 150 lines, it escalates to the architect instead of widening the copy.
- The `libraries:` path is Eris's own implementation (`LibraryLoader` is `@Internal`), using the same resolver classes and the same log lines as Paper (`[P] Loading N libraries... please wait`, `Downloading <url>`, `Loaded library <file>`) so differential logs match.

### 4. Network behaviour

- **Repository.** Maven Central `https://repo.maven.apache.org/maven2` with the repository id `central` (the id matters: the resolver's local-repository markers `_remote.repositories` record it, and an artifact resolved offline must be found under the same id). `config/eris/libraries.toml` may set `mirror = "<url>"`, which replaces Central for `libraries:` and for any `loader:` repository whose URL is Central (`https://repo.maven.apache.org/maven2` or `https://repo1.maven.org/maven2`); the id stays `central`. A repository a plugin names itself in a `loader:` is used as given.
- **Plain HTTP.** Allowed by default, as on Paper (user decision, 2026-12-20): a plugin's `loader:` repository and the mirror may use `http://`. `config/eris/libraries.toml` has `allow-insecure = true` (default); an operator who sets it to `false` makes Eris refuse any non-local plain-HTTP repository, and the load of that plugin fails with a clear message. Local HTTP on `127.0.0.1` is always allowed (the tests use it).
- **Timeouts.** Eris sets `aether.connector.connectTimeout` = 10 s (the resolver's default) and `aether.connector.requestTimeout` = 180 s (user decision, 2026-12-20; the resolver's default is 30 minutes, **[verified]** above, which would hold the boot for half an hour on a stalled socket). Both are set in `config/eris/libraries.toml` (`connect-timeout-seconds`, `request-timeout-seconds`). The HTTP retry count stays at the resolver's default of 3.
- **Offline.** `offline = true` makes the session offline: only the local repository is used, and a missing artifact fails that plugin with `library <coords> is not in <dir> and the server is offline`. With no setting, a boot where every artifact is already in the local repository does no network call (the resolver serves locally recorded artifacts of the same repository id **[inferred]**; the system test proves it, Decision 9). Unreachable network with a missing artifact fails that plugin only.
- **When, and on which thread.** Resolution happens at plugin load during boot, before `Done (`, on the thread that loads plugins, exactly like Paper. It never runs after boot: no Eris API resolves libraries lazily, and a plugin cannot trigger a download from a tick. Whether the vanilla server watchdog is already armed during plugin load is **not verified**; the track measures it with a deliberately slow repository, and if it can fire, resolution moves to a worker thread with the boot thread waiting, so the watchdog is fed. One `[Eris] INFO` line is printed before a load that downloads ("Loading N libraries for P... please wait"), so a slow network is explained.
- **Failure scope.** A failed resolution fails that plugin only (ARCHITECTURE 4, item 4): `Error resolving libraries` with the cause, as Paper, plugin not enabled, dependents skipped through the existing graph. The server and the mods are unaffected.

### 5. Security

- `CHECKSUM_POLICY_FAIL`, as Paper. A repository without checksums fails (verified above); this is the documented, tested behaviour.
- Resolution only fetches and verifies files. **No library code runs until the plugin loads**: the library `URLClassLoader` is created lazily after resolution, class initialisation happens only when the plugin first references a class, and no `ServiceLoader` scan is done over library jars by Eris. A resolved jar is never added to the layer loader or the game layer.
- Transitive resolution is on, as Paper. Dependency POMs are fetched from the same repositories.
- The operator's plain HTTP switch (Decision 4) covers the mirror too. The mirror URL is operator-controlled, in `config/`, never in a plugin.
- Downloaded files live under `.eris/plugin-libraries/`; Eris does not execute, extract natives from, or scan them. (sqlite-jdbc extracting its native library to `java.io.tmpdir` is the driver's own behaviour, ADR-007 amendment.)

### 6. Drivers: MySQL shipped unmodified, SQLite as decided, Postgres not shipped

- **Follow Paper.** Ship `com.mysql:mysql-connector-j:8.4.0` and `com.google.protobuf:protobuf-java:3.25.1` (listed by Paper's `libraries.list` **[verified]**; protobuf is a non-optional dependency of the connector's pom for the X DevAPI, and Paper ships it) next to sqlite-jdbc 3.46.0.0, as `runtimeOnly` jars of the Paper binding, so they travel in the plugin layer and never in the game layer (ADR-007). Same versions as Paper 1.21.1 build 133; a version bump is an ADR amendment plus a THIRD-PARTY update.
- **No Postgres driver, as Paper.** A plugin that needs Postgres declares it with `libraries: [org.postgresql:postgresql:<v>]` or shades it. Postgres JDBC is BSD-2-Clause (its pom, **[verified]**), so nothing blocks a future decision to ship it, but the user said follow Paper.
- **Licence reasoning for mysql-connector-j** (read in the 8.4.0 jar, files `LICENSE`, `README`, and the pom; **[verified]**):
  - Licence: GPL-2.0 with additional permissions. The jar's `LICENSE` says Oracle "elects to use only the General Public License version 2 (GPLv2)" and grants "an additional permission to link the program and your derivative works with the separately licensed software that they have either included with the program or referenced in the documentation", and states the Connector "is also subject to the Universal FOSS Exception, version 1.0".
  - Clause iii of the Universal FOSS Exception: "If only Interfaces and no other code is copied between the Software and the Other FOSS in either direction, the use and/or distribution of the Software with the Other FOSS shall not be deemed to require that the Other FOSS be licensed under the license of the Software ... This includes ... statically or dynamically linking the Software together with Other FOSS ... and distributing the resulting combination under different licenses for the respective portions thereof." "Other FOSS" means software "distributed with complete corresponding source under a license that is OSI-approved and/or categorized by the FSF as free". Eris is GPL-3.0-only, which is both, and its complete corresponding source is public.
  - So GPL-2.0-only code and GPL-3.0-only code can sit in the same conveyed work and each part stays under its own licence, **provided Eris never merges them into one combined work**. The rule that follows: the jar is shipped **unmodified, as a separate file** (a data file of the layer, hash in `layer.sha256`), is never relocated, shaded, repackaged or patched, is not linked into Eris classes (Eris code never references `com.mysql.*`; only plugins and the DriverManager do), and keeps its `LICENSE` and `README` inside the jar. The corresponding source is the upstream source for that version; the release attaches the pointer (URL and tag) as ADR-021 did for spark.
  - Precedent, not authority: Paper itself is GPL-3.0 (ADR-011) and ships this exact jar the same way. That is a fact about practice, not a legal conclusion.
  - Without this exception the combination of GPL-2.0-only and GPL-3.0-only would not be permitted; that the exception covers Eris is a reading of clause iii, **not legal advice**.
- **Owner confirmation, as with spark (ADR-021):** given on 2026-12-20 (see User decisions). Recorded as a release-checklist item (a new line in `docs/RELEASE-CHECKLIST.md`: "mysql-connector-j 8.4.0 licence confirmation is recorded by the owner; THIRD-PARTY row present; `LICENSE` and `README` present in the shipped jar"), and a `docs/THIRD-PARTY.md` row (file, origin `com.mysql:mysql-connector-j:8.4.0` on Maven Central, SHA-256 `d77962877d010777cff997015da90ee689f0f4bb76848340e1488f2b83332af5` as listed by Paper's `libraries.list`, licence text above).
- **protobuf-java 3.25.1 licence:** BSD-3-Clause per the `protobuf-parent` 3.25.1 pom **[verified]** (the `protobuf-java` pom itself carries no licence block). Its row goes into THIRD-PARTY with the same hash recorded from Paper's list (`48a8e58a1a8f82eff141a7a388d38dfe77d7a48d5e57c9066ee37f19147e20df`). The track confirms the notice requirements of the BSD-3 text in the jar.
- The existing sqlite-jdbc decision (ADR-007 amendment: `runtimeOnly`, Apache-2.0, ~13 MB with every platform's native library, `org.sqlite.tmpdir`) is taken as decided and not repeated.
- **Weight.** mysql-connector-j 8.4.0 is about 2.5 MB, protobuf-java 3.25.1 about 1.9 MB **[inferred]**; both are re-measured by the track with the resolver chain (below) and the total layer growth is recorded in `docs/PROGRESS.md`. The layer is extracted only when plugins exist (ARCHITECTURE 9.5), so a mods-only server pays nothing.

### 7. Resolver chain in the layer, and `DriverManager` visibility

- **Add to the Paper binding's `runtimeOnly`** (the versions Paper's `libraries.list` pins, **[verified]**): `maven-resolver-connector-basic` 1.9.18, `maven-resolver-transport-http` 1.9.18, `httpclient` 4.5.14, plus their transitive runtime closure (`httpcore` 4.4.16, `commons-codec` 1.16.0 and the commons-logging bridge: `jcl-over-slf4j` per the transport pom, **[verified]** for the transport pom's list; the exact closure is resolved by Gradle and the track records it). The layer already has slf4j-api and log4j-api without a binding (ADR-007 "known gap"); the resolver logs through slf4j, so its debug output is dropped, and the track checks that `Downloading` lines come from Eris's transfer listener and not from slf4j. `maven-resolver-transport-file` is **not** added (Paper has none, and `file://` test repositories would behave differently on the two servers).
- **Drivers register through the layer loader.** `META-INF/services/java.sql.Driver` in the layer's jars is read by `ServiceLoader` through the loader that is asked. The JDK's `DriverManager` scans only once per JVM (JDK 21 `ensureDriversInitialized`, **[inferred]**, to be confirmed by the test) and it also filters by caller: a driver is returned to a caller only if the caller's loader resolves the driver's class name to the same `Class`. Consequences: a mod calling `DriverManager.getConnection` never sees layer drivers (its loader cannot load them), so the layer changes nothing for mods; a plugin sees them because its loader's parent is the layer.
- **Rule.** When at least one plugin exists, `PluginLayerLoader` initialisation registers the layer's drivers explicitly, once, by iterating `ServiceLoader.load(java.sql.Driver.class, layerLoader)` with the thread context loader set to the layer loader (class initialisation of each driver calls `DriverManager.registerDriver`). This makes the result independent of whether something in the game layer initialised `DriverManager` first. With no plugin, nothing is loaded (no `java.sql` class touched). Cost to measure: sqlite-jdbc registration must not extract its native library (that happens on the first connection, **[inferred]**); mysql-connector-j may start its abandoned-connection cleanup thread at class initialisation **[inferred]**. If either shows up in the measurement, the registration becomes lazy (a thin delegating driver registered per layer driver) and the sqlite amendment's "never loaded unless used" wording stays true. Decide by measurement in the track, not now.
- Drivers resolved through `libraries:` live in the plugin's library loader, which the layer-time scan cannot see. As on Paper, the plugin registers such a driver itself (`Class.forName`, or its own `DriverManager.registerDriver`). The differential test (Decision 9) proves the behaviour is identical on both servers; Eris does not add automatic registration for library drivers.

### 8. Forward compatibility

Later Paper API versions add `MavenLibraryResolver.MAVEN_CENTRAL_DEFAULT_MIRROR` and a mirror override mechanism. **Out of scope for 1.21.1**; the constant is not present in the 1.21.1 API **[inferred, the track greps the jar]**. When Eris targets a version that has it, the `libraries.toml` `mirror` key becomes the default for that constant and the replacement class is re-derived from the new upstream class. Recorded in `docs/PORTING.md` when the port is made, not now.

### 9. Tracks (paper-plugin-engineer unless noted) and tests

The user confirmed the mysql distribution on 2026-12-20 (Decision 6), so no track is gated.

**Track A: descriptors and the port (plugin-runtime).**
- `libraries` list and `paperPluginLoader` in `PluginDescriptor`/`DescriptorParser`, coordinate validation, `PluginLibraries` port and `LibraryConfig`, `PluginClassLoader` library hook and lookup order, `LibraryLoader` close. Unit tests with a fake `PluginLibraries`: lookup order (own, layer, library, dependency), `getResource`/`getResources` through libraries, a library class cannot shadow a layer class, a failed resolution disables only that plugin, dependents are skipped.
- Acceptance: contract tests green, ArchUnit green (`plugin-runtime` imports no Maven or Paper type), `eris-architect` signs the port.

**Track B: the resolver, the Paper loader API and the shadow class (`versions/mc-1.21.1/paper`).**
- Add the resolver chain jars (Decision 7); `MavenResolverLibraries` implementing the port; `plugin.yml` `libraries:` path with Paper's log lines; `PaperClasspathBuilder`/`LibraryStore`/`PluginLoader` support so a `paper-plugin.yml` `loader:` class runs at provider time (before the bootstrapper, on a temporary loader whose parent is the layer, as on Paper); `JarLibrary`; the `MavenLibraryResolver` replacement with provenance header and THIRD-PARTY row; transfer-listener logging; config keys; the operator's plain HTTP switch; the offline mode.
- Acceptance: unit tests against a local HTTP repository (Track E fixture) for resolution, transitive resolution, checksum mismatch (fails), missing checksum (fails), plain `http://` allowed by default and refused when `allow-insecure = false` (local always allowed), mirror substitution only for Central, timeouts honoured (a stalled server fails the plugin within the configured request timeout, boot continues), offline hit and offline miss; `MavenLibraryResolver.class` comes from the binding jar.

**Track C: boot behaviour and the watchdog (with `stability-perf-engineer` for measurement).**
- Measure resolution with a deliberately slow repository against the server watchdog; if it can fire, move resolution to a worker with the boot thread waiting. Measure that a server with plugins that declare no libraries is unchanged in boot time, memory and thread count, and that a mods-only server is bit-for-bit unchanged (no `.eris/plugin-libraries/` created, no class loaded).
- Acceptance: the numbers are in `docs/PROGRESS.md`; no new WARN or ERROR in the no-plugin parity test; `.eris/plugin-libraries/` is created lazily, only when a plugin declares libraries.

**Track D: drivers and `DriverManager`.**
- Add mysql-connector-j 8.4.0 and protobuf-java 3.25.1 to the layer; the explicit registration of Decision 7; THIRD-PARTY rows and the release-checklist line; `DistributionContentsTest` additions: the layer lists the jars, the unmodified mysql jar's SHA-256 equals Paper's, and its `LICENSE` and `README` are inside.
- Verification tests (system test with a fixture plugin, plus a GameTest where it needs the game layer):
  1. From a plugin, `DriverManager.getConnection("jdbc:mysql://127.0.0.1:1/x")` fails with a connection error (`CommunicationsException`/`SQLException` with a connect failure), **not** "No suitable driver". Same for `jdbc:sqlite::memory:`, which succeeds.
  2. A game-layer class (a GameTest) that initialises `DriverManager` **first**, before any plugin loads, and then the plugin test 1 still passes (the once-per-JVM scan is not the mechanism we rely on).
  3. From the game layer, `DriverManager.getDrivers()` returns the same set with and without plugins (mod stability).
  4. A plugin that declares `libraries: [org.postgresql:postgresql:<v>]` (through the local repository) and calls `Class.forName("org.postgresql.Driver")` gets the same outcome on Paper and on Eris; one that calls `DriverManager.getConnection("jdbc:postgresql://...")` without `Class.forName` gets the same outcome (expected "No suitable driver" on both, **[inferred]**, the differential decides).
  5. Thread count and loaded-class count with the drivers registered are recorded (Decision 7 measurement).
- Acceptance: tests 1 to 4 green on Eris and test 4 identical on Paper.

**Track E: fixtures and the differential (`test-plugins`, `testkit`).**
- A **fixture library**: a tiny jar `dev.brms.eris.test:fixture-lib:1.0` with one class that reports its own class loader, plus `fixture-lib-dep:1.0` as a transitive dependency declared in the POM, built by the test build into a Maven-layout directory with `.pom`, `.jar` and `.sha1` for each (the checksum policy is `FAIL`, so they are mandatory; `.sha1` generated at build time).
- A **local repository server** in `testkit`: the JDK's `com.sun.net.httpserver` (or `SimpleFileServer`) serving that directory on `127.0.0.1:<port>`. A `file://` repository is not used: Paper's `libraries.list` has no `maven-resolver-transport-file`, so it would fail on Paper **[verified]**.
- Fixture plugin 1, `plugin.yml` with `libraries: [dev.brms.eris.test:fixture-lib:1.0]`: its `onEnable` loads the library class, logs the class loader's name and the resolved version, and checks `Bukkit.class.getClassLoader()` is not the library loader. `libraries:` is hard-wired to Central on Paper 1.21.1 **[verified]**, so on Paper the fixture is made offline by **pre-seeding `./libraries`** with the three files and their `_remote.repositories` marker for repository id `central` (the enhanced local repository manager accepts an artifact only with a marker for a repository id it is asked about; **[inferred]**, the test proves it). Eris is seeded identically in `.eris/plugin-libraries/` for the differential and, separately, uses the mirror override (`mirror = "http://127.0.0.1:<port>"`) for a download test, which has no Paper counterpart and exercises the transfer and checksum path.
- Fixture plugin 2, `paper-plugin.yml` with `loader:` using `MavenLibraryResolver` against `http://127.0.0.1:<port>` (the plugin's own repository, so it works on both servers without seeding): same assertions, plus `JarLibrary` over a jar bundled in the fixture plugin, and `Class.forName` on a library class from `onLoad` and `onEnable`.
- Differential (the existing Paper vs Eris harness): both servers reach `Done (`; the logged class loader names, library file names, lookup-order results (a class present in both the plugin jar and the library resolves to the plugin jar; one present in the layer and the library resolves to the layer) and the `getResource` results are equal; the failure case (a missing coordinate: unreachable port, or a bad checksum) produces the same plugin state (not enabled) and the same first log line `Error resolving libraries` on both, differences in the stack trace aside.
- Acceptance: the whole differential runs with no network on both servers; the number of differences is 0 except the documented ones (the `Downloading` URL of the mirror test, and the `.eris/plugin-libraries` path).

## Consequences

- Paper plugins that rely on `libraries:` or `loader:` (most newer plugins, for example anything that avoids shading its database layer) load on Eris with the same log lines and the same class-visibility rules.
- Eris gets its own, controllable library cache and network policy at the cost of one derived class (`MavenLibraryResolver`), which tracks an `@Experimental` upstream API and must be re-derived when the target version changes (ADR-011 provenance makes that mechanical).
- The game layer, `libraries/`, `.eris/lock.json` and `.eris/cache/` are never touched by plugin library downloads, so mods-only behaviour, repair and `--eris-verify` are unchanged.
- The layer grows by the resolver transport chain, protobuf and mysql-connector-j (sizes to be measured); it is only extracted when plugins exist.
- Operators get a documented offline path (prime `.eris/plugin-libraries/` or set `offline = true`) and a mirror setting; a server in an air-gapped network still fails plugins that declare libraries it cannot find, exactly like Paper.
- Plain-HTTP repositories work by default, as on Paper; an operator can refuse them with `allow-insecure = false`. The request timeout is 180 s instead of the resolver's 30 minutes, configurable.
- Postgres is not shipped; users rely on `libraries:` or shading, as on Paper.

## User decisions (2026-12-20)

1. **mysql-connector-j 8.4.0** is distributed exactly as Paper does: the unmodified jar, unrelocated, as a separate file in the layer, under its GPL-2.0-only licence with the Universal FOSS Exception 1.0 and the linking permission; Eris's own licence is unchanged (GPL-3.0-only). The owner confirmed this; recorded in `docs/RELEASE-CHECKLIST.md` and `docs/THIRD-PARTY.md` by track D.
2. **Plain-HTTP repositories** are allowed by default, as on Paper, with an operator switch `allow-insecure` in `config/eris/libraries.toml`.
3. **Request timeout** defaults to 180 s (3 minutes), configurable in the same file.

## Needs verification before acceptance

- Whether `paper-plugin-loader:` is a real `plugin.yml` key in 1.21.1 (track A, first step).
- Whether the vanilla watchdog is armed during plugin load (track C).
- Enhanced local repository behaviour with seeded `_remote.repositories` markers (track E test).
- `DriverManager` initialisation semantics on the JDK 21 used (track D tests 1 and 2), and the registration cost of the mysql and sqlite drivers (class init, threads).
- Jar sizes and the exact transitive closure of the transport chain.
- Whether the `maven-resolver-provider` `MavenRepositorySystemUtils.newServiceLocator()` path works with the layer's slf4j-api without a binding (no NoClassDefFound, no noisy notice).
- protobuf-java's BSD-3 notice requirements for redistribution in a jar (the `protobuf-java` pom has no licence block; the parent pom says BSD-3-Clause).

## Implementation notes (2026-12-20, tracks A to E)

What the implementation read at the source and decided where this ADR said "not verified" or left a choice. The architect signed the port and this note (see "Architect rulings").

**Verified (Paper 1.21.1 build 133, decompiled with Vineflower from the reference server and paper-api; resolver 1.9.18 as above):**

- `paper-plugin-loader:` **is** a real `plugin.yml` key (`PluginDescriptionFile#getPaperPluginLoader`), and so is `paper-skip-libraries: true`, which empties the `libraries` list. Both are parsed.
- Legacy path (`SpigotPluginProviderFactory`, `LibraryLoader#createLoader`): when the plugin names a loader class the loader's jars come first, then the resolved `libraries:`, all in one `URLClassLoader` (parent: the server loader); `Loading N libraries... please wait` (N = declared coordinates, logged even when 0 and a loader class exists) and one `Loaded library <file>` per jar. The `paper-plugin.yml` path (`PaperPluginProviderFactory`) logs neither. The runtime reproduces both.
- Download lines: `LibraryLoader` logs `Downloading <url><resource>` from `transferStarted` under the logger `SpigotLibraryLoader`; `MavenLibraryResolver` logs the same text from `transferInitiated` under `MavenLibraryResolver` through slf4j. Eris logs both through its own logger with the same bracket prefix, because the layer has no slf4j binding.
- Lookup order, both loaders: parent (server loader) then the plugin's own jar, then the library loader, then the class-loader group. For another plugin's classes the group passes `checkLibraries` for a dependency (`StaticPluginClassLoaderGroup`, and `SpigotPluginClassLoaderGroup` for a transitive dependency): a dependent sees its dependency's library classes. Eris does this for declared dependencies (direct ones; Paper also reaches transitive ones, a known difference).
- The loader class of a plugin runs at provider time in a temporary loader (`PaperSimplePluginClassLoader`, parent: the server loader) that is closed straight away; `MavenLibraryResolver#register` and `JarLibrary#register` run in `PaperClasspathBuilder#buildLibraryPaths`. A failing loader skips only that plugin (`[DirectoryProviderSource] Error loading plugin: Error resolving libraries`).
- Pins: `libraries.list` has httpclient 4.5.14 (the Gradle cache only had 4.5.13), httpcore 4.4.16, commons-codec 1.16.0 and `jcl-over-slf4j` 1.7.36; commons-logging is excluded by the transport's pom. The Eris layer resolves exactly these (all SHA-256 equal Paper's, `DistributionContentsTest`).
- Seeding: an artifact placed under `libraries/` with `_remote.repositories` markers for the id `central` is used by Paper with no network (`LibUser` in the differential, no `Downloading` line), so the differential seeds both servers the same way.
- The watchdog is **not** armed while plugins load: in `DedicatedServer#initServer` (NeoForge 21.1.268) `ServerLifecycleHooks.handleServerAboutToStart` (where plugins load) and `loadLevel` come before the `ServerWatchdog` thread is created and started. A 70-second download with the default `max-tick-time` of 60 seconds boots normally (`PluginLibrariesBootTest`), so resolution stays on the boot thread and no worker is needed.
- The MySQL driver's `NonRegisteringDriver` class initialiser forces `AbandonedConnectionCleanupThread`, whose own initialiser starts a single-thread executor unless `com.mysql.cj.disableAbandonedConnectionCleanup` is set: registering the real driver at boot would add a thread to every server with a plugin. The shim (decision 7's "lazy" branch) registers nothing real: the boot with a plugin that declares no library loads no `com.mysql`, `org.sqlite`, `org.eclipse.aether`, `org.apache.http` or protobuf class (`-Xlog:class+load`).
- JDBC URL prefixes of Connector/J 8.4.0 (`ConnectionUrl.Type`): `jdbc:mysql:` (single, failover, load balance and replication forms) and `jdbc:mysql+srv:`; `mysqlx:` is the X DevAPI, not JDBC.

**Decisions taken in the implementation:**

- The port's `resolve` takes the plugin name, the coordinates and the repositories; the runtime logs the Paper lines and builds the `LibraryClassLoader`; the binding only resolves. `PluginHost#classpathLibraries` is how the runtime asks the binding to run a plugin's loader class; `PluginBinding#libraries` carries `LibraryConfig`.
- The `MavenLibraryResolver` replacement is about 60 lines (below the 150-line escalation line) and lives in a separate `shadow` source set of the Paper binding, because the architecture rule "all classes under `dev.brms.eris`" cannot hold for a class that must keep Paper's package; `build-logic` excludes `shadow` from the check like `gate`. `LayerShadowTest` proves against the real layer directory that the binding jar's class is the one served.
- Drivers are registered **before** `loadAll` (a plugin's `onLoad` may connect), and removed when the binding closes. The game-layer view of `DriverManager` is unchanged (`DriverManagerGameTests`: initialised first by the game layer, same driver list with plugins, a plugin still finds MySQL and SQLite).
- The `Downloading` line of a library from the mirror is the only line that differs from Paper by design (Paper cannot redirect `libraries:`); the differential seeds `central` instead.
- Maven Resolver prints slf4j's "No SLF4J providers were found" notice (three lines on stderr) the first time a plugin with libraries makes it initialise; nothing else prints it on a plugin boot. A `slf4j-nop` provider in the layer, or routing `org.slf4j.` through the gate to the server's own binding, would remove it; both change ADR-007's known gap and are left to the architect.
- Not covered (known differences from Paper): transitive-dependency library visibility (only direct `join-classpath` dependencies), `getResource` consults the layer before the plugin's own jar (the base `URLClassLoader` order of ADR-007, not changed here), Paper's bytecode-modifying library loader (the legacy API rewrite of ADR-024 does not run over library jars), and the Paper plugin remapper.

**Differences from the ADR text and known differences from Paper (found in review):**

- **Needs the architect:** the `PluginLibraries` port and the `PluginHost`/`PluginBinding` additions (track A), and a relaxation of a shared rule: `build-logic` excludes the whole `shadow` source set from the architecture check (like `gate`), which also drops the "no Minecraft" rule for it. A narrower rule would exempt only `io.papermc.paper.plugin.loader.library.impl` from the package rule and keep the rest; that needs a change in `architecture-rules`, which is not an engineer's module.
- Decision 7 test 4 uses a self-registering fixture driver (`dev.brms.eris.test:fixture-driver:1.0`, `jdbc:fixture:`) published in the local repository instead of `org.postgresql`: the Postgres jar would need the network, and the behaviour under test (a library's driver is visible only after `Class.forName`, `DriverManager.getConnection` before it says "No suitable driver") does not depend on which driver it is.
- The extra `[Eris] INFO Loading N libraries for P... please wait` line of decision 4 was not added: `plugin.yml` plugins get Paper's own line (`Loading N libraries... please wait`), which already explains a slow boot, and a `paper-plugin.yml` loader prints only `Downloading` lines, as on Paper.
- `PaperPluginClassLoader#loadClass(name, resolve, checkGlobal, checkLibraries)` still ignores the two flags (the "`checkLibraries` becomes real" of decision 2 is not implemented): Eris asks the library loader in the one `loadClass` path, and the group lookup of other plugins goes through `findOwnClass` and `findLibraryClass`.
- Paper runs every plugin's loader class at provider creation, before any plugin's `onLoad`, and a loader that throws removes the plugin entirely; Eris runs it per plugin in load order, just before the plugin's own class loader is built, and the plugin shows as FAILED in `/eris plugins`. Dependents are skipped in both.
- mysql-connector-j and protobuf-java entered the build in the track B commit (with the resolver chain); track D added the shims, the registration order and the tests.
- When a shim first loads a real driver, its static initialiser registers it with `DriverManager`; `LazyDriver.deregister` removes the shims and the real drivers they loaded (one instance, the one the class registered), so nothing keeps the layer reachable after the binding closes.
- **Hardening beyond Paper (path traversal, architect request).** Maven Resolver 1.9.18 composes the local file by concatenation (`DefaultLocalPathComposer#getPathForArtifact`: `groupId.replace('.', '/') + '/' + artifactId + '/' + baseVersion + '/' + artifactId-version[-classifier].extension`, read in the jar's bytecode), with no validation, and Paper does not check either. Eris refuses a groupId, artifactId, version, classifier or extension that contains `..`, `/`, `\`, `:` or a control character (a groupId of `.` stays legal) in three places: the descriptor (`libraries:`), `MavenResolver` before any request (declared and loader dependencies), and `CheckedLocalRepositoryManager`, which wraps the session's local repository manager so every path the resolver asks for, POM-derived artifacts included, is checked; after resolution every file's real path must still be inside `.eris/plugin-libraries`. Only the plugin that asked fails, with `Unsafe <part> '...'`. Maven's own model validation already drops a POM dependency with an illegal groupId or artifactId character; version, classifier and type reach the check (`MavenResolverTest`, `PluginLibrariesTest`).
- `LogNormalizer`'s Windows-path pattern also matches the `p://` of every URL (a testkit finding for `stability-perf-engineer`; the library tests match `Downloading htt`).

## Architect rulings (2026-12-20, review of tracks A to E)

1. **Port signed as committed (ae6b4d3).** `PluginLibraries`, `LibraryConfig`, `LibraryRepository`, `LibraryResolutionException`, `LibraryClassLoader`, `PluginHost#classpathLibraries` and `PluginBinding#libraries` import no Maven, Paper or Minecraft type; the defaults keep a binding without library support working. The `PluginClassLoader` order (parent, own jar, own libraries, dependencies with their libraries) matches Paper's observed order, and the library loader is closed with the plugin loader. Nit for the next touch, not blocking: import `LibraryConfig` in `PluginBinding` instead of the fully qualified name.
2. **Narrow exemption chosen.** The `shadow` source set is checked again; `ErisRules.classesUnderRootOrPaperLoaderLibraryPackage` (profile `PAPER_BINDING` only) allows classes under `dev.brms.eris` or in `io.papermc.paper.plugin.loader.library.impl`. Every other rule (no Minecraft, no platform or boot, no Lombok) applies to the shadow classes. Only `gate` stays excluded. Tests in `ErisRulesTest`. A second shadowed package needs an ADR amendment, not a wider glob. ADR-057 (proposed) adds three generated classes, `EntityType`, `Biome` and `EntityTags`.
3. **slf4j notice: `slf4j-nop` in the layer** (`runtimeOnly` of the Paper binding, same version as `slf4j-api`). Routing `org.slf4j.` through the gate to the game's binding would couple the layer to game logging internals and widen the gate for a notice; nop keeps the layer self-contained, costs a few KB, and Eris's own transfer listener already logs the `Downloading` lines. This closes ADR-007's slf4j known gap for the layer; Paper's log4j routing is a difference in resolver debug output only (dropped here). The engineer adds the jar, updates the layer's expected jar list and the THIRD-PARTY row, and the boot test asserts the three-line notice no longer appears.
4. **Accepted differences:** per-plugin loader run in load order (the failure is FAILED in `/eris plugins`, dependents skipped, as on Paper); direct-dependency-only library visibility; no bytecode-modifying library loader (revisit with ADR-024 if a plugin needs it); `checkLibraries` flags ignored (one lookup path, the observable order is the same). All four are recorded in `docs/PROGRESS.md` compatibility notes by the engineer when the slf4j change lands.
