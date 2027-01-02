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
- `BlockStateMeta#getBlockState`/`setBlockState` are implemented for spawners, signs and shields, and `ShieldMeta`, since ADR-063 Amendment A; for the other block items they throw (`hasBlockState` and `clearBlockState` work and the data passes through). Not implemented: `ArmorMeta`, `ColorableArmorMeta` and the other subtypes outside the survey, `BookMeta#toBuilder`, entity/chunk/block containers. Every `ItemFlag` works as Paper 1.21.1: it is the `show_in_tooltip=false` of its component, and a flag whose component the item does not set stays on the meta only.
- Known differences from Paper:
  - a page or lore line given as a legacy string is stored with the compact JSON Adventure writes, not the fully spelled style flags of CraftBukkit (same rendering; two such books from the two servers do not stack);
  - `data get` prints compound entries in another order (order only);
  - a head owner name the game rejects (spaces, more than 16 characters in a profile) fails when the meta is applied, not in `setOwner`/`setPlayerProfile`, and with another message;
  - a book page too long for the component fails when the meta is applied, where Paper keeps it;
  - asking the factory whether a horse armour meta applies to `AIR` answers `false`, where Paper throws;
  - exclusive enchantment sets are the vanilla ones: changes by data packs and the sets of modded enchantments are not reported by `conflictsWith` and `hasConflicting*`.
- As on Paper, `asMetaFor` and `setType` drop what only the old subtype holds: leather to stone to leather loses the colour.
- Block data (`container`, `container_loot`, `lock`, `block_entity_data`), observed on Paper: `setType` keeps all of it between items with a block state and drops only `block_entity_data` otherwise; a block state meta carries it only onto the item type it was read from, so `setItemMeta` or `asMetaFor` to another type, a shulker of another colour included, leaves it out.
- `serializeAsBytes` turns lists of numbers into typed arrays. Paper then throws for a `LIST` type of bytes, integers or longs; Eris reads the values.
- Verified by `ItemMetaDifferentialTest` against Paper, by `WireSnbtTest` for the wire form and by `ItemMetaTest` over the fake bridge, which only sees the text the binding writes.

## Amendment A: the effects of a potion type (2026-12-25)

- Status: accepted and implemented (platform and binding)

**Context.** `PotionType#getPotionEffects` and `#getEffectType` throw on Eris. WorldGuard 7.0.12 calls `getPotionEffects` when a player uses a potion item and blocked potions are configured (`BlockedPotionsListener#onItemInteract`), for tipped arrows (`#getBlockedEffectByArrow`) and in `AreaEffectCloudApplyEvent`. On Paper 1.21.1 build 133 (`javap` of `CraftPotionType` and `CraftMagicNumbers`):

- `getPotionEffects` is `Potion#getEffects` of the registry entry, mapped in order, an unmodifiable list read once;
- `getEffectType` is the type of the first effect, or null when there is none (water, for example);
- `isInstant` is `Potion#hasInstantEffects`: any effect is instant;
- `isUpgradeable` and `isExtendable` ask whether the `strong_` or `long_` type exists in the API's registry, and `getMaxLevel` is 2 when upgradeable, else 1.

**Options.**

1. A table of the vanilla potions in the binding: no contract, but wrong when a mod changes a vanilla potion, and one more copy of game data to port.
2. **A read of the game's potion registry** (chosen): one method, true for what mods do, nothing to update in a port.

**Decision.**

1. `ItemBridge#potionEffects(String)` returns `Optional<List<EffectInfo>>`, on any thread: the potion registry is frozen once the server runs. Empty means "no such potion", so it is never mistaken for "no effects". The method is abstract: every bridge answers it.
2. The binding builds `getPotionEffects`, `getEffectType` and `isInstant` from it. The other three already answer as Paper and stay as they are. A key the registry does not have throws `NoSuchElementException`, as Paper's `orElseThrow`.
3. `PotionMeta` does not change. `PotionType` is an enum of the vanilla potions, so for a modded base potion `getBasePotionType` stays null and `hasBasePotionType` false; the key stays in the item untouched.

**Consequences.**

- A server without plugins is unaffected: no hook, Mixin or listener is added, and the read runs only when a plugin asks.
- Plugins do not see the effects of a modded base potion, so WorldGuard's blocked potions do not stop one. The API has no truthful `PotionType` for it, and Eris does not report its effects as custom effects, because a plugin that writes the meta back would add them to the item for real.
- A modded effect in a vanilla potion (a mod that changes one) does not make `isInstant` true: the binding only knows the vanilla instant effects, as `PotionEffectType#isInstant` does.
- Verified by `ItemBridgeGameTests` (registry reads), `ItemMetaTest` (binding over the fake bridge) and `ItemMetaDifferentialTest` (every `PotionType` against Paper).
- Not covered: an arrow in flight is a plain `Projectile` on Eris, not an `Arrow`, so WorldGuard skips tipped arrows without an error. `Arrow#getBasePotionType`, `ThrownPotion`, `AreaEffectCloud` and the splash and cloud events (ADR-039, next slice) need their own contract.

## Amendment B: `CrossbowMeta` (2027-01-02, ruling of `eris-architect`, not implemented)

No contract: the loaded projectiles are the component `minecraft:charged_projectiles`, a list of stacks, and `ItemSnapshot#set` carries it as SNBT like every other. `CrossbowMeta` is a subtype by item key (`MetaKind`, `minecraft:crossbow`) that reads and writes that one component with the codec the binding has for nested stacks; the rest of the patch is untouched. As on Paper (`CraftMetaCrossbow`, build 133): a null or empty list takes the component away, a null or empty item in it throws, and any other item is accepted. Each projectile keeps every component of its own, a mod's included, and the order is kept. A mod's crossbow keeps the generic meta (decision 1).
