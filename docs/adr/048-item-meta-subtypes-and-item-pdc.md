# ADR-048: ItemMeta subtypes and the persistent data container of items

- Status: accepted (the owner approved the storage format of point 2, Paper's layout, 2026-12-24)
- Date: 2026-12-24
- Relates to: ADR-020 (items, the lossless rule), ADR-011 (clean room), ADR-012 (facade), ADR-035 (profiles)

## Context

The binding had one `ItemMeta` class, so `(SkullMeta) stack.getItemMeta()` failed. A survey of 12 real plugin jars found `BookMeta`/`WritableBookMeta`, `PotionMeta`, `FireworkMeta`, `SkullMeta`, `EnchantmentStorageMeta`, `FireworkEffectMeta`, `LeatherArmorMeta`, `BannerMeta`, `BlockStateMeta`, `ItemMeta#getPersistentDataContainer` and `PlayerTextures#setSkin`. Entity, chunk and block containers are out of scope.

On Paper 1.21.1 build 133 an item's persistent data container is the compound `PublicBukkitValues` inside the `minecraft:custom_data` component (the string constant in `CraftMetaItem`, and the NBT shown by `data get` in the differential run), one entry per `namespace:key`, with plain NBT types: byte, short, int, long, float, double, string, byte/int/long array, compound (`TAG_CONTAINER`), list of compounds (`TAG_CONTAINER_ARRAY`) and list (`LIST`). `BOOLEAN` is a byte.

## Options for the container

1. **Paper's layout** (`custom_data.PublicBukkitValues`): items move between Paper and Eris, in both directions, with their plugin data; no new component, no registry entry a vanilla client or a mod would see.
2. **An Eris compound or a registered Eris component**: isolated from other writers, but plugin data is lost when a world moves to or from Paper, and a registered component would be a change mods and clients see (ADR-020, mod stability).

## Decision

1. **Subtypes are chosen by item key** (`MetaKind`), only for `minecraft:` items. A modded item keeps the generic meta, which carries every component. Each subtype reads and writes exactly its own component(s); the rest of the patch is untouched (ADR-020).
2. **The container uses Paper's layout** (option 1). Writing it rewrites `custom_data` only; other keys keep their NBT types, typed arrays included. An empty container removes `PublicBukkitValues`, and an empty `custom_data` is removed.
3. **`setItemMeta` follows Paper:** the generic meta fits every item; a subtype only items of its own kind, otherwise it returns `false` and changes nothing. `ItemFactory#asMetaFor` leaves out what only the source subtype understands and converts book content between the writable and the written form.
4. **Profile textures** are a detached copy of the `textures` property, applied by `setTextures`; changed textures are written back unsigned. Only `textures.minecraft.net/texture/...` URLs are accepted.
5. **No `bridge-api` change**: all of it works on the SNBT component strings of `ItemSnapshot`.
6. **The wire form keeps what the container needs** (a small change in `versions/*/platform`, `ItemCodec`, `McItems#fromSnbt` and `WireSnbt`). `custom_data` is written as its NBT and built from it, not through its codec, which turns lists of numbers into typed arrays. Reading SNBT keeps NaN and infinite numbers, which the game's parser would read back as strings; only unquoted values are touched. A saved item can still hold a typed array where a list was written, so `LIST` types of bytes, booleans, integers and longs also read typed arrays. As a result an array and a list of the same numbers are not told apart once that has happened.

## Consequences

- A mod that itself uses a `PublicBukkitValues` key in `custom_data` would share it with plugins, as on Paper.
- Not implemented: `BlockStateMeta#getBlockState`/`setBlockState` (they need a detached block state; `hasBlockState` and `clearBlockState` work and the data passes through), `ShieldMeta`, `ArmorMeta`, `ColorableArmorMeta` and the other subtypes outside the survey, `BookMeta#toBuilder` and `#spigot`, entity/chunk/block containers. Every `ItemFlag` works as Paper 1.21.1: it is the `show_in_tooltip=false` of its component, and a flag whose component the item does not set stays on the meta only.
- Known differences from Paper:
  - a page or lore line given as a legacy string is stored with the compact JSON Adventure writes, not the fully spelled style flags of CraftBukkit (same rendering; two such books from the two servers do not stack);
  - `data get` prints compound entries in another order (order only);
  - a head owner name the game rejects (spaces, more than 16 characters in a profile) fails when the meta is applied, not in `setOwner`/`setPlayerProfile`, and with another message;
  - a book page too long for the component fails when the meta is applied, where Paper keeps it;
  - asking the factory whether a horse armour meta applies to `AIR` answers `false`, where Paper throws;
  - exclusive enchantment sets are the vanilla ones: changes by data packs and the sets of modded enchantments are not reported by `conflictsWith` and `hasConflicting*`;
  - `PotionType#getEffectType` and `#getPotionEffects` are not provided.
- As on Paper, `asMetaFor` and `setType` drop what only the old subtype holds: leather to stone to leather loses the colour.
- Block data (`container`, `container_loot`, `lock`, `block_entity_data`), observed on Paper: `setType` keeps all of it between items with a block state and drops only `block_entity_data` otherwise; a block state meta carries it only onto the item type it was read from, so `setItemMeta` or `asMetaFor` to another type, a shulker of another colour included, leaves it out.
- `serializeAsBytes` turns lists of numbers into typed arrays. Paper then throws for a `LIST` type of bytes, integers or longs; Eris reads the values.
- Verified by `ItemMetaDifferentialTest` against Paper, by `WireSnbtTest` for the wire form and by `ItemMetaTest` over the fake bridge, which only sees the text the binding writes.
