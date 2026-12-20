# ADR-015: Modded items/blocks in the Paper API and world naming

- Status: accepted, amended by ADR-029 (proposed): decision 2 changes only when ADR-029 is accepted (user decisions 2026-12-19, questions 1 and 2; amendment 2026-12-20)
- Date: 2026-12-19
- Relates to: roadmap M2, M3, guard-rail G6

## Context

Paper's `Material` is a fixed enum in the API jar; NeoForge worlds contain modded items, blocks and dimensions. Arclight-style hybrids extend the enum at runtime (`ArclightEnumExtender`; mechanism **[inferred from class names]**, [repo tree](https://github.com/IzzelAliz/Arclight/tree/CelestialSpring/arclight-common/src/main/java/io/izzel/arclight/common/mod/util/remapper), per roadmap 4.3).

## Decision

1. **Modded content, stage 1**: `Material` stays the vanilla enum. Modded items and blocks are exposed through a parallel key-based API: `ItemStack`/`BlockData` carry a `NamespacedKey`, and Eris offers `ErisItems.type(NamespacedKey)` and `ItemType`/`BlockType` registry access (Paper 1.21.1 `Registry`/`ItemType` where present: **verify what exists in the API jar**). A modded item appears as a documented placeholder `Material` with the real key readable through `ItemStack#getType()` plus `ErisItems.keyOf(stack)`; it never silently becomes `AIR` and is never rewritten on round trip (item-loss rule, roadmap M3).
2. **Stage 2 (mandatory once scheduled; replaced by ADR-029)**: runtime extension of `Material` by ASM on classes Eris itself loads in the plugin layer (allowed, not FML internals). Amended 2026-12-20 by user decision, **taking effect when ADR-029 is accepted** (until then the opt-in wording of the 2026-12-19 acceptance is the last accepted text): it is no longer opt-in or off by default and there is no `eris.toml` switch; it applies automatically whenever plugins run, and with no plugins nothing runs. The design, the naming of injected constants and the tag-collision avoidance are in [ADR-029](029-material-enum-extension-and-tag-isolation.md) (proposed). The key-based API of decision 1 stays and keeps working; the enum is additive and both go through `MaterialMapping`.
3. All Material to key conversions go through one `MaterialMapping` class (G6).
4. **World naming** (accepted, user decision 2026-12-19): vanilla `minecraft:overworld`, `minecraft:the_nether`, `minecraft:the_end` are `world`, `world_nether`, `world_the_end`. Any other dimension is `namespace_path` (`:` replaced by `_`, and `/` in paths by `_`; collisions get a short hash suffix). `World#getKey()` returns the real dimension key; bridges use the key, never the name (ARCHITECTURE 9.2). Names are stable per dimension key.

## Consequences

- EssentialsX/GriefPrevention work with vanilla items first; plugins that need to name modded items use the key API (they need to be written for Eris) until stage 2.
- Naming matches Paper saves for vanilla worlds; a collision policy is needed for odd paths (test in M2).

## Amendment A (2026-12-19): world naming, environment and UID, accepted

User decisions, implemented in one class (`WorldNames`, platform) so each rule changes in one place:

1. **Base name** is the world folder name, which is `level-name` of `server.properties`, as in Paper. Evidence: Paper `MinecraftServer.loadWorld0(levelId)` builds every name from `levelId` **[verified 1.21.4]** (`String name = (levelStemKey == LevelStem.OVERWORLD) ? levelId : levelId + "_" + worldType;`, with `worldType` the lowercase Bukkit `Environment` name for the nether and the end, so `_nether` and `_the_end`).
2. **Mod dimensions** are `namespace_path`, with `:` and `/` replaced by `_`; a collision with a vanilla or an assigned name appends `_` and four hex digits of the key hash. The key to name table is persisted in `eris-world-names.tsv` in the level folder, written atomically and only when a new name is assigned (the bridge, and so this class, exists only when plugins run), so a name never changes once given. Difference from Paper, recorded on purpose: Paper names a custom dimension `<levelId>_<namespace>_<path>` (same source). Eris omits the level prefix as decided; `WorldNames.MOD_PREFIX_WITH_BASE` flips it.
3. **Environment** comes from the dimension type's `effects` key: `minecraft:overworld` NORMAL, `minecraft:the_nether` NETHER, `minecraft:the_end` THE_END, anything else CUSTOM. Difference from Paper: Paper gives every custom stem the id -999, which is CUSTOM; Eris gives a mod dimension that reuses the overworld effects NORMAL.
4. **UID** is read from `uid.dat` in the world folder or generated and written there. Format **[verified 1.21.4, `WorldUUID`]**: `DataOutputStream` with `writeLong(mostSignificantBits)` then `writeLong(leastSignificantBits)`; read as `new UUID(readLong(), readLong())`; an unreadable file is replaced. Paper calls it with `levelStorageAccess.levelDirectory.path()`. Eris uses the overworld folder (`<level>/uid.dat`, the same file Paper uses for the overworld) and `DimensionType.getStorageFolder(key, level)` for the others (`<level>/DIM-1/uid.dat`). Paper keeps the nether UID in `<level>_nether/uid.dat`, a folder the NeoForge layout does not have, so a Paper world moved to Eris keeps its overworld UID and gets new nether and end UIDs (migration gap, to document for users).
5. The Javadoc of `WorldBridge#uuid()` says "derived from the key"; that is now stale and goes through `eris-architect`.

