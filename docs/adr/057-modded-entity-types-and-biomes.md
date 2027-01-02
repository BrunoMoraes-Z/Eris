# ADR-057: Modded entity types and biomes as enum constants

- Status: accepted; tracks 1 and 2 and steps 1 to 4 of track 5 implemented; the rest of tracks 3 to 5 open
- Date: 2026-12-25; amended the same day (section 6, `EntityTags`; section 7, mod horses and minecarts; section 8, the horse and minecart contract)
- Relates to: ADR-007 (plugin layer), ADR-011 (reuse), ADR-015 and ADR-020 (key API), ADR-022 (biomes), ADR-025 (entity shapes), ADR-026 (shadow class), ADR-029 (`Material`), ADR-055 (biome writes)
- Evidence: `javap` on the pinned paper-api 1.21.1 jar, Paper 1.21.1 build 133, WorldEdit 7.3.9, WorldGuard 7.0.12, FastAsyncWorldEdit 2.16.3 and NeoForge 21.1.268. Arclight `FeudalKings` at `a3e2991f` and Youer `1.21.1` at `02b608c4` were read on GitHub; only their behaviour is described. No server was run, and neither failure was reproduced for this ADR.

## Context

`EntityType` and `Biome` are enums in the 1.21.1 API. Eris answers `EntityType.UNKNOWN` for a mod's entity (`ErisEntity.typeOf`) and `Biome.CUSTOM` for a mod's biome (`Blocks.biomeOf`). Two failures were seen with the 76-mod pack.

**1. WorldGuard throws on every spawn of a mod's mob.** `WorldGuardEntityListener.onCreatureSpawn` passes `event.getEntityType()` to WorldEdit's `BukkitAdapter.adapt(EntityType)`, which calls `getKey()`. `UNKNOWN` has no key, so it throws `IllegalArgumentException`. The `mob-spawning` and `deny-spawn` checks come after that line and never run. WorldGuard does accept a type WorldEdit does not know (it tests for null), so only the exception stands in the way.

**2. `//setbiome` throws in `BiomeChange3D.<init>`.** The reported cause is confirmed by reading:

1. `ChangeSetExtent.setBiome` records the old biome first: `new BiomeChange3D(position, getBiome(position), biome)`.
2. Without its NMS adapter, which is how WorldEdit runs on Eris by default, `BukkitWorld.getBiome` is `BukkitAdapter.adapt(World#getBiome)`.
3. That looks up `minecraft:custom` in WorldEdit's registry. `WorldEditPlugin.initializeRegistries` skips the constant named `CUSTOM`, so the answer is null.
4. The constructor calls `checkNotNull` on the **previous** biome. Any edit that touches a mod's biome fails, whatever the new biome is.

### What the others do

| | Entity type without a constant | Biome without a constant | How constants are added |
|---|---|---|---|
| Paper | `CraftEntityType.minecraftToBukkit` throws. It never answers `UNKNOWN`: the comment in `ErisEntity` that says so is wrong | `Biome.CUSTOM`. WorldEdit works there because its NMS adapter reads biome keys from the game | not at all |
| Arclight | a constant `MODID_PATH` with the real key; `getName()` is the full key; class `Entity` at first, refined later | a constant `MODID_PATH` with the real key | after class initialisation, writing `$VALUES` and the key field with `Unsafe`, then reloading the API registries |
| Youer | the same, with the source of the enum changed (public, mutable key); type id is a hash of the name cut to 16 bits | the same | after class initialisation, with `Unsafe`, then clearing the JDK's enum caches and rewriting ordinals when needed |

Both hybrids give plugins real constants with the real key. Neither uses a custom biome provider for this. Eris adopts that result and avoids the method: ADR-029 already rejected growing an enum after it was initialised, because `EnumSet`, `EnumMap` and `switch` tables made earlier become inconsistent.

### Owner decisions that apply

- Modded items start with the key API and the enum extension comes later. ADR-029 records that the extension of `Material` is mandatory (2026-12-20). This ADR does not change when `Material` is done.
- Plugins must be able to act on mod content with full power. Mod stability comes first.

## Options

1. **Answer a vanilla biome or entity type that looks similar.** Rejected. WorldEdit would record the wrong previous biome and `//undo` would write it over the mod's biome, which is data loss. Mob rules would hit the wrong mobs.
2. **Give `UNKNOWN` a key.** Stops failure 1 only. All mod mobs stay one type, so `deny-spawn` cannot name one, and WorldEdit still skips `CUSTOM`.
3. **Patch WorldEdit's or WorldGuard's calls** with a plugin class transformer. Fixes two plugins and leaves the wrong answer for all others.
4. **Grow the enums after initialisation**, as Arclight and Youer do. Rejected as in ADR-029.
5. **Rewrite the classes when the layer loader defines them** (the ADR-029 seam). Works, but needs ASM at run time, a dry run, a hash check and a fallback.
6. **Rewrite the two classes once, when Eris is built, so that they ask Eris for extra constants while they initialise** (chosen).

## Decision

### 1. What a plugin sees

| Call | Entity type of a mod | Biome of a mod or datapack |
|---|---|---|
| constant | `TWILIGHTFOREST_BOAR` | `TWILIGHTFOREST_DARK_FOREST` |
| `getKey()` | `twilightforest:boar` | `twilightforest:dark_forest` |
| `values()`, `valueOf`, `Registry.ENTITY_TYPE` / `BIOME` | included | included |
| `getName()`, `fromName` | the full key, never the bare path, so `somemod:zombie` cannot replace `zombie` | n/a |
| `getTypeId()` | -1, as for new vanilla types | n/a |
| `getEntityClass()` | `Entity` (track 1); from track 2, `LivingEntity` for living ones, then the interface of the first entity seen (section 7) | n/a |
| `isAlive()`, `isSpawnable()` | false and true (track 1), the game's answers (track 2) | n/a |
| `translationKey()` | unsupported today, for vanilla too: `ErisUnsafeValues` has only the `ItemStack` form (track 2) | `biome.<namespace>.<path>`, with `/` as `.` |
| writes | `World#spawnEntity` spawns the mod's entity | `World#setBiome` writes the mod's biome |

`UNKNOWN` and `CUSTOM` stay, for a key that has no constant. An entity object keeps the interfaces of its real game class (ADR-025): the constant's class is a weak hint, because the game does not tell the class of a type without creating an entity.

Names follow ADR-029 section 2: upper-case namespace and path, other characters as `_`. Keys are sorted, so the order does not depend on mod loading. A name that equals a vanilla constant (`cave:spider` gives `CAVE_SPIDER`) gets `_` and four hex digits of the SHA-256 of its key. If two mod keys give the same name, the later key gets the suffix, with one WARN. There is no name table: the name depends only on the key, except in a collision, and plugins mostly store keys here.

**Difference from Paper:** a datapack biome also gets a constant, where Paper says `CUSTOM`. Mod biomes are registered through datapacks too, so the two cannot be told apart, and the real key is the more useful answer.

### 2. How

- A task in `versions/mc-1.21.1/paper` reads `EntityType` and `Biome` from the pinned paper-api jar and writes changed classes with ASM (`EntityTags` too, section 6). They are packed at the root of the binding jar, which comes first on the plugin layer class path. This is the mechanism of the ADR-026 `MavenLibraryResolver` replacement, and `LayerShadowTest` already proves the order.
- The edits, the same in both enums: a private constructor that takes the real `NamespacedKey` (the existing ones force `minecraft:`), and `$values()` returning the vanilla array followed by the constants of a list that Eris supplies, built in a loop. `Biome.translationKey()` also uses the key's namespace. Nothing else changes, vanilla ordinals included.
- The list comes from `ModdedEnums` in the binding. `PaperPluginBinding.start` publishes it as its first statement, before `PaperBinding` is created, from `ItemBridge#keys("minecraft:entity_type")` and `keys("minecraft:worldgen/biome")`. Both already answer; `bridge-api` does not change. Registries and datapack biomes are loaded by then (`ServerAboutToStart`).
- The enum is born complete. No `Unsafe`, no reflection, no run-time ASM, and nothing on the forbidden list of `CLAUDE.md`.
- Entries that equal a vanilla key, `minecraft:custom` included, are dropped. This matters: `Registry` builds an `ImmutableMap` by key and a duplicate would break its class initialisation.

**Failure policy.** `ModdedEnums` never throws into a class initialiser. If a list cannot be built, that enum stays vanilla, Eris logs one SEVERE line and behaves as today. The same happens, with its own message, if an enum was initialised before the list was published. If a new Paper pin changes the shape of any of these classes, the **build** fails instead of a server.

### 3. Existing code that must change with it

- `ErisObjects.shapeOf` trusts `getEntityClass()` of any known type. For an added constant it must keep using the bridge's category, or every mod mob loses `Monster`, `Animals` or `Tameable`, and with that the protection rules that test them.
- `ErisWorld.spawnClass` takes the last constant whose class matches. It must look at vanilla constants only, or `spawn(location, Entity.class)` would pick a random mod's entity.
- `ErisEntity.typeOf` and `Blocks.biomes()` build their maps from `values()` and need no change beyond their comments.

### 4. `Material` and the other enums

- **`Material` stays with ADR-029**: until then a modded block or item is `STRUCTURE_VOID` and `Registry.BLOCK`, `Registry.ITEM` and the key API carry the real key. Its names use the same rule, so all three enums look alike.
- **Done in ADR-029 Amendment A (2026-12-25).** ADR-029 should use this build-time mechanism instead of its run-time transformer. Its size worry disappears, since constants are built in a loop, and so do the dry run and the hash check. Its name table and tag isolation stay. That is an amendment to make when its work starts, not part of this ADR.
- `BlockType` and `ItemType` are interfaces with a registry and already hold mod entries.
- Arclight and Youer also extend `Statistic`, `PotionType`, `Particle`, `Sound`, `Attribute`, `Art`, `Fluid`, `SpawnCategory`, `Pose` and `World.Environment`. Eris adds one only when a real plugin fails on it.

### 5. Rules

- ADR-026 asks for an amendment for each new replaced Paper class. This ADR allows exactly `org.bukkit.entity.EntityType`, `org.bukkit.block.Biome` and `io.papermc.paper.tag.EntityTags` (section 6); a test asserts that the generated directory holds nothing else.
- ADR-011: GPL-3.0 classes, modified from the published jar, no Minecraft code. They need a row in `docs/THIRD-PARTY.md` and an entry in the shipped notices.

### 6. Tags built from constant names (amendment, 2026-12-25)

**Problem.** `io.papermc.paper.tag.EntityTags` fills two sets while it initialises by testing constant names, then checks the count: `HORSES` is `contains("HORSE")` with 3 members, `MINECARTS` is `contains("MINECART")` with 7. `somemod:war_horse`, `somemod:big_minecart` or any entity of a mod whose id contains `horse` changes the count. `ensureSize` throws, and `EntityTags` stays unusable for every plugin until restart. This is the `MaterialTags` failure of ADR-029 (Youer #574) in another class. **Track 1 must not be merged without this fix.**

**Scan.** All classes of the pinned paper-api jar were read with `javap -p -c`, and their constant pools searched for `values`, `valueOf`, `getEnumConstants`, `EnumSet.allOf`, `complementOf` and `range`, and `ensureSize`.

| Enum | Built by name matching | Other code that lists the constants |
|---|---|---|
| `EntityType` | `EntityTags.HORSES`, `EntityTags.MINECARTS` | `EntitySetTag#getAllPossibleValues`; the enum's own lookup maps. `UNDEADS`, `SPLITTING_MOBS` and `WATER_BASED` are explicit lists and are safe |
| `Biome` | none | none |
| `Material` | `MaterialTags` only (78 size checks) | `MaterialSetTag` (two constructors and `getAllPossibleValues`), the enum's own lookup map, and the compiler's `switch` tables in `org.bukkit.material.Crops` and `Wood`, which are safe |

`Registry$SimpleRegistry` lists the constants of any enum it holds, by key, and is safe.

**Decision.** `EnumRewriter` also writes `EntityTags`. In its static initialiser the two calls `EntitySetTag.contains(String)` become calls to a public static hook of `ModdedEnums` with the same operands, `(EntitySetTag, String)`, and the same result type, `BaseTag`. The hook adds the vanilla constants whose name contains the text, and nothing else. Every size check stays. The hook must initialise `EntityType` (call `values()`) before it asks `isAdded`. The build fails unless the initialiser has exactly these two name calls (`HORSE`, `MINECART`) and no other pattern or predicate call.

All five sets are therefore equal to Paper's. Eris never matches a mod's name against a pattern (ADR-029, owner confirmation). Section 7 adds a mod's horses and carts by their game class.

**Rejected:**
- *Make `EntitySetTag#getAllPossibleValues` vanilla-only*, as ADR-029 does in `MaterialSetTag`. The classes differ: `new EntitySetTag(key, predicate)` gets its candidates from that method, so a plugin's own set such as "every living type" would silently lose all mod entities, and `not(predicate)` could no longer remove them.
- *Relax or drop `ensureSize`*: the class would load, but every entity of a mod called `horsemod` would be a horse.
- *Choose constant names that avoid the words*: names must follow the key (section 1).

**Remaining risk.** A plugin that builds its own set with `contains("HORSE")` can match a mod's name, and its own `ensureSize` can then fail. That breaks only that plugin, as a new Minecraft version would.

**To change with the code** (`paper-plugin-engineer`): `EnumRewriter`, `ModdedEnums`, the file list in `EnumRewriterTest`, the `rewriteEnums` description in `build.gradle`, `docs/THIRD-PARTY.md`, `THIRD-PARTY-NOTICES` and `docs/PORTING.md`.

### 7. Mod horses and minecarts are known by their game class (amendment, 2026-12-25)

**Owner's request.** A mod's horse or cart (Railcraft adds carts) must be recognised as one, and not by its name. Section 6 only keeps them out of `HORSES` and `MINECARTS`. This section replaces that last part of section 6; the vanilla-only name match and the size checks stay.

**What a plugin sees today** (read in `ErisObjects`, `EntityTraits` and `CraftFacadeImpl`, not run):

| Entity | `instanceof` | In the tag |
|---|---|---|
| mod horse | `Tameable`, `Animals`; not `AbstractHorse`, not `Vehicle` | no |
| mod cart | plain `Entity`; not `Minecart`, not `Vehicle` | no |
| vanilla horse, donkey, mule, llama, camel | the same as a mod horse: **not `AbstractHorse`** | as Paper |
| vanilla chest and hopper cart | `StorageMinecart`, `HopperMinecart` (ADR-039) | yes |
| the other five vanilla carts | plain `Entity`: **not `Minecart`** | yes |

So the gap in `instanceof` is not only about mods.

**What a type can tell without an entity** (NeoForge 21.1.268 sources):

- `EntityType#getBaseClass()` always returns `Entity.class`. `tryCast` compares the type, not the class.
- The type keeps only a private `EntityFactory`, usually a lambda or constructor reference, which does not name the class it builds. The generic parameter is erased.
- Attributes do not help: carts have none, and `JUMP_STRENGTH` is on every living entity in 1.21.1.
- Creating an entity to look at it runs the mod's constructor, needs a level, uses up an entity id and posts `EntityEvent.EntityConstructing` to every mod. **Rejected: mod stability first.**
- Data tags are incomplete. NeoForge defines `c:minecarts` (exactly the seven vanilla carts) and no tag for horses. In the 76-mod pack one mod adds its cart to `c:minecarts` (Supplementaries); Immersive Engineering and Lootr do not. In the local ATM10 copy neither do Railcraft, Steve's Carts, Nature's Aura or MineColonies. The only `c:horses` found (Occultism) lists just `minecraft:horse`.

The class of a **living instance** is exact and free. All of the mods above extend `AbstractMinecart` or `AbstractHorse`, directly or through a vanilla subclass.

**Decision: use the class of the instance, and remember it for the type.**

1. *Contract* (`bridge-api`, approved here). `EntityBridge#entityKind()`, `@AnyThread`, immutable per game class, returns the new enum `EntityKind`. It is not called `kind()` because `PlayerBridge` also inherits `CommandSenderBridge#kind()` (`SenderKind`, ADR-034). `EntityTraits` computes it once per class, next to `category()`:

   | Kind | Game class |
   |---|---|
   | `HORSE` | `AbstractHorse`, but not `AbstractChestedHorse` or `Camel` |
   | `HORSE_RELATIVE` | any other `AbstractHorse` (donkey, mule, llama, camel) |
   | `MINECART` | `AbstractMinecart` |
   | `OTHER` | anything else |

   The split exists because Paper's `HORSES` holds only the horse, the skeleton horse and the zombie horse. A test runs the rule over every vanilla type and must give exactly Paper's 3 and 7.

2. *Learning.* When `ErisObjects#create` builds the wrapper of an entity whose type is an added constant, it records the kind and shape for that constant. The first answer wins and never changes, so a type cannot flicker. A plugin that holds an entity has its wrapper, so **a question about the type of an entity it holds is answered from the real class**. Wrappers are cached per UUID, so this is one check per new wrapper.

3. *The two tags.* The rewritten `EntityTags` also sends the `lock()` call of `HORSES` and `MINECARTS` to a hook. `ensureSize` has already passed on the vanilla members. The hook returns a locked subclass of `EntitySetTag` with the same key and members, whose `isTagged` and `getValues` also include added constants learned as `HORSE` or `MINECART`. No name and no count is involved, so a mod cannot break the class.

4. *`EntityType#getEntityClass()`* (replaces the value in track 2). For an added constant it asks a hook: before the first instance, `LivingEntity` if the type has attributes, else `Entity`; afterwards, the API interface of that entity's wrapper. Until track 5 that is `Tameable` for a mod horse and `Entity` for a mod cart; then `AbstractHorse` and `Minecart`. The tags do not wait for track 5, because they use `entityKind()`. For a type that always builds the same game class, `getEntityClass().isInstance(entity)` is always true. The answer only becomes more specific. If an observed interface is not a subtype of the earlier answer, the earlier answer stays. Arclight also starts with `Entity` and refines later. Vanilla constants keep Paper's field. `ErisWorld.spawnClass` and `shapeOf` go on ignoring added constants.

5. *`instanceof`.* `EntityShape` gains `ABSTRACT_HORSE` and `MINECART`, chosen from the API class for a vanilla key and from `entityKind()` for a mod's. Both the plain binding and the CraftBukkit facade get the classes. This also closes the vanilla gap in the table. A mod cart is a `Minecart` only, even when it extends the chest cart: `StorageMinecart` promises a chest inventory the mod may not have.
   - An interface is added only when its common members work, because a plugin that sees it calls them (ADR-025). `Minecart`: damage and display block. `AbstractHorse`: `getInventory`, jump strength and domestication. Without `getInventory`, a protection plugin would go from skipping a horse to failing on it.
   - The speed members of `Minecart` are the ones cart plugins use, so none of them may throw. Section 8 says what each answers and does. **Until that is implemented no cart gets the interface.** The two carts that have it today throw on these members, and track 5 fixes them as well.
   - What stays open for vanilla: a horse becomes an `AbstractHorse` but not a `Horse`, and a plain cart a `Minecart` but not a `RideableMinecart`. The other exact subtypes have the same gap. They are not part of this ADR. Later, the vanilla TNT cart became an `ExplosiveMinecart`, because protection plugins test for it; its fuse, `ignite` and `explode` members throw until the bridge has a contract for them, an exception to the first rule above. So a plugin that spawns `ExplosiveMinecart.class` gets the cart, and then an `UnsupportedOperationException` when it calls `ignite`, `explode` or a fuse member.

**Known limits:**
- Before the first entity of a type is seen in a run, the tags do not contain it and its class is the general one. This affects code that lists the sets at start or asks about a type from a config. A plugin that copies `getValues()`, or builds a set with `add(EntityTags.HORSES)`, keeps what was known then.
- No event on current main hands a plugin a type before its entity: Eris does not fire `PreCreatureSpawnEvent` or `PreSpawnerSpawnEvent`. If they are added, their type can be one not seen yet.
- If a mod's type builds different game classes, the first one seen speaks for the type. `instanceof` on each entity is still right.
- A mod entity that copies horse or cart behaviour without extending the game class is not recognised. A mod that extends `AbstractHorse` for another animal (Merrymaking's flying reindeer) counts as a horse.
- `HORSES` and `MINECARTS` hold more than on Paper once such a mod entity exists. This is the purpose.

**Rejected:**
- *Read the class from the mod's bytecode, or by reflection on the factory or on the fields that hold the type.* Fragile, may load classes of the wrong side, and gives nothing reliable for a lambda.
- *Save what was learned between runs.* A mod update would make the file wrong. Reconsider only if a plugin fails on the first limit.
- *`c:minecarts` as an early hint.* It would cover one of the mods above and needs entity tags in the bridge. It can be added later without changing this design.

### 8. The horse and minecart contract (amendment, 2026-12-25)

`EntityBridge#minecart()` and `#horse()` return `Optional<MinecartBridge>` and `Optional<HorseBridge>`, present by game class. Reads are `@AnyThread` snapshots, writes are `@MainThread` and do nothing when the entity is gone; the horse inventory is stricter (below). The Javadoc of the two types is the contract; this section records why. Until the platform implements them the two methods throw, as in ADR-051, so a missing part is seen.

**Evidence.** NeoForge 21.1.268 sources; `javap` on Paper 1.21.1 build 133; Arclight `FeudalKings` mixins; a constant-pool scan and `javap` on the jars of the 76-mod pack and the local ATM10 copy. Nothing was run.

**Movement settings: options.**
- (a) *Truthful getters, setters that throw.* Rejected: a plugin that sets a speed on Paper would fail here, which is the reason section 7 kept the interface back.
- (b) *Keep Paper's values on the cart and apply them with Mixins that do nothing while unset* (**chosen**).
- (c) *Write NeoForge's own settable limits* (rail speed cap, lateral air speed, air drag). Rejected: mods own them. Railcraft's trains write the rail cap, and its launcher track changes lateral speed and drag and puts them back to fixed values on landing; Steve's Carts writes the cap. Each side would undo the other. The cap also cannot raise the speed on a vanilla rail, since NeoForge takes the lower of rail and cap.

**How (b) is applied.** One nullable `@Unique` holder on `AbstractMinecart` keeps the four values. Only a plugin creates it, so without plugins every hook is one null check. It is not saved, as on Paper. All hooks change a value the game already computes; there is no `@WrapOperation` (ADR-039).

| Setting | Hook on `AbstractMinecart` | Effect when set |
|---|---|---|
| `maxSpeed` | `getMaxSpeedWithRail`: `@ModifyExpressionValue` on the `getRailMaxSpeed` call. `getMaxSpeed`: `@ModifyReturnValue` | the limit times `maxSpeed / 0.4`. The cart's cap still applies on rails. Skipped for `MinecartFurnace`, whose speed Paper does not change either |
| `slowWhenEmpty` | `applyNaturalSlowdown`: `@ModifyExpressionValue` on `isVehicle()` | `isVehicle or not slowWhenEmpty`, Paper's own expression |
| derailed modifier | `comeOffTrack`: `@ModifyExpressionValue` on the `scale(0.5)` result | the current movement times the vector |
| flying modifier | `comeOffTrack`: `@ModifyExpressionValue` on the `scale(getDragAir())` result | the current movement times the vector, only while `getDragAir()` has its default value |

- Scaling, instead of replacing, the limit gives Paper's numbers on vanilla rails (0.4 dry, 0.2 wet) and keeps the ratio of a mod's faster rail.
- **Difference from Paper:** on rails the speed stops at the cart's cap, 1.2 blocks per tick by default. NeoForge documents trouble with chunk loading above 1.1, and a mod's cap is a limit it relies on.
- A mod's drag wins over the flying modifier. Multiplying the two could pass 1 and accelerate the cart for ever.
- The unset flying modifier reads 0.95, Paper's number, not NeoForge's `0.95f` widened to a double.
- A non-finite value never reaches the cart: `Vec3d` refuses it and `setMaxSpeed` ignores it. Paper would accept it and give the cart a NaN position.
- **Y bound.** Both vectors, and `EntityBridge#setVelocity`, hold the Y velocity within plus or minus the height of the level. The game clamps only x and z, so a Y factor above 1 compounds every tick, and the block collision scan covers the whole movement: the server froze. **Difference from Paper:** Paper clamps that scan instead, and leaves the velocity.
- A mod cart that replaces one of these methods ignores the setting (MineColonies' cart replaces the track movement, Steve's Carts and Railcraft's locomotives the slowdown). That is the mod's decision.
- The scan found no Mixin of either pack that names these four methods.

**Arclight** has the same fields but overwrites `comeOffTrack` and `getMaxSpeed`, and redirects `isVehicle`. The overwritten method no longer uses NeoForge's lateral speed, vertical speed or drag, on which Railcraft's launcher depends, and its Mixin does not touch `getMaxSpeedWithRail`, so by reading, a raised speed has no effect on a vanilla rail. Eris takes over the fields and avoids the method.

**Horse.**
- *Maximum domestication.* Vanilla has only the method `getMaxTemper()`. `@ModifyReturnValue` on `AbstractHorse#getMaxTemper` **and** on `Llama#getMaxTemper`, which overrides it (30). Saved under Paper's key `Bukkit.MaxDomestication`, only when set and different from the class's own value, so a Paper world does not mark every horse. Saving and loading look at the data only (ADR-019 decision 3); the *effect* also needs plugins to be running, so a world with the key behaves as on official NeoForge without them.
- *Flags.* Bukkit's `isEatingGrass` and `isEatingHaystack` are the game's eating flag. Bukkit's `isEating` is the open mouth. `setRearing` sets the standing flag alone. Two `@Invoker`s on the protected `getFlag` and `setFlag` serve them; no access transformer.
- *Variant.* `breed()` gives the nearest vanilla class for a mod's horse. `setVariant` throws, on Paper too.

**Horse inventory (item loss and duplication).** `AbstractHorse#createInventory` replaces the container of the same entity and **copies** the stacks: when a chest is put on, and when a donkey, mule or llama loads. Anything that keeps the container then holds a second set of the items. So:
- the view is keyed by the horse's UUID and resolves horse, container and armour slot on every operation, like the player's inventory in `McInventory`. The container comes from NeoForge's public `AbstractHorse#getInventory()`, the armour from `getBodyArmorAccess()`;
- the layout is Paper's `CraftInventoryAbstractHorse`: saddle, armour, then the chest. It is also the slot order of the game's `HorseInventoryMenu`;
- writing to a horse that is gone throws, and so does putting an item into a dead one: `dropEquipment` drops the stacks but does not clear the container. Paper accepts both and the item is lost;
- **the open horse screen must be the same view.** Today `ErisInventoryHooks#top` and `McPlayer#openView` wrap the bare container of a `HorseInventoryMenu`: no holder, no armour slot, and so slot numbers one off from the chest on. Both must answer `horse().inventory()` for that menu (an accessor for its `horse` field). A mod's own horse menu is left alone.

## Cost

- **Without plugins: none.** The plugin layer is not built, no key is read, no class is loaded. Tracks 1 and 2 add no Mixin, listener or access transformer. The Mixins of track 5 (section 8) are installed always and cost one null check per cart movement step and per `getMaxTemper` call, and one test per save and load of a horse.
- **With plugins:** one pass over two key lists at start. Nothing per tick; `typeOf` and `biomeOf` stay one map read. The number of constants in the pack is not measured.
- **With plugins and no mod entries:** the enums are equal to Paper's.

## Tracks

**Track 1: both enums (stops both failures).** Owner `paper-plugin-engineer`; module `versions/mc-1.21.1/paper` and the notices. This is the smallest safe step: options 1 to 3 are smaller but lose data or fix one failure. Scope: decisions 1 (track 1 values), 2, 3, 5 and 6. Accepted when:
- on the real layer directory, the changed classes come from the binding jar; for the two enums, vanilla names, ordinals and keys equal the original classes, and `Registry` initialises with a mod entry, a `minecraft:custom` entry, two colliding names and `cave:spider`;
- `EnumSet.allOf`, `EnumMap`, `valueOf`, `fromName("zombie")` and `Registry.get` agree;
- with a published list a mod's monster still is a `Monster` with the right key; an unpublished or failing list gives today's answers and one SEVERE line;
- a biome read, `setBiome` to vanilla and `setBiome` back restore the mod's key (binding test with the fake bridge);
- `start` publishes before anything initialises the enums (a test in a fresh JVM);
- the unit tests of the module run against the changed classes, not paper-api's;
- with `somemod:war_horse`, `somemod:big_minecart` and `horsemod:frog` published, `EntityTags` initialises on the real layer directory and its five sets equal those of the original classes; an `EntitySetTag` a test builds with a predicate still sees the added constants (section 6).

**Track 2: facts of a type.** `neoforge-platform-engineer`, then `paper-plugin-engineer`. Contract, approved here: `record EntityTypeInfo(String key, boolean living, boolean summonable)` and `ItemBridge#entityType(String key)`, `@AnyThread`, `Optional`. Platform: `DefaultAttributes.hasSupplier(type)`, which includes the attributes mods register, and `EntityType#canSummon`. Feeds `getEntityClass`, `isAlive` and `isSpawnable`. The same track adds the translation key of an entity type, vanilla included. Accepted with a GameTest over the test mod's entities. Independent of track 3.

Also in track 2, after the platform part (section 7, steps 1 to 4): `EntityBridge#entityKind()`, learning, the two tags and `getEntityClass`. Accepted when:
- a GameTest runs the kind rule over every vanilla type and gives exactly Paper's `HORSES` and `MINECARTS`, and test-mod subclasses of `Horse`, `AbstractHorse`, `Llama`, `AbstractMinecart` and `MinecartChest` get the right kind;
- on the real layer directory, `EntityTags` initialises with mod entries of any name, and its five sets equal Paper's before any mod entity is seen;
- after a mod horse named `somemod:steed` and a mod cart named `somemod:wagon` are wrapped, `isTagged` and `getValues` include them; a mod llama and an entity named `somemod:horse_fly` stay out; `add` on both tags still throws;
- `getEntityClass().isInstance(entity)` holds for every mod entity in the test (one class per type), and the answer never becomes less specific;
- no mod entity is created by Eris in any of this.

**Track 5: `AbstractHorse` and `Minecart` on instances** (section 7 step 5 and section 8), vanilla included. After track 2; independent of tracks 3 and 4. Four small steps, each merged on its own; an interface is given only in the binding step, when all its members work:

1. *Minecart, platform* (`neoforge-platform-engineer`, implemented): `EntityBridge#minecart()` and the Mixins. Accepted with GameTests: each Mixin is applied (`MixinAudit`); a cart nobody touched moves exactly as one without a holder; speed 0.2 and 0.8 on a vanilla rail, 5 is held at 1.2, wet rail, furnace cart unchanged; `slowWhenEmpty(false)`; both vectors; a cart with a changed `dragAir` keeps it; a test-mod cart that overrides the movement does not fail.
2. *Minecart, binding and facade* (`paper-plugin-engineer`, implemented): `EntityShape.MINECART`, the chest and hopper carts included. Accepted with a Paper differential over the seven vanilla carts: no member of `Minecart` throws where Paper answers.
3. *Horse, platform* (`neoforge-platform-engineer`, implemented; the notes are below): `EntityBridge#horse()`, `getMaxTemper`, the inventory view and the two menu call sites. Accepted with GameTests: a view taken before a chest is put on a donkey reads and writes the new container, with the total number of items unchanged; the same across a save and load; equal to the top of the open horse screen, armour and chest slots at Paper's numbers; `set` on a gone horse and a non-empty `set` on a dead one throw; the maximum domestication survives a save, has no effect without plugins, and a horse nobody touched saves no new key.
4. *Horse, binding and facade*: `EntityShape.ABSTRACT_HORSE`. Accepted with a Paper differential over the vanilla horses for `AbstractHorse` and its inventory. **Not before step 3 is merged.**

*Step 4, as implemented:* ADR-071 track W2. `Player#openInventory` with a horse's view still opens nothing.

*Notes on step 3, as implemented.*
- `Player#openInventory` with a horse's view answers that nothing was opened: a plain menu would outlive a replaced container. Step 4 decides whether to open the horse screen instead.
- A dead horse also refuses a `LiveStack` write that would put another item into a slot. Changing the count of a stack it already holds still works: it is the object of the dropped item, as on Paper.
- The maximum domestication is compared with the class's own value when the horse is saved, not when it is loaded, so that no method of a mod's horse runs on a half-read entity.
- Paper 1.21.1 build 133 keeps the value in a field of `AbstractHorse` that the `Llama` constructor sets to 30, so a Paper world's llamas agree with the class's own value.

**Track 3: proof with the real plugins.** `stability-perf-engineer`, after track 1. One system test with WorldEdit, WorldGuard and one mod that has mobs and biomes: `mob-spawning deny` stops a mod's mob, `deny-spawn` with its key stops only that mob, the log has no exception, `//setbiome` over a mod's biome works and `//undo` restores the mod's key. `eris-compat-tester` repeats it on the 76-mod pack and records the number of constants.

**Track 4: `Material`**, under ADR-029, amended as in decision 4.

## Risks

- **Gson.** An added constant has no static field. Gson 2.10.1, the version in the layer, builds its enum adapter from the declared enum fields, so a plugin that saves an added constant through Gson writes `null`. Accepted for these two enums. `Material` would inherit it, so ADR-029 must weigh it.
- `RegistryAccess#getRegistry(RegistryKey)` answers an empty registry for biomes and entity types today, vanilla included. This ADR does not change that; `Registry.BIOME`, `Registry.ENTITY_TYPE` and `Server#getRegistry` do hold the added constants.
- A plugin with its own copy of the enum, or a `switch` expression without `default`, can fail on an unknown constant. The same happens to it on a newer Minecraft version. EssentialsX, GriefPrevention, ProtocolLib and SkinsRestorer were scanned for calls to these enums and none enumerates them; running them is part of track 3.
- Plugins that tested `== UNKNOWN` or `== CUSTOM` to detect mod content no longer match.
- Removing a mod removes its constants. A stored name then fails as for any removed constant.
- FastAsyncWorldEdit's `IBukkitAdapter` looks a biome up by enum **name** in the default namespace, so it will not find a mod's biome by that path. It does not run on Eris without NMS today.

## Not verified

- Both failures and the fix on a running server (track 3).
- Section 8 was read, not run. In particular: cart plugins with speeds above 1.2, Railcraft or Steve's Carts together with a plugin that sets speeds, and whether another plugin-visible path keeps a horse's container (transfer events wrap containers in `ErisHopperHooks`; vanilla hoppers do not reach horses, a mod's might).
- What WorldEdit does with a mod's **block** in an edit and its undo while `Material` is a placeholder. If `//undo` loses mod blocks, ADR-029 becomes urgent. Track 3 should test it.
