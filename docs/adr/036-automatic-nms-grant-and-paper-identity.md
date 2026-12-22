# ADR-036: Automatic NMS grant and Paper identity, with a curated compatibility list

- Status: **Accepted** (design by `eris-architect`, owner-approved 2026-12-21). Supersedes ADR-013 decision 4 ("off by default, the server owner confirms"). Amends ADR-013 (decision 5), ADR-017 (owner decision 2, grant rule) and ADR-035 (item 2). Item 8 carries an owner question with a default; the default applies until the owner answers. **Amendment A (2026-12-21) supersedes the "sha256 only, no ranges" matching rule of item 3** (see the end of this document).
- Date: 2026-12-21
- Relates to: ADR-007, ADR-011 (tier C black boxes), ADR-012 (facade, M3 and M5), ADR-017 (remapper cache), ADR-018, ADR-032 (`eris.toml`), ARCHITECTURE 6.2
- Evidence tags: **[verified]** read in this repository or backed by a named test; **[unverified]** no evidence yet, the safe verdict applies.

## Context

Today a plugin gets the NMS grant (ADR-013) only if the admin writes its name in `[plugins] nms-plugins`, and gets the Paper identity (ADR-035 item 2) only through `[plugins] paper-identity`. The owner's goal is that a non-expert drops plugins into `plugins/` and they work with nothing to configure. A non-expert cannot know whether a jar touches NMS or probes for Paper.

Facts that shape the design (all read in the repository):

1. **A grant is not local to the plugin.** With at least one grant the CraftBukkit facade is loaded for the whole server: entities become facade `CraftEntity` classes and lose the `Animals`/`Monster`/`Creature`/`Mob` interfaces (GriefPrevention's livestock rule and ChestShop match Paper only "when no plugin holds an NMS grant", README and `docs/PLUGIN-ROADMAP.md` N1/N2 follow-up), and Guava, fastutil, Brigadier and JOML are shared layer-wide from the game layer (ADR-013 implementation notes, deviation (a)). Eris logs one WARN when the grant list is read. An automatic grant can therefore regress other plugins silently. This is the main risk of this ADR (item 7).
2. **A grant triggers the remapper.** With `remap-spigot = true` a granted, Spigot-mapped plugin starts the 50 MB Paper mappings download and a per-jar remap (ADR-017 owner decision 2). An over-eager grant costs bytes, time and a licence-sensitive file.
3. **Identity flips code paths.** A plugin that sees Paper takes Paper-only paths (PaperLib: `teleportAsync`, `getChunkAtAsync`, internals). FAWE 2.16.3 then reaches Paper internals Eris lacks, and `FaweBukkit`'s constructor calls `Bukkit.getServer().shutdown()` when its setup throws (roadmap, FAWE block). A wrong identity verdict can stop the server.
4. **A bytecode scan has false positives that matter.** EssentialsX 2.21.0 does a literal `Class.forName("org.bukkit.craftbukkit.CraftServer")`, a name Eris serves as a gate stub (ADR-012 M3), and is verified to work with no grant (`EssentialsDifferentialTest`). WorldEdit 7.3.9 and FAWE 2.16.3 ship live-version adapters (`org.bukkit.craftbukkit.v1_21_R1.*`, `net.minecraft.*`) that fail without N2; a grant for them only starts the remapper download, and WorldEdit's verified path is the generic Bukkit one (`WorldEditDifferentialTest`, 0 differences).

## Options

- **(a) Keep it manual** (today). Safe, but not usable by the owner's target audience.
- **(b) Curated list only.** Exact, but a plugin Eris has never tested gets nothing, so a plugin that needs the grant fails with the ADR-013 hint.
- **(c) Bytecode scan only.** Covers unknown plugins, but guesses; fact 4 shows the guess is wrong for plugins that matter most, and it cannot know Paper identity at all.
- **(d) Hybrid (chosen).** Explicit lists first, then the curated database (evidence-backed), then a conservative scan that can only produce a grant, never an identity.

## Decision

### 1. Keys (`[plugins]`, ADR-032 table)

| Key | Type | Default | Meaning |
|---|---|---|---|
| `nms-auto` | bool | `true` | Enable steps 3 and 4 below for the NMS grant. `false` restores ADR-013 exactly (only `nms-plugins`). |
| `nms-plugins` | array | `[]` | Force-on: always granted (unchanged meaning). |
| `nms-deny` | array | `[]` | Never granted; wins over everything, including `nms-plugins`. |
| `paper-identity-auto` | bool | `true` | Enable step 3 for the Paper identity (database only, never the scan). |
| `paper-identity` | array | `[]` | Force-on (unchanged meaning). |
| `paper-identity-deny` | array | `[]` | Never told it is Paper; wins over everything. |

Names are matched case-insensitively against the descriptor name, as `nms-plugins` is today. With both `*-auto` keys `false` and empty lists Eris behaves as before this ADR.

### 2. Precedence, per plugin; the NMS and identity decisions are independent

1. **Deny list** (`nms-deny` / `paper-identity-deny`): no grant.
2. **Force-on list**: grant.
3. **If the matching `*-auto` is true, the curated database** (item 3): the entry's verdict, matched by jar sha256 (verified) or, per Amendment A, by plugin name, main class and version bound (assumed).
4. **NMS only, if `nms-auto`: the conservative bytecode scan** (item 4).
5. Otherwise: no grant.

Why curated entries come before the scan, and not only as a shortcut: the scan sees what a plugin *mentions*, the database records what a plugin *needs* and what Eris was *verified* to run. WorldEdit, FAWE and EssentialsX mention NMS or served names and must not be granted (fact 4). A verdict recorded with evidence is stronger than a guess, so a database `off` is final for that jar and the scan cannot override it.

### 3. The curated database

- **Location and format.** A resource in the Paper binding jar, `versions/mc-1.21.1/paper/src/main/resources/eris-plugin-compat/mc-1.21.1.toml` (the gate stubs ship the same way, ADR-012 M3), read once on the first plugin jar, strictly parsed. A malformed file disables the database with one ERROR and keeps the scan and the lists; it never stops the server. No `ReleaseManifest` or bootstrap-port change. The file is per Minecraft version because the evidence is (a shared module only when two versions need it).
- **Matching rule: sha256 only. SUPERSEDED by Amendment A.** Each entry covers exactly one jar. There are **no name-plus-version-range rules** in this ADR: every piece of evidence below was gathered on one jar, a range would extend it to jars nobody ran, and a point release can change what a plugin probes. A new jar version is a new entry, added after its differential passes (3a). A range rule needs its own amendment and evidence on at least two jars of the range.
- **Entry fields.** `sha256`, `name`, `version`, `nms` (`on` | `off` | `facade` | `unverified`), `identity` (`on` | `off`), `facade-sensitive` (bool, item 7), `evidence` (test class and what it proves), `needs` (one line: why), `verified` (date). The loader reads only the verdicts and `facade-sensitive`; the rest is for people and for the guard test. `off` means a verified "does not need it" (final); `unverified` means the safe verdict (off) and is logged as such.
- **3a. Adding an entry.** An entry is added only in the same change that adds or updates a differential (or, for a plugin with no Paper counterpart run, an enable-and-join test) that passes on the exact jar, with the verdict configured through the force and deny lists. No passing test, no entry: the plugin stays outside the database with the safe verdict.
- **3b. Guard test** (`CompatDatabaseTest`, `paper-plugin-engineer`). Every entry's `sha256` equals a hash in `test-plugins/service-plugins.properties`; `name` and `version` equal that pin's file name; no duplicate sha256; every `evidence` names an existing test class; verdict values are in the allowed sets; `identity = on` requires `nms` other than `unverified`. An entry for a jar the repository does not pin fails the test, so a non-pinned jar cannot enter the database.
- **Unlisted jar.** A jar whose sha256 is not in the database is "not in the database" (step 4 applies for NMS, nothing for identity). If the same plugin name is listed for another build, one INFO line says "known plugin, unknown build".

### 4. The scan (`versions/mc-1.21.1/paper`, ASM; `plugin-runtime` stays free of ASM)

- Runs only for a plugin not decided by steps 1 to 3, and only when `nms-auto` is true.
- **Strong signals only**:
  - (S1) a constant-pool class owner or descriptor type in the **live** CraftBukkit package `org.bukkit.craftbukkit.v1_21_R1.` (or the unversioned `org.bukkit.craftbukkit.` the facade serves), or a `net.minecraft.*` / `com.mojang.authlib.*` type in Mojang-named form;
  - (S2) a literal `ldc` String used as the argument of `Class.forName` or `ClassLoader#loadClass` that names a class Eris serves from the facade or the game layer.
- **Ignored**: adapters for other versions (`v1_20_R3`, `v1_19_R1`, and any package segment that is not the live one); strings that are not call arguments (messages, resource names); and the **exempt names**, which are never signals: `org.bukkit.craftbukkit.CraftServer` (the gate stub, ADR-012 M3), `io.papermc.paper.configuration.Configuration` and `com.destroystokyo.paper.PaperConfig` (identity markers). A plugin whose only hit is an exempt name is decided by the database or gets nothing.
- **Result tiers.** Any S1 hit, or an S2 hit on a `net.minecraft`/`com.mojang` name: **full grant**. Only S2 hits on `org.bukkit.craftbukkit.*` names and no `net.minecraft` signal: **facade-only tier** (item 5). The scan never returns an identity verdict.
- **Cost and cache.** The scanner reads each class's constant pool first and parses code only for a class that mentions `Class.forName` or `loadClass`. Budget: **under 150 ms per MB of jar cold**, to be measured and recorded here by `stability-perf-engineer` (WorldEdit 6 MB, FAWE 15 MB). The verdict is cached in `.eris/compat/<sha256>-<scannerVersion>.properties` (verdict and first signals), written to a temp file and renamed; a corrupt entry is regenerated; `scannerVersion` is bumped with any rule change. A warm start reads one small file per jar, the same pattern as the remapper cache (ADR-017: `.eris/remapped/<plugin>-<jarSha256>-...`).
- **One hash per jar per start.** When either `*-auto` key is true the loader computes one sha256 per plugin jar per start and uses it for the database lookup, the scan cache key and the remap stage. `SpigotRemapStage` hashes only granted jars today (`jarSha`); it takes the shared value instead of hashing again. SHA-256 at roughly 400 MB/s makes the 15 MB FAWE jar about 40 ms (to be measured). An optional size-and-mtime index may skip rehashing an unchanged jar; it is not required for acceptance.

### 5. The facade-only tier (decided: yes, narrow, automatic only)

Tier meaning: the plugin's loader sees the CraftBukkit facade classes (`org.bukkit.craftbukkit.*`) but **not** `net.minecraft.*`, `com.mojang.*` or `io.netty.*`. It gets no `NmsShimRewriter` (ADR-012 M5 scope is "holds the grant") and is not remapped, so it never starts the mappings download.

- Assigned for a **string-only** hit (S2 on a Craft name, no `net.minecraft` signal) and by the database value `nms = "facade"`. LuckPerms is the only known case (`Class.forName("org.bukkit.craftbukkit.entity.CraftHumanEntity")`, ADR-013 "not done here", ADR-012 N1 verdict).
- **No list key** for it. An admin who wants a full grant uses `nms-plugins`; `nms-deny` denies the tier too. The config stays at six keys.
- **What it does not fix.** The facade is still active server-wide, so fact 1 applies exactly as for a full grant. The tier narrows what one plugin reaches by ordinary linkage (no `net.minecraft`, authlib or Netty names resolve for it) and removes the remapper trigger; it is a compatibility and visibility boundary, not a security boundary (Amendment C); it does not reduce the server-wide effect.
- **Not built until verified.** `mc-internals-investigator` must first confirm that the facade `CraftHumanEntity` links in a loader that cannot see `net.minecraft` (the facade's signatures return Minecraft types, and ADR-013 puts those in a loader the plugin cannot see, so a method whose descriptor names one may fail at link or verification time). If it does not link, the tier is dropped and LuckPerms uses the full grant. **Verified 2026-12-21** (LuckPerms 5.5.96, `LuckPermsDifferentialTest`): the tier is built (`FacadeLoader#facadeOnlyOverlay`, `PluginCompat#facadeOnly`, database value `nms = "facade"`) and the facade-only plugin links and injects. The scan still never assigns it: LuckPerms builds the class name at run time, so the tier is reached through the database only.

### 6. Logging

One INFO line per plugin at enable, only when auto mode took part (a plugin decided by an admin list keeps today's line):

`NMS grant for <plugin>: <granted|facade-only|none> (source: <database|scan|nms-plugins|nms-deny|auto-off>; <signals or entry>); Paper identity: <yes|no> (source: ...)`

Signals are the first three distinct hits, for example `net.minecraft.server.level.ServerPlayer, Class.forName("com.mojang.authlib.GameProfile")`. The existing server-wide facade WARN stays and gains the triggering plugin and the installed plugins known to be affected (item 7). With no plugins: no line.

### 7. Main risk: the server-wide effect of one automatic grant

An owner who drops ProtocolLib and GriefPrevention gets, with nothing configured, a facade that removes the entity interfaces GriefPrevention's livestock rule needs. The facade-only tier does not change this. Decisions:

- Auto stays on (owner-approved). The WARN names the triggering plugin and any installed plugin marked `facade-sensitive` in the database (today ProtocolLib and SkinsRestorer, which `mc-1.21.1.toml` marks `facade-sensitive = true`; GriefPrevention and ChestShop were the initial entries and no longer are since Amendments A and B; a LuckPerms-only server names none).
- The roadmap N1/N2 follow-up (facade entities with the right interfaces) becomes a **prerequisite for the claim "very high compatibility"** for the owner's plugin set; it does not block this ADR.
- `stability-perf-engineer` runs `ProtectionDifferentialTest` with ProtocolLib present in auto mode and records the result here.

### 8. Owner question (default applies)

> When an automatic NMS grant (ProtocolLib, SkinsRestorer, a scan hit) would turn the facade on and break an installed protection plugin (GriefPrevention, ChestShop), should Eris (A) still grant and log a WARN naming both plugins, or (B) refuse the automatic grant and say why?

**Default: A** (the owner asked for zero configuration; the WARN is the safety net) until the facade-entity follow-up lands. Switching to B is one line in the loader.

### 9. Initial database

Hashes are the SHA-256 values pinned in `test-plugins/service-plugins.properties`. "nms" and "identity" are the verdicts the loader applies; `off` is final.

| Plugin and version | sha256 (pinned) | nms | identity | Evidence | Needs and why |
|---|---|---|---|---|---|
| ProtocolLib 5.3.0 | `a91028876b974f870e1ac90cb433a1a4cb06930a39f2c0edc50d6165e26e940d` | **on** (verified: enables and a client joins; packet behaviour **unverified**) | off | `ProtocolLibEnableTest` (re-enabled after ADR-009 Amendment B: plugin enables, wraps `ServerConnectionListener.channels`, a client joins and stays, no `Asynchronous ...!` exception, clean stop) and `NettyAccessSpikeTest`. It is an enable-and-join test, not a Paper differential; no listener-level test exists (PROGRESS, Packets open). | Needs the full grant: the real Netty channel, authlib, `net.minecraft` packet classes by reflection, the `MinecraftServer#getServer` accessor (ADR-018). `facade-sensitive = true`. Identity off: no probe is needed and none is verified. |
| WorldEdit 7.3.9 | `75df26f120ff424e62cba3a6e41b3b4e496251d5613b3c55c5f35b96bd8fd57c` | **off** | **off** | `WorldEditDifferentialTest`: enable 0 differences; scripted edit run 0 differences in 16 common steps, 4 documented adapter-only steps. No grant. | The generic Bukkit-API path is the verified one. A grant would only start the 50 MB remap download and a fast adapter that still fails without N2 (11 members plus the `worlds` field). Identity off: PaperLib would move it onto `teleportAsync`/`getChunkAtAsync` paths Eris lacks. **Not zero-config:** the differential seeds `allow-editing-on-unsupported-versions` in WorldEdit's `config.yml`, without which WorldEdit refuses to edit; auto mode does not write that file. Re-evaluate when N2 and L1 land (joint acceptance, ADR-017). |
| FastAsyncWorldEdit 2.16.3 (Paper jar) | `ee8c30a18bfc0909cb708f45a6d33c64c3e47b48b5b10d98673987b2cbdc3bce` | **off** | **off** | `FastAsyncWorldEditDifferentialTest`: clean refusal on Eris with FAWE's own message, the other plugin and a player unaffected, exit code 0. | Not runnable until N2 plus about 35 Paper-internal members (roadmap, FAWE block). A grant is pointless (it still refuses without identity). Identity off is a stability rule: with identity it reaches Paper internals and `FaweBukkit` shuts the server down if its setup throws. The refusal is the safe state. |
| WorldGuard 7.0.12 | `48b136938b3cd4816a95887847ff28e56a06fb110103344bb574739c35f9e86c` | off | **off** | `WorldGuardDifferentialTest`: enable, the scripted region run and the movement scenario match Paper build 133 apart from a documented counter; no grant. | No adapter needed. Its Paper-only listeners register only when PaperLib says Paper; the verified Eris path is the non-Paper branch. Requires WorldEdit (`depend`). |
| EssentialsX 2.21.0 | `5704322a54836b984b110f7e2208baed1886c2efed4446b497e67e512fec90c5` | **off** | off | `EssentialsDifferentialTest`: the M3 command list matches Paper, enables with no grant (it only loads `CraftServer` by name, served as a stub, ADR-012 M3). | The `CraftServer` literal would trip a naive scan, hence the exempt name (item 4) and the explicit verdict. |
| EssentialsXSpawn 2.21.0 | `5aff7c984c7c8bd9a70e3ee9a5cf482d8fe2ab0c9ffb53e21a5ed92f439fda90` | off | off | Run with EssentialsX in `EssentialsDifferentialTest` (`/spawn`, `/setspawn`). | Same as EssentialsX; depends on it. |
| SkinsRestorer 15.12.7 | `d0e39d8bb2032e53a23ef9c9fc19bc2b8d0c08a130e28a77a9754089b4a1ccc3` | **on** | **on** | `SkinsRestorerDifferentialTest` (2 tests; `grantNms` and `paperIdentity` both set; `KNOWN_DIFFERENCES` trimmed to the two entity-pairing rows after ADR-035 Amendments B and C). | Needs the grant: `BukkitPropertyApplier` loads authlib `GameProfile` by name, also on the Paper path (ADR-035 item 2 facts). Identity on makes it pick `ModernPaperSkinRefresher` as on Paper. `facade-sensitive = true`. Simplest working configuration: both on. |
| Vault 1.7.3 | `a6b5ed97f43a5cf5bbaf00a7c8cd23c5afc9bd003f849875af8b36e6cf77d01d` | off | off | `ServicesDifferentialTest` and the M4 scenarios: matches Paper (README: "2 of 9 match Paper (Vault, PlaceholderAPI)"). | No NMS. Used by ChestShop and EssentialsX through the services API. |
| PlaceholderAPI 2.11.7 | `f5a4ea718baaab6118cfe8f3983ea3a5660af1ee8572360182a3d1b6dbf2eb5d` | off | off | `ServicesDifferentialTest` / `PluginAcceptanceTest`: matches Paper (README). | No NMS. |
| GriefPrevention 16.18.5 | `194f5fb319425fc7a62dd27d174a0795ce2bedbaf45782ad207f9bb684f4951d` | off | off | `ProtectionDifferentialTest` (claims, livestock, pet, arrow rules): matches Paper with and without a grant (Amendment A). | Needs no NMS. Not facade-sensitive since Amendment A. |
| ChestShop 3.12.2 | `633d0c761440a70cce447e98e917c5f3a64527d75fdb4fae1e415cd2e82f13a2` | off | off | `ProtectionDifferentialTest` (shops with real trades through Vault and EssentialsX), with and without a grant (Amendment A). | Needs no NMS. Not facade-sensitive since Amendment A. |
| LuckPerms 5.5.96 | `7434ccd9e69dd8443f6c8ff1411f54c869058ec6d049cfcec856589c57f6e0cc` | **facade** (verified; zero configuration) | off | `LuckPermsDifferentialTest`: enable, `/lp` user and group permission changes with inheritance, a denial, a wildcard, `/lp sync` and the H2 storage, 0 differences against Paper build 133 in 25 compared steps; `plugin.yml` defaults and child nodes of 18 names equal to Paper for a non-operator and an operator; no ERROR on either server, and on Eris no mappings directory and no guard WARN. Second test (Eris only): a node LuckPerms grants or revokes while the player stays online reaches the game's `command.gamemode` check through the ADR-014 bridge. `LuckPermsMessagesTest`: replies to an operator and a non-operator and persistence across a restart equal Paper's. | Facade-only tier (item 5): `PermissibleInjector` reflects on `org.bukkit.craftbukkit.entity.CraftHumanEntity#perm` and nothing else of CraftBukkit or Minecraft (read from the 5.5.96 jar: `CraftBukkitImplementation`, `PermissibleInjector`, `BukkitConnectionListener`); no `net.minecraft` constant anywhere in the jar. The facade links in its own loader, so the tier needs no Minecraft visibility, no NMS shim and no remap (no mappings download). Identity off: the jar probes no Paper marker class. The Paper-only brigadier tab-completion data is registered through Paper's `CommandRegisteredEvent`, which Eris does not fire (known difference). |

**Test fixtures** (`NettySpike`, `NmsGranted`, `wedrive`, `skindrive` and the other `test-plugins` jars) are not in the database; tests that need a grant keep using `ErisTomlFixture.grantNms`.

### 10. Cost with no plugins: zero

With an empty `plugins/` no jar is opened, no hash is computed, the database resource is not read (it is read on the first plugin jar), no scan runs, no `.eris/compat/` directory or cache file is created, and no INFO line is logged. The six keys are read with the rest of `[plugins]`. Mods and the game layer are untouched: nothing in this ADR reaches `versions/*/platform`, `bootstrap*` or `bridge-api`.

## Consequences

- ADR-013 decision 4 is **superseded**: the shipped curated list is no longer off by default; it is on with `nms-auto = true`, with the deny list and the master switch as the controls. Decision 5 (one log line per granted plugin) is extended by item 6. The "no file, no grant, no facade" default of the N1 notes becomes "no jar that needs it, no grant, no facade".
- ADR-017 owner decision 2 ("grants are explicit and are the security gate") is amended (Amendment G there): grants may also come from the database or the scan; the remap stage still runs only for granted, Spigot-mapped plugins, so an automatic grant of a Spigot-mapped plugin starts the mappings download.
- ADR-035 item 2 is amended (Amendment D there): `paper-identity-auto` and `paper-identity-deny` are added; the list stays empty by default, and the database may turn identity on for a verified jar. Identity is never inferred from bytecode.
- The security model is unchanged in kind: the threat model is accidental exposure (ADR-013 N1 notes); whoever can write `plugins/` can write `eris.toml`.
- Risks: the facade-wide side effect (item 7); a scan false positive for an unknown plugin grants it and may start the remapper, mitigated by strong signals only, the exempt names, the deny list and `nms-auto = false`; a false negative leaves the plugin with the existing ADR-013 hint, which gains the text "add it to `nms-plugins`".

## Tracks

| Track | Owner | Scope | Acceptance |
|---|---|---|---|
| T1 scanner, database, loader decision | `paper-plugin-engineer` | `CompatScanner` (ASM, `versions/mc-1.21.1/paper`), `CompatDatabase` and the resource file, the precedence in the plugin loader (the decision reaches `plugin-runtime` as plain data: tier, identity, source, signals; no ASM and no Minecraft type there), INFO and WARN lines, shared per-jar sha256 (also used by `SpigotRemapStage`), `CompatDatabaseTest` (3b), scanner tests (live signal, dead adapter ignored, exempt names, string-only tier, cache hit and invalidation by `scannerVersion`), precedence tests (deny beats force beats database beats scan), `NmsGrantTest` and `PaperIdentityTest` still green | No plugin: zero file reads. EssentialsX, WorldEdit, FAWE, WorldGuard scan to no grant and take their database verdicts. Every entry matches a pinned hash |
| T2 config keys | `server-loader-engineer` | The six keys in `ErisConfigTemplate` and `ErisConfigDefaults`, and their tests, same comment style as `nms-plugins`. Another track is adding `[plugins.veto.values]` keys now, so expect a template merge: keep the new keys in their own block after `paper-identity`. The ADR-032 table rows are already added by this commit | Template round-trips, defaults equal the table, unknown-key rule unchanged |
| T3 measurement | `stability-perf-engineer` | Run the existing differentials (WorldEdit, FAWE, WorldGuard, Essentials, SkinsRestorer, Services, Protection, `ProtocolLibEnableTest`) in auto mode with empty lists, and again with `nms-auto = false` plus the old explicit lists (identical results required). `ProtectionDifferentialTest` with ProtocolLib present (item 7). Measure cold and warm startup for the pinned jars (scan ms per MB, hash ms, whether any remap download starts) and record the numbers here. Verify zero cost with no plugins | Results equal the pre-ADR ones; numbers recorded; no remap download for WorldEdit or FAWE |
| T4 investigation | `mc-internals-investigator` | The facade-only tier link check (item 5), and a LuckPerms release to pin (version, sha256, source) so it can enter the database after a differential | Written finding; if the tier cannot link, T1 drops it |

## Verification still needed

The facade-only tier link check; `ProtectionDifferentialTest` with ProtocolLib in auto mode; ProtocolLib packet-level behaviour (no listener test exists, so its `on` verdict means "enables and a client joins"); a LuckPerms jar and differential; scan and hash timings; whether the optional hash index is worth it.

## Amendment A (2026-12-21): "cut-off note" matching, verified and assumed

Owner decision. Matching by sha256 only means a plugin update (LuckPerms 5.5.96 to 5.5.97) misses its entry, falls to the scan, and a plugin the scan cannot see (LuckPerms builds its class name at runtime) gets no grant and silently breaks until Eris ships a new entry. The owner wants a cut-off note: the tested version X is guaranteed; later versions are presumed to work with the same verdict, not guaranteed. This amendment supersedes the rule "sha256 only, no name-plus-version-range rules" in item 3. Everything else in the ADR stands.

### A1. Matching rule (database step only; deny and force lists still come first, the scan still comes after)

For a plugin jar with sha256 `H`, descriptor name `N`, main class `M` and version `V` (from `plugin.yml`):

1. **Verified.** An entry whose `sha256` equals `H`: source `verified (tested X)`. Name, main and version are not consulted. Exactly the old rule.
2. **Assumed.** Otherwise, the candidates are entries where all hold: `name` equals `N` case-insensitively, **and** `main` equals `M` exactly (the full main-class name), **and** `V` and `tested` both parse (A2), **and** `tested <= V < bound`. The bound is `until` when the entry has one, else the next major (`major+1`, so tested 5.5.96 covers up to but excluding 6.0; for a `0.x` tested version the bound is the next minor, because 0.x has no stability promise). If several entries match, the one with the highest `tested` wins. Source `assumed (tested X, found Y)`; the verdict fields are the entry's, with the identity rule of A4.
3. **Neither.** `V < tested`, `V >= bound`, name or main mismatch, or an unparseable version: the plugin is "not in the database": the scan runs for NMS, nothing for identity, as before this amendment. The "known plugin, unknown build" INFO line now says why (`older than tested X`, `at or beyond until Z`, `main class differs`, `version not comparable`).

Why `main` must match: names are self-declared in `plugin.yml`, so a fork or a different plugin reusing a name would inherit a verdict nobody verified. The exact main-class name is the cheapest identity check that survives a version bump (a package-prefix check is weaker: a fork can keep the package; a changed main class is a real signal that the code moved, so it falls to "unknown", which is the safe side). The loader already reads `plugin.yml`, so there is no new I/O. Relocated or repackaged forks that keep both name and main class still match; the owner controls that with `nms-deny` / `paper-identity-deny`, and it is not a security boundary (ADR-036 threat model: accidental exposure).

An `off` verdict, assumed or verified, is final: the scan cannot override it (fact 4: WorldEdit and FAWE mention NMS but must not be granted).

### A2. Version parsing

**Owner decision 2026-12-21: keep it simple.** Only the leading numeric core `\d+(\.\d+){0,3}` counts; any suffix is ignored (`1.7.3-b131` is 1.7.3, `3.12.2 (build 353)` is 3.12.2, `-SNAPSHOT`, `-rc1` and `+build` text are ignored too, so a pre-release of a tested line is presumed like its release). A version with no leading digits is **not comparable**: no assumed match (exact hash can still match). Compare numerically segment by segment, missing segments as 0. Date versions (`2026.12.1`) parse, but their "next major" bound is a year, so an entry for such a plugin should set `until` explicitly; the guard test warns on it. If `tested` does not parse, the entry is hash-only (no assumed matching) and the guard test requires `assume = false` on it. This supersedes the earlier rule that any suffix made a version not comparable.

### A3. Entry format

The resource stays `eris-plugin-compat/mc-1.21.1.toml`, strictly parsed, one `[[plugin]]` table per entry. Fields marked (loader) are read by the loader; the rest are for people and for the guard test.

```toml
[[plugin]]
name = "LuckPerms"                 # (loader) descriptor name, matched case-insensitively
main = "me.lucko.luckperms.bukkit.loader.BukkitLoaderPlugin"  # (loader) exact main class from plugin.yml
version = "5.5.96"                 # file/pin version label (guard test: equals the pin file name)
tested = "5.5.96"                  # (loader) lowest version the verdict was verified on; must equal `version` unless unparseable
until = "6.0"                      # (loader, optional) exclusive upper bound; default is the next major
assume = true                      # (loader, optional, default true) false = hash-only entry, never assumed
sha256 = "<64 hex>"                # (loader) evidence for the "verified" source; must be pinned
nms = "on"                         # (loader) on | off | facade | unverified
identity = "off"                   # (loader) on | off; on is verified-only, see A4
facade-sensitive = false           # (loader) item 7
evidence = "LuckPermsDifferentialTest"  # test class that proves it
needs = "one line why"
verified = "2026-12-21"            # date of the passing run
```

`tested` equals `version` in practice; it is a separate key only so a person can read the cut-off. All values are strings except the two booleans. Unknown keys are an error (strict parse, as in item 3). The existing item 9 rows gain `main` and `tested = version` when the engineer writes the file; `main` comes from each pinned jar's `plugin.yml`.

### A4. Paper identity under `assumed`: exact-hash only for `on`

- **nms `off`, `facade`, `unverified`, and identity `off`: carried to assumed matches.** An `off` carried to a newer version is the same state Eris gives an unlisted plugin today, so it cannot make stability worse.
- **nms `on`: carried, with the same server-wide WARN as today (item 7).** Without it the plugin breaks the moment it updates (the owner's scenario), and the cost is the one the owner already accepted for the verified jar. The bound (same major) limits how far the presumption reaches.
- **identity `on`: NOT carried. An assumed match yields identity `no`**, whatever the entry says. Justification against mod stability: identity makes the plugin take Paper-only code paths that reach Paper internals Eris has not implemented, and a newer plugin version can add new such paths that were never run. FAWE shows the failure mode: it shuts the server down when its setup throws (fact 3). That is a crash of the whole server, which sits above plugin compatibility in the priority order. Identity off is the state the plugin would have had with no entry, so the worst case is a plugin falling back to its non-Paper path, which is what Eris runs for every plugin by default. Cost: SkinsRestorer 15.12.8 gets the grant but not identity, so it uses its non-Paper refresher until its entry is bumped; this is degraded, not broken (the pre-ADR-035 state). The owner can force it with `paper-identity = ["SkinsRestorer"]`. No per-entry opt-in key is added now (premature); revisit if two plugins need it.

### A5. Logging (supersedes the source tokens of item 6)

One INFO line per plugin, as in item 6, with the database source split:

`NMS grant for LuckPerms: facade-only (source: database verified (tested 5.5.96)); Paper identity: no (source: database verified (tested 5.5.96))`

`... (source: database assumed (tested 5.5.96, found 5.5.97)) ...`

For every `assumed` decision, **one extra INFO line**: `LuckPerms 5.5.97 is newer than the tested 5.5.96; Eris presumes the same compatibility but has not verified it. Override with nms-deny / paper-identity-deny, or force with nms-plugins / paper-identity.` When the entry has identity `on` that the assumed match dropped, the line adds `Paper identity was not carried over (verified builds only).` The assumed `nms = on` also keeps the item 7 WARN. With no plugins: no line, as before.

### A6. Hashes and guard test

Hashes stay in the database as the "verified" evidence and `CompatDatabaseTest` keeps every check of item 3b. Additions: `main` equals the main class in the pinned jar's `plugin.yml`; `tested` equals the pin's version (or `assume = false`); `until`, when present, parses and is greater than `tested`; `main` is non-empty; two entries with the same `name` must have different `tested`. Loader tests: exact match is verified; a higher version in the same major is assumed with the same verdict; a higher major, a lower version, a `-SNAPSHOT`, a different main class and a different name are not matched; assumed identity is always `no`; assumed `off` is not overridden by the scan; an `until` below the found version stops the match; the highest `tested` wins among several entries.

### A7. Maintenance process

A newer plugin release does not force an Eris release; it works as assumed until someone verifies it. To move the cut-off:

1. Pin the new jar in `test-plugins/service-plugins.properties` (version and sha256).
2. Rerun the plugin's differential (or enable-and-join test) on the new jar (item 3a). If it passes with the same verdict, edit the entry: bump `version`, `tested`, `sha256`, `verified`, and `evidence` if the test changed; drop the old pin.
3. If the verdict changed (a new NMS need, a new Paper probe), add a **new** entry for the new build with its own `tested`, and keep the old one only while its jar stays pinned. The highest-`tested` rule makes the new entry cover newer versions and the old one cover only the span below it, so no `until` is needed. Use `until` on an old entry only for a break found by a user report on a version nobody pinned.
4. A report that an assumed version breaks is handled as a verdict change: reproduce, pin, add the entry or an `until`, and record it here.

Plugins with no entry stay outside this mechanism until a jar is pinned and a differential passes. LuckPerms 5.5.96 has its entry (item 9), so 5.5.97 and later in the 5.x line are assumed (same name, same main class `me.lucko.luckperms.bukkit.loader.BukkitLoaderPlugin`).

### A8. Impact

`paper-plugin-engineer` (T1): `CompatDatabase` gains the matcher and version parser (a small pure class in `versions/mc-1.21.1/paper`; do not share it until a second Minecraft version needs it), the loader passes `plugin.yml` name, main and version to it, and the decision reaches `plugin-runtime` as plain data with the new source and a `tested`/`found` pair; no ASM or Minecraft type there. `bridge-api`, bootstrap ports and `ReleaseManifest` are untouched. `stability-perf-engineer` (T3): add the loader tests of A6; no new measurement. Cost with no plugins stays zero (item 10).

## Amendment B (2026-12-21): facade entities keep their Bukkit interfaces

The item 7 prerequisite is done. Under the facade, `CraftFacade#newLivingEntity` and `#newEntity` take the `EntityShape` the binding chose (the shape of `ErisObjects`, now a public enum) and the facade builds `CraftMob`, `CraftCreature`, `CraftMonster`, `CraftAnimals`, `CraftTameable` (living chain, each extends the previous level and implements its interface) or `CraftProjectile` (a `CraftEntity`). Their forwarding bases are generated like `CraftPlayerBase` and forward through the interface to the matching Eris object the Craft class owns, which is told its owner (`adoptedBy`). Evidence: `NmsFacadeTest` (cow `Animals`, zombie `Monster`, wolf `Tameable`, villager `Creature`, slime `Mob`, arrow `Projectile`; each a `CraftEntity` with a working `getHandle()` and one wrapper per entity) and `ProtectionDifferentialTest` with GriefPrevention and ChestShop granted, which matches Paper. The `facade-sensitive` WARN rationale for GriefPrevention and ChestShop no longer applies; the field stays for plugins with a real facade difference.

## Amendment C (2026-12-21): the facade-only tier is a visibility boundary, not a security one

Ruling of `eris-architect` on the review of item 5. The review found by reading code (not executed) that a facade-only plugin holding any facade object can call `obj.getClass().getClassLoader()`, receive the `FacadeLoader`, and call its public `loadClass`, which serves `net.minecraft` names from the game layer (`FacadeLoader#loadClass`), and that reflection on `getHandle()` returns live `ServerPlayer` and `MinecraftServer` objects. Item 5 said "no usable `getHandle()` results"; that sentence was wrong and is replaced above.

### C.1 What isolation Eris offers a plugin

Every plugin runs in the one JVM with full `java.*`, `sun.misc.Unsafe`, `MethodHandles` and the same thread rights as Eris and the mods; there is no `SecurityManager` and none is possible on Java 21 without breaking NeoForge. Class loaders here separate names, they do not confine code. ADR-007 and ADR-013 never claimed more: they keep Minecraft out of the plugin layer so that Paper API plugins cannot link to it by accident and so that mod classes and plugin classes never mix by accident (mod stability). Any plugin, with or without a grant, can already reach game classes by reflecting on any object a mod or the server hands it (for example a `ServiceLoader` result, `Thread.getContextClassLoader`, or the `ClassLoader` of any facade or Paper-API object that wraps a game object). Eris does not defend against a hostile plugin; the admin's trust decision is installing it (ADR-011).

### C.2 Option (a) adopted: state it

Item 5 and ADR-013 decision 5 are read as follows. The facade-only tier means: ordinary linkage and `Class.forName` from the plugin's own code do not see `net.minecraft.*`, `com.mojang.*` or `io.netty.*`; the plugin gets no shim rewriter and no remap; the grant is minimal for the one known need (`CraftHumanEntity#perm`, LuckPerms). Its purposes are (1) mod stability: an accidental NMS reference in an unlisted plugin fails with a clear `NoClassDefFoundError` instead of binding to a game class, (2) avoiding accidental NMS use, and (3) a minimal, loggable grant. Deliberate reflection through a facade object (`getClass().getClassLoader()`, or `getHandle()` invoked reflectively) can reach Minecraft, and Eris does not stop it. The README and ADR-013 must not describe the tier, or the absence of a grant, as sandboxing.

### C.3 Option (b) rejected: refuse `net.minecraft` in `FacadeLoader`

Not feasible with a meaningful result, and costly:

- The JVM links the facade's own classes through the same `loadClass(String, boolean)` as a plugin's explicit call, and the facade's own classes need `net.minecraft` names (field and method descriptors). The only discriminator is the call stack. Its direct caller is a JVM native frame in one case and a Java frame in the other, but a plugin reaches the loader through `Class.forName(name, init, facadeLoader)`, `MethodHandle` or a reflective `Method`, and linking triggered lazily from a plugin frame has that plugin frame (or a reflection frame) as its nearest Java frame, so a `StackWalker` check would either block legitimate facade linking or be bypassed. It adds a stack walk per class load of a facade class, under the class loading lock.
- Even a perfect check would not help: the plugin can call `getHandle()` reflectively, then use `getClass().getClassLoader()` of the returned `ServerPlayer`, which is the game loader itself, with no `FacadeLoader` involved.
- It would give a false claim of confinement, which is worse than none.

### C.4 Option (c): cheap hardening kept, nothing more

No code change to `FacadeLoader`. The existing line in its Javadoc ("a `net.minecraft` name asked by the plugin stays invisible") is reworded by the engineer to say "through the plugin's own linkage", to match C.2. A real boundary would need a separate process or a bytecode-verifying agent, outside the product (ADR-002).

### C.5 `NegotiationGuard` and the remap stage arm only for full grants

With a facade-only plugin and no full grant, `PluginService` currently builds `NmsAccess` and arms `NegotiationGuard` with `enabledGranted(grants)` (an empty list), and `PaperBinding#mappings` builds a `SpigotRemapStage` over an empty `NmsGrants`. Nobody who holds a full grant exists to reach the pipeline (ADR-018 D2) or to be remapped (ADR-017, item 5 "not remapped"), so both are dead weight, and an armed guard is a visible state that Amendments C and D of ADR-018 key their packet hooks on. Ruling: **both are armed only when `!grants.isEmpty()`**. The G3 hooks (ADR-018 Amendments C.2 and D) belong to a plugin that observes packets, which only a full grant can be (ProtocolLib), so they read the armed flag unchanged and a facade-only server leaves them off, which equals NeoForge behaviour. The facade itself, `NmsAccess` and the facade-only overlay stay built when `facadeOn`. `NegotiationGuard.arm`'s supplier keeps its contract; it is simply not called.

### C.6 Impact and tests

- `PluginService`: guard `NegotiationGuard.arm(...)` with `!grants.isEmpty()` instead of `nms != null`; the INFO "granted" loop already tests `grants.granted`.
- `PaperBinding#mappings`: return early when `nms == null || nms.grants().isEmpty()`; update its Javadoc ("a plugin can hold the NMS grant" becomes "a plugin holds a full grant").
- `FacadeLoader` and `ParentPolicy.Overlay` Javadoc: wording only.
- README and ADR-013: add the visibility-not-security sentence (C.2).
- Tests: (1) `PluginServiceTest` or the platform unit equivalent: facade-only grant only, `NegotiationGuard` stays disarmed and no remap stage exists; (2) the same with one full grant: armed and a stage exists; (3) a mixed set (facade-only plus full): armed, and the stage's grants contain only the full one; (4) `NmsFacadeTest`: a facade-only plugin's `Class.forName("net.minecraft.world.entity.player.Player")` fails and `Class.forName("org.bukkit.craftbukkit.entity.CraftHumanEntity")` plus `getDeclaredField("perm")` succeed (exists); (5) a documenting test that records, not forbids, that reflecting `getClass().getClassLoader()` from a facade object can load a Minecraft name, so the C.2 statement is executed evidence rather than an inference; (6) `LuckPermsDifferentialTest` stays green and its log asserts no mappings download and no guard WARN. Implemented: (1) to (3) as real boots in `FacadeTierBootTest` (the stage shows through a denied Spigot-mapped fixture), (4) and (5) in `NmsGrantTest`, (6) in `LuckPermsDifferentialTest`.

## Amendment D (2026-12-21): hardening after review

Rules the implementation now follows. They change items 2 to 6 and Amendment A where they differ. (Amendment C is the facade-only tier ruling.)

### D1. Read limits and scan failures

- A class entry is read up to 4 MiB and the class entries of one jar up to 128 MiB (`ClassReadLimits`), checked against the declared sizes first and then against the bytes really read. The largest class in the surveyed plugins is under 400 KiB and the largest jar holds about 31 MiB of classes.
- Over a limit the jar is not scanned: no grant by scan, whatever was found before, one WARN. The remap stage applies the same limits: a jar over them is not remapped (one WARN), or fails to load if the limit is hit while remapping a granted plugin.
- A damaged or unreadable class entry is skipped; earlier and later hits count; one WARN per jar. A class compiled for a later Java release is not a damaged entry: see Amendment E.
- Neither result is cached, so a warm start warns again. A failure, `Error` included, is contained per jar: that jar falls back to the admin lists and the other plugins keep their decisions.

### D2. Which names are signals (scanner version 2)

- `v1_21`, `v1_21_0`, `v1_21_1` and `v1_21_R1` are the running version. Only names of another real Minecraft version are ignored: another `1.7` to `1.21` release or revision, the `_R` form without a `v` (`Wrapper1_19_R1`), year versions (`v26_1`) and the compact `v121_3` form. Inner classes follow their outer name. A token that names no Minecraft version (`v2_0`) is not one.
- Fabric intermediary names (`net.minecraft.class_N`) and entries under `META-INF/versions/N` with N above the running Java are not signals.

### D3. An `off` or `facade` verdict outside its range

When the descriptor name and main class are those of an entry whose NMS verdict is `off`, `unverified` or `facade`, and the version is outside the range of A1 (older, at or beyond the bound, or not comparable), the scan does not run and nothing is granted (source `database`). With several entries, the one with the highest `tested` not above the found version decides, else the lowest. The presumption for later versions inside the range is unchanged, and the force list still grants. `facade` is included so that the scan can never give a plugin more than its entry intends (added with the LuckPerms entry, 2026-12-22): LuckPerms outside its range gets no grant at all.

### D4. Deny lists fail closed

An `eris.toml` that cannot be read, or is not UTF-8, stops the bootstrap with exit code 12 (`--eris-no-platform` never reads it). When the file is readable but one of the four control keys (`nms-auto`, `paper-identity-auto`, `nms-deny`, `paper-identity-deny`), or text that may hold them (text in `[plugins]`, a broken header that may be it, or an unterminated value), cannot be understood (a wrong type included), both automatic modes are off for that start and a WARN says so. A duplicate `[plugins]` table, or a duplicate key in it, does the same. The force lists still apply. As a second layer, `PluginGrantSettings.load` turns both automatic modes off for a file it cannot read, and returns empty force lists, since it cannot know what they hold.

### D5. Grants come from the load plan, by exact name

- The pass decides only for the plugins the runtime will load (`PluginDiscovery`, shared by both): a refused built-in, a duplicate name, a missing required dependency, a cycle or an invalid descriptor decides nothing and cannot switch the facade on. A plugin that fails later (construction, libraries, `onLoad`) is not predicted.
- Decisions and grants of a pass are keyed by the exact descriptor name, which the load plan makes unique per jar. A jar whose name differs only in case is another plugin and inherits nothing. The admin lists stay case-insensitive, and a space equals an underscore, as the descriptor parser rewrites names.
- With both automatic modes off there is no pass and the lists alone decide, as in ADR-013.

### D6. Log lines

A deny list that decided gets its INFO line. The follow-up lines describe the final decision: compatibility is presumed only when a database verdict is applied and the plugin is not denied, "newer than" only for a higher version (otherwise "another build of the tested version"), and "the scan decided" only when a scan ran.

## Amendment E (2026-12-22): classes compiled for a newer Java

Some plugins ship adapters compiled for a later Java than the server runs (DecentHolograms 2.10.2 holds 48 Java 25 classes), and counting them as unreadable warned and rescanned on every start. This changes D1.

- A class whose class-file version is newer than the running Java can never load. The scan skips it without a message; the other classes still count, and the result is cached. The read limits still cover it.
- A cached result records the Java release that made it and is scanned again under another one (scanner version 4).
- A plugin whose main class itself needs a newer Java gets one WARN per start in the compatibility pass, naming the Java it needs, whatever decided its grant. With both automatic modes off there is no pass, and the load error alone reports it.
- Damaged or unreadable entries keep the D1 rule. So does a class that the running Java could load but the bytecode reader (ASM, ADR-024) cannot parse yet.
- The remap stage (ADR-017) copies a class newer than the running Java into its output unchanged, under its original name, and its cache is keyed by the Java release too.
