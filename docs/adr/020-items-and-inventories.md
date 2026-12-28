# ADR-020: Items, inventories and the Material strategy (M3)

- Status: Accepted (amended after the architect review); decisions (a) and (d) still open; implemented on main (see "Implementation notes"); decision 3 (Registry.MATERIAL, stage 2) amended by ADR-029 (proposed)
- Date: 2026-12-19
- Relates to: ADR-009 (threading), ADR-011 (code reuse), ADR-012 (CraftBukkit facade), ADR-015 (modded content), roadmap M3 and N2, guard-rails G2 and G6

## Context

EssentialsX needs `Material`, `ItemStack`, `ItemMeta`, `ItemFactory`, `PlayerInventory`, `Inventory` and the `Registry` lookups. NeoForge 1.21.1 stacks are a type plus a *data component patch*; mods add item types and component types. A plugin that touches a stack must never change what it does not understand (a lossy round trip is an item loss or dupe bug, a mod-stability bug).

Facts verified in the Paper API jar of build 133 with `javap`:

1. `org.bukkit.inventory.ItemStack` is a thin delegate: `new ItemStack(Material, int)` calls `Material.asItemType().createItemStack(int)`; `ItemStack.empty()` calls `UnsafeValues#createEmptyStack`; every member forwards to a `craftDelegate` held in a private field. The protected no-argument constructor leaves it null, so a subclass that overrides every member is a "native" stack. The server therefore provides the real stack class; there is no plain-field stack to fall back on.
2. `Registry`'s static initialiser calls `RegistryAccess.registryAccess()` (a `ServiceLoader` lookup through the context loader of the loading class) and `Objects.requireNonNull` on about twenty registries; `Enchantment.SHARPNESS` and every `ItemType`/`BlockType` constant read from it. Without a `RegistryAccess` service, touching `Registry` or `Enchantment` fails at class initialisation.
3. `Material#isBlock`, `isItem`, `isEdible` and `asItemType`/`asBlockType` go through `Registry.ITEM`/`Registry.BLOCK` (or `Bukkit.getUnsafe()`), not through fields of the enum.

## Decision

### 1. Contract (`bridge-api`, version-neutral, no `net.minecraft`)

| Type | Role |
|---|---|
| `ItemSnapshot` (record) | Immutable copy of a stack: `typeKey`, `count`, `set` (component key to SNBT), `removed` (keys of removed default components), `origin` (opaque platform copy, excluded from equality) |
| `ItemTypeInfo`, `EnchantmentInfo` (records) | Per-key facts: default stack size, max damage, block key, translation key; enchantment max level |
| `ItemBridge` (`GameBridge.items()`) | Registry key lists (`minecraft:item`, `block`, `enchantment`, `menu`); `item(key)`, `enchantment(key)`; `newStack`, `parse` (command form), `toSnbt`/`fromSnbt`, `sameItemAndComponents`; `createContainer(size)` and `createContainer(menuTypeKey)`; `dropItem` |
| `InventoryBridge` | A container by slot: `size`, `get`, `set`, `maxStackSize`, `menuTypeKey`, `holderEntity`, `holderBlock`, `viewers`, `clear`, `nativeHandle`; `equals` is container identity |
| `OpenView` (record) | `top` container (empty for the player's own screen), legacy title, menu type |
| `PlayerBridge` additions | `inventory()` (41 slots, Bukkit layout), `enderChest()`, `heldSlot`/`setHeldSlot`, `cursorItem`/`setCursorItem`, `openView`, `open(container, title)`, `closeInventory`, `updateInventory` |
| `InventoryHooks` (`GameBridge.inventoryHooks()`) | `open` (cancellable), `close`, `click` (cancellable, `ClickKind`), `drop` (cancellable), `pickup` (cancellable), `heldChange` (cancellable) |

Higher-level Bukkit operations (`addItem`, `removeItem`, `contains`, `first`, `getStorageContents`) are built in the binding over `get`/`set` with Paper's `CraftInventory` algorithms, so stacking rules live in one place and the bridge stays small. The binding keeps plugin `InventoryHolder` objects to itself; the bridge never sees them.

### 2. Lossless component rule

A stack crosses the bridge as an `ItemSnapshot`. Components are a patch over the item's defaults. The platform encodes each set component with the component type's own codec under a registry-aware NBT context (`RegistryOps` over `NbtOps`) into SNBT, not JSON: JSON drops numeric tag types, so `minecraft:custom_data` and most mod components would come back changed. Removed default components travel as keys. Components without a codec (in-memory only) are never encoded; they ride in `origin`.

Write-back starts from `origin` (a private copy) and applies only differences: other type, other count, a component whose SNBT differs from the origin's, an added or removed component. A plugin that does not call a setter gets the original stack bit for bit, including components the binding cannot read. This is the rule "Eris never rewrites a stack unless a plugin called a setter" of the roadmap.

The Bukkit `ItemMeta` wraps a copy of the snapshot. A typed setter edits exactly its own component (`minecraft:custom_name`, `minecraft:lore`, `minecraft:enchantments`, `minecraft:damage`, `minecraft:custom_model_data`, `minecraft:unbreakable`, `minecraft:custom_data` for the persistent data container); every other component passes through untouched.

### 3. Material strategy for modded items (ADR-015 stage 1, made concrete)

- `Material` stays the vanilla 1.21.1 enum. `MaterialMapping` (G6) maps constants to keys and back, and is the only class that does.
- A stack's real identity is its key. `ErisItemStack#getType()` for a modded item returns one fixed placeholder, `Material.STRUCTURE_VOID` (single constant in `MaterialMapping`). Reasons: not air (a modded stack is never `isEmpty`), stackable to 64, rarely used by plugins. A plugin that builds `new ItemStack(Material.STRUCTURE_VOID)` gets the vanilla item, never a mod item, so the placeholder cannot be used to forge one.
- The key is exposed through the key-based API, which works without enum extension:
  - `ItemStack#getType().asItemType()` stays the placeholder's type; the modded `ItemType` comes from `Registry.ITEM.get(NamespacedKey)` (modded keys included), and `ItemType#createItemStack(int)` creates the mod stack.
  - `ItemFactory#createItemStack(String)` accepts `namespace:item[components]` for any registered item.
  - `ErisItems.keyOf(ItemStack)` returns the stack's real `NamespacedKey` (public helper in the binding, for plugins written for Eris); `ItemStack#getTranslationKey()` and `getI18NDisplayName` use the real item.
- `isSimilar`, `equals` and `hashCode` compare the key and the components, not the placeholder, so two different mod items never compare equal.
- `getMaxStackSize()` and `getType().getMaxStackSize()`: the stack method returns the real item's value; the `Material` method cannot (enum). Documented difference.
- `Registry.MATERIAL` lists vanilla constants only. `Registry.ITEM` and `Registry.BLOCK` list every registered key, modded included. **Amended by ADR-029 (proposed, 2026-12-20), effective when ADR-029 is accepted: `Registry.MATERIAL` will also list the injected modded constants.**
- Stage 2 (runtime enum extension) stays out; nothing here prevents it: only `MaterialMapping` and the placeholder rule change. **Amended by ADR-029 (proposed, 2026-12-20), effective when ADR-029 is accepted: stage 2 is mandatory once scheduled; the key API of this section stays and keeps working, and both go through `MaterialMapping`.**

### 4. Registry access

The binding registers `io.papermc.paper.registry.RegistryAccess` through `META-INF/services` (same mechanism as `ServerBuildInfo`). `getRegistry` returns a registry for every class and key the `Registry` initialiser requires; item, block, enchantment and menu registries are filled from `ItemBridge.keys`, the others are empty until their milestone and answer lookups with `null`, not by throwing. Enchantments are objects created from `EnchantmentInfo` (data-driven in 1.21, so data pack and mod enchantments appear).

### 5. Hooks and threading

- `open`: `PlayerContainerEvent.Open` (verified in 21.1.268 at implementation time). `close` (changed by ADR-069): a wrap of `ServerPlayer#doCloseContainer` fires before the menu is removed, as on Paper; a menu a handler opens is closed with it, and a close from inside a handler fires nothing. The top of a vanilla station menu is all its slots above the player's. A cancelled open closes the container again in the same tick; the difference from Paper is that the open packet was already sent.
- `drop`: `ItemTossEvent`. `pickup`: `ItemEntityPickupEvent.Pre`. `click` and `heldChange`: no NeoForge event; one new Mixin class (`@Inject` at head, cancellable, explicit priority, early exit on `hasSubscribers()`), each with a behavioural `MixinAudit` GameTest.
- Each hook is subscribed by the binding only while a plugin listens to the matching Bukkit event (`ErisPluginManager#onRegistration`), as in M2. With no listener the platform entry costs one volatile read.
- Inventory access follows ADR-009: containers belong to the main thread; the binding throws `Asynchronous <operation>!` for inventory reads and writes off the server thread, as Paper does for the same calls.

### 6. CraftBukkit layer (N2 part 1)

`CraftItemStack extends ErisItemStack` (G2 swap in `ErisObjects`): `asNMSCopy` builds a game stack from the snapshot through the platform, `asBukkitCopy` and `asCraftMirror` wrap a game stack or a live slot. `CraftInventory`/`CraftInventoryPlayer` extend the binding's inventories; `CraftMagicNumbers` maps `Item`/`Block`/`Material`. These reach Minecraft only through `nativeHandle()` and the platform's conversion entry points.

## Consequences

- A plugin that never touches an item pays nothing: no hook is subscribed and no snapshot is built.
- Reading a stack costs one codec encode per set component; it happens only on plugin access.
- Mod items work through the key API; a plugin written for Paper sees them as the placeholder, with correct counts, display name, lore, enchantments and custom data, and can move them between inventories without loss.

## Open questions for review

1. Is `STRUCTURE_VOID` the right single placeholder, or should block items and non-block items get different ones?
2. `InventoryBridge.get` returns an empty snapshot rather than `null`. Confirm.
3. Is SNBT the right wire form, or should `ItemSnapshot` carry a byte array of NBT? SNBT is readable in tests and logs; the cost is a parse on write-back.
4. `PlayerBridge` grows by ten methods; splitting a `PlayerInventoryBridge` out is possible but the player is already the owner of all of them.

## Implementation notes (added with the implementation, 2026-12-19)

What the Paper reference run (build 133, `ItemsDifferentialTest`, 37 observations, no differences) and the code taught, beyond the decisions above:

1. **Contract additions since the checkpoint.** `ItemSnapshot#withoutOrigin`; `ItemBridge#entityItem`, `setEntityItem`, `pickupDelay`, `setPickupDelay` (dropped item entities, needed by `PlayerDropItemEvent` and `World#dropItem`); `ItemBridge#nativeHandle(ItemSnapshot)`, `snapshotOfHandle(Object)` and `applyToHandle(Object, ItemSnapshot)` for `CraftItemStack` (only the first is covered by the `nativeHandle` architecture rule; the other two take a game object the plugin layer cannot obtain without the NMS grant, but the rule should be widened to the three names, for the architect); `ItemBridge#tagValues(registryId, tagKey)` for `Server#getTag` (item and block tags); `ItemBridge#keys(registryId)` now accepts any registry id (built-in or data-driven), which backs the key-only registries of point 5. One access transformer line widens `ItemEntity#pickupDelay` (vanilla exposes only `hasPickUpDelay`, Bukkit reads the ticks).
2. **Text components in item NBT are JSON strings in 1.21.1.** The platform GameTest `aStackRoundTripsLosslessly` checks that a name written by the game is the JSON text and is read by the binding; the binding writes the same form.
3. **Canonical SNBT.** Equality of two stacks starts from the strings, so the binding's SNBT writer prints exactly what the game prints (sorted keys, bare keys when simple, the quote chosen as `StringTag.quoteAndEscape`). Where equal data still differs textually (key order inside a text component's JSON), `ErisItems#similar` asks the game through `ItemBridge#sameItemAndComponents`; `hashCode` therefore hashes type and count only.
4. **Paper semantics learnt from the reference, all in `ErisInventory`/`ErisPlayerInventory`:** `addItem` fills an empty slot up to the container maximum (99 for a player), not the item maximum, and merges into partial stacks up to the item maximum; array getters and `getItem` give `null` for an empty slot, while `getItemInMainHand` and `getItemInOffHand` give an air stack; `getContents` of a player inventory has 41 entries.
5. **`Registry` needs more than items.** `InventoryType`'s constants read every vanilla `MenuType`, and `ItemType`, `BlockType` and `MenuType` constants cast to the `Typed` variants. The binding therefore registers a `RegistryAccess` service, a menu registry and typed types; the other registries are empty (they answer `null`).
6. **Dropped items** are `ErisItemEntity` (binding) or `CraftItem` (facade, a `CraftEntity` with `getHandle()`); both implement the stack and the pickup delay only.
7. **Facade (N2).** `CraftItemStack` (`asNMSCopy`, `asBukkitCopy`, `asCraftCopy`, `asCraftMirror`), `CraftInventory`, `CraftInventoryPlayer` and the static part of `CraftMagicNumbers` exist; `NmsGameTests` checks them through the NMS fixture plugin.
8. **Known differences from Paper:** modded items report the placeholder material and a `Material` stack size of that placeholder; `ItemMeta` subtypes and the item persistent data container were added by ADR-048; attribute modifiers and most item flags throw a clear `UnsupportedOperationException`; `InventoryClickEvent` is not fired for drags and its action is derived from the click kind, not the game's computation; a cancelled `InventoryOpenEvent` closes the screen after the open packet; with no container open the view's top inventory is the player's own inventory; `Player#dropItem`, `getEquipment`, merchants and workbenches are not implemented; `World#dropItem` returns an entity without `Item` owner and thrower.

Decisions for the architect (also in PLUGIN-ROADMAP, M3 status): (a) `ErisInventory#addItem` copies Paper 1.21.1, which puts a stack up to the container maximum (99) into an empty slot, so 70 diamonds land in one slot; clamp to the item maximum or keep Paper's behaviour; (b) settled in the review: the `CraftServer` name is served without a grant (ADR-012 amendment); (c) settled: the ArchUnit rule covers `snapshotOfHandle` and `applyToHandle`; (d) the single placeholder material.

## Amendment (M3 review, 2026-12-20)

1. **`origin` is opaque.** `ItemSnapshot#origin` is an `OpaqueOrigin`: the binding can hold it, never look inside (`nativeHandle()` is the only way in and the architecture rule covers it, together with `snapshotOfHandle` and `applyToHandle`). It prints as `origin`. `ItemSnapshot` is immutable and safe to share between threads; `hashCode` covers type and count only, consistent with `equals` and with the game's own comparison.
2. **Lossless rules, tested.** A clone keeps the origin (`ItemsTest`). Writing a snapshot with no origin onto a live stack (`applyToHandle`) starts from the live stack, so a component with no codec is never erased (`ItemBridgeGameTests#writeBackNeverErasesWhatTheSnapshotDoesNotDescribe`); a component whose codec fails to encode takes the same path as one with none (it stays in the origin copy and is kept). Changing one component leaves every other component's SNBT identical (same test). With `-Deris.debug.items=true` the platform logs a WARN when a snapshot with no origin replaces a non-vanilla item in a container. Not covered: a real mod-registered component whose codec throws; the test uses `CREATIVE_SLOT_LOCK` (no codec).
3. **Writing through a mirror** (changed by ADR-049). A stack read from an inventory holds the game's stack object and writes it in place (`LiveStack`); only a change of the item type, and a container that adapts another storage, put a new object into the slot (ADR-049 sections 2 and 3). A mirror made by `asCraftMirror` of a game stack writes in place (`applyToHandle`).
4. **Drag, creative and click, and the order against other mods.**
   - `InventoryDragEvent` fires when a drag ends (the quick-craft click with header 2, from `AbstractContainerMenuMixin`); the new items are computed from the drag mode as vanilla does. A drag over one slot is reported as the click it becomes. Cancelling resets the drag, keeps the cursor and resends the container. `InventoryCreativeEvent` comes from `ServerGamePacketListenerImplCreativeMixin` on `handleSetCreativeModeSlot`; cancelling resends the player's screen. `ItemBridgeGameTests#aCancellingListenerStopsEveryWayToMoveAnItem` runs shift-click, number key, pick-up, a drag and a creative write against a listener that cancels everything, and the same actions uncancelled to show they do move items.
   - Order: the three inventory Mixins use `priority = 1`. At one injection point Mixin applies lower priorities first and the generated code runs the callbacks in that order, each followed by a return when it cancelled, so another mod's default-priority head injection (refinedstorage, relics, geckolib, industrialization_overdrive on `clicked`; supplementaries on `handleSetCarriedItem`) never runs for a click or hotbar change Eris cancelled. Proved empirically, not only read from the source: two test-only probe Mixins at priority 1000 (`OrderProbe*`, applied only with `-Deris.test.mixinProbe=true`, which only the GameTest run sets) count their runs; the probe runs for an uncancelled click and hotbar change and does not run after a cancel. A mod using priority 0 or below would run first; none of the packs checked does. Not run on the ATM10 pack.
   - Fail open: the click, held, drag and creative entries and the NeoForge listeners catch everything, log one line per kind and let the game go on, so a mod stack Eris cannot encode never blocks a click.
5. **Lazy subscription.** The platform's `ActivatingHookPoint` installs each NeoForge listener only while its hook has a subscriber, and the Mixin handler only while a Mixin-backed hook has one; the binding subscribes each hook only while a plugin listens to the matching Bukkit event and drops it with the last listener (also on plugin disable). With no such plugin nothing of Eris is on the event bus and the Mixins read one null field.
6. **`addItem` and modded stacks.** For `minecraft:` items an empty slot takes a stack up to the container maximum (99), as Paper 1.21.1 does (verified in `ItemsDifferentialTest`: 70 diamonds, 20 ender pearls). For any other namespace the placement is clamped to the item's own maximum, at placement only; existing stacks are never split. Switch: system property `eris.items.clampModdedStacks`, default `true`. Unit-tested (`ItemsTest`); the differential covers the vanilla half because Paper has no modded items.
7. **Known gap.** A cancelled `PlayerDropItemEvent` returns the stack through NeoForge, which puts it in the first free slot, not the original one.

## Note: reading a loot container (approved by `eris-architect`)

`InventoryBridge#peek` reads a slot without generating a pending loot table (single chests, chest minecarts and boats). `getContents`, `getStorageContents`, `contains*`, `containsAtLeast`, `all`, `first` and `firstEmpty` use it, as Paper reads its raw list. `getItem`, `isEmpty`, `addItem`, the removals, the iterator and every write use `get`, which generates the loot first, so a write never overwrites it. Known differences: a double chest and a mod's own container generate on any read; the removals generate where Paper may not; an item already stored in a container whose loot is pending generates it when its mirror is used. See ADR-022 Amendment E, Ruling 2.

## Note: the item of an item frame (approved by `eris-architect`, 2026-12-23)

`ItemBridge#entityItem` also covers item frames, glow item frames and mod subclasses of them; the signature is unchanged. `ItemFrame#getItem()` needs it: WorldGuard calls it on every click on a frame, and with air it skips its `item-frame-rotation` flag. Dropped items and frames are the same question, "which stack does this entity hold", so a second method would add nothing.

- An empty frame answers a **present** empty snapshot; `Optional.empty()` means the entity is neither kind or is gone. The answer is a copy, as Paper's `CraftItemFrame#getItem` returns (`asBukkitCopy`, checked in the build 133 bytecode).
- **Reading only.** `setEntityItem` and the pickup delay stay with dropped items. Paper's `ItemFrame#setItem` also takes a "play sound" flag, which this signature cannot carry; writing gets its own method when a plugin needs it, and until then `ItemFrame#setItem` stays unsupported.
- Implementation, on the hangings track: `McItems#entityItem` reads `ItemFrame#getItem`; the fake gets a frame; the "known difference" text of `ErisItemFrame` goes away. GameTest: a filled, an empty, a glow and a removed frame, a changed snapshot that leaves the frame alone, and `setEntityItem` on a frame that changes nothing. The WorldGuard differential covers `item-frame-rotation` with a filled frame.

## Note: type names in configuration files

A plugin that does `YamlConfiguration.set(path, value)` gets Paper's type names, whatever Eris object the value is: `org.bukkit.inventory.ItemStack` (detached stacks, slot mirrors, the facade's `CraftItemStack`), `ItemMeta`, `Player` (online and offline) and `PlayerProfile`. `@DelegateDeserialization` and `@SerializableAs` are not inherited, so every subclass repeats the annotation; a unit test scans the binding's classes for a leak. Builds before this wrote implementation class names (`dev.brms.eris.mc1211.paper.ErisObjects$1`, `$2` and `$3`, the same numbers of `CraftFacade`, `org.bukkit.craftbukkit.inventory.CraftItemStack`, and the player classes, including the facade's `CraftHumanEntity$Delegate`), which did not load back; `SavedTypes` registers them as aliases so those files load. It is the only place that registers saved type names.

SnakeYAML writes a string with control characters as `!!binary` and loads it as bytes, and reads U+0085 as a line break. `ItemMeta` and `PlayerProfile` decode bytes as UTF-8, and `ItemMeta` both write a component or property value containing U+0085 as bytes. A file that an earlier build loaded and saved again holds `[B@...` instead of the component, and one it saved with a raw U+0085 has lost that character: neither can be recovered.

## Note: Paper's item data

`PaperMetaFormat` reads and writes the `ItemMeta` map of the pinned Paper (`CraftMetaItem` and its subclasses, verified in the build 133 bytecode and against files that build wrote; `test/resources/saved-items`).

- **Reading.** Every key becomes its component, the `internal`, `unhandled`, `custom` and `entity-tag` blobs (base64 gzipped NBT) included. A key that cannot be read (unknown, unknown enchantment, wrong form) is never dropped: it is kept, as YAML, in the `ErisPaperData` string of the item's custom data, warned about once per key, and written back under its own name. Unknown enchantments are kept alone, the known ones apply. A component the game itself refuses (a data pack that is not loaded) is kept the same way when the file is read on the main thread. Components that hold items (`container`, `bundle_contents`, `charged_projectiles`, `food` with `using_converts_to`) are never set aside whole: with an unreadable item inside, using the stack fails loudly and the file keeps it. Kept data that is damaged or not Eris's stays in the custom data. Such an item carries that extra custom data, so it does not stack with an item without it.
- **Writing.** A vanilla item with vanilla components is written in Paper's form: `meta-type: UNSPECIFIC` (`BOOK_SIGNED` with its keys for a written book, whose content Paper would otherwise overwrite), the keys of the generic meta, and every other component in `unhandled`. A name or lore line takes Paper's key only when the API reads it back unchanged; other component JSON (a mod's content type, a relative block position) goes into `unhandled`, and on reading a JSON object or array is never turned into text. `eris-type` names the item for Eris; Paper ignores it. A mod item or component, or a string Paper's YAML cannot carry, keeps Eris's own form (`eris-components`), which also still loads for every item. A build before this cannot read the Paper form.
- **Bytes.** `serializeAsBytes` of a vanilla item is Paper's gzipped NBT with data version 3955; bytes of another data version are refused, not read partially, because upgrading needs the game's data fixers. A mod item keeps the SNBT text.
- **Old material names.** `UnsafeValues#getMaterial(name, version)` applies the item renames since 1.13 (`OldItemNames`: what the pinned Paper answers for every item id its data fixer classes name; an id those classes do not spell out is not covered). A name saved by a newer data version is refused, so the item loads as `null`, as on Paper.

Known differences from Paper:

- `meta-type` is `UNSPECIFIC` except for written books: a plugin that loads a lone `ItemMeta` (not an item) that Eris wrote gets a generic meta on Paper.
- Data of an older `v` inside a meta is not upgraded beyond the enchantment, attribute and material renames.
- Objects that Bukkit itself cannot deserialise reach the meta as `null` and cannot be kept.
- Text from the API's legacy string setters is another component tree than Paper's (`setLore`, `setPages`); a file moved between the servers keeps the tree it was saved with.
- A lodestone saved as a `Location`, a map's scaling flag and display location name are kept, not applied.

## Note: another player's inventory (2026-12-28)

`HumanEntity#openInventory` of a `PlayerInventory` opens four rows over its first 36 slots with the title `Player`, as `CraftContainer` of build 133 does (EssentialsX `/invsee`). The menu is a `ChestMenu` subclass, which is how the platform tells whose inventory is on top: both halves are player inventories. In the binding that top is the owner's own `PlayerInventory` wrapper, so `getType` is `PLAYER` and `getHolder` the owner.

- As Paper (`checkReachable = false`) there is no reach check.
- Unlike Paper's flag, the menu closes once the owner dies or quits: a write into the old inventory would be lost.
- In that view `getItem` and `setItem` take the menu's raw slots, and `getInventory` and `convertSlot` count the 41 slots of the top, both as build 133.
- Opening your own inventory stays refused, because a shift click would merge a stack with itself.
