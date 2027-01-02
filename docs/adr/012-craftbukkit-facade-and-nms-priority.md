# ADR-012: CraftBukkit facade module and early NMS access

- Status: accepted (user decision 2026-12-19: "NMS as early as possible, many plugins use NMS"; module shape proposed by `eris-architect`)
- Date: 2026-12-19
- Relates to: ADR-004 (NMS/CraftBukkit policy, still open: this ADR supplies its answer), ADR-007, ADR-011, docs/PLUGIN-ROADMAP.md sections 4 and 5

## Context

- Many plugins cast `Player` to `CraftPlayer` and call `getHandle()`, use `CraftItemStack`, `CraftMagicNumbers`, `CraftWorld#getHandle` (roadmap 4.1, **[inferred]** per plugin; ProtocolLib reflects on `net.minecraft` **[verified]** [README](https://github.com/dmulloy2/ProtocolLib)).
- NeoForge 1.21.1 runs with Mojang names at runtime **[repo]** (`MinecraftServerMixin -> net.minecraft.server.MinecraftServer` applied), and Paper 1.20.5+ also uses a Mojang-mapped runtime **[verified]** [Paper userdev docs](https://docs.papermc.io/paper/dev/userdev/). Mojang-mapped plugins therefore need no remapping; the hard part is Paper-patched members missing on vanilla classes (`getBukkitEntity` etc.).
- The dependency rules (ARCHITECTURE 6.2) forbid Minecraft in the Paper binding.
- Reference hybrids ship CraftBukkit as patches (Arclight, Youer **[verified]** repo trees; mechanism **[inferred]**); Eris cannot (ADR-011).

## Options

1. CraftBukkit-named classes as the Paper binding itself (breaks 6.2).
2. **Separate facade module** that wraps the Minecraft-free binding (chosen).
3. Bytecode rewrite only (no real CB classes): cannot satisfy `instanceof CraftPlayer`.

## Decision

1. New module `versions/mc-1.21.1/craftbukkit` (package `org.bukkit.craftbukkit` for plugin-visible names, `dev.brms.eris.craftbukkit` for internals). It may import the Paper API and Minecraft; new ArchUnit profile `CB_BINDING`. `versions/*/paper` stays Minecraft-free.
2. Objects are created through one factory (roadmap G2). When the facade is active, the factory creates `CraftPlayer extends ErisPlayer`, `CraftWorld`, `CraftServer`, `CraftItemStack`, and so on. `getHandle()` returns the native object obtained from `bridge-api` `nativeHandle()` (G3), implemented in `platform`.
3. **Unversioned package** only: `org.bukkit.craftbukkit.*` as on current Paper (**[inferred]**, verify in the Paper 1.20.5 changelog). Version-suffixed packages (`v1_20_R3`) belong to the optional remapper (ADR-017).
4. **Visibility** to `net.minecraft.*` is opt-in per plugin and specified in ADR-013.
5. **Timing change (user decision)**: the facade and Mojang-mapped access are no longer late stretch goals. Roadmap milestones N1 (core, starts as soon as M1 ends, parallel with M2) and N2 (item/block/data handles, parallel with M3/M4). Mod stability still comes first: the facade is off by default until at least one plugin is granted NMS; with no grant the facade costs zero.
6. Coverage is driven by plugin call sites (WorldEdit, SkinsRestorer, EssentialsX, ProtocolLib), measured with a "members called" report, not by cloning CraftBukkit.
7. Duck interfaces added to vanilla classes (`@Unique`, early exit without plugins) follow ADR-008/010 and are gated by `MixinAuditTest` on ATM10.

## Consequences

- Plugins that cast to Craft classes can work from N1; WorldEdit's fast adapter and SkinsRestorer's NMS path become reachable earlier (they still need N2).
- Two class hierarchies (`Eris*`, `Craft*`) must stay aligned; the factory keeps identity (one wrapper per live game object).
- A plugin with an NMS grant can corrupt game state; failure boundary covers exceptions only. One log line per granted plugin at enable.
- Must verify: a loader that sees `net.minecraft` from the plugin layer through public API only (`Class#getClassLoader`); Guava/Gson duplicate (spike in N1).
- `ErisServer` (and `ErisPlayer`, `ErisObjects`) are package-private on purpose: plugins reach the server only through `org.bukkit.Server` and the generated stubs stay an implementation detail (roadmap G1; `PaperBindingEndToEndTest` pins that the class is not public). The facade is the opposite case: `org.bukkit.craftbukkit.CraftServer` and `CraftPlayer` **must be public**, because plugins cast `(CraftServer) Bukkit.getServer()` and `(CraftPlayer) player` from their own class loader, which cannot see package-private classes. When the facade replaces the `ErisObjects` factory products, the classes it creates must be public and must keep `ErisServer`/`ErisPlayer` behaviour by extending them, so those two classes will have to become non-final and at least protected-constructible (a change to make in N1, not before).

## Implementation notes (N1, 2026-12-19)

- **Class shapes verified** with `javap -p` on the pinned Paper 1.21.1 build 133 server jar (signatures only; nothing decompiled or copied, ADR-011): `public final class CraftServer` with `DedicatedPlayerList getHandle()` and `DedicatedServer getServer()`; `public class CraftPlayer extends CraftHumanEntity` with `ServerPlayer getHandle()`; `CraftHumanEntity` declares `protected final PermissibleBase perm`; `CraftEntity` is `public abstract` with `protected final CraftServer server`. (The `CraftEntity` `perm` that also shows up is a `private static` of another meaning; LuckPerms uses `CraftHumanEntity`.)
- **Visibility deviation from the original wording ("`ErisServer` stays package-private")**: `ErisServer` and `ErisPlayer` are now `public` and non-final with protected constructors. Reason: `CraftServer` must be `instanceof Server` with Eris behaviour and identity (`JavaPlugin.init`, the command map and events take `this`), and the facade lives in another class loader, so package-private access is impossible even with the same package name. Delegation would break `(CraftServer) plugin.getServer()` identity. The Paper binding stays Minecraft-free; plugins cannot construct either class. `PaperBindingEndToEndTest` now pins "no public constructor" instead of "not public".
- **Seam**: `CraftFacade` (public SPI in the Paper binding module) creates the server and the player wrappers; the binding finds it by `ServiceLoader` on the facade loader only when the platform passes an `NmsAccess` (facade loader, opaque `MinecraftServer`, grants). `ErisObjects` stays the only creator, so there is one wrapper per live player.
- **Single inheritance, resolved with M2 (2026-12-19)**: the chain is now `ErisEntity <- CraftEntity <- CraftLivingEntityBase <- CraftLivingEntity <- CraftPlayerBase <- CraftHumanEntity <- CraftPlayer`, so a mob is a `CraftLivingEntity` and a player is a `CraftEntity`, as in Paper. The Eris implementation of `LivingEntity` and `Player` cannot be inherited (a class has one superclass and `ErisPlayer` must itself be a `Player`), so a `CraftLivingEntity` or `CraftPlayer` owns an `ErisLivingEntity` or `ErisPlayer` and forwards to it; `CraftLivingEntityBase` and `CraftPlayerBase` are generated by the same `StubGenerator` as the `Unsupported*` stubs (delegate mode), so the forwards cannot drift from the API, and the delegate is told which object plugins see (`ErisEntity#adoptedBy`) so events and results carry the `CraftPlayer`. `CraftFacade#newPlayer` therefore returns `Player`, and the SPI gained `newWorld`, `newChunk`, `newEntity` and `newLivingEntity`. Verified with `javap` on build 133: `CraftWorld#getHandle()` returns `ServerLevel`, `CraftEntity#getHandle()`/`getHandleRaw()` return `Entity`, `CraftLivingEntity#getHandle()` returns `LivingEntity`, `CraftChunk` has `getHandle(ChunkStatus)` returning `ChunkAccess` (here always the loaded `LevelChunk`).
- **Server handle**: `GameBridge` has no server handle; `CraftServer#getServer()` receives the `MinecraftServer` opaquely through `NmsAccess` from `PluginService`. Follow-up for `eris-architect`: a `GameBridge#nativeServer()` (same G3 rules) would replace it.
- **Permissions and LuckPerms**: `CraftHumanEntity#perm` is `protected volatile PermissibleBase` (not final, so reflection and the bridge threads see replacements); while it is the permissible Eris created, checks go through the permission bridge; a replacement is honoured for plugin calls and as the PLUGIN provider's answer for mod-side checks. That answer is asked inside the failure boundary of the plugin that owns the replacement's class (unknown owner or failure: no answer), tested with a throwing permissible. (Amended by ADR-014 Amendment D.5, implemented: mods are asked too while the permissible is replaced.)
- **LuckPerms verdict (source read, LuckPerms master `BukkitConnectionListener` and `PermissibleInjector`)**: the field shape and the routing are ready, but **LuckPerms will not inject on Eris yet**. It loads user data in `AsyncPlayerPreLoginEvent` and injects in `PlayerLoginEvent` at `LOWEST` priority (`handleLoggedIn`, then `PermissibleInjector.inject`); a player without data at that point is denied. Eris fires neither event today (M1 gap in PROGRESS), and the `Player` wrapper exists only from the join hook. Needed: login and pre-login events backed by a wrapper that exists at login, plus the grant (LuckPerms does `Class.forName("org.bukkit.craftbukkit.entity.CraftHumanEntity")` from its own loader, so it needs the NMS grant until a facade-only tier exists).

## Amendment (M3, 2026-12-20): one facade name without a grant

EssentialsX 2.21.0 decides whether the server is Paper's unversioned CraftBukkit by loading `org.bukkit.craftbukkit.CraftServer` by name (`Class.forName`, result discarded, checked with `javap` on `ReflUtil#getNmsVersionObject`; it calls no member). Without the class it fails in `VersionUtil`'s static initialiser and does not enable. The exception: the plugin loader serves that **one** name to a plugin without the NMS grant, as a stub with no link to Minecraft (`versions/mc-1.21.1/paper/src/gate`, packaged under `eris-gate-stubs/` in the binding jar, never on the layer's class path). Its `getHandle()` and `getServer()` throw an `IllegalStateException` that names `config/eris/nms-plugins.txt`. A granted plugin still gets the real facade class (the overlay is asked first). Every other `org.bukkit.craftbukkit.*` and `net.minecraft.*` name keeps the `ClassNotFoundException` with the grant hint; `NmsGrantTest#onlyTheCraftServerNameLoadsWithoutAGrant` checks that this is the only Craft name visible. `Bukkit.getServer()` is still not an instance of that class for an ungranted plugin.

## Amendment (M5, 2026-12-21): shims for CraftBukkit-added members of Minecraft classes

SkinsRestorer 15.12.7 (a Spigot-mapped plugin that holds the NMS grant) calls `ServerGamePacketListenerImpl#teleport(Location)` from its `Mapping1_21` refresher. That method is added by CraftBukkit; the game classes on NeoForge are vanilla, so the call ended in `NoSuchMethodError`. Rule: a member that CraftBukkit adds to a Minecraft class is not added to the game class (no Mixin that names a Bukkit type, which `versions/*/platform` may not import). The Paper binding rewrites the call sites of a plugin that holds the grant (`NmsShimRewriter`, an ASM pass that exits after one scan of the class bytes when the class does not mention the owner, installed only for a plugin that holds the NMS grant) to a static method of `org.bukkit.craftbukkit.util.NmsShims` in the facade, which does what the Paper member does with vanilla calls. Row table today: `ServerGamePacketListenerImpl#teleport(Location)` becomes `NmsShims.teleport(connection, location)`, which calls the vanilla `teleport(double, double, double, float, float)`; Paper's own method calls `internalTeleport(x, y, z, yaw, pitch, Set.of())` (`javap -c` on build 133), the same move without `PlayerTeleportEvent`. Reflection on such a member is not covered (except for ProtocolLib, see the 2026-12-23 amendment below). The facade also gained `org.bukkit.craftbukkit.command.VanillaCommandWrapper#getListener(CommandSender)` (player and console only; the Cloud command framework calls it for every command it runs) and declares `CraftServer#getCommandMap()` itself, because Cloud reads it with `getDeclaredMethod`.

## Amendment (M5 ruling, 2026-12-21, `eris-architect`): `NmsShimRewriter` accepted with conditions

This section is the architect's ruling on the M5 shim proposal made by the SkinsRestorer slice (branch `worktree-agent-acc9b35d8b4ba13f9`; when that branch merges, its heading "proposed: awaiting `eris-architect`" becomes "accepted with conditions, see the M5 ruling" and its text stays as the description of what was built). Evidence: the branch's `NmsShimRewriter`, `NmsShims` and `PluginTransformers` read with `git show`; `javap -c` on Paper build 133 `CraftPlayer`.

**Ruling: accept, with the conditions below.** It belongs in the ADR-017 seam: it is a `PluginClassTransformer` (ADR-007), written from scratch, with no Minecraft type in the binding (strings only; the shim bodies are in `versions/*/craftbukkit`, which may name Minecraft, ADR-012).

1. **Order.** (Amended by the reflective-member ruling of 2026-12-23 below: for the reflective rows the order is load-bearing.) Jar stage first, then the class-load chain. The Spigot remap stage (ADR-017, per jar, cached) runs before any transformer, so a Spigot-mapped plugin presents Mojang owner names (`ServerGamePacketListenerImpl`), which is what the rewriter matches; a Mojang-mapped plugin already does. The chain order is `LegacyApiRewriter` (ADR-024), `ReflectionRedirects` (ADR-017 Amendment C), `NmsShimRewriter`, as `PluginTransformers#forPlugin` composes it. The three touch disjoint instructions (Bukkit API owners, reflective call sites, Minecraft-owner calls), so correctness does not depend on the order; it is fixed so the cache key and the tests are stable. `NmsShimRewriter` is not part of the stage output, so the stage cache key does not change.
2. **Scope.** Only a plugin that holds the NMS grant gets the transformer (the predicate `nmsGranted` from `PaperPluginHost`, read at load). An ungranted plugin cannot see the game classes (ADR-013), and the facade `NmsShims` class resolves only through the grant overlay, so rewriting for it would turn a `NoSuchMethodError` into a `NoClassDefFoundError` for nothing.
3. **Idempotence (required test).** After a rewrite the call is an `invokestatic` on `NmsShims`, which no row matches, so a second pass finds nothing and returns the same array (`changed` stays false). A unit test runs `transform` twice and asserts the second result is the same array and that the class loads. The operand stack is unchanged (receiver plus argument become two static arguments), so no frame recomputation: keep `ClassWriter(reader, 0)`.
4. **Failure rule (ADR-017 Amendment B).** A class that cannot be parsed is defined unchanged and one ERROR names the class and plugin; a skipped rewrite is always safe.
5. **Row table.** (Extended by the 2026-12-23 ruling below: reflective rows, limited to named plugins.) Data-driven: a row is `(opcode, owner, name, descriptor) -> (shim name, shim descriptor)`; the byte prefilter is built from the distinct owners of the rows. A row is added only when **all** hold: (a) a plugin in `local/cache` or the roadmap calls the member (no speculative rows); (b) the Paper body is read with `javap -c` on the pinned build and cited in the shim's Javadoc; (c) the shim body calls vanilla, NeoForge or facade code only, fires no event Paper does not fire, and adds no Mixin that names a Bukkit type; (d) a unit test covers the rewrite of that row and a facade test covers the shim; (e) the row is listed in the README compatibility table and in `docs/PLUGIN-ROADMAP.md`. Field reads (`getfield` of a CraftBukkit-added field) are a second row kind, rewritten to a static getter; they need the same evidence.
6. **Not covered, documented.** (Narrowed by the 2026-12-23 ruling below for `Level#world` and `Level#getWorld()`, ProtocolLib only.) Reflection on a CraftBukkit-added member, and method references or `invokedynamic` handles to one (`connection::teleport`). If a real plugin needs the handle form, extend the rewriter to rewrite `Handle` arguments of the bootstrap (an `H_INVOKEVIRTUAL` handle becomes `H_INVOKESTATIC` with the same receiver-first shape) under the same conditions; not before.
7. **Cost.** (Prefilter for ProtocolLib extended by the 2026-12-23 ruling below.) One byte scan per class of a granted plugin, no parse unless a row owner appears. No cost for ungranted plugins or without plugins.

**Rows added by ADR-059 track A** (WorldEdit 7.3.9, `v1_21` adapter; each shim cites the Paper build 133 body in its Javadoc):

| Matched instruction (`invokevirtual`) | `NmsShims` method |
|---|---|
| `LevelChunk.setBlockState(BlockPos, BlockState, boolean, boolean)` | `setBlockState` |
| `LevelChunk.setBiome(int, int, int, Holder)` | `setBiome` |
| `ServerLevel.addFreshEntityWithPassengers(Entity, CreatureSpawnEvent$SpawnReason)` | `addFreshEntityWithPassengers` |
| `Entity.getBukkitEntity()` | `getBukkitEntity` |
| `ServerLevel.getWorld()` | `getWorld` |
| `ServerLevel.getCraftServer()` | `getCraftServer` |

**Accessor rows by hierarchy** (2026-12-26). The `getBukkitEntity`, `getWorld` and `getCraftServer` rows above match an owner of exactly `Entity` or `ServerLevel`, but a call names the static type of its receiver. They are replaced by five rows that match by name and descriptor, `invokevirtual` or `invokespecial`, through any owner under `net/minecraft/`, and through a class of the plugin's own jar whose superclass chain reaches one without declaring the method. The jar's class files are read; no class is loaded. Paper build 133 (`javap`) declares exactly these:

| Matched call | `NmsShims` method |
|---|---|
| `getBukkitEntity()CraftEntity` | `getBukkitEntity(Entity)` |
| `getBukkitEntity()CraftHumanEntity` | `getBukkitHumanEntity(Player)` |
| `getBukkitEntity()CraftPlayer` | `getBukkitPlayer(ServerPlayer)` |
| `getWorld()CraftWorld` | `getWorld(Level)` |
| `getCraftServer()CraftServer` | `getCraftServer(Level)` |

Not covered: a subclass that lives in another plugin's jar or in a library; a call through a game owner on an instance of a plugin subclass that overrides the accessor (none of the surveyed jars does); method references. `getBukkitEntity` still answers null for an entity that is not in its level, except for an online player, where Paper wraps any entity. Closing that needs a `bridge-api` method that wraps a game entity, not yet proposed to `eris-architect`.

## Amendment (reflective members, 2026-12-23, `eris-architect`): `Level#world` and `Level#getWorld()` for ProtocolLib

- Status: **implemented**. Owners: `paper-plugin-engineer` (rows, facade, fixture), `stability-perf-engineer` (system test), `neoforge-platform-engineer` (GameTest).
- Amends items 1, 5, 6 and 7 of the M5 ruling above. The rule that a CraftBukkit member is never added to a game class stands.

### Facts

**[verified]** = read with `javap -c -p` on ProtocolLib 5.3.0 (sha256 `a9102887...`), Paper build 133 or this repository. **[investigation]** = reported by the investigation behind this ruling, not re-checked here.

- **[verified]** Paper declares `private final CraftWorld world` and `public CraftWorld getWorld()` on `net.minecraft.world.level.Level`. NeoForge has neither.
- **[verified]** `BukkitConverters.<clinit>` calls `Accessors.getFieldAccessor(Level, CraftWorld, true)` and handles the failure with `printStackTrace()`. That is the reported `Unable to find a field "null" with the type class ...CraftWorld`. `craftWorldField` stays null, so `getWorldConverter().getSpecific` fails.
- **[verified]** `getWorldKeyConverter().getSpecific` (behind `getWorldKeys()`) resolves the `ServerLevel` through `MinecraftServer`, then looks up `getWorld` by name and no parameters, walking `getDeclaredMethods()` from `ServerLevel` up to `Level`. It fails only when a plugin reads a world key, so nothing is logged at start. **[investigation]** 5.4.0 has both lookups.
- **[verified]** The call sites are `Class.getDeclaredFields` and `getDeclaredMethods` (`FuzzyReflection`, `ExactReflection`), then `Lookup.findGetter`, `findSetter` and `unreflect` (`MethodHandleHelper`). The field accessor passes `field.getDeclaringClass()`, `getName()` and `getType()`, creates the setter eagerly and rejects a null one. The accessors read through the handles, never through `Field.get` or `Method.invoke`.
- **[investigation, replica only]** A field of type `CraftWorld` merged into `Level` makes `Level.class.getDeclaredFields()` throw `NoClassDefFoundError` for mods, because `CraftWorld` lives in `FacadeLoader`.

### Options

- **A. Mixin field or method on `Level`.** Rejected: breaks reflection on `Level` for mods, names a Bukkit type in the platform, and fails ADR-018's exception (a), (b). A field typed `Object` avoids the link error but fails ProtocolLib's match by type.
- **B. Hide the stack trace.** Rejected: both converters stay broken.
- **C. Set `craftWorldField` in ProtocolLib by reflection.** Rejected: depends on a private field of one release and does not cover `getWorld()`.
- **D. Reflective rows for every granted plugin (the proposal).** Changed, see decision 1.
- **E. Reflective rows for named plugins (adopted).**

### Decision

Approved with changes.

1. **Scope: the NMS grant and a named plugin.** The reflective rows and their prefilter names are active only when the plugin name is in `NmsShimRewriter.REFLECTIVE_PLUGINS`, today `Set.of("ProtocolLib")`. The name is the `plugin` constructor argument, which `PaperPluginHost` fills with `description.getName()` (the `name` of `plugin.yml`, no version); the grant stays the separate `nmsShims` predicate. Reason: the emulation is partial. A plugin that enumerates `Level` and calls `Field.get(level)` on the carrier gets an `IllegalArgumentException` where today it sees no member at all; WorldEdit's `ShallowObjectReport` has that shape (it catches only `IllegalAccessException`), although its one use is on configuration objects. Plugins that use ProtocolLib's API need nothing: the call sites are in ProtocolLib's own classes. A name is added under the evidence rule of item 5, after checking that the plugin reads through method handles.
2. **Rows.** Seven. Every shim is `invokestatic org/bukkit/craftbukkit/util/NmsShims`, receiver first, so the stack is unchanged and `ClassWriter(reader, 0)` stays.

   | Matched instruction | Shim | Any other class |
   |---|---|---|
   | `invokevirtual Class.getDeclaredFields()` | `getDeclaredFields(Class)` | `type.getDeclaredFields()` |
   | `invokevirtual Class.getDeclaredMethods()` | `getDeclaredMethods(Class)` | `type.getDeclaredMethods()` |
   | `invokevirtual MethodHandles$Lookup.unreflect(Method)` | `unreflect(Lookup, Method)` | `lookup.unreflect(method)` |
   | `invokevirtual MethodHandles$Lookup.findGetter(Class, String, Class)` | `findGetter(Lookup, Class, String, Class)` | `lookup.findGetter(...)` |
   | `invokevirtual MethodHandles$Lookup.findSetter(Class, String, Class)` | `findSetter(Lookup, Class, String, Class)` | `lookup.findSetter(...)` |
   | `invokestatic SpigotReflection.findGetter(Lookup, Class, String, Class)` | `findGetterMapped(...)`, same descriptor | `SpigotReflection.findGetter(...)` |
   | `invokestatic SpigotReflection.findSetter(Lookup, Class, String, Class)` | `findSetterMapped(...)`, same descriptor | `SpigotReflection.findSetter(...)` |

   Only the last two need the redirected form: `ReflectionRedirects` has no row for the other three. The mapped shims must delegate to `SpigotReflection`, or name mapping is lost for every other class.
3. **Order (amends item 1).** `ReflectionRedirects` must run before `NmsShimRewriter`. The composition in `PluginTransformers#forPlugin` already does that; its Javadoc must say that it is required.
4. **Carrier.** New `public final class org.bukkit.craftbukkit.LevelMembers`, never instantiated (private constructor), declaring exactly `private final CraftWorld world` and the instance method `public CraftWorld getWorld()`, with Paper's names, types and modifiers. Any other helper is static and not named `getWorld`.
5. **Enumeration.** Only when `type == Level.class` (identity; subclasses do not match, callers walk up themselves). The shim makes the real call and returns a new array with the carrier member **last**, so real members keep their positions and a member that a mod adds is found first. The member comes from a new `LevelMembers.class.getDeclaredField("world")` or `getDeclaredMethod("getWorld")` call each time, so `setAccessible` never leaks between callers.
6. **Handles.** Matched when `refc == LevelMembers.class` (`unreflect`: the method's declaring class). `Level` with the name `world` is not matched. The shim first makes the real lookup call on the carrier and discards the result, so the JDK decides existence, type and access as it does on Paper. It then returns a handle found with the facade's own lookup:
   - getter and `getWorld`: `LevelMembers.worldOf`, type `(Level)CraftWorld`;
   - setter: `LevelMembers.rejectWrite`, type `(Level, CraftWorld)void`, which throws `UnsupportedOperationException` when **invoked**. Creating it must succeed.
7. **`worldOf(Level)`.** Never throws, takes no main-thread check, loads nothing. Null when the level is null or not a `ServerLevel`; otherwise `Bukkit.getWorld(NamespacedKey)` with the dimension key, as `CraftBlock.worldOf` does; null unless the result is a `CraftWorld` whose **live** handle is the same object as the level. Read the live handle through a new package-private `CraftWorld#liveHandle()` returning `bridge().nativeHandle()`, not through `getHandle()`: that one throws when there is no level, and off the main thread returns the last handle seen, which is stale when a level is replaced under the same key. The lookups are a volatile snapshot, a volatile field and a `ConcurrentHashMap`, so a Netty thread may call it.
8. **`Field.get` and `Method.invoke` are not redirected.** Both are caller-sensitive: called from `NmsShims` they would check access as the facade, and a plugin could lose access to its own non-public members. ProtocolLib does not need them.
9. **Prefilter and cost (amends item 7).** Rows declare their prefilter text. The `teleport` row keeps its owner. The reflective rows use the method names (`getDeclaredFields`, `getDeclaredMethods`, `findGetter`, `findSetter`, `unreflect`), because `java/lang/Class` is in almost every class file; the longer `unreflectConstructor` costs one extra parse. For any other plugin neither names nor rows are consulted, so its scan is the same as today. At run time a redirected call adds one identity comparison.
10. **Everything else in M5 holds:** grant only (item 2), idempotence (3), failure rule (4), evidence rule (5).

### Differences from Paper that remain

- `worldOf` returns null for a level that is not attached yet, is unloaded, or is not a `ServerLevel` (a mod's wrapper level). Paper returns the world for the life of the level.
- `Field.get`, `Field.set` and `Method.invoke` on the carrier members with a `Level` throw `IllegalArgumentException`, and `getDeclaringClass()` answers `LevelMembers`. This also reaches a plugin that takes the `Field` or `Method` out of a ProtocolLib accessor.
- Writing the field through its handle throws.
- Not covered: `getFields` and `getMethods`, lookups by name on `Level` (`getDeclaredField("world")`, `getMethod("getWorld")`, `findVirtual`), direct calls and field reads, method references to the redirected methods, and classes a plugin defines at run time. No target plugin is known to need them (item 5a).

### Required tests

Unit, `NmsShimRewriterTest` (binding), plugin name `ProtocolLib` unless stated:

1. Each of the seven rows is rewritten to its shim with the expected descriptor.
2. Through `PluginTransformers.forPlugin` with the grant: reflection on gives the `Mapped` shims for `findGetter` and `findSetter`, reflection off gives the raw ones, and the other three rows are rewritten in both.
3. A second pass returns the same array and the class loads, for both forms.
4. Without the grant no shim call appears, for ProtocolLib too. A granted plugin with another name gets the same array for a class that has only reflective calls, and still gets the `teleport` row.
5. `NmsShimWiringTest`: a granted plugin whose `plugin.yml` says `name: ProtocolLib`, with a version, gets the reflective rows through the host's own loading path, not through a literal passed to `transformers`.
6. `unreflectConstructor`, `getFields` and a `getDeclaredFields` of another owner are unchanged.

Facade (`LevelMembersTest`, `NmsShimsTest`):

7. The arrays for `Level` are the real ones plus the carrier member last. For `ServerLevel` and an unrelated class they equal the real ones.
8. Two calls return distinct member objects; `setAccessible` on one does not affect the other.
9. Getter, setter and `unreflect` handles have the types of decision 6 and accept ProtocolLib's `asType` shapes: `(Object)Object`, `(Object,Object)void`, and the spreader `(Object,Object[])Object`. The setter is created and throws only when invoked. A lookup without access to the private field gets `IllegalAccessException`.
10. Any other class delegates, including name mapping in the mapped form.
11. `worldOf` returns null for null, for a `Level` that is not a `ServerLevel`, for an unknown key and for a world whose live handle is another object, and does not throw when the live handle is null.
12. Drift guard: the carrier declares exactly one field and one instance method, with Paper's names, types and modifiers.

Platform GameTest:

13. `Level.class.getDeclaredFields()` and `getDeclaredMethods()`, called from game code, succeed and contain no member whose type is in `org.bukkit`.

System, new `ProtocolLibWorldsDifferentialTest` against Paper build 133 (`plibprobe` mode `worlds`, public ProtocolLib and Bukkit API only, worlds printed by key):

14. `getWorldConverter()` in the overworld, nether and end: `getSpecific(getGeneric(world))` is the same object as `Bukkit.getWorld(key)`, and `getGeneric` of the result is the same handle.
15. `getWorldKeys()` read, on real packets: RESPAWN after teleporting the client to the nether, the end and back. The key is **not** a direct field of `ClientboundRespawnPacket`; it is in the nested `CommonPlayerSpawnInfo`, so the probe goes through `packet.getStructures()`. Print the modifier sizes and assert that the world-key modifier is not empty, or the step proves nothing.
16. `getWorldKeys()` write of all three worlds: print the key read back, or the exception class. Do not restore through `getWorldKeys()` (by the prediction below it may store the wrong key), and do not rely on a clone (it may share the nested object). Save the raw `ResourceKey` from the nested structure's `getModifier()`, put that object back the same way in a `finally`, and assert that the client received the right dimension. **Compare with Paper; do not assert a "correct" value.** Prediction to check: ProtocolLib searches `ServerLevel` for a `ResourceKey<Level>` field, cannot see the private `Level.dimension`, and may take a static such as `Level.OVERWORLD` for every world, on both servers. Confirmed: writing `the_nether` and `the_end` reads back `minecraft:overworld` on both servers.
17. One `getWorldConverter().getSpecific` and one world-key read inside an inbound listener on a Netty thread. Print whether the thread is the primary one and assert that it is not.
18. No `Unable to find a field` and no `BukkitConverters.<clinit>` frame in the raw captured output of Eris (`ServerProcess` merges stderr into stdout; `PlibSupport.errorLines` cannot see this, it keeps only `/ERROR]` lines). The run uses ProtocolLib's `debug: true`, with which both servers log `Failed to find NMS class: WorldType` through `BukkitConverters.addConverter`, so every other `BukkitConverters` frame must equal Paper's, in order. Checked by a run without the reflective rows, which fails with `Unable to find a field "null" with the type class ...CraftWorld` at `BukkitConverters.<clinit>(BukkitConverters.java:132)`.
19. The existing ProtocolLib and SkinsRestorer tests stay green.

### Consequences

- ProtocolLib's world converters work, and mods see an unchanged `Level`. No Mixin, `bridge-api`, bootstrap or `ReleaseManifest` change. Without plugins nothing changes.
- Other target plugins: in the cached jars that mention `getDeclaredFields` or `getDeclaredMethods` (WorldEdit 7.3.9, FastAsyncWorldEdit 2.16.3, EssentialsX 2.21.0, PlaceholderAPI 2.11.7, ChestShop 3.12.2), a string scan and a look at the call sites most likely to touch game classes found none that enumerates `Level`; it was not a full audit. SkinsRestorer 15.12.7, the other plugin the database grants, was not in the cache and is **not checked**. Decision 1 keeps all of them unaffected.
- The accessor `MinecraftServer#getServer()` of ADR-018 stays: it is found through `getMethods`, which has no row.
- With the implementation: README and `docs/PROGRESS.md` rows (item 5e), the 5.3a row of the roadmap, and the class Javadoc of `NmsShimRewriter` ("Not covered: reflection on such a member").

## Amendment (facade shape, 2027-01-02): what is added to the facade, `commandMap`, typed `getHandle()`

**Policy.** The number of CraftBukkit class names present is not a goal. A facade member is added when a real plugin that can hold a grant uses it, or when turning the facade on removes something the plain binding offers. A typed `getHandle()` goes only on classes chosen by exact entity type.

**`commandMap`.** Plugins read `getServer().getClass().getDeclaredField("commandMap")`. The plain `ErisServer` declares that field, so the facade's `CraftServer` declares it too, holding the same live map (`private final SimpleCommandMap commandMap`). Paper's declared type is `CraftCommandMap` (`javap`, build 133), a class Eris does not have; the live map is the binding's own, and a second class in between would move `knownCommands` away from `map.getClass().getSuperclass()`, which works today.

**Other fields of the server.** A comparison of the two shapes against Paper's `CraftServer` and `CraftPlayer` added `bukkitVersion`, `logger`, `helpMap`, `messenger`, `pluginManager` (the `SimplePluginManager` that `getPluginManager()` answers, Paper's type) and `scheduler` (API types). Not added, with no known use: `playerMetadata` (an internal type), `scoreboardManager` (built on first use, so null on the plain server until then), `CraftPlayer.spigot` and `CraftPlayer.inventory` (an internal type, null until first read; only a walk up the superclasses finds it on the plain player), and the API methods that only `getDeclaredMethod` on the runtime class would miss (`getMethod` finds them); one is declared when a plugin needs it, as `getCommandMap` was.

**Writes.** The seven fields of `CraftServer` hold the same objects as the server, for reading. A plugin's write to one of them by reflection (a replaced `commandMap`, say) is ignored: the server keeps using its own. On Paper the write takes effect.

**Typed `getHandle()`.** Paper's covariant `getHandle()` (the resolved return type of each class, `javap`, build 133) is declared on the entity classes chosen by an exact `minecraft:` type or by a hook of that very game class: a compiled call such as `CraftVillager#getHandle()Villager` then links. The type key alone does not prove the class: `getType()` says what an entity is registered as, and a mod may build a class of its own (a `PathfinderMob`, say) with `EntityType.PIG`. So the factory takes the typed wrapper only when the game object is an instance of that type's class, and the shape wrapper otherwise; such a mob is then not a Bukkit `Pig` while the facade is on. The second way in is a mod's subclass in an event of the vanilla class (pig zap, creeper power, item, egg, potion, cloud and frame events, and a mod's bobber), where the game object is an instance of the named class. A wrapper also keeps to its own entity: when another type has taken its UUID, or `restoreFrom` copied it to one, `getHandle()` answers the last object that was its own, as Paper's wrapper keeps its object. `CraftFish` and `CraftAbstractVillager` are only superclasses of exact types and have it too. None on the classes a mod's entity gets by its shape (`CraftMob`, `CraftCreature`, `CraftMonster`, `CraftAnimals`, `CraftAgeable`, `CraftRaider`, `CraftMinecart`, `CraftBoat`, `CraftChestBoat`, `CraftProjectile`) nor on `CraftHanging` (a mod's block-attached entity of no known class): a compiled call to their typed `getHandle()` still ends in `NoSuchMethodError`.
