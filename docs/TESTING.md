# Testing

What to run when is in CLAUDE.md ("Test scope"). This page says how to run a scope.

## Areas

Every GameTest class and system test class has one area in `testkit/test-areas.properties`.
`TestAreasTest` (part of `:testkit:test`, so of `build`) fails on a class without one. A new class
goes into the file in the same change. GameTest classes are named `*GameTests` and their method
names are unique across classes.

| Area | Covers | Neighbours (added by `+`) |
|---|---|---|
| `items` | item entities, entities, drops, death, dispensers | `inventory`, `blocks`, `events` |
| `inventory` | inventories, views, hoppers | `items`, `players` |
| `blocks` | blocks, fire, fluids, world protection, chunk reads | `items`, `worlds`, `events` |
| `players` | players, join and login, movement, plugin messaging | `inventory`, `commands`, `worlds`, `runtime`, `events` |
| `events` | plugin events and mod vetoes | `items`, `blocks`, `players` |
| `commands` | commands and permissions | `players`, `runtime` |
| `worlds` | worlds and level events | `blocks`, `players` |
| `runtime` | plugin runtime, NMS, ProtocolLib, libraries | `commands`, `players` |
| `parity` | boot, parity, Mixin audit, no-plugin allocation | none |
| `pack` | test pack (needs `-Deris.test.pack=<dir>`) | none |

## Commands

Two properties select what runs, because the two kinds of test cost very different amounts:

- `-Peris.scope=<area>` picks **GameTests** (seconds). `<area>` is that area only (while developing);
  `<area>+` adds its neighbours, one level (before main). Commas combine areas.
- `-Peris.differentials=<Class>,<Class>` picks **system tests** (1 to 10 minutes each, real
  servers). Name the ones that exercise the change. A scope never adds any.

Each property narrows only its own kind of test, so `scopedTest` runs:

| Properties given | GameTests | System tests |
|---|---|---|
| neither (the daily regression) | all | all |
| `-Peris.scope` only | the scope's | none |
| `-Peris.differentials` only | **all** | the named ones |
| both | the scope's | the named ones |

To run only some system tests, without GameTests, use
`./gradlew :testkit:systemTest -Peris.differentials=<Class>`.

```
# While developing: GameTests of the area, plus the differential of the change
./gradlew scopedTest -Peris.scope=blocks -Peris.differentials=PistonDisableDifferentialTest

# Before main: the neighbours too, same differentials
./gradlew build scopedTest -Peris.scope=blocks+ -Peris.differentials=PistonDisableDifferentialTest

# GameTests only (the second task holds the allocation measurements)
./gradlew :versions:mc-1.21.1:platform:runGameTestServer :versions:mc-1.21.1:platform:runAllocationGameTestServer -Peris.scope=items
```

A task with nothing selected is skipped. A scoped GameTest run logs
`Test scope: N GameTests selected`. `:testkit:perfTest` follows the same rules as the system tests.
`--tests` narrows further.

Unit tests, contract tests and architecture rules are not scoped: `build` runs them all.

## Merging a branch with new test classes

Add each new class to `testkit/test-areas.properties`. Some unmerged classes already have a
reserved entry there; a reserved name without a file is allowed.

## Measured

GameTests only (plus `:testkit:test`), one run each on one Windows development machine with a warm
Gradle build and `--no-daemon` (2026-12-24). Single samples, for orientation, not a baseline.

| Scope | GameTests | GameTest server time | Whole Gradle run |
|---|---|---|---|
| `items` | 110 | 5 s | 30 s |
| `items+` | 367 | 32 s | 56 s |
| none, at commit `bb9c8663` | 630 + 20 allocation | 94 s + 12 s | 164 s |

System test classes took up to 627 s each on 2026-12-24, so `players+` with its system tests was
close to the full run. That is why a scope no longer selects them.
