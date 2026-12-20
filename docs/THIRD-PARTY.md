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
- Modrinth publishes the same file as version `1.10.124-neoforge` (sha512 `f86ce34f...4ed`, sha1
  `9430cc2a...fae6`); the build downloads it, compares SHA-256 and size with `release.json` and
  fails on any difference (`./gradlew :distribution:fetchSpark`).
- Shaded inside the jar, not separately listed: async-profiler natives (Apache-2.0), byte-buddy
  (Apache-2.0), ASM (BSD-3-Clause), protobuf-java (BSD-3-Clause), adventure (MIT), bytesocks client
  (MIT), relocated under `me.lucko.spark.lib.*`. The jar carries no `LICENSE` or `NOTICE` file of
  its own; whether async-profiler or byte-buddy require a NOTICE to travel with a binary is not
  verified (open item).
- The jar `THIRD-PARTY-NOTICES` resource carries the copyright line, the GPLv3 pointer and the
  source location.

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
