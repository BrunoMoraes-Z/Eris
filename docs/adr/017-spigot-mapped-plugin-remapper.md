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

**Cache.** `.eris/remapped/<plugin>-<jarSha256>-<mappingsSha256>-<remapperVersion>.jar`. The key includes the remapper's own version so a fix invalidates old entries (Paper's cache uses the jar and the mappings hash). Written to a temp file and renamed; a corrupt or unreadable entry is regenerated; on a failure the plugin is skipped with one clear line, never half-loaded. The original jar is never modified.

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

- Reason: ADR-024 fixed that ASM 9.7.1 lives in the plugin layer; `plugin-runtime` is game layer (9.5), where the only ASM is NeoForge's, which Eris must not use. `dev.brms.eris.plugin.*` is the parent-delegated prefix, so the plugin layer sees the ASM-free types.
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
