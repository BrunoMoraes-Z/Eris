# ADR-011: Licence and third-party code reuse policy (Paper, Bukkit, CraftBukkit, Spigot)

- Status: accepted (direction delegated by the user on 2026-12-19: "best strategy for development speed and maintainability"); items marked "needs a lawyer" are not decided by this ADR
- Date: 2026-12-19
- Relates to: ADR-001 (Eris is GPL-3.0-only), CLAUDE.md rule "no Mojang code in the jar", docs/PLUGIN-ROADMAP.md section 4.3

Evidence tags: **[verified]** read at the cited source on 2026-12-19; **[inferred]** not re-read, verify before relying on it.

## Context

- Paper is "licensed under the GNU General Public License version 3" and "inherits its licensing from the included upstream projects" (Spigot, Bukkit, CraftBukkit). Authors not otherwise listed "should be presumed to have released their work under the original GPL license"; contributors who chose MIT are listed by name in the file. No per-file exceptions are described there. **[verified]** [Paper LICENSE.md](https://github.com/PaperMC/Paper/blob/main/LICENSE.md)
- `paper-api/LICENCE.txt` is the GPL version 3 text. **[verified]** [LICENCE.txt](https://raw.githubusercontent.com/PaperMC/Paper/main/paper-api/LICENCE.txt)
- Bukkit (API) was GPL and CraftBukkit was LGPL; separate components. **[verified]** [Wikipedia: Bukkit](https://en.wikipedia.org/wiki/Bukkit) (LGPL version number: **[inferred]**, v3).
- In September 2014 a Bukkit contributor (Wolvereness) filed a DMCA notice with GitHub claiming that Bukkit contained proprietary Mojang code; Bukkit was effectively shut down. Spigot returned by distributing build tools that patch a local copy instead of binaries. **[verified]** [Wikipedia: Bukkit](https://en.wikipedia.org/wiki/Bukkit). The `Bukkit/CraftBukkit` repository still answers HTTP 451 "Unavailable For Legal Reasons" when fetched on 2026-12-19 (observed, cause **[inferred]**: that takedown).
- Eris is GPL-3.0-only (ADR-001), so GPL-3.0 code is licence-compatible. The real hazards are (a) Mojang code embedded in CraftBukkit/Spigot/Paper server patches and (b) mapping files with their own terms.

## Options

1. **Pure clean room**: never copy any Paper/Bukkit/CraftBukkit text; slowest, and unnecessary for the API side, which is already GPL-3.0 and is consumed unmodified as a dependency.
2. **Fork/patch CraftBukkit like Arclight/Youer/Mohist**: fastest to parity, but requires Mojang-derived code or patches over it; rejected by CLAUDE.md and the 2014 history.
3. **Tiered policy** (chosen): reuse GPL-3.0 *API-side* code freely with provenance; keep everything that touches `net.minecraft` clean-room; no Mojang-derived text or data, ever.

## Decision

Tiered policy.

**Tier A: Paper/Bukkit API artifacts used as-is (already the case).** The published `paper-api` jar is a dependency, loaded unmodified. No copying involved.

**Tier B: copying GPL-3.0 code with no Minecraft dependency is allowed**, under all of:
1. Source is a file in `paper-api` or Paper's non-Minecraft Java code whose imports contain no `net.minecraft`, `com.mojang` (except Brigadier/Adventure-style libraries with their own licences), and no `org.bukkit.craftbukkit`.
2. A provenance header in the Eris file: origin repo, path, commit hash, original licence, and the sentence "modified for Eris". Original copyright notices are kept. Example:
   `// Derived from PaperMC/Paper paper-api <path> @ <commit>, GPL-3.0; modified for Eris.`
3. A row in `docs/THIRD-PARTY.md` (created with the first copy) listing file, origin, commit, licence.
4. Files known to be MIT (listed contributors in LICENSE.md) are still treated as GPL-3.0 here; we do not rely on per-file MIT status because the file gives names, not paths.
5. Prefer calling the API jar's class over copying it; copy only when we must change behaviour.

**Tier C: Minecraft-facing behaviour (CraftBukkit-named classes, NMS access, event firing, anything that reads or writes game state) is clean room.**
1. Implementation agents must not read, paste, port or "translate" CraftBukkit, Spigot or Paper server patches (CraftBukkit source is also not obtainable in the original repository, see above).
2. Allowed inputs: published API Javadoc, the public `paper-api` jar, the bytecode of plugins (what members they actually call, via `javap`), documented behaviour, black-box differential tests against a pinned Paper jar (user decision 2026-12-19: a pinned Paper 1.21.1 jar may be downloaded in CI), NeoForge/Minecraft public behaviour tested at runtime.
3. We reimplement signatures plugins call, never method bodies; new CB-layer classes carry an `Eris clean-room` header with no upstream reference.
4. The differential test jar is downloaded at test time, never committed, never redistributed.

**Tier D: forbidden everywhere.** Decompiled or deobfuscated Minecraft source; Mojang or Spigot patch hunks; mapping files in the repo or in the jar (Mojang official mappings, Spigot `BuildData`/Paper mappings) until a separate ADR records the file's licence (relevant to the optional remapper, ADR-017). Mixin targets use names Mojang-mapped at runtime by NeoForge itself and are not copied from a mapping file.

**Enforcement.** `eris-reviewer` checks each PR for: provenance header on any file containing "Derived from", absence of `net.minecraft` in Tier B files, no files under `third_party/` without a THIRD-PARTY row. An architecture rule rejects `org.bukkit.craftbukkit` source files that lack the `Eris clean-room` marker (comment lint in `architecture-rules`).

## Consequences

- Speed: the Paper API side (the large part of M1-M6) can reuse upstream logic that has no Minecraft dependency (permission and plugin-manager helpers, `Material`-independent utilities) instead of re-deriving it.
- Maintainability: provenance headers and THIRD-PARTY give a mechanical audit trail if a licence question arises.
- Cost: CB layer and NMS adapters are written from plugin call sites and differential tests, which is slower than porting; accepted deliberately.
- Docs to update when this is accepted by the architect: ARCHITECTURE section 1/17 note on code reuse; CLAUDE.md rule line (another agent owns those files today, not edited here).

## Needs a lawyer or the user (not decided here)

1. Whether re-implementing a third-party API's *signatures* (class and method names of `org.bukkit.craftbukkit.*`, `net.minecraft.*` members as plugins call them) is acceptable for a GPL project. Practice in the hybrid ecosystem and recent US case law (Google v. Oracle, 2021, **[inferred]**) point to yes, but this is a legal judgement.
2. The licence terms of Mojang's official mappings and of Spigot's `BuildData` mappings before any remapper ADR (ADR-017). Not verified in this pass.
3. Trademark: shipping classes named `org.bukkit.craftbukkit.*` and the product string "Paper" in version output (`git-Paper-...` compatibility, roadmap G8). Compatibility need versus naming rights.
4. Whether the 2014 history makes downloading Paper in CI (a Mojang-derived patched server) acceptable for tests; we only run it locally in CI and never ship it, but the posture is the user's.
