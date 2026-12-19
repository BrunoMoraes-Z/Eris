# ADR-015: Modded items/blocks in the Paper API and world naming

- Status: accepted (user decisions 2026-12-19, questions 1 and 2)
- Date: 2026-12-19
- Relates to: roadmap M2, M3, guard-rail G6

## Context

Paper's `Material` is a fixed enum in the API jar; NeoForge worlds contain modded items, blocks and dimensions. Arclight-style hybrids extend the enum at runtime (`ArclightEnumExtender`; mechanism **[inferred from class names]**, [repo tree](https://github.com/IzzelAliz/Arclight/tree/CelestialSpring/arclight-common/src/main/java/io/izzel/arclight/common/mod/util/remapper), per roadmap 4.3).

## Decision

1. **Modded content, stage 1**: `Material` stays the vanilla enum. Modded items and blocks are exposed through a parallel key-based API: `ItemStack`/`BlockData` carry a `NamespacedKey`, and Eris offers `ErisItems.type(NamespacedKey)` and `ItemType`/`BlockType` registry access (Paper 1.21.1 `Registry`/`ItemType` where present: **verify what exists in the API jar**). A modded item appears as a documented placeholder `Material` with the real key readable through `ItemStack#getType()` plus `ErisItems.keyOf(stack)`; it never silently becomes `AIR` and is never rewritten on round trip (item-loss rule, roadmap M3).
2. **Stage 2 (later, opt-in)**: runtime extension of `Material` by ASM on classes Eris itself loads in the plugin layer (allowed, not FML internals); off by default, enabled in `eris.toml`; recorded in a follow-up ADR when scheduled.
3. All Material to key conversions go through one `MaterialMapping` class (G6).
4. **World naming**: vanilla `minecraft:overworld`, `minecraft:the_nether`, `minecraft:the_end` are `world`, `world_nether`, `world_the_end`. Any other dimension is `namespace_path` (`:` replaced by `_`, and `/` in paths by `_`; collisions get a short hash suffix). `World#getKey()` returns the real dimension key; bridges use the key, never the name (ARCHITECTURE 9.2). Names are stable per dimension key.

## Consequences

- EssentialsX/GriefPrevention work with vanilla items first; plugins that need to name modded items use the key API (they need to be written for Eris) until stage 2.
- Naming matches Paper saves for vanilla worlds; a collision policy is needed for odd paths (test in M2).
