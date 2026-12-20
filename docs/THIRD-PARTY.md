# Third-party components

Policy: ADR-011 (tiers) and ADR-021 (bundled spark). Eris is GPL-3.0-only (ADR-001). The jar never
contains Mojang code. Every third-party binary that Eris conveys is listed here with its origin,
pinned hash and licence, and the build verifies the hash.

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
  fails on any difference (`./gradlew :distribution:fetchSpark`).
- Shaded inside the jar (coordinates from `spark-common/build.gradle` at the pinned commit),
  relocated under `me.lucko.spark.lib.*`: `tools.profiler:async-profiler:3.0` (with the native
  libraries), `org.ow2.asm:asm:9.7`, `net.bytebuddy:byte-buddy-agent:1.14.17`,
  `com.google.protobuf:protobuf-javalite:4.28.2`, `me.lucko:bytesocks-java-client` (with
  Java-WebSocket) and net.kyori adventure components. Their licences (believed Apache-2.0,
  BSD-3-Clause and MIT) were **not verified** here. The jar carries no `LICENSE` or `NOTICE` file,
  and spark's source tree is not known to carry the NOTICE texts either. **Open item for the
  project owner:** decide whether async-profiler, byte-buddy and the others need their notices to
  travel with the binary, and add them to `THIRD-PARTY-NOTICES` if so.
- The jar's `THIRD-PARTY-NOTICES` resource carries the copyright lines (from spark's `HEADER.txt`),
  the GPLv3 pointer, the coordinates of the shaded components and the source location.

### Corresponding source (GPL-3.0 section 6)

Each Eris release attaches the upstream source archive of the pinned commit as a release asset next
to the Eris jar. Produce it with:

```
./gradlew :distribution:sparkSourceArchive
```

It writes `distribution/build/release/spark-<commit>-source.zip` and a `.sha256` file; attach both
to the GitHub release. The legal confirmation that this route satisfies section 6 belongs to the
project owner (ADR-021).

### Updating spark

A bump changes `versions/mc-1.21.1/release.json` (`spark`), this file and the notices in one pull
request, re-runs the parity, step-aside and ATM10 tests, and cites the Modrinth version page. No
spark build newer than 1.10.124 exists for Minecraft 1.21.1.

## Added with milestone M4

- GriefPrevention 16.18.5 and ChestShop 3.12.2 are downloaded by the test harness into `local/cache/service-plugins`, verified by SHA-256, used as black boxes and never redistributed (ADR-011 tier C).
- ASM 9.7.1 (`org.ow2.asm:asm`, BSD-3-Clause per the artifact's pom) is in the plugin layer as a dependency of paper-api and is used by the legacy API rewriter (ADR-024). It is a binary dependency of the layer jars, which carry their own hashes in `layer.sha256`.
- sqlite-jdbc 3.46.0.0 (`org.xerial:sqlite-jdbc`, Apache-2.0 per the jar's pom; the embedded SQLite engine is in the public domain, https://www.sqlite.org/copyright.html) is in the plugin layer for plugins that open a SQLite database, as on Paper (ADR-007 amendment). The mysql connector Paper also ships is deliberately not included (GPL-2.0 with a FOSS exception, compatibility not decided).
  The jar is shipped unmodified (a data file of the plugin layer, hash in `layer.sha256`) with its own `META-INF/maven/org.xerial/sqlite-jdbc/LICENSE` (Apache-2.0) and `LICENSE.zentus` retained. `LICENSE.zentus` is the BSD notice of the driver code it descends from: "Copyright (c) 2006, David Crawshaw. All rights reserved.", redistribution permitted with the copyright notice, the conditions and the disclaimer reproduced, which the retained file does.
