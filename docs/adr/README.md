# Architecture decision records

Each significant decision gets one file: `NNN-short-title.md`, numbered in order and never renumbered. A superseded ADR stays in place with status `superseded by ADR-NNN`.

## Index

| ADR | Title | Status |
|---|---|---|
| [001](001-license.md) | Project licence | Accepted |
| [002](002-in-process-boot.md) | NeoForge runs in the bootstrap's process | Accepted (mechanism to confirm in F1) |
| 003 | Configuration and lock formats (`eris.toml`, `.eris/lock.json`) | Accepted in ARCHITECTURE.md §7, file pending |
| 004 | Paper API scope per phase; bootstrapper and registries; NMS/CraftBukkit policy | Open |
| 005 | Per-version strategy: copy-and-diverge + promotion into shared modules | Open |
| 006 | Reserved (former launcher packaging topic, obsolete since Eris became a single server jar) | — |
| [007](007-plugin-class-loading.md) | Plugin class loading | Accepted |
| [008](008-hybrid-events.md) | Hybrid event semantics | Accepted |
| 009 | Threading model | Open |
| 010 | Mixin policy | Draft in ARCHITECTURE.md §8.3 |

## Template

```markdown
# ADR-NNN: Title

- Status: proposed | accepted | superseded by ADR-NNN
- Date: YYYY-MM-DD

## Context
What forces the decision, with sources.

## Options
1. ...
2. ...

## Decision
What was chosen and why.

## Consequences
What changes, what it costs, what must be verified.
```
