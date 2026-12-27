# ADR-029: Material enum extension (stage 2, mandatory) and tag isolation

- Status: accepted with Amendment A; tracks 1 (saved data), 2 (constants) and 5 (states on demand) implemented
- Date: 2026-12-20
- Relates to: ADR-015 (decision 2 is replaced by this ADR), ADR-007 (plugin class loading), ADR-020 (items, `MaterialMapping`), ADR-022 (blocks), ADR-024 (ASM in the plugin layer), ADR-011 (reuse policy), roadmap 4.3, M2, M3, guard-rail G6
- **Read Amendment A first.** It replaces the run-time mechanism of decision 1 with the build-time one of ADR-057, adds the saved-data rules and has the current tracks.
- Numbering: 029 because 028 is the highest on `origin/main` and ADR-017 (the Spigot remapper) already exists on `origin/main`. ADR-015 is amended, not rewritten, so its history stays readable; this ADR owns the whole stage-2 design because it is large enough to need its own alternatives and acceptance sections.

User decisions of 2026-12-20 applied in this revision: name table at server scope (decision 2); `Registry.MATERIAL` includes modded constants (decision 4, supersedes ADR-020 decision 3); modded constants inside `MaterialTags`/`MaterialSetTag` by real data tag only (decision 3); transformer failure falls back to stage 1 with a SEVERE log (decision 1); boot-time budget fixed from an ATM10 measurement (acceptance 6).

Evidence tags: **[verified]** read in the pinned `paper-api-1.21.1-R0.1-SNAPSHOT.jar` with `javap -c -p` on 2026-12-20, or on the page named; **[inferred]** from names or from secondary reports; **[not verified]** open. Paper source text is not copied.

## Context

User decision of 2026-12-20: stage 2 (runtime extension of `org.bukkit.Material` with modded items and blocks) is no longer optional. When plugins run, the extension is applied automatically; there is no `eris.toml` switch that turns it off as a product feature. With no plugin loaded the plugin layer is never built and nothing changes (CLAUDE.md priorities). The key-based API of ADR-015/020 (`ErisItems.keyOf(stack)`, `ErisItems.type(NamespacedKey)`, `ItemType`/`BlockType`, `Registry.ITEM`/`BLOCK`) stays and keeps working; the enum is additive.

### How Paper 1.21.1 resolves `Material`, tags and sets **[verified: paper-api-1.21.1 jar, javap]**

- `Material` is a plain enum. `$VALUES` is built by the synthetic `$values()` method; the static initialiser then calls `Maps.newHashMap()` into `BY_NAME` and fills it by looping over `values()`, so every constant present in `$values()` is reachable by `getMaterial(String)`/`matchMaterial`. `legacy` is `name().startsWith("LEGACY_")`; the `key` field of a non-legacy constant is `NamespacedKey.minecraft(name().toLowerCase(ROOT))` computed in the constructor, so today a constant cannot carry a non-`minecraft` key; `getKey()` throws for a legacy constant (`checkArgument(!legacy, ...)`). `$values()` is about 15.4 KB and the static initialiser about 39.8 KB of bytecode (reviewer's measurement), so the 64 KB method limit is already close for the clinit. `getMaxStackSize()` reads the `maxStack` field. `isBlock`, `isItem`, `isSolid`, `isAir`, `isEdible`, `isInteractable` go through `asBlockType()`/`asItemType()` (suppliers over `Registry.BLOCK`/`ITEM`), not through fields, so a constant with a registry key answers them from the registry. `asItemType`/`asBlockType` are backed by `Supplier` fields set in the constructor.
- `org.bukkit.Tag` constants (`Tag.PLANKS`, `Tag.LOGS`, ...) call `Bukkit.getTag(registry, key, Material.class)`: membership comes from the **server**, which in Eris is the data-driven NeoForge tag (ADR-020 `ItemBridge#tagValues`, class `ErisMaterialTag`). By key, not by name.
- `com.destroystokyo.paper.MaterialTags` (95 sets, 78 `ensureSize` calls **[verified: paper-api-1.21.1 jar, javap]**) is different: it builds `MaterialSetTag`s by **name pattern** (`startsWith`, `endsWith`, `contains`, `notStartsWith`, ... with uppercase literals) over `MaterialSetTag#getAllPossibleValues()`, which is `Material.values()`, using `getName(m) = m.name()`. `BaseTag#ensureSize(label, n)` counts the matching values and throws `IllegalStateException("<key>: <label> - Expected n values, got m")` when the count differs, inside `MaterialTags.<clinit>`. A failed static initialiser leaves `MaterialTags` unusable (`ExceptionInInitializerError`, then `NoClassDefFoundError`).
- That is exactly Youer issue #574 **[verified: https://github.com/MohistMC/Youer/issues/574]**: Farmer's Delight's `WILD_POTATOES` matches the `POTATOES` pattern, the count is 4 instead of 3, `MaterialTags` fails to initialise and every plugin that touches it breaks (reporter's workaround: count only `minecraft:` values). The page shows no maintainer answer. The cause is therefore not the tag registry; it is the combination of (a) a modded constant in `Material.values()` and (b) name-pattern sets that assume the constant list is the vanilla one.
- XSeries issue #239 **[verified: https://github.com/CryptoMorin/XSeries/issues/239]**: hybrids inject constants into `org.bukkit.Material`; libraries that mirror `Material` in their own enum cannot see the injected ones; enum-to-class conversions lose `switch`, `EnumMap` and `EnumSet`. Relevant here only as a residual risk: plugin-bundled libraries that mirror the enum (XMaterial) must tolerate an unknown constant.
- Youer #622 (modded storage blocks never expose `Container`/`BlockInventoryHolder`) **[not verified: page not re-read]** is a `BlockState` problem, not an enum problem; it belongs to ADR-022 and is listed as out of scope below.
- MohistMC/DynamicEnum and Arclight `ArclightEnumExtender` **[inferred from names]**: both are understood to grow the enum after class initialisation (reflection or `Unsafe` on `$VALUES` and the JDK's cached enum arrays). Not re-read; not needed for this decision.

### JDK facts that constrain any design

- `Class#getEnumConstantsShared` (used by `EnumSet`, `EnumMap`, `Enum#valueOf`, `Enum#compareTo` ordering and `switch` map arrays) **caches** the result of the first `values()` call. Growing `$VALUES` after anything has called it leaves `EnumSet.allOf` and `EnumMap` universes stale or inconsistent. Enum `switch` in plugin code uses a synthetic `$SwitchMap$` array sized from `values().length` at that class's first use, with `NoSuchFieldError` caught per constant; an enum that grows later gives out-of-range ordinals. **[JDK behaviour, not re-read in this session; re-verify on the pinned JDK 21 source before acceptance]**.
- Therefore the only thread-safe and cache-consistent way to extend an enum is to have the extended constant list **before the class is initialised**, never afterwards.

## Options

1. **Rewrite the bytes of `org.bukkit.Material` when the plugin-layer loader defines it** (chosen). The enum is born with its final constant list; `$VALUES`, `BY_NAME`, the JDK's cached arrays, `EnumSet`/`EnumMap` and every plugin's switch map see one consistent array. No reflection, no `Unsafe`, no post-hoc mutation; class initialisation is serialised by the JVM, so threading needs no extra rule.
2. **Mutate `$VALUES` and `BY_NAME` after initialisation** (the Arclight/DynamicEnum family, **[inferred]**). Needs reflection or `Unsafe` on a final static field and on JDK caches; races with any plugin or Eris thread already holding `values()`; breaks `EnumSet`/`EnumMap` created earlier; this is the class of bugs XSeries #239 complains about. Rejected.
3. **Replace the enum by a class** (XSeries' suggestion). Binary-incompatible with every compiled plugin (`switch`, `EnumMap`, `Enum` methods). Rejected.
4. **Stay at stage 1 (placeholder `STRUCTURE_VOID`) forever.** Rejected by the user's decision: plugins that read `Material` cannot name a modded item at all.
5. **Opt-in switch.** Rejected by the user: one code path, always on when plugins run.

## Decision

### 1. Mechanism: a load-time rewrite in the layer loader

- `plugin-runtime` gets a generic seam on `PluginLayerLoader`: a `LayerClassTransformer` (`byte[] transform(String binaryName, byte[] bytes)`, identity by default) applied in the layer loader's `findClass`, installed once by `PluginService` before the binding starts and frozen after the first class of the Paper API is defined. It names no `org.bukkit` class and no Minecraft type (`plugin-runtime` imports neither). It is the layer-level sibling of ADR-024's per-plugin `PluginClassTransformer`; it uses the same ASM as the rest of the binding, which at run time is NeoForge's copy (9.10.1, ADR-024).
- The implementation (`MaterialExtender`) lives in `versions/mc-1.21.1/paper`, and is selected by the binding through `ServiceLoader` before any Paper API class is touched. It is the only code that knows the byte layout of `Material`.
- **Input** is an immutable list of `(name, key, maxStackSize, hasItem, hasBlock)` records built by the binding from the bridge registry key lists (`ItemBridge#keys("minecraft:item")` and `"minecraft:block"`, plus `ItemTypeInfo`), at binding start. Registries are frozen by then (plugins load at `ServerAboutToStartEvent`, ADR-007 amendment). No Minecraft type is involved.
- **Classes rewritten**: four, all by the one transformer: `org.bukkit.Material` (constants), `com.destroystokyo.paper.MaterialSetTag` (vanilla universe), `io.papermc.paper.tag.BaseTag` (deferred lock), `com.destroystokyo.paper.MaterialTags` (begin and end hooks in `<clinit>`), and no other. Premise to confirm first: they all pass through `PluginLayerLoader#findClass` (see "Not verified").
- **All-or-nothing across classes (dry run before `Material` is defined)**: the failure policy of "all or nothing per class" is not enough, because a rewritten `Material` with an unfiltered `MaterialSetTag` runs `MaterialTags` unfiltered, which is the Youer #574 failure with no way back. So, at the transformer's installation (binding start, before any Paper class is defined), `MaterialExtender` (1) reads the original bytes of the four classes as resources of the layer (no definition), (2) checks each against the pinned SHA-256 of the paper-api 1.21.1 build (any difference, such as another Paper pin, means stage 1 for all), (3) reads the constant names of `Material` from its class file and resolves every injected name against them and against the other injected names (see 2), (4) produces the four rewritten arrays, (5) verifies each with ASM structure checking (`CheckClassAdapter` from `asm-util` 9.10.1 (the NeoForge version, ADR-024), BSD-3-Clause, to be added to the licence list and `docs/THIRD-PARTY.md`, or an equivalent reader/writer round trip if `asm-util` is rejected), and (6) only then publishes the injected-name set to `InjectedMaterials` and arms the transformer with the four finished arrays. Any failure in 1 to 5 means stage 1 for **all four classes** with one SEVERE line; the arrays are final, so nothing can fail later in ASM. After `Material` is defined there is no fallback, which is why the order is fixed and why the JVM verifier is exercised by a test (`-Xverify:all` over the four arrays) rather than discovered at run time.
- **Edit of `Material`** (three local changes, all in the class bytes): a private constructor that takes the name, the real `NamespacedKey` and the stack size and sets `legacy = false`, `id = -1`, `data = MaterialData`, and the `itemType`/`blockType` suppliers over the real key; the `$values()` method returns the vanilla array followed by the injected constants (created with that constructor, appended **after** the legacy constants so no vanilla ordinal changes); the static initialiser is otherwise untouched, so `BY_NAME` includes them. No other method of `Material` is edited; `getKey()`, `isBlock()`, `isItem()`, `isSolid()`, `isAir()`, `isEdible()`, `getMaxStackSize()` then answer for a modded constant from the registry key, as for a vanilla one. Whether `MaterialData`/`isLegacy` paths touch `id` for non-legacy constants **[not verified: read `Material#getNewData`, `getData`]**.
- **Single owner of the mapping (G6)**: `MaterialMapping` keeps being the only class that converts `Material` to key and key to `Material`. It gains the injected constants (built from `Material.values()` by key, no name parsing) and is the one place that knows the persisted name table. `ErisItems.keyOf(stack)` and `ErisItems.type(NamespacedKey)` keep their signatures and go through it, so both APIs agree by construction (a contract test asserts `MaterialMapping.materialOf(keyOf(stack)).getKey().equals(keyOf(stack))` for every registered key).
- **Item-loss rule stays**: `ErisItemStack#getType()` for a modded item returns its injected constant when the extension is active; `AIR` is never returned for a key that has no constant, `STRUCTURE_VOID` remains the fallback for the failure mode below only, and a stack is never rewritten on round trip (ADR-020 decision 2 is unchanged: the key and the components are the identity, the constant is a view). A plugin that builds `new ItemStack(FARMERSDELIGHT_WILD_POTATOES)` now gets the mod item (the forging concern of ADR-020 is moot because the constant is the real item).
- **Failure policy (mod stability first)**: if the transformer cannot be installed before `Material` is defined (a class touched it early), or ASM throws, or the table fails to load, Eris logs one SEVERE line naming the cause and **continues in stage 1** for this run (placeholder behaviour, key API intact). It never aborts the server and never produces a half-extended enum (the rewrite is all-or-nothing per class; an exception returns the original bytes, as ADR-024 does). The condition is a startup test failure, not a runtime option.
- **No plugins**: no plugin layer, no bridge, no transformer, no table file; nothing runs. With plugins present but zero modded registry entries (pure vanilla server) the rewrite is skipped and the original bytes are returned untouched.

### 2. Naming of injected constants

- Name = `UPPER(namespace)_UPPER(path)`, every character outside `[A-Z0-9]` replaced by `_` (`farmersdelight:wild_potatoes` becomes `FARMERSDELIGHT_WILD_POTATOES`). The namespace prefix is mandatory so two mods cannot collide on the same path, and vanilla names (which have no namespace prefix) are never produced for a mod key.
- Reserved cases: a name that starts with `LEGACY_` (a mod whose namespace is `legacy`) or with a digit gets the prefix `MOD_`, because Paper decides legacy-ness with `name().startsWith("LEGACY_")` **[verified]**. A name equal to a vanilla or legacy constant or an already assigned name gets `_` plus four hex digits of the SHA-256 of the key (the collision rule of `WorldNames`, ADR-015 Amendment A). The check is made at boot against the constant names read from the `Material` class file of the pinned API (dry run, decision 1), not against a list in the source: a newer Paper pin that adds a constant whose name a persisted row already uses would otherwise produce a duplicate enum constant (`ClassFormatError` or a broken initialiser). In that case the injected constant is re-suffixed for this run and the table row is rewritten with one WARN naming both; if it still collides it is dropped from injection (stage 1 behaviour for that key) with one WARN. A test asserts collisions against `LEGACY_` and every vanilla name of the pinned jar.
- **Persisted table**: `<server>/.eris/material-names.tsv` (key, name, `item`/`block` flags; the Eris-owned directory of ADR-007, outside every lock root), appended atomically only when a new key appears, never rewritten, never reordered. A name is never reassigned to another key, even after its mod is removed (the row stays reserved).
- **Why server scope, not world scope** (user decision 2026-12-20, in plain words): the plugins' own files store Material names as text (EssentialsX `worth.yml` and kits, shop and economy configs, GUI plugins), and those files live in `plugins/`, which belongs to the server, not to a world. So a name once given must not change, and the file that remembers the name must live as long as the server does. A world folder can be swapped, reset or deleted without touching `plugins/`; if the table lived there, a new world could rename `FARMERSDELIGHT_WILD_POTATOES` and every config would silently point at nothing. The file is Eris's own state in `<server>/.eris/`, next to the plugin-layer runtime; **server backups must include `.eris/material-names.tsv`** (the rest of `.eris/runtime` is rebuilt and need not be saved). A copied server without the file gets fresh names in registry order (see 6).
- Injected constants are ordered by the table's row order, appended after every vanilla constant. As long as the mods stay, ordinals are stable across runs; they are not guaranteed when a mod is removed (see 6), and plugins must not persist `ordinal()`, as on Paper across versions.
- **The prefix does not by itself avoid the tag problem**: `FARMERSDELIGHT_WILD_POTATOES` still ends with `POTATO`-style patterns, and `MaterialTags` matches with `endsWith`/`contains` **[verified: paper-api-1.21.1 jar, javap of `MaterialTags.<clinit>`]**. The naming scheme only guarantees uniqueness and stability. Tag isolation is decision 3.

### 3. Tag isolation: modded members by real data tag only, never by name

User decision 2026-12-20: modded constants **do** belong in `MaterialTags`/`MaterialSetTag` sets, without reopening the Youer #574 failure. The rule is: build every set exactly as Paper does over the vanilla constants, let `ensureSize` pass on that vanilla content, and only then add modded constants that the **real data tag of the NeoForge registry** lists, by key. No modded name is ever matched against a pattern.

Three kinds of "tag" exist.

- **`org.bukkit.Tag` constants and `Server#getTag`** (registry based, `Bukkit.getTag`): membership is the real NeoForge data tag, as today's `ErisMaterialTag`, and a modded constant is a member iff its key is in the tag (a mod that adds its logs to `minecraft:logs` is correct; a modded potato in no tag is in none). `ErisMaterialTag` now maps member keys through `MaterialMapping` and so includes injected constants. Behaviour on a data-pack `/reload` is the existing one (tag built at first use) and out of scope **[not verified]**.
- **`MaterialTags` / `MaterialSetTag` sets** (95 static sets in 1.21.1: 78 chains call `ensureSize` before `lock`, 17 call `lock` with no `ensureSize` **[verified: paper-api-1.21.1 jar, javap]**) get two edits in the same layer transformer:
  1. **Vanilla-only pattern universe** (prevents the collision). `MaterialSetTag#getAllPossibleValues()` returns `Material.values()` minus the injected constants. The filter never calls `getKey()`: `Material#getKey()` does `checkArgument(!legacy, "Cannot get key of Legacy Material")` and `values()` holds hundreds of `LEGACY_*` constants, so a key based filter would throw `IllegalArgumentException` inside `MaterialTags.<clinit>` **[verified: paper-api-1.21.1 jar, javap, reviewer]**. Injected constants are identified by an Eris-owned set instead: `InjectedMaterials.contains(Material)` (a frozen `Set<String>` of the injected names built from the persisted table, one `name()` lookup, valid for every constant including legacy ones). Legacy and vanilla constants are kept exactly as Paper has them. The result is computed once and cached (`InjectedMaterials.vanillaUniverse()`, an unmodifiable set): Paper's own method rebuilds a `HashSet` from `values()` with `Collectors.toSet()` on every call **[verified: javap]**, and `MaterialTags` makes about 80 pattern calls (startsWith, endsWith, contains and their not variants) plus constructor calls over 95 sets, which on ATM10 would mean tens of thousands of constants per call. Every `startsWith`/`endsWith`/`contains`/`not*` and every `ensureSize` therefore sees exactly Paper's constants, so `POTATOES` has 3 and `MaterialTags` initialises whatever mods are present. `BaseTag#ensureSize` itself is not touched: it keeps catching genuine mismatches. Also affected, by design: any plugin-created set that uses the pattern methods (`endsWith(...)`) of `BaseTag` goes through the same method and is vanilla-only; a plugin-created set built with the `MaterialSetTag(Predicate)` or `MaterialSetTag(NamespacedKey, Predicate)` constructors filters `Material.values()` directly (**[verified]**: both call `Material.values()`) and **does** see injected constants; if its predicate is a name pattern it can match a modded name (the Youer #574 mechanism, but in plugin code, where there is no size check to fail). Eris leaves that as Paper semantics and lists it as a risk.
  2. **One augmentation pass at the end of `MaterialTags.<clinit>`, with locks deferred** (adds the modded members). Why not per set in `lock()`: **[verified: javap of `MaterialTags.<clinit>`]** several sets are built from other sets: `BaseTag#add(Tag...)` copies `source.getValues()` at that moment, and `ARMOR` (HELMETS, CHESTPLATES, LEGGINGS, BOOTS, then `ensureSize(25)`), `HEAD_EQUIPPABLE` (SKULLS), `ENCHANTABLE` (AXES, BOOTS, BOWS, HELMETS, HOES, LEGGINGS, PICKAXES, SHOVELS, SWORDS, CHEST_EQUIPPABLE), `COLORABLE`, `TORCHES` and `COPPER_BLOCKS` read earlier sets. If a source were augmented in its own `lock()` first, the derived set would copy the modded members and its `ensureSize` would throw in the initialiser, the #574 failure again. Chosen design: no set is augmented until every set has been built and every `ensureSize` has run; then all are augmented in one pass and locked. Mechanism, three small edits in the same transformer: (a) `MaterialTags.<clinit>` begins with `ErisTagAugmenter.begin()` (records the initialising thread and arms the deferral); (b) `BaseTag#lock()` begins with `if (ErisTagAugmenter.deferLock(this)) return this;`, which is true only while armed, on the initialising thread, for a `MaterialSetTag` whose key is `paper:<name>_settag` (the shape `keyFor` builds), and records the set; (c) the last instruction of the initialiser, the `return` after `putstatic NETHERITE_TOOLS` (**[verified]**, the method ends there), is preceded by `ErisTagAugmenter.finish()`, which augments every recorded set from its counterpart (table below), then locks each with the real `lock()`, disarms, and never throws (it catches `Throwable`, logs one WARN per set and leaves that set vanilla but still locks it). Properties: derived sets copy vanilla sources, so every `ensureSize` sees exactly Paper's constants and passes; the 17 chains that call `lock` without `ensureSize` need no special case (the deferral does not depend on `ensureSize` running); a plugin thread that builds its own `MaterialSetTag` during that window is not on the initialising thread and is not deferred; a plugin's own `MaterialSetTag`, with another key, is never touched; `isLocked()` is false only inside the initialiser, where nothing outside can observe it (the class-init lock keeps other threads out). `finish()` adds only injected constants that are members of the mapped data tag(s) (item tag or block tag of that id; recursive references resolved by the platform), never touches vanilla members, and a test asserts for each of the 95 sets that `size after init == Paper's vanilla size + data-tag members`. If `MaterialTags.<clinit>` throws (for example a genuine `ensureSize` failure) there is no handler in the initialiser: `begin()` arms the augmenter for the initialising thread only, the class is already dead, and the armed state is harmless because `deferLock` checks the registered thread; `finish()` and any failure path clear the armed state, and a test asserts that a later `lock()` on that thread is not deferred.
- **Thread safety and timing**: the mutation happens only inside `MaterialTags.<clinit>` (from `finish()`), which the JVM runs once under the class-initialisation lock; readers see the set after the initialiser completes (safe publication) and every set is locked then. It runs at the first touch of `MaterialTags`, after the binding started (frozen registries, loaded data tags), so the data tag is complete. Consequence: membership in a `MaterialTags` set is fixed for the life of the process, a data-pack `/reload` does not change it (document, same as a locked set on Paper).

**Per-set rule** (the counterpart table is data in `MaterialSetTagCounterparts`, `versions/mc-1.21.1/paper`; it holds tag ids only, never name patterns). Existence of the candidate tags was checked by listing the data of the local ATM10 libraries (`server-1.21.1-...-extra.jar`, `neoforge-21.1.268-universal.jar`) **[verified: file names only; membership equivalence is not checked yet]**.

*Equivalence gate (a unit test, not a runtime check):* a set gets a counterpart only if the vanilla members of the data tag, restricted to the vanilla constants, equal the vanilla members of the Paper set. A set that fails the gate stays vanilla-only. This keeps Paper's meaning of each set and means the augmentation adds exactly "what a mod declared in the same real tag".

- **Class A, counterpart exists (candidates, each still has to pass the gate)**: `ARROWS` (`minecraft:arrows`), `BEDS` (`beds`), `COALS` (`coals`), `DOORS`, `WOODEN_DOORS`, `TRAPDOORS`, `WOODEN_TRAPDOORS`, `FENCES`, `WOODEN_FENCES`, `FENCE_GATES`, `RAILS`, `SIGNS` (block tag too, for wall signs), `TERRACOTTA`, `SKULLS`, `SHULKER_BOXES` (`minecraft:` block, `c:` item), `SWORDS`, `PICKAXES`, `AXES`, `SHOVELS`, `HOES` (`minecraft:swords`, `pickaxes`, `axes`, `shovels`, `hoes`), `HELMETS`, `CHESTPLATES`, `LEGGINGS`, `BOOTS` (`minecraft:head_armor`, `chest_armor`, `leg_armor`, `foot_armor`), `CORAL`, `CORAL_BLOCKS` (`minecraft:corals`/`coral_plants`, `coral_blocks`, block tags), and, from the NeoForge `c:` convention: `BUCKETS` (`c:buckets`), `CONCRETES` (`c:concretes`), `CONCRETE_POWDER` (`c:concrete_powders`), `GLASS` (`c:glass_blocks`), `GLASS_PANES` (`c:glass_panes`), `GLAZED_TERRACOTTA` (`c:glazed_terracottas`), `MUSIC_DISCS` (`c:music_discs`), `MUSHROOMS` (`c:mushrooms`), `ORES` (`c:ores`), `DYES` (`c:dyes`), `PUMPKINS` (`c:pumpkins`), `RAW_ORES` (`c:raw_materials`), `RAW_FISH` (`c:foods/raw_fish`), `COOKED_FISH` (`c:foods/cooked_fish`), `BOWS` (`c:tools/bow` plus `c:tools/crossbow`), `SANDSTONES`/`RED_SANDSTONES` (`c:sandstone/uncolored_blocks`, `red_blocks`). Several of these will probably fail the gate because the tag is broader (`c:buckets` includes milk and water variants as well as the vanilla set; `c:ores` includes `c:ores/*` of gems) and then stay vanilla-only.
- **Class B, built partly from data by Paper itself**: `COLORABLE` adds `Tag.WOOL` and `Tag.CARPETS` (**[verified]**, from `Bukkit.getTag`, so from the real data tags) and several other sets (BEDS, SHULKER_BOXES, GLASS, GLASS_PANES, GLAZED_TERRACOTTA, ...). It inherits modded members from the two data tags **by design** and none from the other sets (they are still vanilla when it copies them, by the deferral above). It has no `ensureSize`. The inconsistency (a modded wool is colourable, a modded bed is not) is accepted and documented.
- **Class C, derived sets (explicit decision)**: `ARMOR` (union of HELMETS, CHESTPLATES, LEGGINGS, BOOTS, `ensureSize(25)`) is augmented from the union of the four armour counterparts **only if all four pass the gate**, otherwise vanilla-only; `HEAD_EQUIPPABLE` (helmets, skulls, carved pumpkin) is augmented from the union of the head armour and skull counterparts only if both pass, otherwise vanilla-only; `ENCHANTABLE` has no tag with the same meaning in the pinned data (`minecraft:enchantable/*` are per-enchantment tags, not the same set), so it is vanilla-only. A derived set never receives members by copying an augmented source.
- **Class D, no counterpart: stay vanilla-only** (stated explicitly, there is no Eris-side name mapping and none is planned): `SPONGES`, `PISTONS`, `PURPUR`, `STAINED_TERRACOTTA`, `STAINED_GLASS`, `STAINED_GLASS_PANES`, `SPAWN_EGGS`, `HORSE_ARMORS`, `INFESTED_BLOCKS`, `GOLDEN_APPLES`, `MUSHROOM_BLOCKS`, `FISH_BUCKETS`, `TORCH`, `REDSTONE_TORCH`, `SOUL_TORCH`, `TORCHES`, `LANTERNS`, `PRISMARINE`, `PRISMARINE_SLABS`, `PRISMARINE_STAIRS`, `QUARTZ_BLOCKS`, `COBBLESTONES` (the `c:cobblestones` tag is broader), `COBBLESTONE_WALLS`, all copper oxidation and cut-copper sets, `WOODEN_TOOLS` to `NETHERITE_TOOLS` (tier sets), `THROWABLE_PROJECTILES`, `ENCHANTABLE`, `CHEST_EQUIPPABLE`, `DEEPSLATE_ORES`, `RAW_ORE_BLOCKS`. The pinned data lists no matching tag for these (names such as `stained_*`, `sponge*`, `piston*`, `spawn_egg*`, `torch*` are absent), or only a broader or narrower one. A plugin that wants modded members of a class D concept uses the key API or `Tag.*`. An `eris.toml` list of extra tag ids per set is a possible later extension and is **not** part of this ADR (open question).
- **Name-pattern logic inside plugins** (`name().endsWith("_LOG")` in their own code) cannot be intercepted. The namespace prefix makes false positives less likely but not impossible. Residual risk.

### 4. `Registry.MATERIAL`, `values()`, `valueOf`, `getMaterial`

`Registry.MATERIAL` (CONFIRMED by the user 2026-12-20; **supersedes ADR-020 decision 3**, which listed vanilla constants only) lists every constant of `Material.values()` that is not legacy, injected included, so `Registry.MATERIAL`, `Material.values()` and `MaterialMapping` agree. `Material.valueOf`/`getMaterial`/`matchMaterial` accept the injected name (it is in `BY_NAME`); whether `matchMaterial("modid:path")` resolves a non-`minecraft` namespaced key **[not verified]**; if it does not, Eris adds no rewrite and documents that namespaced lookup goes through `ErisItems.type`.

### 5. Concurrency and lifetime

The extension happens exactly once, inside the JVM's class-definition and class-initialisation of `Material` in the plugin-layer loader, before any plugin class loads (the layer exists before plugins; `PluginService` installs the transformer before `binding.start`). After that the enum is immutable like any enum: `values()` is a stable array, `EnumSet`, `EnumMap` and plugin `switch` tables are consistent, and no Eris code ever mutates it. A mod that registers items later (not possible in NeoForge after the registry freeze) is not supported; a data-pack reload never changes `Material`.

### 6. Mods removed, added or renamed between runs

- **Added**: new key gets a new row and a new constant, appended last; no existing ordinal changes.
- **Removed**: the row stays reserved, no constant is injected. `Material.getMaterial("OLD_NAME")` returns `null` and `valueOf` throws `IllegalArgumentException`, which is what Paper does for a material that no longer exists; plugin config that held the name behaves as for a removed vanilla item. Ordinals of constants after the removed row shift (documented). Items of the removed mod in the world are NeoForge's concern (missing registry entries), not changed by Eris.
- **Renamed key** (a mod changes the path): a new key is a new constant; the old row is an orphan. Eris never guesses a rename.
- A corrupt or unreadable table: rebuilt by assigning names from scratch in registry order, one SEVERE log line, original file kept as `.bak` (names may change that run; plugins that persisted names are then affected; this is the known cost and why the file is written atomically and only appended).

### 7. Serialization and legacy

- `ItemStack` serialization by name works for vanilla as before. A modded stack serializes as its injected constant name (`type: FARMERSDELIGHT_WILD_POTATOES`) and deserializes through `MaterialMapping`; if the name is unknown (mod removed) the deserializer returns the Paper behaviour for an unknown material; the item-loss rule applies to the live game stack, which is never touched by plugin-side serialization failures. **[not verified]** exact exception behaviour of `ItemStack.deserialize` for an unknown name on the pinned jar; test fixture asserts it.
- Plugins that store `Material.name()` in config get a stable string as long as the key is stable and the table is kept; the table is part of the server's state and belongs in backups (documented).
- Legacy materials: injected constants are non-legacy, have no legacy id, and the legacy conversion (`Material.fromLegacy`, `UnsafeValues#fromLegacy`) never returns them. `LEGACY_` is unreachable for injected names (rule in 2).

### 8. Dependency rules and where code lives

| Piece | Module | Rule |
|---|---|---|
| `LayerClassTransformer` seam on `PluginLayerLoader`, installation order, freeze flag | `plugin-runtime` | no `org.bukkit`, no `net.minecraft`; bytes in, bytes out |
| `MaterialExtender` (dry run, ASM edit of `Material`, `MaterialSetTag`, `BaseTag`, `MaterialTags`), `InjectedMaterials` (frozen set of injected names, cached vanilla universe), `ErisTagAugmenter` (`begin`, `deferLock`, `finish`), `MaterialSetTagCounterparts`, `MaterialNameTable` (TSV), `MaterialMapping` changes, `ErisMaterialTag`, `Registry.MATERIAL` | `versions/mc-1.21.1/paper` | Paper API and ASM here only. The rewritten Paper classes call `InjectedMaterials` and `ErisTagAugmenter` by name; this works because the binding jar and paper-api share the one `PluginLayerLoader` (ADR-007), so the layer loader resolves both. **Publication**: `InjectedMaterials` is filled once, by the dry run, from the list **actually injected** (after collision resolution and after the stage-1 decision), never from raw table rows: reserved rows of removed mods and names regenerated after a corrupt table are not in it unless a constant was really injected. Before publication, and in stage 1, `contains` is false for everything and the rewritten classes are not in use. |
| Key lists and `ItemTypeInfo` | `bridge-api` (existing `ItemBridge#keys`; **no new method expected**; if block-only keys need `BlockBridge#keys`, that goes through `eris-architect` first) | version neutral |
| Registry keys from the NeoForge registries | `versions/mc-1.21.1/platform` (existing) | Minecraft here only |
| Fixture plugin and modded fixture | `test-plugins`, platform test mod | Paper API only in `test-plugins` |

## Owner confirmations (2026-12-20)

- The name table stays at `<server>/.eris/material-names.tsv`; `Registry.MATERIAL` includes modded constants; a transformer failure falls back to stage 1 with a SEVERE log; the boot-time budget is an acceptance criterion with the number measured on ATM10.
- Sets whose counterpart tag fails the equivalence gate stay vanilla-only. A per-set list of extra tag ids in `eris.toml` is **not** added now; revisit it only if real packs show a need.
- Sets with no counterpart tag (class D) stay vanilla-only. Modded items reach plugins through `Tag.*` and the key API. Name matching on modded names is not used anywhere.

## Approvals this ADR depends on

ADR-015 and ADR-020 are accepted and amended here (ADR-015 decision 2, ADR-020 decision 3). ADR-020's header was stale (`draft`); the review rounds took place (commits 1725bd4 and 4a53490) and `docs/adr/README.md` lists it as accepted, so the header is updated with this change. Both amendments take effect only when ADR-029 is accepted.

## Consequences

- Plugins that read or compare `Material` see modded items and blocks as real constants, with correct `getKey`, `isBlock`, `isItem`, `isSolid`, stack size and registry-driven `Tag` membership. Plugins written for Paper need no change.
- `MaterialTags` is immune to the Youer #574 class of failure for every mod, not only for the one reported: the pattern universe is vanilla-only by construction, `ensureSize` keeps its strict meaning, and modded members enter only afterwards and only through real data tags. A modded pickaxe is in `MaterialTags.PICKAXES` only if the pack's `minecraft:pickaxes` tag lists it; a modded set with no counterpart (class D) stays vanilla-only.
- The enum grows (a large pack such as ATM10 with 468 mods can add tens of thousands of constants: **[not measured]**). Class size, `values()` clone cost and `EnumSet` word size (a bit set of `ceil(n/64)` longs) grow with it; plugins that call `Material.values()` in hot paths pay more. Budget in acceptance criteria. The JVM method-size limit of 64 KB applies to `$values()` and to the constant-creation code; the extender emits the modded constants through a helper (a static array filled in chunks), not as one method body. **[not verified: needs a measurement with the real ATM10 key count]**.
- The layer loader gains a transformer seam with one more rule: it must be installed before the first Paper class loads.
- ADR-015 decision 2 and the "opt-in" wording in the roadmap "Decisions taken" question 1 change; roadmap section 4.3 only gets an adopted/avoided note on the Arclight row.
- Implementation prerequisite: `asm-util` (ASM `CheckClassAdapter`) is not yet in `gradle/libs.versions.toml` or `docs/THIRD-PARTY.md` (only the ASM core is); add both, with the licence entry, in the first implementation step./

## Risks

1. A plugin or library that mirrors `Material` (XSeries `XMaterial`) fails on an unknown constant **[verified as a hybrid-wide issue: XSeries #239; not tested with Eris]**; acceptance test with a bundled XSeries copy.
2. Name-pattern code inside plugins (see 3) can still treat a modded constant as vanilla.
3. Ordinal shift after a mod is removed; a plugin that persisted `ordinal()` breaks (same as Paper across versions).
4. Constant count and class-file size limits (above); the 64 KB method limit.
5. Another class defines `Material` earlier than the transformer is installed (fallback to stage 1 with a SEVERE log, never a crash).
6. Tag-set augmentation risks: (a) the `c:` counterparts are broader or narrower than Paper's pattern sets, so the equivalence gate may leave many sets vanilla-only (accepted: correctness over coverage); (b) a pack whose mods do not tag their items in the vanilla/`c:` tags gets no modded members in `MaterialTags` (the data decides, by design); (c) membership of a `MaterialTags` set is frozen at the first touch of `MaterialTags` and ignores later data-pack reloads; (d) a plugin that relies on a set being exactly the vanilla one (for example to size an array by `getValues().size()`) now sees more; (e) the `BaseTag#lock()` edit touches a class every plugin can call, so the augmenter must stay a constant-time early exit for foreign keys; (f) equivalence of tag and set was checked only by file name so far **[not verified]**.
7. Plugin-built sets: `new MaterialSetTag(Predicate)` and `new MaterialSetTag(NamespacedKey, Predicate)` filter `Material.values()` directly and see injected constants; a plugin predicate by name (`name().endsWith("_SPONGE")`) can match a modded constant. Eris does not intercept this (Paper semantics, and plugin code has no size check to fail); the `BaseTag` pattern methods stay vanilla-only. Residual and documented.
8. A Paper class other than `MaterialSetTag` that enumerates `Material.values()` and checks counts. The scan of the pinned jar is complete (2026-12-25, ADR-057 section 6) **[verified: javap and constant pools]**: outside `Material` itself the callers are `MaterialSetTag` (its two predicate constructors and `getAllPossibleValues`) and the `switch` tables of `org.bukkit.material.Crops` and `Wood`, which are safe; `Registry$SimpleRegistry` lists constants by key. `MaterialTags` is the only class that checks counts. Its two predicate sets, `DEEPSLATE_ORES` and `WAXED_COPPER_BLOCKS`, use `add(Predicate)`, which goes through `getAllPossibleValues`, so decision 3 covers them. `EntityTags` has the same defect for `EntityType` and is fixed in ADR-057, not here.
9. A plugin that calls `Enum`-reflection on `Material` (`getEnumConstants`) sees the extended list; correct by design.
10. Blocks that are not items (modded fluids, technical blocks) get constants too (`isItem()` false). A plugin that assumes every non-legacy constant is an item is as wrong as on Paper with `WATER`.
11. `Container`/`BlockInventoryHolder` of modded blocks (Youer #622) is not solved by this ADR (ADR-022).
12. The table lives in the server directory; a server copied without it renames constants (documented).

## Acceptance criteria

1. **Contract tests** (`versions/mc-1.21.1/paper`, no server): `MaterialExtender` on the real `Material` bytes of the pinned jar with a synthetic key list: vanilla ordinals unchanged; `values().length == vanilla + injected`; `BY_NAME` finds each name; `getKey()` is the real key; `isLegacy()` false; name rules (namespace prefix, `LEGACY_`/digit/duplicate cases, determinism, idempotent table, append-only, removed mod reserved, corrupt table); `MaterialMapping` round trip for every key; `EnumSet.allOf(Material.class)` and an `EnumMap` created before and after agree.
2. **Tag isolation test**: with a synthetic `WILD_POTATOES`-like key (`farmersdelight:wild_potatoes`), `MaterialTags` initialises, `MaterialTags.POTATOES` has exactly 3 values, every `ensureSize` of the 78 passes; `Tag.ITEMS_*` includes a modded constant only when the fixture data tag lists it.
   - **Fixture test (user decision 3)**: with Farmer's Delight's `WILD_POTATOES` present (real mod in the opt-in ATM10 run, or a fixture mod registering `farmersdelight:wild_potatoes`), `MaterialTags` class initialisation succeeds, `MaterialTags.POTATOES` contains it **only if** the fixture data tag counterpart lists it (run both ways: tag absent, set has exactly the 3 vanilla members; tag present, set has 4); a fixture modded pickaxe is in `MaterialTags.PICKAXES` only if it is in the real `minecraft:pickaxes` tag and is absent when it is not, even though its name ends in `_PICKAXE`; a class D set (`SPONGES`) never gains a modded member from its own name, and only `COLORABLE` inherits modded members, from `Tag.WOOL`/`Tag.CARPETS`; no set gains a vanilla constant it did not have under official Paper.
   - **Equivalence gate test**: for every class A set the vanilla members of the counterpart tag equal the Paper set; the test prints the sets that fail and they are removed from the table.
   - **Legacy safety**: `MaterialSetTag#getAllPossibleValues` does not throw with the hundreds of `LEGACY_*` constants present and returns exactly Paper's constants (legacy and vanilla) with the injected ones removed; every one of the 78 `ensureSize` calls passes and its count equals the count under official Paper.
   - **Plugin-built sets**: a fixture plugin creates `new MaterialSetTag(m -> m.name().endsWith("_POTATOES"))` and `new MaterialSetTag(key, predicate)` (documented to include injected constants) and `new MaterialSetTag(key).endsWith("POTATOES")` (vanilla only); both outcomes are asserted so the limitation is a tested fact.
   - **Paper `Tag.*` unchanged**: for every `Tag` constant of `org.bukkit.Tag`, membership minus injected constants equals official Paper's, and no injected constant is in a tag whose data tag does not list it.
   - **Derived-set fixture (full clinit)**: a fixture with a modded helmet, a modded pickaxe and a modded skull, each in its real tag (`minecraft:head_armor`, `pickaxes`, `skulls`), runs the whole `MaterialTags.<clinit>` with all 78 `ensureSize` passing; HELMETS, PICKAXES and SKULLS contain them; ARMOR and HEAD_EQUIPPABLE contain them only if their gate passed (both outcomes are tested); ENCHANTABLE does not; no derived set was augmented by copying; COLORABLE contains a modded wool that is in `minecraft:wool` and does not contain a modded bed.
   - **Deferral tests**: `lock()` of a plugin-created `MaterialSetTag` is never deferred, also from another thread during the initialisation window; after `finish()` every set is locked and `add` throws; `finish()` with an injected fault leaves the sets vanilla, locked, one WARN each.
   - **Dry-run tests**: a corrupted rewrite of any one of the four classes, or a paper-api whose SHA-256 differs, yields stage 1 for all four (one SEVERE, `Material` unchanged, `MaterialTags` unfiltered and vanilla, server running); the four arrays pass the JVM verifier with `-Xverify:all`; an injected name that equals a `LEGACY_` or vanilla constant is re-suffixed or dropped.
   - **Safety tests**: the augmenter throwing (injected fault) leaves `MaterialTags` initialised and the set vanilla with one WARN; a plugin-created `MaterialSetTag` with its own key is untouched by `lock()`; adding to a locked set still throws `UnsupportedOperationException`; concurrent first touch of `MaterialTags` from two threads gives identical sets.
3. **Parity test with a modded fixture** (platform test mod registering an item, a block and a block-less item): the fixture plugin sees constants for them; `ErisItems.keyOf(new ItemStack(constant))` equals the key; `ErisItems.type(key).createItemStack(1)` and the constant stack are `isSimilar`; both APIs agree through `MaterialMapping`; round trip through an inventory leaves the stack bit for bit unchanged and never `AIR` (ADR-020 lossless rule); a vanilla-only pack behaves as before (original bytes returned, asserted by hash).
4. **Fixture plugin** in `test-plugins` (Paper API only): uses `MaterialTags`, `Tag`, `EnumSet<Material>` and `EnumMap<Material,?>` built at `onLoad`, a `switch` on `Material` with `default`, `Material.valueOf`/`getMaterial`/`matchMaterial` of the injected name, `ItemStack` `serialize`/`deserialize` through YAML and a config round trip, `Registry.MATERIAL`, and a bundled XSeries copy that must not throw. It runs under official Paper (reference build, ADR-011) for the vanilla half and under Eris with the modded fixture for the rest; the vanilla half is identical.
5. **Order of events test**: the transformer is installed before `binding.start`; a test that loads `Material` earlier proves the SEVERE fallback to stage 1 and a running server.
6. **ATM10 stress** (also measures `MaterialTags.<clinit>` time and the cost of the cached `vanillaUniverse()` against the unfiltered per-call recomputation, with the real key count) (opt-in, `-Deris.test.atm10`, 468 mods): server with the fixture plugin starts, `MaterialTags` initialises, extension count and extension time are recorded in `docs/BASELINE.md`; extension adds under an agreed budget (to be set from the first measurement; the task budget is a boot cost only when plugins exist, never a tick cost); tick time with the plugin idle is equal to the run without the extension within noise; no new warnings or errors in the log.
7. **No plugins**: a server with no plugin has no layer, no table file, no transformer and the same log, class set and tick cost as before this ADR (existing no-plugin parity test stays green); with plugins but a vanilla-only registry the `Material` bytes are untouched.
8. Architecture rules green: `plugin-runtime` imports neither Paper nor Minecraft; ASM only in the paper module; `MaterialMapping` is the only class that converts between `Material` and keys (extend the G6 ArchUnit rule if one exists).
   Additional tests for the risk list: (risk 3) ordinal shift: removing a mod's row leaves vanilla ordinals unchanged and the other injected ordinals in table order; (risk 4) a synthetic list of about 50,000 keys is injected with chunked `$values()` and constant creation, every method of the rewritten `Material` stays under 64 KB, the class loads and `values().length` is right; (risk 6b) a pack that does not tag its items gets no modded member in `MaterialTags` (data wins, nothing guessed); (risk 6c) membership of `MaterialTags` sets is unchanged after a data-pack reload while `Tag.*` follows the existing behaviour; (risk 6e) `deferLock` for a foreign key returns after one comparison with no allocation (micro-benchmark or allocation test); (risk 10) a block without item has `isItem() == false` and `isBlock() == true`; risk 12 (the table lives in the server directory) is documentation only: the backup note in decision 2, no test.
9. Docs, exactly: with this draft, ADR-015 (decision 2) and ADR-020 (decision 3 lines) carry an amendment that takes effect when ADR-029 is accepted, the roadmap (G6, decisions table, 4.3) points to ADR-029, and PROGRESS lists it as pending; when implemented, PROGRESS ticks it, the README compatibility table and `docs/BASELINE.md` (extension count and boot cost) are updated, and the ADR README row is added at merge time.

## Not verified, to assign to `mc-internals-investigator` before acceptance

- **Prerequisite, first implementation step**: that every Paper API class (`Material`, `BaseTag`, `MaterialSetTag`) is defined through `PluginLayerLoader#findClass`, which is the premise of the `LayerClassTransformer` seam. If the layer loader delegates to a parent or a `URLClassLoader` path that bypasses `findClass`, the seam must be placed where definition really happens before anything else in this ADR is built.
- The JDK 21 `Class#getEnumConstantsShared` and `switch`-map claims above (read the JDK source).
- `Material#getNewData`/`getData` for non-legacy constants; `matchMaterial` with a namespaced key.
- Youer #622 and the Arclight/DynamicEnum mechanisms (read the source, not names).
- `ItemStack.deserialize` for an unknown material name on the pinned jar.
- Constant count of the ATM10 registries and the 64 KB method limit.

## Amendment A: classes changed at build time, saved data, and WorldEdit (2026-12-25)

- Status: accepted by the owner; tracks 1, 2 and 5 implemented. The owner decided on 2026-12-25 to bring this ADR forward so that WorldEdit handles mod blocks.
- Relates to: ADR-057 (same mechanism for `EntityType` and `Biome`), ADR-059 (WorldEdit adapter; this is its track E), ADR-026 (replaced classes), ADR-020 (items).
- **Replaces** decision 1 (run-time transformer, dry run, hash check, `LayerClassTransformer`), edit 2 of decision 3 (the deferred lock) and the part of decision 8 about them, with their tests. **Keeps** the names, the name table, the tag rule and `Registry.MATERIAL`.

Evidence tags: **[measured]** on 2026-12-25; **[bytecode]** read with `javap` or a decompiler in paper-api 1.21.1, WorldEdit 7.3.9 or ChestShop 3.12.2; **[to verify]** open. The measurements used throw-away code that is not committed: a boot of the 76-mod pack that dumped the registries, the two changed classes built with ASM and loaded with the pack's keys, and WorldEdit's own classes fed with the pack's block properties.

### A1. Numbers for the 76-mod pack [measured]

| | Vanilla | Pack |
|---|---|---|
| Items / blocks in the registries | | 11,279 / 7,979 |
| `Material` constants | 1,943 (463 of them legacy) | 12,792 (10,849 added) |
| Names that collide with each other or with vanilla | | 0 |
| Block states | 26,834 | 238,523 |
| First use of `Material`: time, heap | 0.32 s, 0.8 MB | 0.86 s, 6.2 MB |
| WorldEdit's block table as shipped: time, heap | 0.4 s, 71 MB | 2.1 s, 635 MB |
| WorldEdit with states on demand (A6), nothing used yet | | 0.02 s, 7 MB |

The name table would be about 0.8 MB. The WorldEdit rows are a simulation outside the server and leave out the lookup of each state's game id, so the real time is higher.

ATM10 was not run. Its language and block state files name about 78,000 entries and 54,000 blocks, again with no collision. At the pack's average of 31 states per block, WorldEdit as shipped would need over 4 GB there (**estimate**). The owner rejected that cost on 2026-12-25: states may exist only for blocks that are used. A6 has the design.

### A2. Mechanism

Decision 2 of ADR-057, applied to `org.bukkit.Material` and `com.destroystokyo.paper.MaterialSetTag`. A build task changes them with ASM and packs them at the root of the binding jar. They ask `ModdedEnums` for the added constants while they initialise. A prototype of both passed the JVM verifier with the pack's keys, kept every vanilla ordinal, and `EnumSet`, `EnumMap`, `valueOf` and `getMaterial` agreed **[measured]**.

- **`Material`**: a private constructor that takes the real key, and `$values()` followed by the added constants, built in a loop. Added constants must come last, because `isTransparent` and `isEmpty` switch on vanilla ordinals **[bytecode]**.
- **`MaterialSetTag`**: `getAllPossibleValues()` returns only Paper's own constants. This one edit is the whole isolation: all 95 sets of `MaterialTags` start from listed constants, and every name pattern goes through this method **[bytecode]**. With the pack's keys, `MaterialTags` fails without the edit (`ARROWS - Expected 3 values, got 10`, the Youer #574 failure) and initialises with it **[measured]**. The two classes therefore ship together.
- **One constant per key**, for the union of items and blocks, because `Registry` rejects a duplicate key. Left out: every key that already has a Paper constant.
- **Published data** per constant: name, key, maximum stack size and maximum damage. The last two are fields of `Material`, so they cannot come from the registry later. Damage is capped at 32,767 because the field is a `short`. `bridge-api` already has all of it.
- **Vanilla names** for the collision check come from a list written at build time. Reading `Material.values()` would initialise the class too early.
- **Failure policy** as in ADR-057: the enum stays vanilla, one SEVERE line, today's placeholder behaviour. A Paper pin with another class shape fails the build.
- ADR-026 asks for each replaced class by name. This amendment allows these two, and `com.destroystokyo.paper.MaterialTags` in track 4. Each needs its row in `docs/THIRD-PARTY.md` and in the shipped notices, as in ADR-057 decision 5.

Constants written as real fields of the class (the run-time design allowed it) are rejected: a class file holds at most 65,535 fields, fewer than ATM10 has entries.

### A3. Names and the name table

Names follow decision 2. With no collision in either pack a name depends only on its key, so the table is not needed for the common case. It stays, for three reasons:

1. If a second mod brings a colliding key, the first keeps its name.
2. **Order.** ChestShop finds the item of a shortened sign text by taking the first match in `Material.values()` **[bytecode]**. With the table's order a new mod comes last and cannot take over an existing shop sign. With sorted keys it could, and the shop would sell another item.
3. It tells a removed mod's name from a typing error (A4).

Keys that are new in the same start are appended sorted by key, so the first start does not depend on mod loading. A row is the key and the name; the item and block flags are dropped. The file is created only when plugins run and a mod entry exists.

### A4. Saved data

Today a mod's item is saved as `type: STRUCTURE_VOID` with the real key in its meta (`eris-type`). Three rules, all needed **before** the constants exist:

1. **Files written by today's builds must still load.** `ErisItemStack` and `ErisItemFactory` recover the real item only if its key has no constant. Once it has one, every mod item in existing kits and shops would load as a real structure void. The test must become "is not a vanilla key", in these two and in `ErisItems.snapshotOf`. It applies to every meta, not only to one just read from a file: ChestShop builds the item of an old sign as `new ItemStack(STRUCTURE_VOID)` plus the meta of a stack from its database **[bytecode]**. Accepted, as today: a plugin that puts a mod item's meta on a real structure void gets the mod item.
2. **A removed mod must not delete saved items.** `ItemStack.deserialize` asks `UnsafeValues#getMaterial(name, version)`, which is Eris code. A null answer makes the constructor throw, Bukkit logs it and returns null for the item, and the plugin's next save can erase it **[bytecode]**. For a name in the table without a live constant, Eris answers the placeholder instead. The meta keeps the key, the item is saved again unchanged, and it works again when the mod returns. Giving such an item to a player fails with an error, as today.
3. **Every item without a vanilla key is saved with its meta**, even an empty one. Today that depends on the placeholder type.

`MaterialMapping` derives keys from names today; it must use `Material#getKey()`.

**Found while implementing rule 1 (track 1).** Two more places decided what is saved:

- `ItemStack.deserialize` and `new ItemStack` give Bukkit's own stack class, whose `serialize` leaves out the meta when `ItemFactory#equals(meta, null)` is true **[bytecode]**. A mod item without components lost its key the second time it was saved. The factory now answers false for the meta of an item without a vanilla key.
- A stack handed out by the binding was saved under its own class name (`==: dev.brms.eris.mc1211.paper.ErisObjects$1`, or `CraftItemStack` with the facade). Nothing registered those names, so the file did not load at all, for vanilla items too. Both classes are now saved as `org.bukkit.inventory.ItemStack`, as Paper does, and the old names are registered so that existing files load (`SavedTypes`; the full list is in the ADR-020 note on type names).

Limits:

- A plugin that stores only the name (such as EssentialsX `worth.yml` or the lists of GriefPrevention) sees an unknown material when the mod is gone, as on Paper after a removal. GriefPrevention marks the entry in its config and does not delete it.
- A config that lists `STRUCTURE_VOID` to mean "any mod item" stops matching mod items. The release notes must say so.
- **Gson** writes `null` for an added constant **[measured]**. Today it writes `STRUCTURE_VOID`, which also loses the item. Accepted; revisit if a target plugin stores materials this way.
- World data is not touched. What happens to blocks of a removed mod in a chunk is NeoForge's behaviour.
- Going back to an older Eris build: it does not know the new names, so items saved by the new build fail to load there. Back up `plugins/` before the update.

### A5. `BlockType`, `ItemType` and block states

- `Registry.BLOCK` and `Registry.ITEM` already hold mod entries. `asMaterial()` answers null for them today and will answer the constant.
- Block states already carry mod properties as text, through the game's own parser (ADR-022). Every property name and value in the pack uses only `a-z`, `0-9` and `_` **[measured]**.
- `Material#isBlock`, `isItem`, `isSolid` and `createBlockData` work through those registries. `isBurnable`, `isFlammable`, `isInteractable`, `hasGravity` and `getSlipperiness` are not implemented in `ErisBlockType`, for vanilla too. WorldEdit itself does not call `isBurnable`.
- `Tag.*`, `CraftMagicNumbers` and `ErisInventory` use `MaterialMapping`, so they follow without a new contract.

### A6. WorldEdit

- **It accepts mod entries.** It registers a block type for each constant with `isBlock()`, with no `minecraft` guard. The adapter reads the properties from the game's block and supports boolean, direction, enum and integer **[bytecode]**. The pack has no other kind (ADR-059).
- **Schematics** store the block's key and properties. If the mod is gone, WorldEdit loads the block as air with a warning; the file is unchanged until someone saves over it. This is WorldEdit's behaviour everywhere.
- **Without the adapter** (today's setting) block properties and block entity data are not carried. Mod blocks are therefore promised only after ADR-059 tracks A to D.
- Could a mod container drop its items when an edit replaces it, so that `//undo` duplicates them? Not for the four containers tried (Mekanism bin, Sophisticated Storage chest and barrel, Farmer's Delight cabinet): no drops and no duplication (ADR-059, "Mod blocks with states on demand"). Other containers are not tried.

#### States on demand (owner requirement, 2026-12-25)

**Who builds the whole table.** One loop: `Capability.WORLD_EDITING.ready`, which runs once at the first `WorldInitEvent`. For each registered block it calls `getAllStates()` and gives each state its game id. Everything else in WorldEdit already works per block: `BlockType` builds its states the first time that block is used and keeps them **[bytecode]**.

| Operation | States it builds |
|---|---|
| Typing a block, with or without properties; `*block`; tab completion | that block (completion of names: none) |
| Reading the world: `//copy`, `//count`, `//replace`, history for `//undo` | the blocks met in the region |
| Schematics | the blocks in the file's palette |
| Masks by type or `##tag` | none for the tag; only the blocks read |
| WorldGuard | the blocks it reads through WorldEdit (sponge and sign checks); its other checks use types only |
| **Pattern `##tag` and `##*tag`** | every block of the tag |
| **Old numeric ids** | 448 vanilla blocks, 8,432 states, 28 MB **[measured]**, whatever the pack |
| **`//regen`** | expects the full table: it throws for any block not used before, vanilla blocks included |

**Design.** Four small edits when WorldEdit's classes are loaded, through the transformer Eris already runs on plugin jars (ADR-024, ADR-012). The jar on disk is not changed.

1. `ready` does nothing.
2. `BlockState.generateStateMap` gives each new state its game id before it returns. No state can be seen without its id, so the hash-code caches described below are never used.
3. `BlockStateIdAccess.register`, `getBlockStateById` and `clear` become `synchronized`. The table was filled once at start and is now filled during use, and plugins may read schematics on other threads.
4. `LegacyMapper` loads on its first lookup instead of at start, so typing a block by name does not load it.

Reading a block whose id is not known yet needs no edit: the adapter already falls back to the block's text form, which builds that block.

**Result.** Edits 1 to 3 were built with ASM and run with WorldEdit's classes and the pack's blocks **[measured]**. Edit 4 is covered by `WorldEditLazyStatesTest`, and numeric ids and an MCEdit `.schematic` worked on the pack (ADR-059).

| Used | States | Heap |
|---|---|---|
| nothing | 0 | 7 MB (the 7,979 block types) |
| `minecraft:oak_stairs` | 80 | 0.2 MB |
| `computercraft:cable`, the worst block of the pack | 6,400 | 35 MB, 0.4 s once |
| 300 random blocks | 7,542 | about 18 MB |
| every block, from 8 threads at once | 238,523 | 635 MB, each state with its own id, as with the full table |

For ATM10 the first row would be about 50 MB (**estimate**). States of a used block stay until the server restarts.

**The unit is the block, not the single state.** Typing one state of the cable builds its 6,400 states, because WorldEdit finds a state through the others.

**Large tags as a pattern.** `//set ##minecraft:mineable/pickaxe` means 3,349 blocks and 139,672 states in the pack, about 370 MB (**estimate**). Eris counts the states before it builds them, from the property sizes, and refuses the pattern above 50,000 with a message that asks for a smaller tag or a list of blocks. Nine of the 1,018 tags in the pack's files are above it, `minecraft:walls` (64,662) included. The same tags work as masks. This is a fifth edit, in `BlockCategoryPatternParser`.

#### Track 5 as built

`WorldEditLazyStates` in the Paper binding holds the edits. They follow the list above, with three points it did not cover, all read from the 7.3.9 bytecode:

- **`unready` does nothing either.** As shipped it empties the table and `ready` refills it; `WorldEditPlugin#onDisable` posts the `PlatformUnreadyEvent` that calls it. With `ready` empty, the states built before a disable would be left without ids for good.
- **Invented ids start at 2^23.** WorldEdit gives a state the game has no id for the lowest free number. With the table filled during use, a block built later could own that game id, so the numbers now start above any game id. This is one constant in `BlockStateIdAccess`, part of edit 3.
- **Withholding the adapter** replaces each `PaperweightAdapter` class with an empty synthetic class, which WorldEdit's adapter loader passes over without a message. The NMS grant itself stands. "Listed in `nms-plugins`" means the grant came from that list, not from the database or the scan (`CompatDecisions#nmsForced`).

The ids of one block are assigned at the end of `generateStateMap`, inside the block's own lock, so no other thread gets the map before every state has its id.

**`//regen`** does not work yet (ADR-059 track F). Without the full table it fails for every block that has not been used since the start, vanilla blocks included, not only for mod blocks. Track F makes it read blocks through the adapter's `adapt(BlockState)`, in an edit with its own shape check (ADR-059 decision 6).

**Blocks with another kind of property** now fail alone: an edit that types or reads one stops with an error. With the full table, one such block (ATM10 has one class) stopped the table half-way, and states without an id are cached by hash code, where two states can share a value and a wrong block could be placed. No `bridge-api` change is needed any more.

**Other options.**

| Option | Heap on the pack | Verdict |
|---|---|---|
| As shipped | 635 MB | rejected by the owner |
| Only skip the loop | 7 MB | unsafe: states without ids, see above |
| **Build and register per block** | 7 MB plus the blocks used | **chosen** |
| Build the full table on first use | 635 MB after one command | rejected by the owner |
| Smaller state objects, as WorldEdit 7.4 has | not measured; still grows with the pack | more code to replace, same flaw |
| State ids computed by the adapter on each call | as chosen | more edits, slower, no gain |
| FastAsyncWorldEdit | cannot hold the pack | it builds all states in a static initialiser and numbers them with a 16-bit `char` (65,535 at most, the pack has 238,523) **[bytecode]** |

**When WorldEdit changes.** Before the plugin loads, Eris checks that every class to edit has the expected shape, and applies all edits or none. The three classes of edits 1 to 3 are the same in the sources of 7.3.9 and 7.3.19, apart from one line in `equals`. In 7.4 the loop is still there but `BlockState` was redesigned, so the edits need new work for it. If the shape is unknown, Eris logs one WARN and does not give WorldEdit the adapter. It then runs on its generic path, where a block has one state and no table grows with the pack: no block properties, no block entity data. An owner who lists WorldEdit in `nms-plugins` gets the adapter with the full table, and the WARN says so.

### A7. Without plugins

Nothing changes: no plugin layer, no key read, no table, no hook added. With plugins and no mod entries, the enum equals Paper's.

### A8. Tracks

Size as in ADR-059. Each is merged alone, in this order; 4 is independent once 2 is in.

| Track | Owner | Scope | Size | Acceptance |
|---|---|---|---|---|
| 1. Saved data | `paper-plugin-engineer` | A4 rules 1 and 3, `MaterialMapping` on real keys; nothing visible | S | YAML and `serializeAsBytes` data written by today's build load to the same item, also when a plugin moves the loaded meta to `new ItemStack(STRUCTURE_VOID)`; all of it tested with a mod key that has a constant |
| 2. Constants | `paper-plugin-engineer` | A2, A3, A4 rule 2; reuses the build task of ADR-057 track 1, or brings it if this goes first | M | on the real layer: vanilla names, ordinals and keys unchanged, a colliding pair, 50,000 keys, `MaterialTags` initialises with all sizes as on Paper; `Tag.*` holds a mod member only if the data tag lists it; table append, order, removed mod and corrupt file; a saved item survives remove, save and return of its mod; unpublished or failing list gives today's answers |
| 3. Plugins on the pack | `stability-perf-engineer`, then `eris-compat-tester` | EssentialsX, GriefPrevention, ChestShop and WorldGuard with mod items and blocks | S | no new error at start, start time and heap recorded; a mod item in a kit and in a shop is the same item after a restart, and so is one from a kit, shop sign and shop database written by today's build; protection of mod blocks is no weaker than before |
| 4. Modded members of `MaterialTags` | `paper-plugin-engineer` | decision 3, with one call at the end of `MaterialTags.<clinit>` that adds members through a method of `MaterialSetTag`; no change to `BaseTag` | M | the equivalence gate and `MaterialTags` tests of the original acceptance |
| 5. States on demand | `paper-plugin-engineer` | the edits of A6, the shape check and the tag limit; may start now. Must be in before WorldEdit has both the adapter and track 2 | M | with the real jar: no state after start; one block builds only its own states; ids equal the game's for every state of the test blocks; parallel use; a block with an unsupported property fails alone; a changed class gives the WARN and no edit; numeric ids and old `.schematic` files still load; `WorldEditDifferentialTest` unchanged |
| 6. WorldEdit on the pack | `paper-plugin-engineer`, run by `stability-perf-engineer` | A6, after tracks 2 and 5 and ADR-059 tracks A to D | M | on the pack: `//set` with mod properties, `//copy`, `//paste`, `//undo`, `//replace` and a schematic round trip; a filled mod chest keeps its contents through `//set 0` and `//undo` with no item lost or duplicated; heap recorded at start and after the run, against A6 |

Track 1 must be in the build before or together with track 2. Track 2 without it damages saved items.

**Found while implementing track 2.**

- **No build-time name list (A2).** The initialiser hands `ModdedMaterials` its vanilla constants, so the collision check needs no list. `publish` then initialises `Material` itself, so the table is written and every failure logged before a plugin loads.
- **When the table fails (A3).** A constant exists only once its row is on disk: if the file cannot be written, new keys get no constant and their items keep the placeholder form, which needs no name. If the file cannot be read it is left alone and every key gets its derived name, so that saved items still find theirs. A damaged file is salvaged row by row instead of being rebuilt, because each valid row keeps the name of a removed mod; the file as it was is copied to `.bak`, `.bak.1`, and so on. A row is valid only when its name is the one derived from its key, plain or with the key's hash, so that a row cut inside its name is not taken for a shorter one; an empty file and a last row without a newline count as damage.
- **Code that read names.** `Containers#typeOf`, the typed block states (`_SIGN`) and the legacy conversion (`fromLegacy` strips `LEGACY_` and looks the rest up) now skip added constants. Mod blocks behave there as before.
- **A permission per material.** EssentialsX registers one permission per constant, one by one. Each rebuilt the expanded default permissions (ADR-014, Amendment D), which froze the start for many seconds on the pack. A new permission now rebuilds them only when it can change them, and the node registry is no longer copied for each node.
- **Limits.** An entry that has only `type: MOD_X` and no meta, such as one written by hand, loads as a real structure void after its mod is removed. A table that is lost, or unreadable while its mod is gone, leaves that mod's saved items unloadable.
- **Before track 5.** WorldEdit has no adapter by default, so it does not build a state table. An owner who lists it in `nms-plugins` gets the adapter and, with these constants, the full table of A6. Track 5 must be in before ADR-059 track D.

### A9. Open items of the original ADR, now closed

- `matchMaterial("mod:item")` finds nothing: it strips the colon. Unchanged; plugins use the constant's name or the key API **[bytecode]**.
- `getData` and `getNewData` reject every modern constant, added ones included **[bytecode]**.
- In paper-api, `Material.values()` is called by `MaterialSetTag` and by the `switch` tables of two legacy classes (`Crops`, `Wood`) **[bytecode]**. `Registry.MATERIAL` uses `getEnumConstants`.
- Plugins do list all materials: EssentialsX registers one permission per constant, and WorldGuard and ChestShop loop over them **[bytecode]**. The cost is part of track 3.
- `asm-util` is no longer needed.
