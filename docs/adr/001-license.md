# ADR-001: Project licence

- Status: **accepted**
- Date: 2026-12-19

## Context

Eris is open source and implements the Paper API, which derives from the Bukkit API, licensed under GPLv3. NeoForge is LGPL-2.1; Mixin is MIT. Plugins loaded by Eris compile against the Paper API.

## Options

1. **GPL-3.0:** compatible with the Paper API and with the LGPL/MIT/Apache dependencies; removes any doubt about derivative works.
2. A permissive licence (MIT/Apache-2.0): simpler for third parties, but risks a conflict with the GPLv3 of the implemented API.

## Decision

**GPL-3.0** for the whole repository.

## Consequences

- A `LICENSE` file with the official GPL-3.0 text (gnu.org) and an SPDX header `GPL-3.0-only` in every source file, starting in F0.
- Third-party code only enters with a compatible licence and its origin recorded in an ADR.
- The distributed jar holds no Mojang code; vanilla is downloaded from the official source on first boot.
