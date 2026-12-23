# Release checklist

Steps that are not part of `./gradlew build` and must be done for every Eris release.

1. `./gradlew build` and `:versions:mc-1.21.1:platform:runGameTestServer` green (twice).
2. `:testkit:systemTest` green, in particular `SparkBundledTest`, `ParityTest` and
   `DistributionContentsTest` (they run with the shipped default, bundled spark on).
3. `:testkit:perfTest --tests '*SparkPerfTest' -Deris.perf.runs=5`: the bundled spark stays within
   the performance budget.
4. `:testkit:systemTest --tests '*TestPackTest' -Deris.test.pack=<repo>/local/testpack` (the pack ships its own spark:
   the bundled copy must step aside).
5. **Stripped test pack run of the bundled copy (ADR-021):** boot the pack of `testkit/testpack` with the spark jar
   removed from `mods/` and no `eris.toml`; it must reach `Done (`, show `bundled spark <v> enabled`
   once, one `spark` in the mod list, `spark tps` must answer and the log must have no new WARN or
   ERROR against the same pack on official NeoForge with the same spark jar in `mods/`.
6. `./gradlew :distribution:sparkSourceArchive`; attach `spark-<commit>-source.zip` and its
   `.sha256` to the GitHub release next to the Eris jar (GPL-3.0 section 6, `docs/THIRD-PARTY.md`).
7. If the spark version changed: `release.json`, `docs/THIRD-PARTY.md` and the notices change
   together (ADR-021 decision 8).
8. **mysql-connector-j 8.4.0 (ADR-026):** the owner's licence confirmation is recorded; the
   `docs/THIRD-PARTY.md` row is present; `LICENSE` and `README` are inside the shipped jar
   (`DistributionContentsTest`); the jar's SHA-256 equals the one in Paper's `libraries.list`
   (`d77962877d010777cff997015da90ee689f0f4bb76848340e1488f2b83332af5`); the release notes carry
   the upstream source pointer (https://github.com/mysql/mysql-connector-j, tag `8.4.0`).

