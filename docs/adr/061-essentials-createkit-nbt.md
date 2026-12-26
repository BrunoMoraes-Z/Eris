# ADR-061: EssentialsX `/createkit` stores items as NBT

- Status: Accepted (owner request of 2026-12-25)
- Date: 2026-12-25
- Relates to: ADR-032 (`[plugins] essentials-nbt-createkit`), ADR-048 (item meta)

## Context

EssentialsX's `/createkit` writes each item in its own human-readable format unless
`use-nbt-serialization-in-createkit` is true (default false, `config.yml` of 2.21.0). The readable
format keeps only what Essentials knows how to name: components of mod items, among others, are
lost. The owner wants the lossless form by default.

## Decision

When the plugin `Essentials` is enabled, the Paper binding registers an `IItemDb.ItemResolver` through
the public API (`ess.getItemDb().registerResolver`), after its `onEnable` (`EssentialsKitNbt`). Its
`serialize` returns `"@" + Base64Coder.encodeLines(item.serializeAsBytes())`, the same line
Essentials writes itself with its setting on; `Kit` decodes any `@` line whatever the settings. Its
`apply` returns null: it resolves no item name. Essentials' config and classes are not touched.

It applies to all items. `eris.toml` `[plugins] essentials-nbt-createkit = false` restores
Essentials' own behaviour (read when the plugin is enabled).

## Consequences

- `/give`, `/item`, `/worth` and `/setworth` are not affected.
- Existing kits are not converted or repaired. A kit that already holds a `structure_void` line
  (a mod item written by the readable format) stays as it is and must be created again.
- A plugin that calls `IItemDb#serialize` itself now also gets the `@` form. Another plugin's
  resolver that serializes its own items competes with this one: Essentials takes the first
  non-null answer in the order of its map.
- Eris's `serializeAsBytes` is SNBT text, not Paper's compressed NBT (a known difference, not new):
  an `@` line written by Eris does not load on Paper, and one written by Paper does not load on Eris.
- An `@` line of a mod that was removed cannot be decoded. `Kit#expandItems` reads every line
  first and only then gives the items, pays money lines and runs command lines, so the whole
  `/kit` fails and **nothing of the kit is given**. The exception also skips `setTime` and
  `chargeUser` (`Commandkit#giveKits`), so no cooldown or charge is taken. An admin fixes the kit
  by removing the line from `kits.yml`.
