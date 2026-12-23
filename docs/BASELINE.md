# Baseline

Measured by `./gradlew :testkit:perfTest -Deris.perf.runs=5` (`PerfBaselineTest`). Re-measure on the same machine before comparing any later number; a number without its baseline means nothing.

## Setup

| Item | Value |
|---|---|
| Date | 2026-12-19 |
| Machine | AMD Ryzen 7 7800X3D (8 cores, 16 threads), 31 GB RAM, Windows 11 Pro |
| JDK | Oracle HotSpot 21.0.5+9-LTS, `-Xms3G -Xmx3G` for every boot |
| Server | NeoForge 21.1.268, Minecraft 1.21.1, `online-mode=false`, `view-distance=6`, `simulation-distance=4`, seed `eris-test` |
| Mods | the 23 jars of `testkit/src/main/resources/fixtures/stress-mods.tsv` (16 mods plus 7 required libraries; list below) |
| Eris | `0.1.0-SNAPSHOT`, platform loaded, no plugins (none exist yet) |
| Official | `java @user_jvm_args.txt @libraries/.../win_args.txt nogui` from the same installed runtime |
| Runs | 5 per mode, interleaved (the order alternates each round), same directory, one warm-up boot before measuring |
| Boot time | process start to the `Done (...)! For help` line, wall clock (includes JVM start and the Eris bootstrap) |
| Idle MSPT | after 20 s settle, 5 samples 4 s apart of the overall `ms/tick` of `neoforge tps`, averaged per run |

## Result

Mean +/- sample standard deviation over the 5 runs (min, max).

| Metric | Official NeoForge | Eris | Difference |
|---|---|---|---|
| Boot (s) | 22.606 +/- 0.334 (22.233 - 22.904) | 22.457 +/- 0.275 (22.021 - 22.762) | -0.15 s (budget: at most +2 s) |
| Idle MSPT (ms) | 0.190 +/- 0.038 (0.122 - 0.213) | 0.206 +/- 0.006 (0.198 - 0.213) | +0.016 ms (within noise; budget: max(t * SE_diff, 1 %)) |

Raw per-run values (boot s, MSPT ms):

- Official: (22.780, 0.213) (22.857, 0.204) (22.904, 0.122) (22.254, 0.206) (22.233, 0.203)
- Eris: (22.412, 0.205) (22.021, 0.198) (22.576, 0.210) (22.516, 0.205) (22.762, 0.213)

Reading the numbers:

- Boot: Eris is not slower; the difference is smaller than one standard deviation. The in-process launch adds no measurable cost on top of the official launch.
- MSPT: the server is idle, so the value is about 0.2 ms and dominated by the mods' own ticking. One official run (0.122 ms) is an outlier that widens its spread; without it both modes agree to 0.01 ms. This test cannot see a per-tick cost that appears only with players or plugins; those need their own scenarios (JMH `-prof gc` for hot paths, a bot-driven load run) in later phases.
- The directory was warmed up in Eris mode, so the official runs load a world that remembers the `eris` mod and log one extra NeoForge WARN about it. This does not affect timing.

## Hot paths (JMH)

Measured by `./gradlew :benchmarks:jmh` (JMH 1.37, `-prof gc`, 2 forks x 5 warm-up x 5 measured iterations of 1 s, average time per operation). Scores are the mean over the 10 measured iterations with JMH's 99.9 % confidence half-width (`+/-`); `gc.alloc.rate.norm` is bytes allocated per operation.

| Item | Value |
|---|---|
| Date | 2026-12-19 |
| Machine | AMD Ryzen 7 7800X3D, Windows 11 Pro |
| JDK | the Gradle toolchain for Java 21 (JetBrains Runtime 21.0.7+9) |
| Load | NOT a quiet machine: the author's modded Minecraft client and an ATM10 play server were running (limited free RAM, the 7800X3D was mostly idle). The absolute nanoseconds are indicative; the 0 B/op results do not depend on load. |

| Benchmark | Parameter | ns/op | B/op |
|---|---|---|---|
| `HookPointBenchmark.hasSubscribers` | 0 / 1 / 8 subscribers | 0.500 +/- 0.016 / 0.497 +/- 0.004 / 0.499 +/- 0.006 | < 0.0001 |
| `HookPointBenchmark.guardedFire` | 0 subscribers | 0.552 +/- 0.003 | < 0.0001 |
| `HookPointBenchmark.guardedFire` | 1 / 8 subscribers | 2.060 +/- 0.031 / 6.155 +/- 0.030 | < 0.001 |
| `HookPointBenchmark.guardedBuildAndFire` | 0 subscribers | 0.560 +/- 0.006 | < 0.0001 |
| `HookPointBenchmark.guardedBuildAndFire` | 1 / 8 subscribers | 2.437 +/- 0.056 / 7.461 +/- 0.064 | < 0.001 (1) |
| `EventBusBenchmark.hasListeners` | 0 / 1 / 8 listeners | 2.003 +/- 0.040 / 2.003 +/- 0.040 / 2.002 +/- 0.016 | < 0.0001 |
| `EventBusBenchmark.post` | 0 listeners | 2.132 +/- 0.024 | < 0.0001 |
| `EventBusBenchmark.post` | 1 / 8 listeners | 50.493 +/- 0.452 / 404.859 +/- 3.576 | < 0.01 |
| `EventBusBenchmark.postByInstance` | 0 / 1 / 8 listeners | 2.140 +/- 0.016 / 50.678 +/- 0.247 / 405.264 +/- 2.301 | < 0.01 |
| `FailureBoundaryBenchmark.invoke` | success path | 50.907 +/- 0.252 | < 0.01 |
| `FailureBoundaryBenchmark.invokeWithContextLoader` | success path | 55.247 +/- 0.464 | < 0.01 |
| `FailureBoundaryBenchmark.run` | success path | 50.830 +/- 0.384 | < 0.01 |
| `SchedulerBenchmark.idleTick` | no tasks | 4.301 +/- 0.022 | < 0.0001 |
| `SchedulerBenchmark.repeatingTaskTick` | one repeating task due | 57.193 +/- 2.198 | 56.000 +/- 0.001 |
| `AllocationControl.allocates` | deliberate allocation | 2.303 +/- 0.036 | 16.000 +/- 0.001 |

Reading the numbers:

- Every path a server without plugins takes (0 subscribers, 0 listeners, idle scheduler tick) allocates nothing: the budget "event dispatch without listeners: 0 allocations" holds. The gate (`:benchmarks:allocationGate`) passed with at most 0.00035 B/op (`FailureBoundary`, the highest) and saw the control at 16 B/op.
- (1) The 1- and 8-subscriber `guardedBuildAndFire` shows no allocation because the JIT removes the event through escape analysis once `fire` and the handlers are inlined; with megamorphic handlers in a real server the event is allocated. The 0-subscriber result does not depend on that: the event is built behind the guard.
- A tick with a repeating task due allocates 56 B (the `ArrayList` of due tasks that `Scheduler#tick` creates). That is not on the idle path and is not gated; it is the first thing to look at if a plugin-heavy server shows scheduler garbage.
- The `EventBus` path costs about 50 ns per listener (the `FailureBoundary` timing, clock reads and context class loader switch), which is the price of the isolation guarantees.

## Gate

The gates are defined in ARCHITECTURE section 10 and enforced by code, not by reading this file:

- `PerfBudget` (unit-tested with injected numbers, `PerfBudgetTest`) judges `PerfBaselineTest` and `Atm10PerfTest`: boot at most +2 s; idle MSPT at most `max(t * SE_diff, 1 % of the official mean)` above official, with `SE_diff = sqrt(SE_official^2 + SE_eris^2)` and `t` the Student-t 97.5 % quantile for `min(n) - 1` degrees of freedom (no absolute floor); at least 3 runs per mode. The verdict is written to `testkit/build/reports/system/perf-budget.{json,md}` (`atm10-perf-budget.*` for ATM10).
- `ParityTest` asserts log parity only; it has no boot-time check, because a single boot of each mode varies by seconds under machine load (a 5 s threshold failed at 5.02 s and 6.5 s and passed on rerun). Boot time is gated only through `PerfBudget`.
- `:benchmarks:allocationGate` (JMH `-prof gc`) and `IdlePathsAllocationTest` (`ThreadMXBean`, in `check`) hold every idle hot path to at most 0.01 B/op (nightly, JMH) and 1 B/op in at least one of five rounds (every build, a robustness margin; a real regression is at least 16 B/op). A red perf nightly must be re-measured on a quiet machine before acting on it.
- All of it runs nightly (`.github/workflows/nightly.yml`); ATM10 stays manual.

Tighter gates on a loaded server wait for a bot-driven load scenario.

## Stress set

Mods (Modrinth, NeoForge 1.21.1, latest release at pin time): Mekanism, Applied Energistics 2, Create, Farmer's Delight, Biomes O' Plenty, Waystones, Sophisticated Backpacks, Ars Nouveau, Terralith, Tectonic, Architectury API, Cloth Config, Curios, GeckoLib, Supplementaries, Refined Storage.

Libraries they require, pinned so the set resolves: GuideME, GlitchCore, TerraBlender, Balm, Sophisticated Core, Lithostitched, Moonlight Lib.

Botania has no NeoForge 1.21.1 file on Modrinth and the Immersive Engineering slug did not resolve there, so neither is in the set. File URLs and SHA-512 are pinned in the fixture file; jars are downloaded into `local/systemtest/cache/mods` and never committed.

## ATM10 (real server pack)

Historical: the tests now run on the smaller pack of `testkit/testpack` (`TestPackTest`, `TestPackPerfTest`, `-Deris.test.pack`), which has no recorded baseline yet; the commands below are the ones of that time.

Measured on 2026-12-19 on the same machine as above, with the ATM10 server files 8.8 (468 jars, NeoForge 21.1.268, Minecraft 1.21.1). The pack is never committed: it is extracted into the gitignored `local/atm10-official` and `local/atm10-eris` and the tests are opt-in (`-Deris.test.atm10=<dir>`, skipped otherwise).

| Item | Value |
|---|---|
| Installer | the pack's `neoforge-21.1.268-installer.jar`, SHA-1 `616fbe33217edd12e7a74b0264176efa831a1cdd`, equal to `versions/mc-1.21.1/release.json` |
| JDK | JetBrains Runtime 21.0.7+9-b895.130 (the Gradle toolchain of this machine; the table above used Oracle 21.0.5) |
| JVM arguments | the pack's `user_jvm_args.txt` for both servers: `-Xms4G -Xmx8G`, G1 with `AlwaysPreTouch`, `MaxGCPauseMillis=200`, `G1NewSizePercent=30`, `G1HeapRegionSize=8M`, `InitiatingHeapOccupancyPercent=15` and the rest of the file (official reads it through `@user_jvm_args.txt`; Eris is given the same arguments) |
| Server | `server.properties` generated by the testkit (the pack ships none): `online-mode=false`, a free port chosen per test run (`eris.test.port` overrides it), seed `eris-test`, `view-distance=6`, `simulation-distance=4`, `max-tick-time=-1` |
| Directories | one extraction per mode, each booted twice before any measured boot (Moonlight and Sawmill cache generated packs on the first boot and take the cached path afterwards, which changes the log) |
| Boot time | process start to `Done (...)! For help` |
| MSPT | overall ms/tick of `neoforge tps`; idle = 5 samples 4 s apart after a 30 s settle; soak = one sample every 30 s |

### Boot and idle MSPT (`Atm10PerfTest`, 5 interleaved rounds)

Command: `./gradlew :testkit:perfTest --tests '*Atm10PerfTest' -Deris.test.atm10=<dir> -Deris.perf.runs=5`.

| Metric | Official NeoForge | Eris | Difference |
|---|---|---|---|
| Boot (s) | 74.644 +/- 1.629 (72.452 - 76.488) | 75.453 +/- 2.334 (72.591 - 78.895) | +0.81 s (budget: at most +2 s) |
| Idle MSPT (ms) | 0.666 +/- 0.033 (0.640 - 0.722) | 0.672 +/- 0.016 (0.655 - 0.691) | +0.006 ms (within noise) |

Raw (boot s, MSPT ms), in round order: official (75.7, 0.640) (72.5, 0.651) (73.6, 0.664) (75.1, 0.652) (76.5, 0.722); Eris (78.9, 0.656) (76.3, 0.655) (72.6, 0.682) (74.7, 0.691) (74.8, 0.675). Eris boots second in rounds 0, 2 and 4 and first in 1 and 3; the second position is not slower (75.4 s against 75.5 s).

### Acceptance run (`Atm10Test`, 10 minute soak per run)

Command: `./gradlew :testkit:systemTest --tests '*Atm10Test' -Deris.test.atm10=<dir>` (about 36 minutes once the directories are warmed up). Final run:

| Run | Boot (s) | Idle MSPT (ms) | Soak MSPT (ms, 20 samples) | Vanilla join |
|---|---|---|---|---|
| official | 75.0 | 0.683 +/- 0.130 | 0.455 +/- 0.020 (0.422 - 0.492) | refused |
| Eris, no plugins | 73.4 | 0.645 +/- 0.102 | 0.480 +/- 0.034 (0.421 - 0.551) | refused |
| Eris + hello plugin | 76.1 | 0.664 +/- 0.100 | 0.492 +/- 0.058 (0.418 - 0.713) | refused |

The `/eris` command tree (`eris`, `version`, `plugins`, `status`: four nodes) is registered even when no plugin is loaded; this is an intended deviation from official and the only line `Atm10Test` corrects by a constant (FTB Ranks' command-node count). The noise masks apply only under `LogNormalizer.Profile.MODPACK`, used by `Atm10Test`; the other parity tests use `STRICT`.

Parity: after the masks listed in ARCHITECTURE section 10 and the four `/eris` command nodes, the Eris boot has 0 extra and 0 missing lines and no new WARN/ERROR (the official boot alone logs 707 WARN/ERROR events; the pack is noisy and Eris adds none). The plugin boot adds exactly the plugin's own three lines. No Mixin failure signature, no crash report, exit code 0 on all three runs, `/eris status` reports `MinecraftServerMixin -> net.minecraft.server.MinecraftServer`.

Reading the numbers:

- The soak is idle: no player is connected, so player-driven code paths (chunk loading around a player, entity ticking near one) are not exercised. MSPT spread between two runs of the same server (about 0.03 ms on the soak mean) is larger than the spread inside one run, so `Atm10Test` only checks that every soak sample is far below the 50 ms tick and does not drift upward; the budget against official is gated by the interleaved `Atm10PerfTest`.
- The vanilla-protocol join is refused identically by official NeoForge and by Eris (`Disconnected during configuration`, after the `neoforge:register` channel exchange): ATM10 needs its mods on the client, so a real join is not possible with the minimal client. The test asserts Eris answers like official; a join with a modded client is left to a manual check.
- Single boots inside `Atm10Test` ranged from 73.4 to 77.0 s for Eris and 74.6 to 77.0 s for official on the last three runs, with two outliers on Eris (82.6 s and 85.9 s) in earlier runs of the same test that the interleaved perf run did not reproduce. For the 85.9 s boot (the one analysed in its log) the time was lost inside mod loading, after ModLauncher started (first log line to `Done` took 84 s against 75 s), not in the JVM start or the Eris bootstrap; the 82.6 s boot was not analysed. They are reported rather than excluded; the 5-round perf run is the number to quote.
- The perf run overlapped briefly with a Gradle compile and test of `:testkit` on the same machine (a few seconds of CPU load in one or two of the ten boots); its spread is not larger than the other runs.
