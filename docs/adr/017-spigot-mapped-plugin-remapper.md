# ADR-017: Spigot-mapped plugin remapper (track L1)

- Status: accepted (owner answered the five questions on 2026-12-20; see "Owner decisions")
- Date: 2026-12-20
- Relates to: ADR-011 (tier D: mapping files stay out of the repo and the jar until this ADR records their licence), ADR-012 and ADR-013 (CraftBukkit facade and the per-plugin NMS grant), ADR-007 and ADR-024 (`PluginClassTransformer` seam, `LegacyApiRewriter`), ADR-002 (the bootstrap already downloads a pinned artifact)
- Amends: `docs/ARCHITECTURE.md` section 3 ("no bytecode remapping of plugins"), updated together with this acceptance.

Evidence tags: **[verified]** read at the cited source or artifact on 2026-12-20; **[inferred]** not read, verify before relying on it; **[not verifiable from here]** the source could not be fetched. Paper's behaviour below is described in our own words from `javap` output of the pinned jar; no Paper code was copied (ADR-011 tier C).

## Context

WorldEdit 7.3.9's fast adapter (`adapter.impl.v1_21.PaperweightAdapter`) is Spigot-mapped: it names `org.bukkit.craftbukkit.v1_21_R1.*`, `WorldServer`, `IBlockData` and obfuscated members, and its jar has no `paperweight-mappings-namespace` manifest key. Paper runs it only through its plugin remapper. A Mojang-mapped facade cannot load it. Many NMS plugins ship the same way. The findings and the list of 11 members that vanilla/NeoForge lack are in `docs/PLUGIN-ROADMAP.md` ("Adapter findings", commit 3636b4d on `main`).

The owner raised L1's priority "a little, not much".

### How Paper decides and what it ships (pinned build 133, `local/systemtest/paper-base/versions/1.21.1/paper-1.21.1.jar`, `javap -c`) [verified]

- Manifest of the Paper jar: `CraftBukkit-Package-Version: v1_21_R1`, `Included-Mappings-Hash: 2C6AB975...`. The jar carries `META-INF/mappings/reobf.tiny` (5.7 MB, 76024 lines). Its header is `tiny 2 0 mojang+yarn spigot` and it has no licence header. Mapping data includes the package relocation: 953 lines name `org/bukkit/craftbukkit/...` (for example `org/bukkit/craftbukkit/CraftArt` to `org/bukkit/craftbukkit/v1_21_R1/CraftArt`), so the `v1_21_R1` insertion is data, not code.
- Paper's classes in the jar: `PluginRemapper`, `RemappedPluginIndex` (on-disk cache of remapped plugin jars, names end in `.paper-remapped`), `UnknownOriginRemappedPluginIndex`, `ReobfServer` (it also remaps the server jar to the Spigot namespace at start: "Remapping server..."), `InsertManifestAttribute`, and `reflect.ReflectionRemapper`.
- Detection reads the main attribute `paperweight-mappings-namespace` of each plugin jar. The set of known values is `{mojang, mojang+yarn, spigot}`; any other value makes the remapper throw. Per the bytecode:

| Jar | Key | Paper's action |
|---|---|---|
| plugin | `mojang` or `mojang+yarn` | "already Mojang mapped", skipped |
| plugin | `spigot` | remapped |
| plugin with `plugin.yml` | absent | remapped (treated as Spigot-mapped) |
| plugin with `paper-plugin.yml` | absent | log "a Paper plugin with no namespace specified", skipped (treated as Mojang) |
| library | `mojang`/`mojang+yarn` | skipped |
| library | absent | "does not specify a mappings namespace (not remapping)", skipped |

  Note the ROADMAP line that says "a plugin that does not declare a namespace is assumed Mojang-mapped" is true only for `paper-plugin.yml` plugins. WorldEdit ships `plugin.yml`, so it is remapped.
- Reflection strings: `ReflectionRemapper#processClass` is called from `Commodore` and rewrites reflective lookups (class names, method and field names given as strings) through a generated proxy holder class; its entry point is guarded by `MappingEnvironment.reobf()`, so it is active when the runtime is the reobfuscated one. Which mode build 133 runs in by default was not determined here **[not verified]**.
- The remapper rewrites only jars; Paper keeps the output on disk and reuses it while the jar and the mappings hash are unchanged.

### Licences

- **Mojang official mappings.** The file header of `server_mappings` for 1.21.1 reads: "(c) 2020 Microsoft Corporation. These mappings are provided "as-is" and you bear the risk of using them. You may copy and use the mappings for development purposes, but you may not redistribute the mappings complete and unmodified. Microsoft makes no warranties ... Use and modification of this document or the source code (in any form) of Minecraft: Java Edition is governed by the Minecraft End User License Agreement." **[verified]** (downloaded from `https://piston-data.mojang.com/v1/objects/03f8985492bda0afc0898465341eb0acef35f570/server.txt`, URL from `https://piston-meta.mojang.com/v1/packages/467f556e32880aa59b8eb2d209e83d96202cf94a/1.21.1.json`; sha1 matches).
- **The same file is already on every Eris server.** The NeoForge installer fetches it: `libraries/net/minecraft/server/1.21.1-20240808.144430/server-1.21.1-20240808.144430-mappings.txt` exists in `local/atm10-eris` and `local/systemtest/base`, sha1 `03f8985492bda0afc0898465341eb0acef35f570` **[verified]**. So the Mojang half needs no new download and no new licence act: the operator's machine already holds it, for NeoForge's own remapping.
- **Spigot BuildData mappings** (`bukkit-1.21.1-cl.csrg` and members). Their licence text could not be read: `hub.spigotmc.org/stash` answers curl with a Cloudflare challenge and WebFetch with HTTP 403 **[not verifiable from here]**. Not filled from memory. Consequences: (1) the terms are unknown; (2) an unattended download from the Stash host is unreliable (the Spigot Nexus path, `hub.spigotmc.org/nexus/content/repositories/snapshots/`, answers 200 and is what Arclight's `build.gradle` lists, but it holds the API artifacts, and no BuildData artifact there was verified).
- **Paper's own file.** `reobf.tiny` is a merged Mojang+Spigot mapping produced by Paper's build and shipped inside the Paper jar, with no licence header of its own. Paper is GPL-3.0 (ADR-011, [LICENSE.md](https://raw.githubusercontent.com/PaperMC/Paper/main/LICENSE.md) verified). Whether a merged file counts as "modified" for Mojang's clause, and whether GPL-3.0 can cover a file whose Mojang part is under that clause, is a legal question that this ADR does not decide (ADR-011 "needs a lawyer", item 2).
- Paper obtains the server jar by downloading it and patching locally (the `META-INF/versions/1.21.1/server-1.21.1.jar.patch` pattern of Paperclip), which is the same "do not redistribute Mojang material" posture ADR-011 adopted.

### Reference projects

- **Arclight** (GPL-3.0, [verified](https://raw.githubusercontent.com/IzzelAliz/Arclight/CelestialSpring/LICENSE)): `arclight-common/.../mod/util/remapper/` holds `ArclightRemapper`, `ClassLoaderRemapper`, `PluginTransformer`, `RemappingClassLoader`, `PluginInheritanceProvider`; its `build.gradle` lists the Spigot Nexus repository and calls `silentMojangMappingsLicense()` (Loom's acknowledgement that it uses Mojang's mappings at build time), and the repo ships `extra_mapping.tsrg` **[verified]**. That points to mappings generated at build time and bundled in the release jar **[inferred; a release jar listing was not taken]**. It remaps at class-load time through a remapping class loader, not per jar.
- **Mohist, Youer**: not read **[not verified]**. Do not cite them as precedent.

## Options

Mapping source (what the remapper reads):

| # | Source | No Mojang-derived data in repo/jar (tier D) | Unattended | Names equal Paper's | Cost |
|---|---|---|---|---|---|
| A | Ship a merged mapping file in the Eris jar | no: breaks tier D, needs the licence answer | yes | only if copied from Paper | none at runtime |
| B | Download Paper's `reobf.tiny` at first start: fetch the pinned Paper build 133 jar (`paper-1.21.1-133.jar`, sha256 `39bd8c00b9e18de91dcabd3cc3dcfa5328685a53b7187a2f63280c22e2d287b9`, URL on `fill-data.papermc.io`, from `https://fill.papermc.io/v3/projects/paper/versions/1.21.1/builds/133` **[verified]**), verify the hash, extract only `META-INF/mappings/reobf.tiny` | yes: Eris redistributes nothing, the operator's machine holds the file | yes (PaperMC host, the same kind of pinned-and-hashed download the bootstrap already does for the NeoForge installer) | exact | 50 MB one-time download; the file's licence still open if the operator redistributes the server directory |
| C | Generate locally: Mojang `server.txt` (already on disk) + Spigot BuildData | yes | no today: BuildData host is behind Cloudflare, terms unread | depends on our merge (member renames, inner-class and lambda names); a second implementation of paperweight's merge | high: write and maintain the merge |

## Decision

Recommended: **option B**, with option C kept as a documented fallback that is not built.

- Fits tier D literally: nothing Mojang-derived or Spigot-derived is in the repository or in the Eris jar. The file lives in `.eris/mappings/`, fetched on demand by the operator's own server, as the NeoForge installer fetches its artifacts (ADR-002).
- Exact parity with the Paper name set, so a plugin that Paper remaps correctly is remapped the same way. Option C risks silent name drift on every update.
- Unattended and hash-pinned; no dependency on the Cloudflare-fronted Spigot host.
- It is a recommendation, not a licence ruling. Option B is safe for the Eris repository and release jar, and the posture for the operator's disk is "same as running Paper". The owner decides (questions 1 and 2).
- The download is lazy: it happens only when a Spigot-mapped plugin that needs remapping is found (see "Owner decisions" for the default and the grant rule). With no plugins, or with only Mojang-mapped plugins, nothing runs and nothing is downloaded.

### Design

**Seam.** `PluginClassTransformer` (ADR-007) works one class at a time at load time. Member remapping needs the class hierarchy (a method declared on `Level` called through `WorldServer`), so L1 is a **per-jar stage** that runs before the plugin loader is created and before ADR-024's `LegacyApiRewriter`. The output is a remapped jar on disk; the loader then loads that jar and `LegacyApiRewriter` still runs on top of it per class (the two do not overlap: L1 changes Minecraft and CraftBukkit names, ADR-024 changes Bukkit API owners).

**Where it lives.** The remapper engine is generic (a tiny-file reader, an ASM `ClassRemapper` over jar entries, a hierarchy provider interface, the cache) and goes in `plugin-runtime` with no Minecraft or Paper imports (CLAUDE.md dependency rules, ARCHITECTURE 6.2). Per ADR "premature abstraction" the engine is built directly where it is first used and moved only when a second version needs it. The hierarchy provider is a port. `versions/mc-1.21.1/paper` implements it: it reads the Mojang-mapped game classes as bytes through `ClassLoader#getResourceAsStream` on the platform's loader (public API; no reflection on ModLauncher/FML), because Minecraft types may only appear in `versions/*/platform`. The port takes and returns internal names, so `plugin-runtime` never sees a Minecraft class.

**Detection.** Same table as Paper's (above), computed from the manifest and the descriptor kind. Paper's rule is the compatibility contract: `plugin.yml` plugin with no key and `spigot` are remapped; `mojang`/`mojang+yarn` and `paper-plugin.yml` without key are not; an unknown value is an error for that plugin only (one SEVERE line, the plugin is not loaded). Because Eris attaches the remapper to the NMS grant (ADR-013), the stage runs only for **granted** plugins; an ungranted plugin cannot load `net.minecraft` anyway and would fail with the existing ADR-013 message, which gains a hint when the jar looks Spigot-mapped.

**What is remapped.** Class, field and method names and descriptors in all classes of the jar (including shaded ones that name Minecraft or CraftBukkit types), string constants that are class-name literals used reflectively (`Class.forName`, `ClassLoader.loadClass`, `getDeclaredField/Method` names) through a rule pass that follows the mapping, and the `org.bukkit.craftbukkit.v1_21_R1` package: the `v1_21_R1` suffix is mapping data in Paper's file, so it is handled by the same pass. The version token is read from the mapping file, not hardcoded. Dynamically built strings (`"org.bukkit.craftbukkit." + version + ".CraftWorld"`) are not rewritten by a static pass; `CraftServer`'s package-version string (ADR-012 sniffing) must keep returning `v1_21_R1` so these still resolve **[to verify against WorldEdit and ProtocolLib call sites]**. Whether the facade classes live in the `v1_21_R1` package or are aliased is an N2/ADR-012 detail this ADR only requires to be consistent.

**Cache.** `.eris/remapped/<plugin>-<jarSha256>-<mappingsSha256>-<remapperVersion>-java<release>.jar` (a class newer than the running Java is copied unchanged, so the output depends on it; remapper version 3). The key includes the remapper's own version so a fix invalidates old entries (Paper's cache uses the jar and the mappings hash). Written to a temp file and renamed; a corrupt or unreadable entry is regenerated; on a failure the plugin is skipped with one clear line, never half-loaded. The original jar is never modified.

**Boot budget.** With no plugin, zero cost (the stage is not reached; no file is opened). With Mojang-mapped plugins: a manifest read per jar, as Paper. First start with a Spigot-mapped granted plugin: parse a 5.7 MB tiny file (about 76k lines) and rewrite one jar; budget **under 10 s one-time** for WorldEdit-sized jars and **under 200 ms per jar** when cached, to be measured by the first implementation and recorded here. The tiny file is parsed lazily and only once, and not retained after the last plugin is remapped.

**Failure policy.** The Mojang `server.txt` hash is checked against the pinned sha1 when used as a hierarchy cross-check; a mismatch (a different Minecraft build) disables the stage with one line. A remap error in one class fails that plugin's remap, not the server.

## Scope and acceptance

**First target:** WorldEdit 7.3.9 `PaperweightAdapter`.

L1's own acceptance (decoupled from N2):
1. The remapped WorldEdit jar contains no Spigot-mapped names from the table and no `v1_21_R1` string literal that Paper would have rewritten; every class in the jar defines (`Class.forName` with initialisation off) on a booted Eris server.
2. Detection table matches the rows above, tested with synthetic jars for each row.
3. The cache is hit on the second start (no mappings parse) and invalidated by a changed jar, mapping hash, or remapper version.
4. No plugins, or no Spigot-mapped granted plugin: zero file reads in `.eris/mappings`, no network call, no extra log line (parity check).
5. Differential check: for a set of Spigot-mapped jars Paper build 133 and Eris produce the same set of remapped class names (class-level comparison of Paper's `.paper-remapped` output).

**Joint acceptance with N2** (closes when the second of L1 and N2 lands): WorldEdit's fast adapter loads on Eris 1.21.1 and `//set` and `//undo` match the generic path. L1 alone cannot make it run: the adapter needs the 11 Paper/CraftBukkit-added members and the `CraftServer.worlds` field, which are N2.

**Size (rough, not a commitment):** engine, tiny reader, detection, cache and reflection pass 2-3 weeks of agent time; the hierarchy port and the joint WorldEdit work 1 week; the licence decision is outside this estimate. It is smaller than ROADMAP's earlier "6-8 weeks" because Paper's merged file removes the mapping-merge work (option C would put it back, +3-4 weeks).

**Priority placement (a suggestion for the owner to confirm):** L1 moves from "Not scheduled" to **next to N2, after M4 and before M5/N3**. Reasoning: L1 is the second half of the only fast path that WorldEdit's adapter has, and it has no value alone, so it should land with N2 rather than after M5. "A little, not much" is respected by keeping it behind the M4 protection plugins and by the opt-in switch, not by deferring it to the end of the roadmap. If the owner prefers to stay closer to the old position, the alternative is "after M5, before N3", which delays WorldEdit's fast adapter but changes nothing else.

## Consequences

- ARCHITECTURE line 56 and ROADMAP 5.2 ("L1 optional and late") change when this is accepted.
- `ReleaseManifest` gains no field unless the owner wants the Paper build 133 URL and sha256 pinned per release (they are pinned in `eris.toml` defaults otherwise); a pinned entry is a bootstrap-port question for the architect when implemented.
- Sunset: Paper dropped the need when 26.1 targets Mojang-mapped plugins (ROADMAP 5.2, user decision 7); the remapper, the switch and the mappings cache are removed with the 1.21.1 line, or earlier if a plugin list stops needing them.
- Risk: names drift if Paper rebuilds its mappings for a later 1.21.1 build; the pinned build 133 hash prevents that, at the cost of an explicit bump.
- Risk: a plugin that builds Spigot class names from strings at runtime still fails after remapping (listed above); WorldEdit's own adapter selection by `v1_21_R1` string needs to be tested.
- Mod stability: the stage touches only plugin jars, and only for granted, detected-Spigot plugins; mods, the game layer and the no-plugin path are untouched.

## Verification still needed

1. The licence/terms of Spigot BuildData (blocked by Cloudflare from this machine).
2. Which mapping mode Paper build 133 uses at runtime (the reflection pass is guarded by `MappingEnvironment.reobf()`).
3. Release-jar listings of Arclight (confirm mappings bundled) and of Youer/Mohist.
4. Whether the `v1_21_R1` package in the facade must be the real package or an alias.
5. That `.paper-remapped` output of Paper for WorldEdit 7.3.9 is available to diff (needs a run of Paper build 133 with the jar in `plugins/`).

## Owner decisions (2026-12-20, supersede the opt-in wording above)

1. **Option B accepted.** The server downloads the pinned Paper build 133 jar and extracts only `META-INF/mappings/reobf.tiny` into `.eris/mappings/`. Eris redistributes nothing. When the download starts, one WARN line says: where the file comes from (PaperMC, pinned build and hash), that it contains Mojang mappings whose licence forbids redistributing them "complete and unmodified", that the file stays on this machine and must not be copied into a distribution, and how to turn the stage off. `docs/THIRD-PARTY.md` carries the same text.
2. **On by default.** `[plugins] remap-spigot = true` is the default; `false` turns the stage off (then a Spigot-mapped plugin fails as before, with the ADR-013 message). **Grant rule, decided:** the stage runs for a plugin that is detected as Spigot-mapped **and** has an NMS grant. A Spigot-mapped plugin without a grant is not remapped and nothing is downloaded for it, because remapped bytes still could not load `net.minecraft` or the facade: ADR-013 grants are explicit and are the security gate, and a remap would only spend 50 MB and a licence-sensitive file on a plugin that fails anyway. Instead one INFO line names the plugin and says to add it to `config/eris/nms-plugins.txt`. This keeps "no opt-in for remapping" and "explicit grants" both true.
3. **Both sources, download first.** Default: automatic download. Alternative: `[plugins] remap-spigot-paper-jar = "<path>"` points at a local Paper jar; Eris extracts `reobf.tiny` from it. **Verification: by the sha256 of the extracted `reobf.tiny`**, not of the jar (pinned in the manifest, below). Reason: the jar hash would force exactly build 133, while any Paper build that carries the identical mapping file is acceptable and a different file is exactly what must be refused. A jar without the entry, or with another hash, is rejected with one line and the automatic download is used instead. The download is about 50 MB (the jar is 49,394,394 bytes), not 500 MB.
4. **Priority:** alongside N2 (roadmap L1 row updated).
5. **`ReleaseManifest` change (bootstrap-port change, architect-approved here):**
   - New record `PinnedEntry` in `bootstrap-core`: `PinnedComponent archive`, `String entry`, `Checksum entryChecksum` (`entry` is a zip entry name, validated like `RelativePaths`).
   - `ReleaseManifest` gains a final component `Optional<PinnedEntry> paperMappings`, with the existing constructors delegating to `Optional.empty()` (same pattern as `spark`). Its Javadoc states: like `spark`, it is **not** part of `components()` or `fingerprint()` (it is never downloaded by `prepare`, and changing it must not invalidate an installed runtime).
   - For this release: `archive` id `paper-mappings-source`, source `https://fill-data.papermc.io/v1/objects/39bd8c00b9e18de91dcabd3cc3dcfa5328685a53b7187a2f63280c22e2d287b9/paper-1.21.1-133.jar`, sha256 `39bd8c00b9e18de91dcabd3cc3dcfa5328685a53b7187a2f63280c22e2d287b9`, size 49394394, relative path `.eris/mappings/paper-1.21.1-133.jar`; `entry` = `META-INF/mappings/reobf.tiny`; `entryChecksum` = sha256 `2c6ab97f550526f9e7c363ec5352500afa558525beda078a5a3f9673cbec9cfd` (computed from the pinned jar on 2026-12-20).
   - **Reuse:** the download goes through the bootstrap's existing hashed-download code (the one that fetches `serverJar` and `installer`: https-only, sha256 and size check, temp file then atomic move, retry). It is exposed as a port call `Downloader#fetch(PinnedComponent)` that the paper binding can reach through a bridge-api `MappingsProvider` interface (one method: `Optional<Path> reobfTiny()`, `@AnyThread`, blocking, called once on first need). The bootstrap implements it; the paper binding and `plugin-runtime` never open a socket themselves. After the download the entry is extracted, its sha256 is checked against `entryChecksum`, the jar is deleted, and only `reobf.tiny` stays. `bridge-api` and the port both go through architect review at implementation time, with this ADR as the contract.
   - With no Spigot-mapped granted plugin, `reobfTiny()` is never called: no download, no file.

### Implementation tracks

| Track | Owner | Scope | Acceptance |
|---|---|---|---|
| L1-a manifest and download | `server-loader-engineer` | `PinnedEntry`, `ReleaseManifest#paperMappings`, `MappingsProvider` implementation (download, extract, verify entry hash, local-jar option, WARN line), `ReleaseFileTest`/`BootstrapTest` updates, THIRD-PARTY.md text | prepare unchanged and byte-identical with the field present; fingerprint unchanged; hash mismatch and missing-entry refusal tested; no network call without a call to `reobfTiny()` |
| L1-b remap engine | `paper-plugin-engineer` | tiny reader, per-jar `ClassRemapper` stage in `plugin-runtime`, hierarchy port in `versions/mc-1.21.1/paper`, detection table, reflection pass, cache, switch and grant rule | L1 acceptance items 1-4 of "Scope and acceptance"; ArchUnit green (no Minecraft in `plugin-runtime`) |
| L1-c tests | `stability-perf-engineer` | synthetic-jar detection tests per table row, cache hit/invalidations, zero-cost with no plugins (no file read, no log line), boot-time budget measurement, Paper `.paper-remapped` class-name differential, WorldEdit remapped-jar define test, joint WorldEdit acceptance with N2 | acceptance items 1-5 plus the joint item; numbers recorded in this ADR |

The tracks depend only on the contracts above: L1-a and L1-b can run in parallel (L1-b uses a stub `MappingsProvider` that reads a local file); L1-c starts with the detection tests.

## Amendment A (2026-12-20): the channel between the bootstrap and the platform

Status of the ADR stays Accepted. This amendment replaces the sentence in owner decision 5 that says the bootstrap "implements" the bridge-api `MappingsProvider`. It is a bootstrap-port change, approved by the architect.

### Context

L1-a found that the bootstrap runs in the application class loader, while `bridge-api` ships inside the platform jar and loads in the FML game layer (ARCHITECTURE 9.5). A bootstrap class implementing `MappingsProvider` would be a second copy of `dev.brms.eris.bridge.*` that the platform cannot cast. Today the platform receives only FML arguments and system properties. The remapper must download only on first need, mid-boot, so a path computed up front is not enough.

### Options

1. **Platform downloads itself** from pinned values passed as system properties. Rejected: the platform has no dependency on `bootstrap-core` and the game layer cannot see the application class path, so the hashed-download, verify and extract code would have to be duplicated or packed twice. It also puts a socket in the platform, against decision 5 ("nobody but the bootstrap opens a socket"), and would need the manifest pins as strings.
2. **Public `MethodHandle` published through a holder.** Equivalent to option 3 but needs the same rendezvous object; a handle adds nothing over a `Supplier`. Rejected as more machinery.
3. **JDK-typed `Supplier<Optional<Path>>`, handed over through `LaunchRequest` and published by the boot module in the JVM-wide system properties table.** Chosen. Only `java.*` types cross the loader boundary, so there is no duplicated class and no cast of an Eris type. No reflection on ModLauncher, FML, Mixin, Brigadier or `JarContents`: `System.getProperties()` is public API, and `Properties` is a `Hashtable<Object,Object>`; `getProperty(String)` and `stringPropertyNames()` ignore a non-String value, so nothing that reads properties as strings sees it.
4. Pre-resolving the path before launch. Rejected: it forces the 50 MB download on every boot, including servers without plugins (ADR-017 laziness, ARCHITECTURE no-plugin parity).

### Decision

**`bootstrap-core`**
- `LaunchRequest` gains a final component `Supplier<Optional<Path>> reobfTiny` (non-null; the compact constructor rejects null). The existing five-argument constructor stays and delegates with `Optional::empty`, the same pattern as `platforms`. Javadoc: blocking, called at most once per boot on first need, never throws (failure is `Optional.empty()` after the reason was logged), safe from any thread.
- New `final class LaunchChannels` (no instances) with `public static final String MAPPINGS_KEY = "eris.bridge.reobfTiny"`. `ServerLauncher` is unchanged.

**`bootstrap`**
- `Main`/`Bootstrap` builds `request.reobfTiny` as `provider::reobfTiny` when `Bootstrap#mappingsProvider()` is present and `Optional::empty` otherwise. `PaperMappingsProvider` stays as it is (same shape as the port, no bridge-api dependency, memoised, already lazy). Constructing the lambda does no I/O.

**`versions/mc-1.21.1/boot`**
- `NeoForgeServerLauncher.launch` publishes the supplier immediately before `callMain`, with `System.getProperties().put(LaunchChannels.MAPPINGS_KEY, request.reobfTiny())`, only when the request carries one that is not the empty default (the boot module compares against a constant `LaunchRequest.NO_MAPPINGS`, so a server without the pin publishes nothing). One line, one place; this is not an internal access and adds no class to the boot-layer graft. The supplier is published only when the server directory's `plugins/` holds at least one `*.jar` (the platform's `PluginService.hasJars` test, mirrored in the boot module with one directory listing), so a mods-only server never carries the non-String entry in `System.getProperties()`; the platform may remove the key after it has read it (proposed, not yet implemented).

**`versions/mc-1.21.1/platform`**
- New `BootstrapMappings implements dev.brms.eris.bridge.MappingsProvider` (platform package, no Minecraft types needed). It declares its own constant `KEY = "eris.bridge.reobfTiny"` (the platform cannot see `bootstrap-core`). `reobfTiny()` reads `System.getProperties().get(KEY)`: absent or not a `java.util.function.Supplier` gives `Optional.empty()`; otherwise it calls `get()`, accepts the result only as `Optional<?>` whose value is a `java.nio.file.Path` (no unchecked cast, no trust in other types), and catches `RuntimeException` to return empty with one WARN line. Nothing reads the property until a remap is requested, so without plugins, or without a granted Spigot-mapped plugin, no download, no property read and no log line occur. The platform hands this provider to the Paper binding through the existing bridge service wiring; the binding and `plugin-runtime` see only `MappingsProvider`.
- Fallback for GameTest and unit runs, where nothing is published: empty result, and the remapper reports the ADR-013 message as for `remap-spigot = false`.

### Tracks

| Track | Owner | Scope |
|---|---|---|
| L1-a2 channel (bootstrap side) | `server-loader-engineer` | `LaunchRequest#reobfTiny` and `NO_MAPPINGS`, `LaunchChannels`, `Main`/`Bootstrap` wiring, publication in `NeoForgeServerLauncher` (extract a package-private `publish(LaunchRequest)` so it is testable), tests: default constructor delegates, nothing published for the default, published supplier is the same instance, no `PaperMappingsProvider` call before `get()` |
| L1-a3 channel (platform side) | `neoforge-platform-engineer` | `BootstrapMappings` and its wiring to the Paper binding; tests with a fake supplier in the properties table (absent, wrong type, empty, throwing, valid path, called lazily) |
| Contract check | `stability-perf-engineer` | one test in a module that sees both sides (`architecture-rules` or `testkit`) asserting `LaunchChannels.MAPPINGS_KEY` equals the platform's `KEY`; zero-cost check with no plugins (property never read) |

`bridge-api` is unchanged by this amendment (`MappingsProvider` stays as merged in f451533). L1-b keeps using a stub `MappingsProvider`.

### Consequences

- The key string exists twice (bootstrap-core and platform) because the dependency rules forbid sharing code across the two loaders; the contract test pins it. The same pattern is the template for any future lazy bootstrap-to-platform service: JDK types only, one key, one reader.
- The property table is process-global and visible to mods; the value is an opaque lambda and reveals nothing beyond a path on demand. Mods could call it, which can only trigger the same pinned, hash-verified download.
- No `ReleaseManifest` change beyond decision 5.

## Amendment B (2026-12-20): architect rulings on the L1-a3 and L1-b contract points

Status of the ADR stays Accepted. Evidence: ADR-017 and Amendment A, ADR-024, ARCHITECTURE 6.2 and 9.5, and the tree of branch `l1-integration` (the facade already defines `org.bukkit.craftbukkit.CraftServer`, `CraftWorld` and the rest in `versions/mc-1.21.1/craftbukkit` without a version segment).

### 1. `GameBridge#mappings()` is approved

`@AnyThread default MappingsProvider mappings()` (default `Optional::empty`, `ErisGameBridge` returns `BootstrapMappings`) stays on `GameBridge`.

- Reason: the consumer is the Paper binding, which already receives exactly one object from the platform; a separate service would need a second rendezvous (a `ServiceLoader` across the layer boundary, ARCHITECTURE 9.5) for one method. The accessor is cheap and does no I/O: Amendment A's laziness lives inside `reobfTiny()`, not in `mappings()`.
- Conditions: `mappings()` never returns null and never touches the property table or the network; only `reobfTiny()` may. The default keeps every existing `GameBridge` implementation and fake source-compatible.
- Limit: `GameBridge` is an aggregate of game facets. This is the only non-game facet it carries. A further bootstrap-sourced service gets its own architect review and, if there is more than one, a separate holder interface; it does not silently grow `GameBridge`.

### 2. The engine split is approved

The ASM-free half (model, detection table, stage, cache) in `plugin-runtime` package `dev.brms.eris.plugin.remap`, and the ASM half (`ClassRemapper`, reflection pass, game-class hierarchy) in `versions/mc-1.21.1/paper`, replace the "engine in `plugin-runtime`" sentence of "Design / Where it lives".

- Reason: `plugin-runtime` is game layer (9.5) and declares no ASM dependency. `dev.brms.eris.plugin.*` is the parent-delegated prefix, so the plugin layer sees the ASM-free types. (Corrected 2026-12-22: this said ASM 9.7.1 lives in the plugin layer and that Eris must not use NeoForge's copy; at run time the binding gets NeoForge's ASM, ADR-024.)
- Conditions the engineers must meet:
  1. Every type crossing the `plugin-runtime` / paper boundary is ASM-free and Minecraft-free: JDK types and Eris types only (internal names as `String`, bytes as `byte[]`, `Path`). An architecture rule asserts that `plugin-runtime` imports no `org.objectweb.asm` and no `net.minecraft`.
  2. The hierarchy: the plugin layer does not delegate resources, so the paper module cannot read game classes with its own loader. The game-class bytes come through an ASM-free port that is implemented where the game layer is visible (`plugin-runtime`, reading the platform loader with `getResourceAsStream`, as "Where it lives" says). Mojang bytes are read and discarded in the stage; nothing is cached on disk.
  3. This is a split by layer, not early abstraction: the ASM half stays in `versions/mc-1.21.1/paper` and moves to a shared module only when a second version needs it (CLAUDE.md "premature abstraction").

### 3. Rulings on the L1-b behaviours

- **Byte-scan prefilter: approved.** The stage, the grant hint and the remap apply only to a jar that mentions Minecraft or CraftBukkit names. This is output-equivalent to Paper for jars without those names (nothing would change) and it keeps unrelated Spigot plugins from costing a download. Requirements: scan every class entry of the jar, shaded ones included; match both the internal form (`net/minecraft/`, `org/bukkit/craftbukkit/`) and the dotted form (`net.minecraft.`, `org.bukkit.craftbukkit.`), because reflection constants use dots; a jar that matches nothing logs nothing and reads no mapping. The detection table is unchanged: the prefilter narrows who is processed, it does not change what "Spigot-mapped" means. Add a test jar whose only mention is a dotted string constant.
- **Library with `spigot`: remapped. Row added to the table.** An explicit `spigot` key is a declaration that the jar uses Spigot names, and leaving it unmapped would load names that cannot resolve. Tag **[inferred]**: Paper's behaviour for this row was not read in the bytecode; `paper-plugin-engineer` records the result of a `javap` check of `PluginRemapper` in this table, and if Paper skips, the row is revisited (a skip would be a compatibility loss, not a stability risk).

  | Jar | Key | Eris action |
  |---|---|---|
  | library | `spigot` | remapped (same stage and cache as a plugin) |

  **Verified** (`javap -c` of `io.papermc.paper.pluginremap.PluginRemapper` in paper-1.21.1.jar): for a library, Paper skips only when the namespace is `mojang`/`mojang+yarn` or absent; any other known value, `spigot` included, falls through to the remap. The tag [inferred] no longer applies; Eris matches (`SpigotRemapStage#prepare(name, jar, Kind)`, tested).

- **Reflection pass: static, constant arguments only: approved.** It matches the ADR's own statement that built-up strings are not rewritten and Paper's `ReflectionRemapper` limits. Rule for the pass: a rewrite must be provably right, a skip is always safe. `Class.forName`, `ClassLoader.loadClass`, and field and method lookups are rewritten only when the owner class and the name are both constants and the owner resolves in the mapping; anything ambiguous is left alone and counted for one FINE line per jar. Dynamically built names are listed as an unsupported pattern in `docs/PROGRESS.md` and the README compatibility notes.
- **CraftBukkit names after remapping: unversioned is the contract; no `v1_21_R1` alias.** The remapper turns `org/bukkit/craftbukkit/v1_21_R1/X` into `org/bukkit/craftbukkit/X` (the version segment is mapping data, see Context), and the facade already defines `org.bukkit.craftbukkit.*` without a version segment, which is what Paper 1.21.1 itself loads after remapping. Closing open item 4: the facade does not need the versioned package, real or aliased. An alias would create a second class identity for the same type and diverge from Paper; a plugin that builds `"org.bukkit.craftbukkit." + version + ".CraftWorld"` at runtime fails on Paper in the same way and is the same unsupported pattern as above. Consequence for `CraftServer`: its package is now `org.bukkit.craftbukkit`, so the stale text in `ErisVersions` Javadoc ("arrives with the facade module") is updated by its owner. To verify with WorldEdit 7.3.9 and ProtocolLib call sites: how they pick their adapter when the package has no version segment (they must not need `v1_21_R1` on Paper either; if they do, it is a bug in this ruling and comes back to the architect).

### Changes the engineers must make

| Owner | Change |
|---|---|
| `paper-plugin-engineer` | Add the library-`spigot` row and its test; verify Paper's behaviour for it with `javap`; prefilter matches dotted and internal forms and has the dotted-only test; reflection pass skips ambiguous cases and logs a FINE count; the hierarchy reaches game classes through an ASM-free port, not the plugin-layer loader. |
| `neoforge-platform-engineer` | `GameBridge#mappings()` Javadoc states "never null, no I/O"; keep `BootstrapMappings` as is. |
| `stability-perf-engineer` | Architecture rule: no `org.objectweb.asm` or `net.minecraft` in `plugin-runtime`; check that a jar with no Minecraft or CraftBukkit mention reads no mapping and logs nothing. |
| owner of `ErisVersions` | Update the package-sniffer Javadoc to the unversioned `org.bukkit.craftbukkit` facade. |

### Still to verify

1. Paper's rule for a `spigot` library (inferred above).
2. WorldEdit and ProtocolLib adapter selection without a `v1_21_R1` package segment.
3. Verification item 2 of the ADR (Paper's runtime mapping mode for the reflection pass) stays open.

## Amendment C (2026-12-20): run-time reflection remapping, the no-alias ruling revisited

Status of the ADR stays Accepted. This amendment replaces the static reflection pass approved in Amendment B section 3 ("Reflection pass: static, constant arguments only") with a run-time proxy, closes verification item 2, and amends the "no `v1_21_R1` alias" ruling in wording only. The owner asked for the remap to be as faithful to Paper as possible; the two gaps named at that request (dynamically built names, and member lookups whose receiver is only known at run time) are both closed by this design, and the third (version sniffing) is resolved by evidence.

Evidence tags as in the ADR. Everything marked **[verified]** was read with `javap -p -c -constants` on `local/systemtest/paper-base/versions/1.21.1/paper-1.21.1.jar` (build 133) and on the jars under `local/systemtest/paper-base/libraries/io/papermc/` (`reflection-rewriter`, `reflection-rewriter-runtime`, `reflection-rewriter-proxy-generator`, `asm-utils`, all 0.0.3), or in `local/cache/service-plugins/WorldEdit-7.3.9.jar`. Paper's behaviour is described in our own words; no Paper or library code is copied (ADR-011 tier C). The design below is written from the observed behaviour and the JVM specification.

### 1. What Paper's run-time reflection remapping does (build 133)

**Which mapping mode build 133 runs in (closes verification item 2) [verified].** `MappingEnvironment#checkReobf` loads the class literal `net/minecraft/world/entity/MobCategory` and compares its simple name with `MobCategory` (then `reobf()` is false) or `EnumCreatureType` (then true). The jar contains `net/minecraft/world/entity/MobCategory.class`, so `reobf()` is **false**: build 133 runs Mojang-mapped, which is also what ADR-012 recorded for the 1.20.5+ line. In that mode the reflection rewrite is **active**: `ReflectionRemapper#visitor` returns its argument unchanged when `reobf()` is true (or when `-Dpaper.disablePluginRemapping=true`), and its static initialiser calls `setupProxy()` only when `reobf()` is false. The jar has no `org/bukkit/craftbukkit/v1_21_R1/` entry at all and `CraftServer` is `org/bukkit/craftbukkit/CraftServer.class`; the manifest still carries `CraftBukkit-Package-Version: v1_21_R1` and `Included-Mappings-Hash`. `PluginRemapper` uses `ReobfServer` (it remaps the server jar to the Spigot namespace and logs "Remapping server...") through `ReobfServer#remapped()`, which reads as the remap classpath for the plugin jars **[inferred from that single use]**; it does not change the runtime namespace, so Context line 19 must not be read as "Paper runs Spigot-mapped".

**Where the rewrite runs [verified].** It is not part of `PluginRemapper` and it is not cached: it runs on the bytes of every plugin class at class-load time, in three places.

| Entry point | Plugins | Detail |
|---|---|---|
| `Commodore` (via `CraftMagicNumbers#processClass`) | `plugin.yml` plugins | the reflection visitor is chained inside Commodore's own `ClassWriter` pass; `CraftMagicNumbers#processClass` calls `ReflectionRemapper.processClass` alone when `Paper.DisableOldApiSupport` is set |
| `PaperClassloaderBytecodeModifier#modify` | `paper-plugin.yml` plugins | calls `ReflectionRemapper.processClass` only |
| `BytecodeModifyingURLClassLoader` | the Paper loaders | uses `ReflectionRemapper.visitor` |

It is not gated on the manifest namespace: a Mojang-mapped plugin is rewritten as well. Its only switch is `paper.disablePluginRemapping`, independent of `paper.disableOldApiSupport`. A failure while processing a class logs "Failed to process class bytes" at WARN and the original bytes are used.

**Call sites rewritten [verified, from `BaseReflectionRules` and `DefineClassRule`].** Each is an ASM method-call rewrite into a static method of a generated holder class (`io.papermc.paper.pluginremap.reflect.PaperReflectionHolder`) that forwards to one `PaperReflection` instance. The receiver (or the `Lookup`) becomes the first argument.

| Owner | Methods and descriptors |
|---|---|
| `java.lang.Class` | `forName(String)` **only that descriptor**; `getField` and `getDeclaredField` `(String)`; `getMethod` and `getDeclaredMethod` `(String, Class[])` |
| `MethodHandles$Lookup` | `findStatic`, `findVirtual` `(Class,String,MethodType)`; `findSpecial` `(Class,String,MethodType,Class)`; `findClass(String)`; `findGetter`, `findSetter`, `findStaticGetter`, `findStaticSetter`, `findVarHandle`, `findStaticVarHandle` `(Class,String,Class)`; `bind(Object,String,MethodType)` |
| `LambdaMetafactory` | `metafactory`, `altMetafactory` (calls to the static methods) |
| `ConstantBootstraps` | `getStaticFinal` (both overloads), `fieldVarHandle`, `staticFieldVarHandle` |
| `MethodType` | `fromMethodDescriptorString(String, ClassLoader)` |
| `ClassLoader` and `Lookup` `defineClass` (`DefineClassRule`) | the class bytes handed to `defineClass` are themselves run through `ReflectionRemapper.processClass` first |

Not rewritten **[verified by absence in the rule lambdas of `BaseReflectionRules` and in Paper's rule chain]**: `Class.forName(String, boolean, ClassLoader)` and `forName(Module, String)` (the proxy implements both, but no matcher routes them to it), `ClassLoader.loadClass`, `getDeclaredConstructor` (no name), the enum rule (`EnumRule` ships in the library; Paper's chain does not add it), JDK-internal reflection, and anything that reads names back (`Field#getName`, `Class#getName`, `Package#getName`, `getDeclaredFields()` enumeration). Whether `invokedynamic` bootstrap handles are rewritten is **[not verified]**; the `LambdaMetafactory` rule matches direct calls to the metafactory methods.

**The proxy's behaviour [verified, `PaperReflection` and `AbstractDefaultRulesReflectionProxy`].**

- *Class names.* Array forms (`[Lx;`) are unwrapped. A name is looked up in `mappingsByObfName` (key: the Spigot-namespace dotted name, the second column of the tiny file). A hit returns the Mojang name. A miss goes to `removeCraftBukkitRelocation`, which returns the name **unchanged when the mappings are present** (always the case in build 133) and strips `org.bukkit.craftbukkit.v1_21_R1.` only when no mappings are loaded (a dev environment; the version token is the constant `MappingEnvironment.LEGACY_CB_VERSION`). So in production the `v1_21_R1` relocation is resolved only through the `org/bukkit/craftbukkit/...` entries of the file (953 lines, ADR Context). The 1-arg `forName` then loads with the **caller's** class loader, found with a `StackWalker` (`RETAIN_CLASS_REFERENCE`, `skip(3)`), the loader the unrewritten call would have used.
- *Field names.* `getDeclaredField` maps against the exact class only: `mappingsByMojangName.get(cls.getName()).fieldsByObf[name]`, else the name is unchanged. `getField` walks: the class's own table, then recursively `getSuperclass()`, then each of `getInterfaces()` in order; the first hit wins; no hit leaves the name unchanged.
- *Method names.* The key is the Spigot method name plus the **parameter descriptors only** (`name(params)`, no return type), built from the real `Class[]` arguments with `descriptorString` and matched against a per-class table built from the file (Spigot name plus the Mojang-namespace parameter descriptor, which is why it matches a Mojang-mapped runtime). `getDeclaredMethod` uses the exact class; `getMethod` walks superclass then interfaces like fields.
- *The `Lookup` family* maps with the same two walkers (`findVirtual` and the others call the walking variant; `bind` uses `obj.getClass()`).
- *Caching and cost.* There is no cache. Every call does map lookups plus one string concatenation for a method key, and the 1-arg `forName` walks the stack. The maps are immutable and built eagerly: the 5.7 MB file is parsed when `ObfHelper` first loads, at the first rewritten plugin class.
- *Thread safety.* Immutable maps, no locks, no mutable state in the proxy.

**What Paper's mechanism does not cover, so Eris will not either** (a plugin that depends on it fails on Paper too): names read back from reflection (`Field#getName` and friends return Mojang names), `String` parsing of `getClass().getName()` or of the package, reflection from JDK code and from code that is not a plugin class, `Proxy` and serialization class names, and (an Eris divergence, 2.3) Spigot-named members of a Mojang-mapped plugin on a server where no Spigot-mapped plugin has loaded the index. The two shapes Paper leaves out and Eris adds are labelled in 2.2.

### 2. Eris's equivalent

**Decision.** Replace the static pass by a **class-load call-site rewriter plus a run-time proxy**, written from scratch, with Paper's semantics as the contract and the labelled supersets of 2.2. The rewriter does not change names; it only redirects call sites to static methods of one proxy class, so a name built at run time, read from a config file, or looked up on a receiver whose class is only known at run time is mapped at the moment of the call. This closes gap 1 and gap 2 for every call shape the proxy covers.

**2.1 Where each part lives (ARCHITECTURE 6.2 and 9.5, Amendment B section 2).**

| Part | Module and layer | Content |
|---|---|---|
| `ReflectionIndex`, `ReflectionIndexHolder` | `plugin-runtime`, package `dev.brms.eris.plugin.remap` (game layer, **delegated** to the plugin layer by the `dev.brms.eris.plugin.*` rule, so both layers share one class instance) | ASM-free and Minecraft-free: JDK types and strings only. Built from `TinyMappings` by the L1 stage on the first parse and published through a `volatile` holder. `bridge-api` does not change; no new bootstrap port |
| `ReflectionRedirects` (an ASM `ClassVisitor`) | `versions/mc-1.21.1/paper`, plugin layer | the call-site rewriter, a `PluginClassTransformer` composed after `LegacyApiRewriter` (ADR-024) through the existing seam (ADR-007). No Minecraft type |
| `SpigotReflection` (a `public final` class of static methods) | `versions/mc-1.21.1/paper`, plugin layer | the proxy. Hand-written, so no run-time class generation and no `Lookup.defineClass`. Every plugin loader sees it through its parent (the same arrangement as `ErisAbstractInventoryView` in ADR-024). The 1.21.1 constant (the CraftBukkit version token `v1_21_R1`, Paper's `LEGACY_CB_VERSION`) lives in this module |

The proxy never imports a Minecraft type: receivers are `Class<?>`, names are `String`.

**2.2 Rewritten call sites.** Phase 1 (track C2): `Class.forName(String)`, `Class.forName(String, boolean, ClassLoader)`, `ClassLoader.loadClass(String)` (`invokevirtual` on owner `java/lang/ClassLoader` only; `invokespecial` and overriding subclasses are left alone), `getField`, `getDeclaredField`, `getMethod`, `getDeclaredMethod`. Phase 2 (track C3): the `Lookup` family, `ConstantBootstraps`, `MethodType.fromMethodDescriptorString` and the class bytes passed to `defineClass`, to match Paper's list in section 1. The `invokedynamic` bootstrap question was decided in C3 against a `javap` of a compiled fixture: Paper redirects the implementation handle, so Eris does (C3 record).

**Labelled supersets of Paper** (each only turns a Paper `ClassNotFoundException` into a success, so no case that works on Paper changes): `Class.forName(String, boolean, ClassLoader)` and `ClassLoader.loadClass(String)`, which Amendment B already mapped statically and which Paper does not rewrite **[verified]**; and the CraftBukkit prefix strip of 2.3. (Amended 2026-12-27: the two supersets try the name as written first and map only after a `ClassNotFoundException`. Some Mojang names are also the Spigot name of another class, `net.minecraft.core.particles.ParticleType` among them, and mapping first gave ProtocolLib `SimpleParticleType`, unlike Paper.)

**2.3 Proxy semantics (deterministic; they do not depend on what else has loaded, except member mapping, which needs the index).**

- *Class names.* Fast path first: a name that starts with neither `net.minecraft.` nor `org.bukkit.craftbukkit.` is returned as is (after array unwrapping, as Paper). Otherwise: (a) a hit in the index's Spigot-to-Mojang class map wins; (b) a miss, with a name that starts with `org.bukkit.craftbukkit.` + the pinned token + `.`, has the token segment removed (Paper's own no-mappings branch, applied always so the answer does not depend on whether a mapped plugin happened to load the file); (c) otherwise unchanged. Without the index only (b) applies. Paper with mappings applies (a) only, so (b) is the superset noted in 2.2.
- *Caller loader.* The rewriter pushes `ldc <owner class>` as an extra argument of the redirected `forName(String)` call and the proxy calls `Class.forName(mapped, true, owner.getClassLoader())`. This replaces Paper's stack walk, costs nothing at run time and is the exact loader the original call would have used (so the plugin's own classes resolve, and the ADR-013 grant overlay applies to the mapped name as to any other lookup). It needs class-file version 49 or newer (an `ldc` of a class constant); an older class file is left unrewritten and counted in the per-jar FINE line. It needs `COMPUTE_MAXS` and no frame recomputation: the call is replaced by a call that pops the same operands, and the one pushed value is consumed by that same instruction.
- *Members.* The proxy works on the runtime receiver `Class<?>` with `getSuperclass()` and `getInterfaces()`, never with bytes. `getDeclared*` looks at the exact class's table. `get*` follows Paper's order exactly: own table, then the superclass chain recursively, then the interfaces in declaration order, first hit wins, no hit leaves the name unchanged. The method key is the Spigot name plus the parameter descriptors, without the return type, using `Class#descriptorString` of the real arguments (this matches because the runtime is Mojang-mapped, ADR-012). A mod class that extends a vanilla class is covered by the same walk, and a name that no table knows passes through unchanged, so a mod's own member is never renamed.
- *Failure.* The proxy never throws anything the original call would not throw. An index problem (a missing or corrupt table) falls back to the unmapped call and logs one WARN per server run.
- *The proxy never triggers the download.* It never calls `MappingsProvider#reobfTiny()`. It uses the index only when the L1 stage has already built it (a granted Spigot-mapped plugin was found, ADR-017 owner decision 2). Without it, member mapping is off and class names use (b) only. Recorded divergence from Paper, which parses the file for every server: a Mojang-mapped plugin (a `paper-plugin.yml` plugin, or an ungranted one) that reflects on Spigot member names behaves as on a Mojang server when no Spigot-mapped plugin is loaded. This is rare (the plugin would be declaring Mojang names while using Spigot ones), and the alternative is a 50 MB download of a licence-sensitive file for a server that did not need it.

**2.4 Cost, caches, memory, threads.**

- *Zero cost without remapped plugins.* With no plugin nothing is loaded. With plugins that never mention a reflective method name, the cost is the byte-scan prefilter per class (`mayReflect`, six names today, extended with the phase-2 names) and no ASM pass. With reflective call sites but no index, each redirected call costs two `startsWith` checks plus the original call: no allocation, no stack walk, no lock. Only classes whose bytes contain a hint are parsed and rewritten.
- *Hot reflective paths.* Name maps are `HashMap`s of interned strings, read-only. Per-receiver work is cached in a `ClassValue<MemberView>` owned by the index instance: the first lookup on a class walks its supertypes once and builds a view (one table for `getDeclared*`, one merged in Paper's precedence order for `get*`); later lookups on the same class are one `ClassValue#get` plus one hash read. `ClassValue` entries disappear with the class, so a plugin unload does not leak, and a view holds names only, never `Class` references. A receiver with no game supertype caches the shared `NONE` view, so `String.class.getMethod(...)` costs one `ClassValue#get`. A method lookup allocates a key only when the name is a known Spigot member name of the receiver chain; a pass-through name allocates nothing. A new index cannot be served from a stale view: the proxy reads the holder once per call and the `ClassValue` belongs to that index instance.
- *Memory.* Supersedes "the tiny file is not retained after the last plugin is remapped" (Design, Boot budget): the index is retained while the server runs, because the proxy needs it (Paper also keeps its maps for the whole run). Budget **[a proposal, to be measured by C1 and recorded here]**: at most 32 MB resident for the 76k-line file, strings interned through one pool, member tables only for classes that have at least one renamed member. If the measured size is higher, the fallback is to index lazily per class from the retained file.
- *Thread safety.* The index is immutable after construction (`Map.copyOf` and unmodifiable views) and published once through a `volatile` field; a view is a pure function of the index and the runtime class, so two threads that compute the same `ClassValue` entry produce equal results; there is no lock on the hit path. Calls from plugin async threads need no `@MainThread` rule.

**2.5 The static pass.** It is **removed**, not kept beside the proxy. Both together would map a name twice (a constant rewritten to a Mojang name, then looked up again by the proxy as if it were Spigot), and the mapping is not idempotent: a Mojang member name can equal a different member's Spigot name. `ReflectionStrings` loses its rewriting; its byte-scan `mayReflect` hints move to the new transformer. The stage's `ClassRemapper` still renames class literals, field and method owners, so for `Foo.class.getDeclaredField("worlds")` the receiver is already the Mojang class when the proxy maps the name. Consequences: the per-jar cache key changes (the stage output differs), so **the remapper version component of the cache key is bumped**; the `ReflectionStrings` class Javadoc claim that Paper's pass strips the version "when the class has no entry in the mapping file" is wrong for build 133 (Paper does so only when no mappings are loaded, section 1) and its owner corrects it; ADR "Design / What is remapped", which says dynamically built strings "are not rewritten by a static pass", stays true of the stage and is no longer true of Eris as a whole. Amendment B's rule "a rewrite must be provably right, a skip is always safe" applies at run time as "a name the tables do not know passes through unchanged".

**2.6 The switch.** `[plugins] reflection-remap = true|false` in `eris.toml` (default true), and `-Dpaper.disablePluginRemapping=true`, Paper's name for it. Off installs no redirect transformer. `[plugins] remap-spigot = false` (the stage switch) does not turn it off, because Mojang-mapped plugins also build `v1_21_R1` names (Paper parity).

### 3. The `reflection-rewriter` library as an option

- **Ownership and licence [verified at `main`].** The code is the `reflection-rewriter` directory of **`PaperMC/asm-utils`** (the PaperMC organisation, not a personal repository; the README lists three parts: a rewriter of ASM visitors, a runtime and a proxy generator), under the **Apache License 2.0** (the repository `LICENSE` begins "Apache License, Version 2.0, January 2004"). It was read at `main`, not at the 0.0.3 tag. The three jars Paper ships hold only `META-INF/MANIFEST.MF` and classes (no `LICENSE` or `NOTICE`), so the notice obligations (Apache-2.0 section 4) would have to be taken from the repository at the pinned tag. The coordinates visible in Paper's tree are `io/papermc/reflection-rewriter/0.0.3` (Maven layout under `libraries/`); the Paper Maven repository's browse page answered 404 from here, so the coordinates and the pom are **not verified at the repository**.
- **Compatibility.** Apache-2.0 code may be included in a GPL-3.0 work (one-way compatibility, as the FSF states it); ADR-001 is not violated. As a dependency it would need a row in `docs/THIRD-PARTY.md`, the licence text and the NOTICE if the tag has one.
- **Weighed against writing our own.**

| | Depend on the library | Write our own (chosen) |
|---|---|---|
| Size | `asm-utils` (rule builder, matchers, `ClassInfoProvider`, about 100 classes) plus the rewriter, the runtime and the proxy generator | one `ClassVisitor` with a table of about 20 owner/name/descriptor rows, one static proxy class, one index |
| Run-time shape | generates the holder class at start (`ProxyGenerator`, `Lookup.defineClass`), which must sit in a package of the defining loader | none; the proxy is a plain class |
| Caller loader | stack walk per `forName` | `ldc owner`, no walk |
| Caching | none (section 1) | `ClassValue` views, pass-through fast path |
| Version coupling | 0.0.x, API not promised; tied to its ASM level | ASM, NeoForge's copy at run time (9.10.1, ADR-024) |
| Licence work | THIRD-PARTY row, NOTICE, tag check | none |
| Parity risk | the same semantics by construction | proven by the differential test (section 5) |

The library buys no behaviour that the differential test does not already pin, and costs a dependency in the plugin layer and a start-up code generator. **Decision: write our own; the library stays a documented fallback** (if the differential finds a call-site shape we cannot reproduce, the first step is to read its rule list again, the second to depend on it). Eris takes the contract from Paper: the same call sites, the same lookup order, the same key.

### 4. The no-alias ruling, revisited

**What Paper 1.21.1 reports [verified].** Build 133 has no `org/bukkit/craftbukkit/v1_21_R1/` package; `CraftServer` is `org.bukkit.craftbukkit.CraftServer`, so `Bukkit.getServer().getClass().getPackage().getName()` is `org.bukkit.craftbukkit` (three segments, so `split("\\.")[3]` throws on Paper as well). The token survives only in the manifest key `CraftBukkit-Package-Version`, in the class-name map and in `MappingEnvironment.LEGACY_CB_VERSION`.

**Does Paper's proxy map `v1_21_R1` names at run time? Yes, for the classes in the file.** `mapClassName` takes the `org.bukkit.craftbukkit.v1_21_R1.X` entry of `mappingsByObfName` and returns `org.bukkit.craftbukkit.X`. It happens only at the rewritten sites (the 1-arg `forName`, `Lookup#findClass`, and the others of section 1); `getClass().getName()` never contains the token.

**Do the target plugins need the segment on an unversioned package?**

- *WorldEdit 7.3.9 [verified, `javap`].* `BukkitImplLoader` does not read the server's package at all: it lists the `com.sk89q.worldedit.bukkit.adapter.impl.*` classes inside its own jar and tries each with `Class.forName`. `adapter.impl.v1_21.PaperweightAdapter`'s constructor takes the class literal `org/bukkit/craftbukkit/v1_21_R1/CraftServer` (renamed by the stage) and reads the field `worlds` with `getDeclaredField` on it; its gate is the message `Not 1.21(.1)!`, a version check, not the package. WorldEdit's older text adapter `CraftBukkitAdapter` does read the package: it takes `getPackage().getName().substring("org.bukkit.craftbukkit".length())`, passes it through `maybeVersion` (the empty string stays empty), then builds `"org.bukkit.craftbukkit." + version + "entity.CraftPlayer"` and `"net.minecraft.server." + version + "Packet"` for the 1-arg `Class.forName`, and looks up `getHandle` and `playerConnection` on classes found only at run time. On an unversioned package the first name is the real class and the second does not exist, so that adapter goes to its guarded failure path on Paper and on Eris alike. It is also a concrete instance of gaps 1 and 2: the names are built at run time and the receivers are known only at run time. The outcome on a running Paper was not observed here.
- *ProtocolLib [master HEAD of `dmulloy2/ProtocolLib`; a release is not pinned, so this is not a verified release behaviour].* `MinecraftReflection` takes the CraftBukkit package from `craftServer.getClass().getPackage().getName()` and extracts a version with `.*\.(v\d+_\d+_\w*\d+)` only when it matches; for Minecraft 1.17 and newer it leaves the version unset ("no longer needed") and uses `net.minecraft` and Mojang names (`isMojangMapped()` tests that the world class name contains `ServerLevel`). It does not need `v1_21_R1` on 1.21.1.

**Ruling (amends Amendment B section 3, third bullet; the rest of that ruling stays).** Keep "no alias class": the facade stays in `org.bukkit.craftbukkit` and no second class identity is created. Change the wording from "a plugin that builds `org.bukkit.craftbukkit.<version>.CraftWorld` at runtime fails on Paper in the same way and is the same unsupported pattern" to: **a versioned CraftBukkit name reaches the facade only through a reflective lookup that the proxy maps at run time, as on Paper** (the version token is data in the file; without the index the pinned token is stripped, 2.3). A plugin that builds `"org.bukkit.craftbukkit." + "v1_21_R1" + ".CraftWorld"` and passes it to the 1-arg `Class.forName` works on Eris as on Paper; one that parses the package, or that passes a versioned name to something Paper does not rewrite, behaves as on Paper (the two labelled supersets aside). The facade does not need the versioned package, real or aliased.

**One real divergence to remove (a fact about this tree, not about Paper).** The `ErisVersions` Javadoc says that, without the CraftBukkit facade module, `Bukkit.getServer().getClass()` is in `dev.brms.eris.mc1211.paper`. `PaperBinding` constructs `new ErisServer(bridge)` when the facade is absent and `CraftServer` (package `org.bukkit.craftbukkit`, `versions/mc-1.21.1/craftbukkit`) when it is present. Paper always reports `org.bukkit.craftbukkit`. **To verify:** whether every Eris distribution ships the facade. If it does, the fallback is a test-only path and the Javadoc says so; if not, a sniffer sees `dev.brms.eris.mc1211.paper` in that build, which is the sniffing gap that matters and which an alias could not fix.

### 5. Tests and the differential

All fixture and harness code is in English and respects tier D: **no mapping data is committed**. The differential harness downloads the pinned Paper jar (ADR-011 tier C, item 2), extracts `reobf.tiny` at test time and generates a `names.properties` for the fixture from it (the Spigot names of a chosen set of classes, fields and methods); the fixture reads its names from that file, which also covers "names read from a config". The fixture jar holds no mapping data.

**Unit and contract tests (`plugin-runtime` and `versions/mc-1.21.1/paper`, over small synthetic tiny files):**

1. *Dynamic names.* A fixture class with no literal `net.minecraft` or `craftbukkit` in its constant pool: a name built with `StringBuilder`, one read from a `Properties` file, one taken from an argument; each reaches `Class.forName(String)` and resolves to the Mojang class. The same for `"org.bukkit.craftbukkit." + token + ".X"`, for a name in the file's `craftbukkit` entries and for one outside them.
2. *Runtime-receiver lookups.* `obj.getClass().getDeclaredField("b")`, `cls.getMethod("a", params)` where `cls` is a variable, and a lookup on the result of another reflective call (WorldEdit's `getHandle().getReturnType().getField(...)` shape).
3. *Inheritance.* `getField` and `getMethod` find a member declared two superclasses up; one declared on an interface (`getMethod`); `getDeclared*` does **not** walk (the same name asked of the subclass gives `NoSuchFieldException` or `NoSuchMethodException`, as on Paper); a mod-style subclass of a vanilla class whose own member name must not be renamed.
4. *Keys.* Overloads with the same name and different parameter types; two methods with the same parameters and different return types (the key has no return type, as in Paper); an unknown name passes through unchanged.
5. *Caller loader.* A plugin's own class resolves; a game class resolves for a granted plugin and gives the ADR-013 failure for an ungranted one; the mapped name is the one reported.
6. *No double mapping.* A constant whose Mojang name equals another member's Spigot name is mapped once (the collision that retires the static pass).
7. *Shapes not rewritten.* `invokespecial ClassLoader.loadClass` inside a custom loader is untouched; a class file below version 49 is skipped and counted; a class that ASM cannot read passes through with the WARN.
8. *Cost and zero cost.* `IdlePathsAllocationTest` (ARCHITECTURE 10) gains a pass-through `forName` and a pass-through `getMethod` on a non-game class (0 B/op after warm-up) and a `ClassValue` hit with a known name, with the existing negative control. A jar with no reflective call: no mapping read, no download, no log line. The proxy never calls `reobfTiny()`. A concurrent test (the same receiver from 8 threads: equal results, no exception).
9. *Memory.* The resident index of the full file measured and recorded in this ADR (budget in 2.4).
10. *Switch.* `reflection-remap = false` and `-Dpaper.disablePluginRemapping=true` install no transformer and the calls are the original ones.

**Differential against Paper (system test, both servers from the same fixture jar).** `test-plugins/reflect-fixture` (a `plugin.yml` plugin, Spigot-mapped, granted on Eris) runs a fixed list of cases at enable, each printing one line `CASE <id> <OK|FAIL> <value>` where `<value>` is a normalised result (the mapped class's simple name, the found member's Mojang name, the exception class). Cases: those of tests 1 to 4 with names from `names.properties`; a `getField` through an interface; the `v1_21_R1` `forName` case; `Class.forName(name, true, loader)` and `loader.loadClass(name)` (the labelled supersets); `getDeclaredMethod` with an unknown name; a lookup from a thread other than the main thread. The harness runs Paper build 133 and Eris, collects the lines and compares them line by line. The expected differences are listed by id in the test (the supersets: `OK` on Eris, `FAIL ClassNotFoundException` on Paper) and any other difference fails it. The run also checks, with a second Mojang-mapped fixture with no reflective call, that Eris reads nothing from `.eris/mappings` and logs no extra line. The Paper `.paper-remapped` class-name diff (acceptance item 5) stays in L1-c.

### 6. Track split

| Track | Owner | Scope | Acceptance |
|---|---|---|---|
| C1 index | `paper-plugin-engineer` | `ReflectionIndex`, `ReflectionIndexHolder` and per-class views in `plugin-runtime`; publication from the L1 stage on the first parse; retention and memory measurement | tests 3, 4, 8 (cost) and 9 of section 5 on synthetic files; no ASM and no Minecraft import in `plugin-runtime` (the architecture rule of Amendment B); numbers recorded here |
| C2 redirect and proxy, phase 1 | `paper-plugin-engineer` | `ReflectionRedirects`, `SpigotReflection` for `forName` (1 and 3 args), `loadClass`, `getField`, `getDeclaredField`, `getMethod`, `getDeclaredMethod`; composition with `LegacyApiRewriter`; removal of the static literal rewriting; the cache-key version bump; the `ReflectionStrings` and `ErisVersions` Javadoc fixes; the switch | tests 1, 2, 5, 6, 7 and 10; the WorldEdit remapped-jar define test still green; ArchUnit green |
| C3 phase 2 | `paper-plugin-engineer` | the `Lookup` family, `ConstantBootstraps`, `MethodType.fromMethodDescriptorString`, `defineClass` bytes, the `invokedynamic` decision | the differential with the phase-2 cases; the `javap` evidence for the bootstrap decision recorded here |
| C4 tests and differential | `stability-perf-engineer` | the fixture plugin, the `names.properties` generator from the downloaded `reobf.tiny`, the Paper-versus-Eris harness, the allocation gate additions, the zero-cost checks | the section 5 differential green with only the listed expected differences; the nightly gate updated |
| C5 contract review | `eris-architect` | review of `ReflectionIndex`'s public surface, the holder, the transformer composition and the libraries question before C1 merges | written sign-off in this ADR |

C1 and C2 run in parallel against a stub index (a fake with a hand-written table). C4 starts with the fixture and the harness, which need no engine.

### 7. Follow-ups outside this ADR (not edited here)

- `docs/ARCHITECTURE.md` (section 3 and the remapper line), `docs/PROGRESS.md` and the README compatibility table: when C2 lands, state that dynamic names and runtime-receiver lookups follow Paper, and list the remaining unsupported patterns of section 1.
- `docs/THIRD-PARTY.md`: a row only if the library fallback is ever taken.

### Implementation record of C1 and C2 (2026-12-20)

- **Index surface (C1).** `dev.brms.eris.plugin.remap.ReflectionIndex` (immutable, built by `ReflectionIndex.of(TinyMappings)`), `ReflectionIndex.MemberView` (per-receiver, one `ClassValue` owned by the index instance) and `ReflectionIndexHolder` (static `volatile`; `current()`, `publish`, `clear`). Class map: dotted Spigot name to dotted Mojang name, exact entries only, identical pairs left out. Member tables: per dotted Mojang class name, field by Spigot name, method by Spigot name then the parameter descriptors from the file (already Mojang), no return type; two entries with the same key: the later in file order wins (Paper builds its tables with `HashMap#put`, read with `javap` on `ObfHelper`, so the same). Identity entries (equal names) are kept in the tables and removed only from the merged view, so a hit that does not rename still stops the walk, as in Paper. The real `reobf.tiny` of build 133 lists **no** identity members (0 of 69,208), so this costs nothing today.
- **Where the index is built.** In `SpigotRemapStage`, the first time it obtains the mapping file for a granted Spigot-mapped plugin, **on a cache hit as well as a miss**. This amends owner acceptance item 3 ("the cache is hit on the second start (no mappings parse; reworded by Amendment D ruling 1)"): the cached jar is not remapped again, but the file is parsed (about 50 ms) so the proxy has member tables in every run; without it, member mapping would be off from the second start on. `release()` keeps the index. With `[plugins] reflection-remap = false` the stage does not parse on a hit. A parse failure logs one WARN and leaves member mapping off.
- **Measured size (C1, item 9).** `ReflectionIndexSizeTest` (opt-in, `-Peris.remap.reobfTiny=...`), real file of build 133: 6,815 classes (4,905 renamed), 5,560 member tables, 27,590 field and 41,618 method entries; parse 47 ms, build 50 ms; **resident 6.5 MB after the parsed file is dropped and the GC has run**, against the proposed budget of 32 MB. The lazy fallback of 2.4 is not needed.
- **Redirects (C2).** `ReflectionRedirects` (`PluginClassTransformer`, composed after `LegacyApiRewriter` by `PluginTransformers`, which returns `IDENTITY` itself when both are off) and `SpigotReflection`. The redirects also apply to `ErisUnsafeValues#processClass`, where only the system property is known. `REMAPPER_VERSION` is "2" (the stage output no longer touches string constants); the golden test records the new hash.
- **Differences from Paper recorded by C2.** The two labelled supersets of 2.2 (3-arg `forName`, `loadClass`) and the always-on version strip of 2.3. A method reference to one of the redirected methods (`invokedynamic` handle) is not redirected in phase 1.

### Implementation record of C3 (2026-12-20)

Everything below was read with `javap -p -c -constants` on `local/systemtest/paper-base/libraries/io/papermc/{reflection-rewriter,reflection-rewriter-runtime,asm-utils}-0.0.3.jar` and `paper-1.21.1.jar` (build 133), and then confirmed by running the same fixture on Paper build 133 (`ReflectionDifferentialTest`, probes P20 to P66). Paper's behaviour is described in our own words; no Paper or asm-utils code is used.

**Paper's coverage of each shape.**

| Shape | Paper build 133 | Evidence |
|---|---|---|
| `Lookup` `findStatic`, `findVirtual`, `findSpecial`, `findGetter`, `findSetter`, `findStaticGetter`, `findStaticSetter`, `findVarHandle`, `findStaticVarHandle`, `bind`, `findClass` | rewritten; all use the walking lookup (class, superclasses, interfaces); `bind` walks from `obj.getClass()`; the method key is the Spigot name plus the parameter descriptors of the `MethodType` | `BaseReflectionRules.lambda$createMethodHandlesLookupRule$2`; `AbstractDefaultRulesReflectionProxy`; P20 to P31 |
| `Lookup#findConstructor` | **not** rewritten (a constructor has no name) | absent from the rule; P32 |
| `LambdaMetafactory.metafactory` / `altMetafactory`, direct `invokestatic` | rewritten: the interface method name is mapped on `factoryType.returnType()` with the parameters of the dynamic method type; `altMetafactory` throws `IllegalArgumentException("illegal or missing argument")` when argument 2 is not a `MethodType` | the proxy's `metafactory`, `altMetafactory`; P35, P36 |
| `ConstantBootstraps.getStaticFinal` (both), `fieldVarHandle`, `staticFieldVarHandle`, direct `invokestatic` | rewritten: field name mapped on the declaring class (the 3-argument `getStaticFinal` maps on its type argument) | proxy; P37 to P39 |
| `MethodType.fromMethodDescriptorString(String, ClassLoader)` | rewritten: every `L...;` segment is mapped as a class name; the loader argument is passed through | proxy; P33, P34 |
| `ldc` of a `ConstantDynamic` (a condy whose bootstrap is `ConstantBootstraps`) | **not** rewritten: the rules only see `visitMethodInsn` and `visitInvokeDynamicInsn`; none of the 100 classes of `asm-utils` mentions `visitLdcInsn` or `ConstantDynamic` | `grep` over `javap -c` of every class |
| `ClassLoader#defineClass`, six shapes | the call is rewritten only when the processing class's superclass is a `ClassLoader` (a `SecureClassLoader` for the two `CodeSource` shapes) and the call's owner is the processing class or a class loader. `DefineClassRule` is built with `assumeClassLoader = true` and a provider that sees only classes the server's own loader can load, so a plugin's own classes are **assumed** to be loaders. At run time the bytes are copied, passed through `ReflectionRemapper#processClass` (the reflection rewrite only; not Commodore, not the legacy API rewrite), and defined | `DefineClassRule#rewrite`, `DefineClassReflectionProxyImpl`, `PaperReflection#processClass`; P60 to P65 |
| `Lookup#defineClass(byte[])` | **not** rewritten, although the code builds a rewrite for it: in `DefineClassRule#rewrite` the `RewriteSingle` for that shape is created and then `pop`ped (offset 95), the descriptor is changed and falls through to the loader branches, which reject it. `DefineClassReflectionProxy#defineClass(Lookup, byte[])` is unreachable in 0.0.3 | `javap -c` of `DefineClassRule`; P66 prints `FAIL ClassNotFoundException` on Paper |
| `invokedynamic` method references | **rewritten, for `LambdaMetafactory` only**: `MethodRewriteRule` wraps the method visitor and, in `visitInvokeDynamicInsn`, when the bootstrap method's owner is `java/lang/invoke/LambdaMetafactory` (so `metafactory` and `altMetafactory`) and bootstrap argument 1 (the implementation handle) is a `Handle`, runs the same owner/name/descriptor rules over it and replaces the handle by `H_INVOKESTATIC` of the holder method (`OpcodeUtils` accepts the `H_*` tags when its boolean is true). So `Class::forName` (the `(String)` shape), `Class::getMethod`, `Class::getDeclaredField` and `Lookup::findVirtual` are redirected, and `Class::forName` with 3 arguments and `ClassLoader::loadClass` are not (no rule) | `MethodRewriteRule$1$1#visitInvokeDynamicInsn`, `StaticRewrite#rewrite`; P51 to P56 |

**The `invokedynamic` decision (Amendment D ruling 5).** The fixture `RefProbes` compiles `Class::forName` (1 and 3 arguments), `Class::getMethod`, `Class::getDeclaredField`, `Lookup::findVirtual`, `ClassLoader::loadClass` and a lambda with a body, each into an interface that declares `throws Exception` and has the target's exact shape, so javac emits the target itself as the implementation handle. `javap -v -p` of the compiled class, the bootstrap table (every entry uses `REF_invokeStatic java/lang/invoke/LambdaMetafactory.metafactory`; argument 1 is):

```
REF_invokeStatic  java/lang/Class.forName:(Ljava/lang/String;)Ljava/lang/Class;
REF_invokeVirtual java/lang/Class.getMethod:(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;
REF_invokeVirtual java/lang/Class.getDeclaredField:(Ljava/lang/String;)Ljava/lang/reflect/Field;
REF_invokeVirtual java/lang/invoke/MethodHandles$Lookup.findVirtual:(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;
REF_invokeStatic  java/lang/Class.forName:(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;
REF_invokeVirtual java/lang/ClassLoader.loadClass:(Ljava/lang/String;)Ljava/lang/Class;
REF_invokeStatic  RefProbes.lambda$run$7:(Ljava/lang/String;)Ljava/lang/Class;      <- the lambda with a body
```

Paper **does** redirect the handles of its rules (P51 to P54 print `OK` with a Spigot name on Paper, P55 and P56 print `FAIL ClassNotFoundException`), so by the ruling Eris redirects them as well, with the same table as the direct calls (one table of owner, name and descriptor drives both `visitMethodInsn` and `visitInvokeDynamicInsn`). Eris does not redirect the handles of the two supersets, because Paper does not and a superset there would not be labelled by the ADR. Condy arguments and plain `ldc` method handles are left alone, as in Paper.

- Instance-style targets (`getMethod`, `getDeclaredField`, `Lookup::findVirtual` and the others) become `H_INVOKESTATIC` of the `SpigotReflection` method that takes the receiver first. The shape the lambda factory sees (receiver as first parameter) does not change, so the instantiated method type stays valid.
- `Class::forName` becomes `H_INVOKESTATIC` of a synthetic bridge `private static synthetic eris$reflect$forName(String)Class` that the rewriter adds to the class holding the reference; the bridge pushes the class literal of its own class and calls `SpigotReflection.forName(String, Class)`. Interfaces gain the private static method too (class file 52 and later, which every class with an `invokedynamic` and code is).
- **Loader semantics.** Eris: the defining loader of the class that holds the method reference, the same loader the direct call has. Paper: the loader of the first non-hidden frame above the holder method (a `StackWalker` with `skip(3)` in `AbstractDefaultRulesReflectionProxy#callerClassLoader`; the lambda's hidden class is skipped), that is, whoever calls `apply`. The two agree when the plugin class itself calls the functional interface (the differential case P51). They differ when the reference is handed to a JDK method that calls it (`stream.map(Class::forName)`): Paper resolves through the loader of the first non-hidden frame, a JDK class, which is the bootstrap loader and fails for a plugin class, while Eris succeeds. That is a success where Paper throws `ClassNotFoundException`, the same kind of superset as the labelled ones; it is not exercised by a probe (no checked-exception-free functional interface accepts `Class::forName`), and is recorded here.

**What Eris does now.**

- `ReflectionRedirects` has one table of 22 rows (owner, name, descriptor, kind) built from the list above. A virtual row becomes a static call with the receiver first; a static row keeps its descriptor. Direct calls, `invokedynamic` implementation handles and the two supersets are three small cases over that table.
- `SpigotReflection` gains the `Lookup` methods, `metafactory`, `altMetafactory`, both `getStaticFinal`, `fieldVarHandle`, `staticFieldVarHandle`, `fromMethodDescriptorString` and `definedBytes` (two overloads); all are `public static` as redirect targets, listed in `SpigotReflectionTest#thePublicSurfaceIsTheRedirectTargetsAndNothingElse`. `Lookup` mapping reads the `MethodType`'s parameters one by one through the new `ReflectionIndex.MemberView#methodByType`, so a name that no table knows costs no `parameterArray()` copy; `fromMethodDescriptorString` allocates only for a segment that starts with a game package. This widens the index surface by one method (`MemberView#methodByType(String, MethodType)`).
- `defineClass`: the call is replaced by a call of a private static synthetic bridge `eris$reflect$defineClass$N` added to the class; the bridge copies the range, passes it through `SpigotReflection#definedBytes` (the reflection rewrite only, through a shared `ReflectionRedirects` instance; a failure keeps the bytes and logs every time, as Paper does), and makes the original `defineClass` call on the new array at offset 0. The bridge takes the receiver typed as the original call did (this class for a `super.defineClass`), so the protected access and the verifier see exactly what they saw for the original call, and it is straight-line code, so no frame is recomputed. This replaces Paper's reflective `privateLookupIn`, which would need the proxy to reach into the plugin's module. The hierarchy test follows Paper: the superclass and the call owner must be class loaders (`SecureClassLoader` for the `CodeSource` shapes), resolved without initialising the class (Paper's provider initialises it), and a class that cannot be resolved counts as a loader (`assumeClassLoader = true`).
- Zero cost. The byte-scan prefilter is one pass over the class that checks, per byte, the few hint names that start with it (19 names now, including `bind` as a whole constant-pool entry), instead of one scan per name. A class with a lambda is not a candidate: `metafactory` and `MethodHandles$Lookup` appear in nearly every class that has a lambda, so they are not hints. A direct call of `LambdaMetafactory.metafactory` or `altMetafactory` is found by walking the constant pool to the `Methodref` and looking for `invokestatic` of its index in the bytes, without allocation. On the 3,087 classes of WorldEdit 7.3.9 the prefilter passes 54 classes before this change and 58 after (the extra classes mention one of the new names, not lambdas). A class that fails the prefilter is returned as the same array, pinned by a unit test with a lambda-only class and an allocation bound.
- `REMAPPER_VERSION` is unchanged: phase 2 is a class-load rewrite and the stage output is untouched. The WorldEdit real-jar comparison against Paper's remapped jar still reports 0 differences.

**Surface change for the architect.** `ReflectionIndex.MemberView` gained one public method, `methodByType(String, MethodType)`, so that `Lookup` calls do not copy the parameter array; C5 reviewed that surface, so this is recorded here and is not a sign-off.

**Differences from Paper recorded by C3.** The two labelled supersets of C2 (3-argument `forName`, `loadClass`, direct calls only) and the version strip; the caller loader of a `Class::forName` reference held by a JDK frame (above); `Lookup`-family and `definedBytes` failure messages may differ in text (the exception classes are the same); the `defineClass` hierarchy test does not initialise the classes it resolves; the `defineClass` hierarchy test and the bridge technique are Eris's own, with identical results in P60 to P66.

**Differential result.** `ReflectionDifferentialTest` now runs 54 probes. Paper build 133 and Eris print identical lines for every probe except P07 and P08 (the labelled supersets, `OK Level` on Eris).

### Still to verify

1. ~~Whether `invokedynamic` bootstrap handles are rewritten by Paper (C3).~~ Resolved by C3: Paper rewrites them (see the C3 record above).
2. Whether libraries resolved under ADR-026 (`.eris/plugin-libraries/`) pass through the plugin transformer today, and what Paper does for its own library loader.
3. Resident size and build time of `ReflectionIndex` for the full file (the budget in 2.4 is a proposal).
4. Whether every Eris distribution ships the CraftBukkit facade (section 4).
5. ProtocolLib's released 5.x behaviour (only `master` was read; no release jar is in `local/cache`).
6. Paper's rule for a `spigot` library (Amendment B, still open) and the rest of Amendment B's open list.

### Amendment D (2026-12-20): C5 architect rulings on the C1/C2 contract points

Reviewed at commit 46a6f46 against ARCHITECTURE 6.2 and 9.5, Amendment C and the implementation record above. Status of the ADR stays Accepted. Items 1 to 5 are accepted with conditions; item 6 is rejected as built.

1. **Parse of `reobf.tiny` on a cache hit: accepted, with the acceptance item reworded.** The 50 ms parse and 6.5 MB resident are measured and are the price of member mapping in every run (Paper pays the same on every start, Amendment C 2.3). A serialized index is rejected: it is a second on-disk format with its own staleness key (mappings sha plus index version), written next to a licence-sensitive file, to save 50 ms once per boot. A lazy build on the first proxy miss is rejected: it moves the cost onto a plugin thread, makes the first reflective call's latency data-dependent, and needs a lock on the miss path that 2.4 promised not to have. Owner acceptance item 3 now reads: "the cache is hit on the second start: no plugin is remapped again and no mappings are downloaded; the mapping file already on disk is parsed once for the run-time index". Conditions: (a) on a cache hit the stage reads only a mapping file that is already local and **never downloads**; if it is absent, member mapping is off for the run with one WARN, and the cached jars still load (a server that started offline once must start offline again); (b) with `reflection-remap = false` nothing is parsed on a hit (already the case); (c) a test pins (a) and (b). Revisit only if the measured boot cost on a loaded pack exceeds 100 ms.
2. **Duplicate keys, later entry wins: accepted.** It is Paper's observed behaviour (`HashMap#put`, read in `ObfHelper`) and parity is the contract of Amendment C. Condition: a unit test with two entries of the same key proves the rule, and `ReflectionIndexSizeTest` prints the number of duplicate keys in the real file, so a surprise is visible.
3. **Exact class entries only at run time: accepted.** Paper's runtime map has no `$` fallback, so a name outside the file falls to the 2.3 branches (b) and (c) and is returned unchanged. The static stage keeps its fallback because it renames constant-pool owners, a different problem. Condition: one test that an inner class absent from the file passes through unchanged, so nobody adds the fallback later "for symmetry".
4. **`processClass` honouring only the system property: rejected.** One switch must have one answer. With `reflection-remap = false` in `eris.toml`, `PluginTransformers` installs no transformer but `ErisUnsafeValues#processClass` would still redirect, so the same jar behaves differently depending on which path loads it. Required: a single resolved value (toml key OR-ed with the property, as 2.6 says) computed once where the binding reads `eris.toml`, and passed by constructor to both `PluginTransformers` and `ErisUnsafeValues`. No second reading of the property in `ErisUnsafeValues`. Test: toml false with no property leaves `processClass` output byte-equal to its input.
5. **`invokedynamic` method handles: goes into C3, decided by Paper's behaviour, not by preference.** C3 compiles a fixture with `Class::forName`, `Class::getMethod` and `ClassLoader::loadClass` and records the `javap -c -p -constants` of the bootstrap arguments, then runs the same fixture on Paper build 133 as one differential case. Rule: if Paper does not redirect them, Eris does not (parity; a superset here would need a caller-loader argument that a handle cannot carry, because the `ldc owner` trick of 2.3 has no place in a `MethodHandle` constant). If Paper does, C3 rewrites the handle to a proxy static with a bound owner through an explicit synthetic bridge method in the plugin class, and states the loader semantics here. A lambda with a body (`n -> Class.forName(n)`) compiles to an `invokestatic` inside a synthetic method and is already covered; the fixture must include it so the record is not misread. Until C3 lands the gap stays listed in the C2 record and in PROGRESS as unsupported.
6. **Public static `publish` and `clear` on `ReflectionIndexHolder`: rejected.** The plugin layer sees every `dev.brms.eris.plugin.*` class (ARCHITECTURE 9.5), so any plugin could call `clear()` and silently switch member remapping off for every other plugin, or `publish()` a forged index and change what their reflective lookups resolve to. Plugins are not sandboxed (a plugin can reach anything through `setAccessible`), so this is not a security boundary, but a public mutator on a shared, delegated class makes the damage one line of ordinary code. Required changes: (a) `publish` and `clear` become **package-private**; the only production caller, `SpigotRemapStage` (same package, same game-layer loader), keeps working; `current()` stays public. (b) Tests in other modules get a test-only seam: a `testFixtures` source set in `plugin-runtime` with `dev.brms.eris.plugin.remap.ReflectionIndexTesting` (public `publish` and `clear` delegating to the package-private methods), consumed with `testImplementation(testFixtures(project(":plugin-runtime")))` by the paper module; the `plugin-runtime` tests in the same package call the methods directly. testFixtures never reach the runtime jar. (c) An ArchUnit rule in `plugin-runtime`: no public or protected static method named `publish`, `clear`, `reset` or `set*` in `dev.brms.eris.plugin.remap`, test fixtures excepted; and `ReflectionIndex`, `MemberView` and `ReflectionIndexHolder` expose no setter. (d) Check the same for `SpigotReflection` in the paper module: any public static other than the redirect targets must go (the redirect targets are public because generated call sites need them; list them in one test so the surface cannot grow unnoticed).

**Changes the engineer must make (C1/C2 follow-up commit):**

1. Reword owner acceptance item 3 as in ruling 1 (this ADR is edited by the architect; the engineer updates the matching text in `docs/PROGRESS.md` if it quotes it). Make `SpigotRemapStage` never download on a cache hit; add the two tests of ruling 1.
2. Add the duplicate-key test and the duplicate count print (ruling 2) and the inner-class pass-through test (ruling 3).
3. Resolve `reflection-remap` once and pass it to `PluginTransformers` and `ErisUnsafeValues`; add the toml-false test (ruling 4).
4. Make `ReflectionIndexHolder.publish` and `clear` package-private, add the `testFixtures` seam, switch the five test classes listed by `grep ReflectionIndexHolder` to it, add the ArchUnit rule and the `SpigotReflection` public-surface test (ruling 6).
5. Leave `invokedynamic` to C3 and add the three fixture cases to the C3 scope (ruling 5). Nothing to code now.

**Still to verify:** that a cache hit with no local mapping file starts cleanly (test of ruling 1); ~~Paper's handling of method-handle constants (C3)~~ (resolved, C3 record); whether the real `reobf.tiny` contains duplicate keys at all.

## Amendment E (2026-12-20): the pinned mappings source is Paper's dev-bundle, not the Paperclip launcher

Status of the ADR stays Accepted. This amendment replaces the source named in owner decision 5 and in option B. It is a bootstrap-port change (`release.json` values and `PaperMappingsProvider`), approved by the architect. `ReleaseManifest` and `PinnedEntry` keep their shape.

### Context: the bug [verified 2026-12-20]

- Owner decision 5 pinned `paperMappings.archive` to `paper-1.21.1-133.jar` (49,394,394 bytes, sha256 `39bd8c00...`, `fill-data.papermc.io`). That file is the **Paperclip launcher**. Its `META-INF/MANIFEST.MF` is `Main-Class: io.papermc.paperclip.Main`; it has no `META-INF/mappings/reobf.tiny`. It carries `META-INF/versions/1.21.1/server-1.21.1.jar.patch` (19,143,460 bytes), `META-INF/patches.list`, `META-INF/download-context` (`e3bc5569...` hash, the Mojang `server.jar` URL, file name `mojang_1.21.1.jar`), `versions.list`, `libraries.list` and about 65 MB of embedded libraries.
- `reobf.tiny` (5,717,953 bytes, sha256 `2c6ab97f...`) exists only in the **patched** jar `versions/1.21.1/paper-1.21.1.jar` (sha256 `020b6831...`, 25,757,283 bytes), which Paperclip builds at first run by downloading the Mojang jar and applying the bundled patch. Amendment-less ADR-017 therefore only worked with `remap-spigot-paper-jar` pointing at a patched jar; the automatic download logged "it has no entry META-INF/mappings/reobf.tiny" and the stage stayed off. Found by the C4 differential.

### Options and what was verified

| # | Option | Result |
|---|---|---|
| a | Run Paperclip patch-only in a short-lived child process | **Works** (measured): `java -Dpaperclip.patchonly=true -jar paper.jar` in an empty directory with the Mojang jar pre-seeded as `cache/mojang_1.21.1.jar` took 2.1 s, wrote 142 MB (cache copy 51 MB, patched jar 25 MB, libraries about 65 MB) and produced `versions/1.21.1/paper-1.21.1.jar` with sha256 `020b6831...`, equal to the third hash column of `patches.list`. The property is read in `Paperclip.setupClasspath` (`Boolean.getBoolean("paperclip.patchonly")`, then `System.exit(0)` right after `extractAndApplyPatches`; `javap -c` of build 133). `DownloadContext#download` skips the download when `cache/<fileName>` exists and matches the context's sha256. Costs: a 49 MB download, a second child-process use (widens ADR-002), 142 MB of scratch space, and a dependence on Paperclip's behaviour. |
| b | Apply the patch in-process | Rejected. Needs a bsdiff reader (Paperclip embeds `io.sigpipe:jbsdiff`, BSD-2-Clause, plus commons-compress, Apache-2.0) and a re-implementation of `patches.list`/`versions.list`/bundler-jar handling. New dependency in `bootstrap` and new code for the same result as (a) at a higher cost. |
| c | A source that holds `reobf.tiny` directly | **Exists.** `io.papermc.paper:dev-bundle:1.21.1-R0.1-SNAPSHOT` on PaperMC's Maven, timestamped build `1.21.1-R0.1-20250328.161643-128` (the same minute as Paper build 133, 16:16:41Z on the Fill API). The zip holds `data/mojang+yarn-spigot-reobf.tiny` whose sha256 is **`2c6ab97f550526f9e7c363ec5352500afa558525beda078a5a3f9673cbec9cfd`, identical to the pinned entry hash** (header `tiny 2 0 mojang+yarn spigot`, 5,717,953 bytes, the same size as the Paper jar's entry). |

Other URLs checked: `io/papermc/paper/paper-server/...` answers 404 on `repo.papermc.io` (no patched server jar is published there); `paper-mojangapi` only lists 1.20.6; the Fill build record has a single download, `server:default`, the launcher.

Facts for (c), all [verified]:

- URL: `https://repo.papermc.io/repository/maven-public/io/papermc/paper/dev-bundle/1.21.1-R0.1-SNAPSHOT/dev-bundle-1.21.1-R0.1-20250328.161643-128.zip`; answers 200 with no redirect; `Content-Length` 24,950,402.
- sha256 of the zip (computed here) `d14c2c1773b15351f39fc78d8c0b4fa2131f04fc82bea90ea57f82fefac0a32e`; its sha512 starts `0acb2dbe...` and equals the value Maven serves in the `.zip.sha512` sidecar.
- Contents: `config.json`, `data/mojang+yarn-spigot-reobf.tiny`, `data/paperclip-mojang+yarn.jar` (19.5 MB), `data/transform.at`, and Paper's source patches (2,872 entries). We extract exactly one entry and keep nothing else.

### Decision

**(c) is the automatic source.** It is half the download, needs no child process, executes no Paper code and does not touch the Mojang jar, so ADR-002's single child-process exception stays as it is for the automatic path. The entry hash is unchanged, so the result is provably the same file Paper's patched jar carries. (a) is kept only for the local-jar option (below), where the operator names a launcher. (b) is rejected.

Risk accepted: the timestamped snapshot is not content-addressed like `fill-data`. If PaperMC prunes old snapshots the download answers 404 and the stage degrades exactly as today (one ERROR line, plugins stay unremapped, `remap-spigot-paper-jar` still works). It is 9 months old at the time of writing and its sha256 is pinned, so a replaced file is refused. Mitigation is an explicit bump or the local jar; no second pinned source, to avoid a premature fallback chain.

### Exact spec

**`ReleaseManifest` / `PinnedEntry`: no change in shape.** Only `versions/mc-1.21.1/release.json` values change:

```json
"paperMappings": {
  "archive": {
    "url": "https://repo.papermc.io/repository/maven-public/io/papermc/paper/dev-bundle/1.21.1-R0.1-SNAPSHOT/dev-bundle-1.21.1-R0.1-20250328.161643-128.zip",
    "size": 24950402,
    "sha256": "d14c2c1773b15351f39fc78d8c0b4fa2131f04fc82bea90ea57f82fefac0a32e",
    "path": ".eris/mappings/paper-dev-bundle-1.21.1-128.zip"
  },
  "entry": "data/mojang+yarn-spigot-reobf.tiny",
  "entrySha256": "2c6ab97f550526f9e7c363ec5352500afa558525beda078a5a3f9673cbec9cfd"
}
```

`paperMappings` stays outside `components()` and `fingerprint()`; `prepare` output and the fingerprint do not change. The 49 MB launcher pin (`39bd8c00...`) is dropped from the manifest. The `PinnedEntry` Javadoc and any test fixture that calls the archive "the Paper jar" say "archive" instead.

**Provider steps (`PaperMappingsProvider#obtain`).** Unchanged: step 1 and the memoisation. New order:

1. `.eris/mappings/reobf.tiny` exists and its sha256 equals `entryChecksum`: return it (no log, no network).
2. `[plugins] remap-spigot-paper-jar`, when set, resolved against the server root. `fromLocalJar` classifies the file by its entries, then extracts, always gated by the sha256 of the result:
   - has `META-INF/mappings/reobf.tiny`: a patched Paper server jar; extract that entry;
   - else has `data/mojang+yarn-spigot-reobf.tiny`: a dev-bundle zip; extract that entry;
   - else has `META-INF/patches.list` and its manifest `Main-Class` is `io.papermc.paperclip.Main`: a Paperclip launcher. Run **patch-only** (below), then extract `META-INF/mappings/reobf.tiny` from the produced `versions/<v>/paper-<v>.jar`, using the third column of `patches.list`'s output path;
   - else: one line "has none of the known Paper layouts (patched server jar, dev-bundle, Paperclip launcher)" and fall through to step 3.
   Any failure, including a wrong hash, falls through to step 3 with the existing line.
3. The pinned download of `archive` (https only, size and sha256 through the existing `ArtifactDownloader` and `Preparer.verify`, temp file then atomic move), then extract `entry` through `extract`, check `entryChecksum`, move to `.eris/mappings/reobf.tiny`. The archive is deleted in `finally`, success or not.

**Patch-only run (local launcher only; this widens ADR-002's child-process exception by one use, same pattern as `ProcessInstallerRunner`):**

- Work directory `.eris/mappings/work-<random>/` (inside the server tree, deleted in `finally`, recursive, not following links, never outside that directory). Its absolute path must not contain `!` (Paperclip exits otherwise): check first and report.
- Seed `cache/<fileName>` with a copy of the already verified Mojang jar at `serverJar.relativePath()` (the pinned sha1 `59353fb4...` file; it is the same bytes as Paperclip's `cache/mojang_1.21.1.jar`, sha256 `e3bc5569...`). `<fileName>` is the third tab-separated column of the launcher's `META-INF/download-context`. Seeding is an optimisation: Paperclip verifies the hash itself and, if the file is missing or wrong, downloads the Mojang jar from the URL in its own context (hash-checked by Paperclip). The log line says which one will happen. When `serverJar` is absent, do not seed.
- Command: `<java.home>/bin/java -Dpaperclip.patchonly=true -jar <launcher>` with the work directory as cwd, stdout and stderr redirected to `work/paperclip.log`, timeout 180 s (kill on expiry), non-zero exit is a failure, tail of the log in the error line. Exit 0 is Paperclip's own `System.exit(0)`, which is why it must be a child.
- Trust: the launcher is a jar the operator named in `eris.toml` and would otherwise run as their server; same trust as the installer, and a local launcher is run without any hash check of its own. The result is still accepted only by the entry hash.
- Measured on this machine: 2.1 s, 142 MB peak; budget **under 30 s and 200 MB** on the first run, to be measured by the implementation.

**Verification summary.**

| What | How | Pinned |
|---|---|---|
| Automatic download (dev-bundle) | size and sha256 before extraction | `d14c2c17...` |
| Extracted `reobf.tiny` (every route) | sha256 of the temp file before the move; also on every later start | `2c6ab97f...` |
| Local patched jar, dev-bundle, or launcher | entry hash only (any build carrying that exact file is accepted) | none |
| Mojang jar seeded into Paperclip | pinned sha1 in the manifest at `prepare`; Paperclip checks its own sha256 | not added |
| Patched server jar `020b6831...` | not verified by Eris (it is an intermediate; the entry hash is the gate); recorded here as the expected output of a launcher run | not pinned |
| The old launcher hash `39bd8c00...` | no longer in the manifest | dropped |

**Disk and time.**

- Automatic: download 24.9 MB, then 5.7 MB kept; peak about 31 MB under `.eris/mappings/`, final 5.7 MB (before: 49.4 MB download). Time is the download plus under a second for the extract.
- Local launcher: peak about 142 MB, final 5.7 MB, about 2 s of CPU.

**Cleanup (every route, in `finally`).** Delete the downloaded archive, its `.eris-tmp`, the `reobf.tiny.eris-tmp` and, for a launcher, the whole `work-*` directory. After a successful run `.eris/mappings/` holds only `reobf.tiny`. A run killed by SIGKILL leaves a stale `work-*` directory or archive: the next start deletes any `work-*` directory and any `paper-dev-bundle-*.zip`/`.eris-tmp` it finds there before it begins (bounded: only direct children of `.eris/mappings/` with those prefixes).

**WARN text.** Same structure, new source. The download line becomes: `[Eris] WARN: Spigot-mapped plugins need the Paper mappings, which Eris reads from PaperMC (https://repo.papermc.io/.../dev-bundle-1.21.1-R0.1-20250328.161643-128.zip, sha256 d14c2c17...). reobf.tiny contains Mojang mappings that Mojang's licence does not allow to redistribute "complete and unmodified". The file stays on this machine in .eris/mappings/: do not copy it into a distribution or an image. To turn the remapper off, set [plugins] remap-spigot = false in eris.toml.` The local-jar line keeps "the local Paper jar <path>". The missing-entry message for a configured jar becomes the "none of the known Paper layouts" line above. `docs/THIRD-PARTY.md` is updated to the same facts in this commit.

**Tests (`PaperMappingsProviderTest`, `ReleaseJsonTest`, `BootstrapTest`; no network, fake downloader as today).**

1. Download route: a fake dev-bundle zip with `data/mojang+yarn-spigot-reobf.tiny` yields `.eris/mappings/reobf.tiny`, the archive is gone, the WARN names the dev-bundle URL and sha256.
2. Wrong archive hash: refused, no extraction. Right archive, entry with another hash: refused, `.eris/mappings/` empty afterwards.
3. Archive without the entry (the original bug: a launcher-shaped zip): one error line, nothing left on disk.
4. Local patched jar (`META-INF/mappings/reobf.tiny`) and local dev-bundle zip both accepted; a local jar with a wrong hash or none of the layouts falls back to the download with the existing lines.
5. Local launcher: a tiny fake launcher jar whose `Main-Class` is a test class that, under `-Dpaperclip.patchonly=true`, writes `versions/x/paper-x.jar` containing the entry; assert the work directory is deleted, the cache seed was copied, a non-zero exit and a timeout are reported and also clean up. Skipped when no `java` is available.
6. Stale `work-*` and archive leftovers are removed at the next start; unrelated files in `.eris/mappings/` are left alone.
7. Cache hit (step 1): no network, no log. No call to `reobfTiny()`: no file, no download (unchanged test).
8. `ReleaseJsonTest`: the new `release.json` parses; `fingerprint()` and `components()` are unchanged by the `paperMappings` values.
9. System test on a real server (`stability-perf-engineer`, with the C4 differential): empty `.eris/mappings/`, remap enabled, one Spigot-mapped granted plugin, no local jar: `reobf.tiny` appears with sha256 `2c6ab97f...` and nothing else remains.

### Instructions for `server-loader-engineer`

1. Edit `versions/mc-1.21.1/release.json` `paperMappings` exactly as above. Do not touch `ReleaseManifest`, `PinnedEntry`, `ReleaseManifestJson` shape; adjust only test fixtures and Javadoc wording.
2. In `bootstrap/.../PaperMappingsProvider.java`: add the layout classifier and the three local routes, the patch-only runner (reuse the process pattern of `ProcessInstallerRunner`, keep it package-private behind a small interface so tests can fake it), the work-directory and leftover cleanup, and the new WARN and error lines. Give the provider the `serverJar` path (from the manifest) through its constructor; `Bootstrap#mappingsProvider` passes it.
3. Do not add a dependency; do not read Paperclip classes; do not use reflection. The only Paperclip contract used is the documented system property, the `META-INF/patches.list` and `download-context` entry names, and the `cache/` directory.
4. Update `docs/THIRD-PARTY.md` (done in this commit, re-check after the change), `docs/PROGRESS.md` and the README note if they name the launcher jar.
5. Tests 1 to 8 in the same change; the system test (9) is `stability-perf-engineer`'s. Submit to `eris-reviewer` before commit.

### Still to verify

1. PaperMC's snapshot retention policy for `dev-bundle` on `repo.papermc.io` (not documented where we looked); until known, treat the pin as best-effort and keep the local jar option documented.
2. That the first measured launcher run on a clean machine without the seeded Mojang jar behaves as described (Paperclip downloads and hash-checks it itself); only the seeded path was run here.
3. For the next Minecraft line, whether the dev-bundle still carries `data/mojang+yarn-spigot-reobf.tiny` (26.1 targets Mojang-mapped plugins and may drop it; ROADMAP 5.2).

### Amendment E, revision 1 (2026-12-20): automatic fallback to the pinned Paperclip launcher

Coordinator ruling, accepted by the architect: the owner's decision is that the server downloads Paper's jar, so a pruned dev-bundle snapshot must not silently disable the feature. This revision replaces the sentences "Risk accepted ... no second pinned source" and the mitigation in "Decision", and amends the provider steps and instructions above.

**1. Manifest shape (bootstrap-port change, approved).** `PinnedEntry` gains a fourth component, `Optional<PinnedComponent> launcher`: the Paperclip launcher used when the primary archive cannot be obtained. The existing three-argument constructor delegates to `Optional.empty()` (same pattern as `spark` and `paperMappings`). Reason: the fallback yields the same entry with the same hash, only the container differs, and the in-launcher entry name is a fixed Paper layout (`META-INF/mappings/reobf.tiny` in the patched jar), so a second `PinnedEntry` would duplicate `entryChecksum` for nothing. `ReleaseManifestJson` reads an optional `"launcher"` object with the same fields as `archive`. Like `paperMappings`, it stays out of `components()` and `fingerprint()` and `prepare` never downloads it. `release.json` adds:

```json
"launcher": {
  "url": "https://fill-data.papermc.io/v1/objects/39bd8c00b9e18de91dcabd3cc3dcfa5328685a53b7187a2f63280c22e2d287b9/paper-1.21.1-133.jar",
  "size": 49394394,
  "sha256": "39bd8c00b9e18de91dcabd3cc3dcfa5328685a53b7187a2f63280c22e2d287b9",
  "path": ".eris/mappings/paper-1.21.1-133.jar"
}
```

inside `paperMappings` (next to `archive`, `entry`, `entrySha256`). The `fill-data` object is content-addressed, so it is the durable source; the dev-bundle is primary only because it is smaller and needs no child process.

**Provider step 3 becomes:** try the dev-bundle download and extraction. On any failure of that step (HTTP error including 404, network error, size or sha256 mismatch, missing entry, entry hash mismatch), log the INFO line below and, when `launcher` is present, download it (https only, size and sha256 through `Preparer.verify`), then run the patch-only route exactly as for a local launcher (work directory, Mojang jar seeded from `serverJar.relativePath()`, child process, extract `META-INF/mappings/reobf.tiny` from the produced jar, verify `entryChecksum`). Cleanup in `finally` deletes the dev-bundle remnants, the launcher jar and the work directory. If the launcher is absent or also fails: one ERROR line, return `Optional.empty()`, never throw; the stage stays off for this run and the result is remembered as today. Fallback is not attempted when step 2 (a local jar) succeeded.

**2. Log lines (exact).**
- INFO on fallback: `[Eris] INFO: the Paper mappings could not be obtained from <devBundleUrl> (<reason>); falling back to the Paper 1.21.1 build 133 launcher (about 49 MB, run once in a child process).`
- WARN naming the source actually used. Dev-bundle (unchanged from above): `... which Eris reads from PaperMC (<devBundleUrl>, sha256 d14c2c17...). ...`. Launcher: `[Eris] WARN: Spigot-mapped plugins need the Paper mappings, which Eris reads from PaperMC (the Paperclip launcher <launcherUrl>, sha256 39bd8c00..., patched locally by running it once). reobf.tiny contains Mojang mappings that Mojang's licence does not allow to redistribute "complete and unmodified". The file stays on this machine in .eris/mappings/: do not copy it into a distribution or an image. To turn the remapper off, set [plugins] remap-spigot = false in eris.toml.` Each WARN is printed only after the corresponding download has been verified, so exactly one WARN is printed per run: a fallback run prints the INFO line, then the launcher WARN.
- ERROR when both fail: `[Eris] ERROR: the Spigot plugin mappings are unavailable: <dev-bundle reason>; fallback: <launcher reason>. Set [plugins] remap-spigot-paper-jar to a local Paper jar, or [plugins] remap-spigot = false.`

**3. Added tests.**
- Dev-bundle download answers 404 (fake downloader throws): the INFO line appears, the launcher is downloaded and verified, the fake patch-only runner runs, `reobf.tiny` has the pinned hash, the WARN names the launcher, and nothing remains in `.eris/mappings/`.
- Dev-bundle hash mismatch and dev-bundle without the entry also fall back.
- Both fail (404 then a launcher hash mismatch, and 404 then a non-zero patch-only exit): exactly one ERROR line, `reobfTiny()` returns empty, no exception, no leftovers, and the result is memoised (no second attempt).
- Dev-bundle succeeds: the launcher is never requested.
- `launcher` absent in the manifest and dev-bundle failing: one ERROR, no exception. `ReleaseJsonTest` parses with and without `launcher`; `fingerprint()` and `components()` are unchanged by it.

**4. Cost, fallback path only.** About 49.4 MB download (after the failed dev-bundle attempt) plus about 142 MB peak under `.eris/mappings/` and about 2 s of child-process time (measured); 5.7 MB remain. The normal path stays at about 25 MB download and 31 MB peak.

**Engineer instructions, delta.** `server-loader-engineer`: add the `launcher` component to `PinnedEntry` and `ReleaseManifestJson` (optional field, absent allowed), add the `launcher` object to `release.json`, implement the fallback in `fromDownload` exactly as above, reusing the local-launcher patch-only route, and add the tests of item 3. Tests and the system test also cover the fallback: `stability-perf-engineer` runs the system test once with the dev-bundle URL blocked to prove the fallback end to end. Item 1 of the instructions above ("Do not touch `PinnedEntry`") is superseded by this revision.

The "Still to verify" item 1 above (snapshot retention) is now a performance concern only, not a functional one; item 2 (a launcher run without a seeded Mojang jar) becomes relevant to the fallback path and must be measured by the engineer.

## Amendment F (2026-12-20): C3 architect sign-off on the contract surface

Reviewed at commit 7440d26 against ARCHITECTURE 6.2 and 9.5, Amendments C and D and the C3 record. Status of the ADR stays Accepted. Items 1, 2 and 4 are accepted with conditions; item 3 is accepted with one required change.

1. **`MemberView#methodByType(String, MethodType)`: approved as is.** `java.lang.invoke.MethodType` is a JDK type, so the "JDK types and strings only" rule of Amendment C 2.1 holds, and `ReflectionIndex` stays Minecraft-free and ASM-free. The method is read-only, takes no state from the caller and returns a `String`, so exposing it to plugins (9.5) adds no mutator and falls outside Amendment D ruling 6. The reason for it is real: it removes a `parameterArray()` copy per `Lookup` call. Condition: the ArchUnit rule of Amendment D 6(c) stays green, and `MemberView` keeps no setter.
2. **Public `SpigotReflection.definedBytes` (two overloads) and the rest of the grown surface: accepted.** The methods must be public because rewritten plugin classes call them from another loader, and the class is visible to plugins by design (Amendment C 2.1). `definedBytes` only copies bytes and runs the reflection rewrite, which is the same transformation Paper applies to every plugin class. It touches no shared state, defines no class and does not leave the plugin's own authority, so a plugin calling it directly gets the same bytes the server would give it. A failure keeps the bytes (as Paper does). That is not a security boundary and not a mutator, so Amendment D ruling 6 does not apply. Conditions: (a) `SpigotReflectionTest#thePublicSurfaceIsTheRedirectTargetsAndNothingElse` stays the gate and lists `definedBytes` explicitly; (b) no public static method of `SpigotReflection` publishes, replaces or clears the shared `ReflectionRedirects` instance or the index; (c) the Javadoc of `definedBytes` states "redirect target, not API; no compatibility promise".
3. **Synthetic members `eris$reflect$forName` and `eris$reflect$defineClass$N`: naming and policy approved, one change required.**
   - Naming: the `eris$reflect$` prefix is reserved to Eris. `$` is legal in JVM names and javac-style synthetic names use it, so a collision with hand-written plugin code is not a practical case. `N` is a per-class counter.
   - Flags: `private static synthetic`. They are visible to reflection: `getDeclaredMethods` returns them and `Method#isSynthetic()` is true. Accepted. Hiding them would need a transformer on `Class#getDeclaredMethods`, which is exactly the kind of run-time interception Amendment C rejected, and Paper adds no members, so the difference is a documented one (item 4). Plugins that enumerate private methods (serialization frameworks, test runners, command or listener scanners) already see javac's `lambda$` and `access$` synthetics and skip them by `isSynthetic` or by annotation. Effects on `getDeclaredMethods().length` and on enums or records are accepted. The prefix and the visibility are documented in `docs/PLUGIN-COMPAT.md` (or the compatibility table in `README.md` if that file does not exist).
   - Required change (name clash and double processing): the rewriter must never emit a second member of the same name and descriptor. Before adding `eris$reflect$forName` it checks the class's own methods, and for `eris$reflect$defineClass$N` it picks the first `N` not already present in the class (a counter that starts above any existing `eris$reflect$defineClass$` suffix). This covers a class that was already rewritten and is rewritten again, for example bytes that reach `definedBytes` after a prior pass, or a jar rewritten by another tool. A class that already declares such a member with a different shape is rewritten with a fresh name and logged once at DEBUG; it is never rejected, because a `ClassFormatError` on a plugin class is worse than a skipped rename. Test: a class fixture that already has `eris$reflect$forName` and `eris$reflect$defineClass$0`, rewritten twice, loads and gives the same behaviour as once.
4. **Differences from Paper: accepted, not parity.**
   - `Class::forName` reference: Eris resolves through the holder's defining loader; Paper uses the loader of the first non-hidden frame above the holder. They agree when the plugin calls the interface itself and differ only where Eris succeeds and Paper throws `ClassNotFoundException`. This is a superset in the same direction as the two labelled ones of C2 and is lower risk than the alternative: a `StackWalker` per call costs time on a path that mods may also hit, and the result depends on who calls `apply`, which no plugin author can rely on. Paper's behaviour here is an accident of the frame walk, not a contract. Required: the superset is added to the labelled list and shown in the README compatibility table, and a unit test (not a differential probe) pins the Eris result.
   - `defineClass` hierarchy resolution without initialisation: accepted, and preferred. Resolving a class only to ask whether it is a loader must not run its static initialiser. That is a side effect on mod stability, and our priority order puts it above parity. Paper's initialisation is a defect of the provider, not intended behaviour. Condition: a test with a class whose static initialiser throws or sets a flag proves that it is not run, and the exception classes for failure stay the same as Paper's (P60 to P66 unchanged).
   - The remaining recorded differences (failure message text only, Eris's own bridge technique with identical results) are accepted unchanged.

**Changes the engineer must make (C3 follow-up commit):**

1. Name-clash and double-processing handling for both synthetic members, with the idempotence test (item 3).
2. `definedBytes` Javadoc, the surface-test listing and the no-mutator check on `SpigotReflection` (item 2).
3. Add the `Class::forName` loader superset to the labelled list, the README compatibility table and a pinning unit test; add the no-initialisation test (item 4).
4. Document the synthetic members' visibility to reflection (item 3).

**Still to verify:** whether any real plugin in `local/cache` reacts to the extra synthetic methods (run the real-jar corpus and compare plugin enable results with and without the rewriter).

### Implementation record of the C3 follow-up (Amendment F conditions)

- The rewriter is idempotent: methods named `eris$reflect$...` are not rewritten, the class's existing `name + descriptor` set is read first, an existing `eris$reflect$forName(String)` is reused, and `eris$reflect$defineClass$N` takes the first `N` no method of the class uses. Tests run both a plain and a `--release 8` class through `transform` twice (the second pass returns the same array), and rewrite a class that already declares both members (it loads; its own `eris$reflect$forName` body is reused).
- The `forName` handle is not redirected when the holder is an interface of class version below 52.
- The `Class::forName` holder-loader superset is a labelled superset (README, test `aForNameReferenceHandedToCodeOutsideThePluginUsesTheHoldersLoader`). The hierarchy check does not initialise the superclass (test with `InitBase`, a static initialiser with a visible side effect).
- `SpigotReflection#definedBytes` is documented as "redirect target, not API"; the surface test lists it and asserts that no public method is named publish, clear, reset, set, replace or install. `SpigotReflection` has no static state and no public method touching the shared `ReflectionRedirects` instance (a private static field) or the index holder.
- The synthetic members' visibility to reflection is documented in the README.

## Amendment G (2026-12-21): the grant rule and automatic grants (ADR-036)

Owner decision 2's rule "the stage runs for a plugin that is detected as Spigot-mapped and has an NMS grant" is unchanged, but "has an NMS grant" now includes a grant decided by the ADR-036 database or scan. A plugin the database marks `nms off` is never remapped. The stage takes the jar's sha256 from the per-jar hash computed once per start (ADR-036 item 4) instead of hashing the jar itself. With `[plugins] nms-auto = false` the behaviour is exactly as written above.
