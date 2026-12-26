# Third-party components

Policy: ADR-011 (tiers) and ADR-021 (bundled spark). Eris is GPL-3.0-only (ADR-001). The jar never
contains Minecraft code (but see open question 1: Mojang translation files). Every third-party binary
that Eris conveys has an entry in `distribution/src/notices/THIRD-PARTY-NOTICES`. Only `eris-spark.jar`
and the paper-api SNAPSHOT are pinned by SHA-256 there and verified by `verifyThirdPartyNotices` (spark
also against `release.json`); the other jars are checked by file name, so by version. The tables below
record hashes and origins for some of them.

| Component | File in the Eris jar | Version | Origin | SHA-256 | Licence |
|---|---|---|---|---|---|
| spark (NeoForge mod) | `eris-spark.jar` (unmodified; extracted to `.eris/runtime/maven/me/lucko/spark/1.10.124/`) | 1.10.124 | https://cdn.modrinth.com/data/l6YH9Als/versions/v5qtqRQi/spark-1.10.124-neoforge.jar | `647e8a81afbe414dba1df4ba15fd06c5d32d4cb544e68828405e8e074c2e16db` (3 642 581 bytes) | GPL-3.0-or-later (spark-api: MIT) |

## spark

- Project: https://github.com/lucko/spark, https://spark.lucko.me/.
- Upstream commit of the binary: `509aa7ac42023a536bc173bbe3ce75ef600c71c1`. Verified: the jar's
  version `1.10.124` is the number spark's build derives from `git describe --tags`
  (`v1.10` + 124 commits), and `gh api repos/lucko/spark/compare/v1.10...509aa7ac` reports
  `ahead_by: 124` (the next commit is 125).
- Modrinth publishes the same file as version `1.10.124-neoforge` (sha512
  `f86ce34f2759c69df82578c397ff55b666c84626229a98f598458b960c21b38c95d6bfef4772af7f963c4f4868e5e2d9aef6b99c1d51bab55bf45e0e6e6b5ed4`,
  sha1 `9430cc2ab64ff89d698be593769fb9f9ee4efae6`, size 3 642 581, checked in full against `api.modrinth.com/v2/version/v5qtqRQi`); the build downloads it, compares SHA-256 and size with `release.json` and
  fails on any difference (`./gradlew :third-party:spark:fetchSpark`).
- Shaded inside the jar, relocated under `me.lucko.spark.lib.*`, with the versions declared in the
  build files of the pinned commit: async-profiler 3.0 (with its native libraries, Apache-2.0),
  byte-buddy-agent 1.14.17 (with its Windows attach libraries, Apache-2.0), ASM 9.7 (BSD-3-Clause),
  protobuf-javalite 4.28.2 (BSD-3-Clause), bytesocks-java-client 1.0 (MIT), Java-WebSocket 1.5.4
  (MIT; version from bytesocks' pom at its last commit of 2023-08-28, not read from the snapshot),
  adventure 4.17.0, examination, option and adventure-text-feature-pagination (MIT). The licences
  were read in each project's repository, at the version's tag except for bytesocks (default
  branch), pagination (`master`) and protobuf (`v28.2`); the texts are in `THIRD-PARTY-NOTICES`.
  The async-profiler natives are committed in spark's repository (built from commit `3cf733d` per
  its build file) and were not compared with an upstream binary.
- The jar's `THIRD-PARTY-NOTICES` resource carries the copyright lines (from spark's `HEADER.txt`),
  the shaded components with their licences and the source location.

### Corresponding source (GPL-3.0 section 6)

Each Eris release attaches the upstream source archive of the pinned commit as a release asset next
to the Eris jar. Produce it with:

```
./gradlew :distribution:sparkSourceArchive
```

It writes `distribution/build/release/spark-<commit>-source.zip` and a `.sha256` file; attach both
to the GitHub release. The legal confirmation that this route satisfies section 6 belongs to the
project owner (ADR-021).

Owner decision 2026-12-21: do what Paper or Youer do for the source offer. Both were read at the
source (ADR-021, "Source offer: what Paper and Youer do"): Paper pulls `me.lucko:spark-paper` as a
Maven dependency and keeps no spark notice, `THIRD-PARTY` file or source archive in its repository;
Youer inherits Paper's arrangement. Eris already lists the file, hash, licence and exact upstream
commit here, carries the `THIRD-PARTY-NOTICES` resource and attaches the source archive, which is
more than either reference project. Nothing was removed; the release asset stays as a courtesy that
costs nothing.

### Updating spark

A bump changes `versions/mc-1.21.1/release.json` (`spark`), this file and the notices in one pull
request, re-runs the parity, step-aside and ATM10 tests, and cites the Modrinth version page. No
spark build newer than 1.10.124 exists for Minecraft 1.21.1.

## Added with milestone M4

- GriefPrevention 16.18.5 and ChestShop 3.12.2 are downloaded by the test harness into `local/cache/service-plugins`, verified by SHA-256, used as black boxes and never redistributed (ADR-011 tier C).
- ASM 9.10.1 (`org.ow2.asm:asm`, `asm-commons` and `asm-tree`, BSD-3-Clause per the artifacts' poms) is in the plugin layer as a dependency of paper-api (raised to the NeoForge version, ADR-024). The three are unmodified layer jars, with hashes in `layer.sha256`. They hold no licence file, so their notice is in `distribution/src/notices/THIRD-PARTY-NOTICES`.
- sqlite-jdbc 3.46.0.0 (`org.xerial:sqlite-jdbc`, Apache-2.0 per the jar's pom; the embedded SQLite engine is in the public domain, https://www.sqlite.org/copyright.html) is in the plugin layer for plugins that open a SQLite database, as on Paper (ADR-007 amendment).
  The jar is shipped unmodified (a data file of the plugin layer, hash in `layer.sha256`) with its own `META-INF/maven/org.xerial/sqlite-jdbc/LICENSE` (Apache-2.0) and `LICENSE.zentus` retained. `LICENSE.zentus` is the BSD notice of the driver code it descends from: "Copyright (c) 2006, David Crawshaw. All rights reserved.", redistribution permitted with the copyright notice, the conditions and the disclaimer reproduced, which the retained file does.

## Added with ADR-026 (plugin libraries and JDBC drivers)

The jars below are layer jars (data files of the plugin layer, hashes in `layer.sha256`), shipped unmodified. Some carry `LICENSE` and `NOTICE` files, which stay inside; that alone is not the notice, which is in `THIRD-PARTY-NOTICES` for every one of them. Except for `slf4j-nop`, which is not in it, their versions and SHA-256 are the ones of Paper 1.21.1 build 133's `META-INF/libraries.list` (read in `local/systemtest/paper-base/paper.jar`), and the build puts the same bytes in the layer.

| Component | File in the layer | Version | Origin | SHA-256 | Licence |
|---|---|---|---|---|---|
| mysql-connector-j | `mysql-connector-j-8.4.0.jar` (unmodified) | 8.4.0 | `com.mysql:mysql-connector-j:8.4.0`, Maven Central | `d77962877d010777cff997015da90ee689f0f4bb76848340e1488f2b83332af5` | GPL-2.0-only with additional permissions (see below) |
| protobuf-java | `protobuf-java-3.25.1.jar` (unmodified) | 3.25.1 | `com.google.protobuf:protobuf-java:3.25.1`, Maven Central | `48a8e58a1a8f82eff141a7a388d38dfe77d7a48d5e57c9066ee37f19147e20df` | BSD-3-Clause (see below) |
| maven-resolver-connector-basic | `maven-resolver-connector-basic-1.9.18.jar` | 1.9.18 | Maven Central | `f88d97d0f18571a675e73b45d6a9384b00322c9fae514ad6761d65b729a4e82a` | Apache-2.0 |
| maven-resolver-transport-http | `maven-resolver-transport-http-1.9.18.jar` | 1.9.18 | Maven Central | `1fa02272da7a604718f22e2bc9775f14350487548ffc30a2ffaae1c2d1d1a58a` | Apache-2.0 |
| httpclient | `httpclient-4.5.14.jar` | 4.5.14 | Maven Central | `c8bc7e1c51a6d4ce72f40d2ebbabf1c4b68bfe76e732104b04381b493478e9d6` | Apache-2.0 |
| httpcore | `httpcore-4.4.16.jar` | 4.4.16 | Maven Central | `6c9b3dd142a09dc468e23ad39aad6f75a0f2b85125104469f026e52a474e464f` | Apache-2.0 |
| commons-codec | `commons-codec-1.16.0.jar` | 1.16.0 | Maven Central | `56595fb20b0b85bc91d0d503dad50bb7f1b9afc0eed5dffa6cbb25929000484d` | Apache-2.0 |
| commons-lang | `commons-lang-2.6.jar` | 2.6 | Maven Central (`commons-lang:commons-lang:2.6`; Paper keeps it on its server class path for legacy plugins, ADR-018) | `50f11b09f877c294d56f24463f47d28f929cf5044f648661c0f0cfbae9a2f49c` | Apache-2.0 |
| jcl-over-slf4j | `jcl-over-slf4j-1.7.36.jar` | 1.7.36 | Maven Central | `ab57ca8fd223772c17365d121f59e94ecbf0ae59d08c03a3cb5b81071c019195` | Apache-2.0 (the pom, the module's `LICENSE.txt` at tag `v_1.7.36` and the sources headers; the rest of SLF4J is MIT) |
| slf4j-nop | `slf4j-nop-2.0.9.jar` | 2.0.9 | Maven Central (same version as the layer's slf4j-api; Paper has a log4j binding instead) | `5612367b12bac3eacf4e6ff4e06ce5ba1c83c4d8d6d5e2ea5f924635717a6d83` | MIT |
| `MavenLibraryResolver` replacement | `io/papermc/paper/plugin/loader/library/impl/MavenLibraryResolver.class` in `eris-paper-binding-*.jar` | paper-api build 128 (Paper 1.21.1 build 133) | PaperMC/Paper `paper-api` `io/papermc/paper/plugin/loader/library/impl/MavenLibraryResolver.java` @ `3cb8529` (ver/1.21.1), rebuilt from the published class | built from `versions/mc-1.21.1/paper/src/shadow/java` | GPL-3.0 (ADR-011 tier B; modified for Eris; provenance header in the file) |
| `EntityType`, `Biome` and `EntityTags` rewrite | `org/bukkit/entity/EntityType.class`, `org/bukkit/block/Biome.class` and `io/papermc/paper/tag/EntityTags.class` in `eris-paper-binding-*.jar` | paper-api build 128 (Paper 1.21.1 build 133) | PaperMC/Paper `paper-api`, the published classes | written at build time by `EnumRewriter` (`versions/mc-1.21.1/paper/src/generator/java`) | GPL-3.0 (ADR-011 tier B; modified for Eris, ADR-057) |
| `Material` and `MaterialSetTag` rewrite | `org/bukkit/Material.class` and `com/destroystokyo/paper/MaterialSetTag.class` in `eris-paper-binding-*.jar` | paper-api build 128 (Paper 1.21.1 build 133) | PaperMC/Paper `paper-api`, the published classes | written at build time by `EnumRewriter` (`versions/mc-1.21.1/paper/src/generator/java`) | GPL-3.0 (ADR-011 tier B; modified for Eris, ADR-029 Amendment A) |

The other jars of the resolver chain (maven-resolver-api, -spi, -util, -impl, -named-locks, maven-resolver-provider and the Maven model jars) were already in the layer as dependencies of paper-api.

### mysql-connector-j 8.4.0

- Shipped exactly as Paper ships it: the unmodified jar, a separate file of the plugin layer (never relocated, shaded, repackaged or patched), no Eris class references `com.mysql.*`, and `LICENSE` and `README` stay inside the jar.
- Licence (read in the jar's `LICENSE`): GPL-2.0 with the additional permission "to link the program and your derivative works with the separately licensed software that they have either included with the program or referenced in the documentation", and the Universal FOSS Exception, version 1.0 (clause iii: distributing the Software together with Other FOSS under different licences for the respective portions, when only Interfaces are shared). Eris (GPL-3.0-only, complete corresponding source public) is "Other FOSS". This is a reading of the text, not legal advice; the owner confirmed the distribution on 2026-12-20 (ADR-026, user decision 1; `docs/RELEASE-CHECKLIST.md`).
- Corresponding source: the upstream source of version 8.4.0 (https://github.com/mysql/mysql-connector-j, tag `8.4.0`, and https://dev.mysql.com/downloads/connector/j/). A release attaches this pointer, as for spark.

### protobuf-java 3.25.1

BSD-3-Clause (the `protobuf-parent` 3.25.1 pom; the jar carries no licence file). The notice it requires, from https://github.com/protocolbuffers/protobuf/blob/v25.1/LICENSE (read 2026-12-20), reproduced for binary redistribution:

```
Copyright 2008 Google Inc.  All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

    * Redistributions of source code must retain the above copyright
notice, this list of conditions and the following disclaimer.
    * Redistributions in binary form must reproduce the above
copyright notice, this list of conditions and the following disclaimer
in the documentation and/or other materials provided with the
distribution.
    * Neither the name of Google Inc. nor the names of its
contributors may be used to endorse or promote products derived from
this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

### MavenLibraryResolver replacement

The paper-api class hard-codes `new LocalRepository("libraries")`, the directory NeoForge's installer owns on an Eris server and that the lock walks, and cannot honour the operator's mirror, timeouts or offline switch (ADR-026 decision 3, option Y). The Eris class has the same public surface (`addDependency`, `addRepository`, `register`) and was rebuilt from the published class of paper-api 1.21.1-R0.1-SNAPSHOT build 128 (bytecode, not source), the jar Paper build 133 (commit `3cb8529`) ships; the file's header records this. It is packed in the binding jar's `shadow` source set, outside `dev.brms.eris`, which the architecture check excludes like the `gate` source set. It must be re-derived when the target Paper version changes (`docs/PORTING.md`).

### `EntityType`, `Biome` and `EntityTags` rewrite

Both are enums in the 1.21.1 API, so a mod's entity type or biome had no constant. The build takes the two classes of the pinned paper-api jar and changes them with ASM (ADR-057): a private constructor that takes the real key, `$values()` appending the constants `ModdedEnums` supplies, `Biome#translationKey()` using the key's namespace, and `EntityType#getEntityClass()` asking `ModdedEnums` (section 7). In `EntityTags` the two sets filled by constant name take the vanilla constants only (section 6) and are locked by `ModdedEnums`, which adds the mods' horses and minecarts by game class (section 7). They contain no Minecraft code. The build fails if a new Paper pin changes the shape of any of them (`docs/PORTING.md`).

### `Material` and `MaterialSetTag` rewrite

The same build step changes two more classes (ADR-029 Amendment A): `Material` gets a private constructor that takes the real key and `$values()` appends the constants `ModdedMaterials` supplies; `MaterialSetTag#getAllPossibleValues()` answers Paper's own constants only, so the name patterns of `MaterialTags` see the list Paper has. They contain no Minecraft code. The build fails if a new Paper pin changes the shape of either.

### Paper `reobf.tiny` (downloaded at run time, never shipped; ADR-017)

When a Spigot-mapped, NMS-granted plugin needs remapping, the server downloads the pinned Paper 1.21.1 dev-bundle (build 128, sha256 `d14c2c1773b15351f39fc78d8c0b4fa2131f04fc82bea90ea57f82fefac0a32e`, from `repo.papermc.io`, ADR-017 Amendment E) and keeps only its `data/mojang+yarn-spigot-reobf.tiny`, saved as `reobf.tiny` under `.eris/mappings/`. If that download fails (for example PaperMC pruned the snapshot), it falls back to the pinned Paper 1.21.1 build 133 Paperclip launcher (sha256 `39bd8c00b9e18de91dcabd3cc3dcfa5328685a53b7187a2f63280c22e2d287b9`, from `fill-data.papermc.io`), runs it once in patch-only mode in a short-lived child process, and keeps only the same `reobf.tiny` from the jar it builds; the launcher, its work directory and the patched jar are deleted afterwards. The file merges Mojang's official mappings with Spigot's names. Mojang's header says: "These mappings are provided "as-is" ... You may copy and use the mappings for development purposes, but you may not redistribute the mappings complete and unmodified." Eris does not redistribute it: it is not in the repository, the jar or any release; it exists only on the operator's machine, as Mojang's `server.txt` already does for NeoForge. Do not copy `.eris/mappings/` into a server distribution. Turn the stage off with `[plugins] remap-spigot = false`.


The bootstrap logs one WARN line when it first obtains the file: it names the source (PaperMC with the pinned URL and hash, or the local jar), says the file holds Mojang mappings that Mojang's licence does not allow to redistribute "complete and unmodified", that it stays in `.eris/mappings/` on this machine, and how to turn the stage off. `[plugins] remap-spigot-paper-jar = "<path>"` reads the file from a local Paper patched server jar, a dev-bundle zip or a Paperclip launcher (run once, patch-only, in a short-lived child process) instead; it is accepted only when the sha256 of the extracted `reobf.tiny` matches the pinned value (any Paper build carrying the identical file works), otherwise the download is used.

## Everything the jar ships

`distribution/src/notices/THIRD-PARTY-NOTICES` (with `licenses/` and the root `LICENSE`) is the list
that travels with the jar, one entry per component. `:distribution:verifyThirdPartyNotices`, part of
`check`, reads the built jar, nested jars included, and fails when a third-party jar or class has no
entry, when an entry is stale, when the pinned SHA-256 of `eris-spark.jar` or of a SNAPSHOT differs,
or when a first-party jar (the outer one or a nested one) holds a resource outside its allowlist, or
a class in an Eris package that the build did not compile, as merged dependency content would. It also
fails on a malformed marker line, an empty licence text, an entry whose section states no licence, and
two different jars of one name. It does not see a class relocated onto the name of a class Eris
compiles (names are compared, not bytes), nor what
is shaded inside a third-party jar: **review the nested components by hand on every bump**. No Mixin
jar ships; Mixin is downloaded by the NeoForge installer.

The inventory was taken from the built artifact on 2026-12-22.

| Licence | Shipped components |
|---|---|
| GPL-3.0 | paper-api 1.21.1-R0.1-SNAPSHOT (build 128); spark 1.10.124 (or later versions; spark-api MIT); the `MavenLibraryResolver` replacement; the `EntityType`, `Biome`, `EntityTags`, `Material` and `MaterialSetTag` rewrite |
| GPL-2.0 with exceptions | mysql-connector-j 8.4.0 |
| Apache-2.0 | commons-codec 1.16.0, commons-lang 2.6, commons-lang3 3.12.0, error_prone_annotations 2.18.0, guava 32.1.2-jre, failureaccess 1.0.1, listenablefuture, fastutil 8.5.6, gson 2.10.1, httpclient 4.5.14, httpcore 4.4.16, javax.inject 1, jcl-over-slf4j 1.7.36, json-simple 1.1.1, jspecify 1.0.0, jsr305 3.0.2, maven 3.9.6 (6 jars), maven-resolver 1.9.18 (7 jars), plexus-interpolation 1.26, plexus-utils 3.5.1, snakeyaml 2.2, sqlite-jdbc 3.46.0.0; in spark: async-profiler, byte-buddy-agent |
| MIT | adventure 4.17.0 (8 jars), examination 1.3.0, option 1.0.0, brigadier 1.2.9, checker-qual 3.33.0, joml 1.10.5, slf4j 2.0.9; in spark: bytesocks, Java-WebSocket, adventure |
| BSD-3-Clause | ASM 9.10.1 (3 jars), protobuf-java 3.25.1; in spark: ASM 9.7, protobuf-javalite |
| BSD-style with an extra clause | bungeecord-chat 1.20-R0.2-deprecated+build.18 |
| EPL-1.0 | org.eclipse.sisu.inject 0.9.0.M2 (repackages ASM 9.5 although its `about.html` says 9.2; BSD-3-Clause) |

## Downloaded at run time (never shipped)

Eris does not convey these; they arrive on the operator's machine from their publishers. The library
lists are the pinned NeoForge installer's `version.json` and `install_profile.json`, and
`META-INF/libraries.list` of the pinned `server.jar`. Licences are those the poms declare (followed
to parent poms) unless a repository is named.

| Download | Licence |
|---|---|
| Minecraft `server.jar` 1.21.1 itself | Minecraft EULA (proprietary) |
| Mojang libraries: authlib 6.0.54, logging 1.2.7 | **not established** (no licence in the pom, no public repository found) |
| datafixerupper 8.0.16; brigadier 1.3.10 | MIT (the Mojang/DataFixerUpper and Mojang/brigadier repositories; not read at these versions) |
| NeoForge 21.1.268 installer; neoforge, bus, coremods, mergetool, JarJar*, installertools, AutoRenamingTool, srgutils (both) | LGPL-2.1 |
| FML loader and earlydisplay 4.0.45 | LGPL-2.1 (`LICENSE.txt` of neoforged/FancyModLoader at `44982c69`) |
| modlauncher 11.0.5, bootstraplauncher 2.0.2 | LGPL-3.0 (`LICENSE` of the McModLauncher repositories at `901c6ea8` and `863489e5`) |
| night-config 3.8.3 | LGPL-3.0 |
| accesstransformers, securejarhandler, sponge-mixin 0.16.4, terminalconsoleappender, jopt-simple, slf4j 2.0.9, fastcsv, checker-qual, oshi-core 6.4.10 | MIT |
| netty 4.1.97.Final, lz4-java 1.8.0, fastutil 8.5.12, maven-artifact, typetools, commons-*, log4j 2.22.1, guava, failureaccess, listenablefuture, gson, noexception, plexus-utils, j2objc, jsr305, error_prone, opencsv | Apache-2.0 |
| jna and jna-platform 5.14.0 | LGPL-2.1-or-later or Apache-2.0 |
| joml 1.10.5 | MIT |
| ASM, antlr4-runtime, jline, SpecialSource | BSD |
| nashorn-core 15.4 | GPL-2.0 with the Classpath exception |
| neoform 1.21.1-20240808.144430 | pom: "All Rights Reserved, No redistribution." |
| Paper 1.21.1 dev-bundle 128 or Paperclip 133, only for NMS remapping (`reobf.tiny`, above) | GPL-3.0; the mappings also carry Mojang's terms |
| Libraries that plugins declare, from Maven Central or the operator's mirror | whatever each library states |

## Open questions for the owner

None of these was decided here, and nothing was removed, replaced or upgraded. Nobody involved is a
lawyer; "incompatible" below quotes the FSF's licence list (https://www.gnu.org/licenses/license-list.html)
or the licence's own words.

1. `bungeecord-chat` ships `mojang-translations/en_US.properties` ("(c) 2017 Mojang AB") and
   `en_us.json` ("(c) 2019 Mojang AB"): Mojang files inside the Eris jar, against ADR-011 ("no Mojang-derived text or data,
   ever"), and against the spirit of ADR-001 and CLAUDE.md, which speak of code.
2. The BungeeCord licence says "You may not use the software for commercial software hosting services
   without written permission from the author." That is a restriction GPL-3.0 does not have (its
   sections 7 and 10). paper-api depends on this jar.
3. `co/aikar/util/LoadingIntMap` in paper-api is headed "proprietary software and must not be
   redistributed without Starlis LLC's approval". Paper publishes the same class.
4. EPL-1.0 (sisu) is listed by the FSF as incompatible with the GPL.
5. Apache Software License 1.1 files are in plexus-interpolation and plexus-utils (FSF: incompatible
   with the GPL). plexus-utils also has the Indiana University Extreme! Lab licence (an
   acknowledgment clause; not on the FSF list under that name).
6. `javax.annotation.concurrent` in jsr305 is CC-BY 2.5. The FSF lists CC-BY 4.0 as compatible and
   advises against Creative Commons licences for software; it says nothing of 2.5 there.
7. Corresponding source for GPL binaries: only spark has a release archive. paper-api (its
   published sources jar) and mysql-connector-j (tag `8.4.0`) have pointers to their publishers' repositories.
   Decide whether releases should attach those archives too.
8. Eris (GPL-3.0-only, no linking exception) runs in one JVM with the proprietary Minecraft server.

Facts for questions 1 and 3: Paper ships both flagged items inside its own download. The Paperclip
launcher of Paper 1.21.1 build 133 (sha256 `39bd8c00...d287b9`) carries the same
`bungeecord-chat` jar (the translation files) and the same paper-api jar (`LoadingIntMap`, listed
there as `com.destroystokyo.paper:paper-mojangapi`), byte-identical to the ones in the Eris jar (checked by
SHA-256). This is a fact about Paper's distribution, not a conclusion about what Eris may do.
