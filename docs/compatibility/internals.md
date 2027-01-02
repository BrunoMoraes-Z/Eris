# 🔩 CraftBukkit, NMS, packets and Minecraft 26.1

[⬅ Progress dashboard](../PROGRESS.md)

## CraftBukkit layer

**Goal:** plugins that cast to or reflect on CraftBukkit classes work (ADR-012). Eris re-implements the signatures plugins call; it never copies CraftBukkit code that touches Minecraft (ADR-011).

**Current stage:**

- N1 done for the M2 object model: module `versions/mc-1.21.1/craftbukkit`, built only into the platform as a data jar and loaded only when at least one plugin is granted it (ADR-036 decides grants automatically).
- The entity chain now stands on the M2 entity base (non-player entities get a `CraftEntity` or `CraftLivingEntity`), and `CraftWorld` and `CraftChunk` exist.
- Item, inventory and block classes of N2 are partly in place (see Missing).

| Measure | Value | Source |
|---|---|---|
| CraftBukkit top-level classes in Paper 1.21.1 | 784 (block 305, entity 174, inventory 106, util 41, root 29, legacy 27, others 102) | pinned Paper build 133 jar |
| Present in Eris | 108 of Paper's 784 top-level class names (entity 57, block 22, inventory 17, root 5, util 5, potion 1, command 1), compared by name: the `craftbukkit` module's source files against the pinned jar. How many are functional was not re-measured. Eris also has helper classes that are not Paper's. The number is not a goal (ADR-012, facade amendment) | pinned Paper build 133 jar; `FacadeShapeTest`, `NmsGameTests`, `NmsFacadeTest` |
| Members implemented | `CraftServer#getServer/getHandle`, `CraftWorld#getHandle` (`ServerLevel`), `CraftChunk#getHandle(ChunkStatus)`, `CraftEntity#getHandle/getHandleRaw`, the covariant `getHandle()` chain down to `CraftPlayer#getHandle` (`ServerPlayer`), `CraftHumanEntity#perm`, and every `LivingEntity` and `Player` member of the binding by forwarding | same, plus `NmsGameTests.craftEntitiesOfMobsAndWorlds` |
| Classes plugins actually need | not measured; first list comes from target-plugin call sites (N1/N2) | PLUGIN-ROADMAP §4.1 |
| Cost with no granted plugin | 0: no facade loader, no extraction (`.eris/runtime/craftbukkit` absent), no log line; `PluginService` checks one optional file | `PluginAcceptanceTest` |

Done:
- [x] Single object factory, opaque `nativeHandle()` on bridge objects, `CB_BINDING` architecture profile.
- [x] **N1** public `CraftServer` (`getServer()` returns `DedicatedServer`, `getHandle()` returns `DedicatedPlayerList`, verified against Paper 1.21.1 with `javap`), `CraftPlayer#getHandle()` returning the live `ServerPlayer`, one wrapper per live player (`instanceof CraftPlayer` holds). Tested on the in-game test server and on a real dedicated server.
- [x] **N1** `CraftHumanEntity#perm` (`protected volatile PermissibleBase`, same class and name LuckPerms reflects on).
  - Replacing it by reflection (what LuckPerms' `PermissibleInjector` does, simulated by the fixture) is honoured by `hasPermission`, `isPermissionSet`, attachments and by the permission bridge (inside the owning plugin's failure boundary), so mod-side checks see it.
  - LuckPerms loads data on `AsyncPlayerPreLoginEvent` and injects on `PlayerLoginEvent`; both now fire with Paper's semantics, and the NMS fixture runs that exact flow on a real client (`NmsFacadeTest`: data loaded off the main thread, permissible injected at login, same `Player` object and the grant visible at join) and through the permission bridge (`LoginGameTests`).

Missing:
- [x] **N1** `CraftWorld`, `CraftChunk`, and the `CraftEntity` chain rebuilt on the M2 entity base (2026-12-19): a mob's `CraftLivingEntity#getHandle()` is the live `LivingEntity`; one wrapper per entity (weak) and per world. A `CraftPlayer` is no longer an `ErisPlayer` (single inheritance): it owns one and forwards to it through a generated base class (ADR-012 note).
- [x] **N1** Real LuckPerms jar differential (2026-12-21): LuckPerms 5.5.96 runs on the facade-only tier given by the compatibility database, `LuckPermsDifferentialTest` (0 differences against Paper build 133, plus the ADR-014 grant-and-revoke test); see the plugin table. Mod commands see LuckPerms answers through the permission bridge, asked on every check.
- [x] `CraftPlayer#getHandle()` off the main thread answers the new player object right after a respawn: the platform hands it to the wrapper (ADR-009 Amendment J). Between the removal of the old object and that point every thread gets the old one.
- [ ] **N1** acceptance item not run: `MixinAuditTest` on ATM10 with a grant (N1 added no Mixin; ATM10 does not fit the 1 GB test heap).
- [ ] **N2** `CraftItemStack`, `CraftMagicNumbers`, `CraftBlockData`, `CraftBlockState`, `CraftBlock` done for the members of `getNMS/getPosition/getHandle`, `getState/fromData/createData/newData` (checked with a granted plugin in `NmsGameTests`); `CraftChunk` block members, tile-entity states (`CraftSign`, `CraftChest`, ...) and the rest of the 784 not started.
  - Round 2 added the members the WorldEdit and FastAsyncWorldEdit adapters touch at construction: `CraftServer.worlds` (live map), `CraftNamespacedKey`, `BlockStateListPopulator` over `DummyGeneratorAccess`, `CraftBlockStates`, `CraftBlock(LevelAccessor, BlockPos)`, `CraftBlockState#setData/getFlag/setFlag`, `CraftBlockData.newData(BlockType, String)` (unit tests plus the granted `blocks` probe in `NmsGameTests`).
  - Driven by WorldEdit, SkinsRestorer and EssentialsX call sites.
- [ ] Call-site report of which `Craft*` members the target plugins use, to turn the 784 into a measurable target.

- 108 of the 784 top-level class names of Paper present, compared by name against the pinned jar, among them `CraftServer`, `CraftWorld`, `CraftChunk`, the entity, block, item and inventory classes; how many are functional was not re-measured (`VanillaCommandWrapper` has only `getListener`)

N2 classes started: `CraftItemStack`, `CraftInventory`, `CraftInventoryPlayer`, `CraftItem`, `CraftMagicNumbers`, `CraftBlock`, `CraftBlockState`, `CraftBlockData`.

## NMS

**Goal:** plugins that use Minecraft classes directly (Mojang-mapped, like Paper 1.20.5+) work (ADR-013).

**Current stage:**

- N1 done (library sharing on any grant and public `ErisServer`/`ErisPlayer` accepted at review): a granted plugin sees `net.minecraft.*`, `com.mojang.*`, `io.netty.*` and the facade; every other plugin gets a clear `ClassNotFoundException` naming the allow-list.
- Grants are decided automatically (ADR-036: a curated list of tested plugins, then a scan of the jar); in `[plugins]` of `eris.toml`, `nms-plugins` forces a grant, `nms-deny` blocks one and `nms-auto = false` turns the automatism off.
- One fixture plugin proves both on the in-game test server and on a real dedicated server.

| Measure | Value | Source |
|---|---|---|
| Minecraft classes in Paper 1.21.1 (with inner classes) | 6184 | pinned Paper build 133 jar |
| Same classes available under the same names on NeoForge 1.21.1 | yes, NeoForge runs Mojang-mapped | ADR-013 |
| Paper-only members added to Minecraft classes (for example `getBukkitEntity`) | accessor rows match by hierarchy: `getBukkitEntity` on any entity subclass, `getWorld` and `getCraftServer` on any level; not measured overall | null for an entity outside its level (ADR-012); measure the rest from target-plugin call sites |
| Plugins granted NMS access | decided per plugin (ADR-036); not counted here | `eris.toml` `[plugins]` |
| NMS call patterns verified from a granted plugin | 5: `ServerPlayer` public fields and methods, `GameProfile` properties as Guava `Multimap`, Brigadier dispatcher, dedicated server and player list, `perm` injection | `NmsGameTests`, `NmsFacadeTest` |
| Library duplication between plugin layer and game layer | spiked and resolved: while the facade is active Guava, Gson, fastutil, Brigadier and JOML come from the game layer (ADR-013 notes) | `NmsGameTests` |

Done:
- [x] Per-plugin parent-policy overlay and class-transformer seam in the plugin class loader (identity today).
- [x] **N1** Per-plugin NMS grant by admin allow-list (automatic since ADR-036); `getHandle()` returns real Minecraft objects; ungranted plugin fails with a message naming the allow-list and nothing else breaks.
- [x] Guava and Gson version duplication between plugins and the game layer (spike): without sharing, `IncompatibleClassChangeError` (Multimap) and `LinkageError` (Brigadier) reproduce; with sharing they pass.

Missing:
- [x] The allow-list lives in `[plugins] nms-plugins` of `eris.toml` (ADR-032); an old `nms-plugins.txt` is migrated.
- [ ] Paper-only members on Minecraft classes that target plugins call.
- [ ] Mixin audit on ATM10 with the facade active (no Mixin was added by N1; run `MixinAuditTest` with a grant before merging).
- [x] **L1** Spigot remapper done, nightly gate open (C4 below). Optional remapper for Spigot-mapped or obfuscated plugins (ADR-017).
  - Done: the per-jar stage, and (Amendment C, C1 to C3) the run-time reflection proxy for everything Paper build 133 rewrites: `Class.forName`, `getField`, `getDeclaredField`, `getMethod`, `getDeclaredMethod`, the `MethodHandles.Lookup` family (`findStatic`, `findVirtual`, `findSpecial`, `findClass`, `findGetter`, `findSetter`, `findStaticGetter`, `findStaticSetter`, `findVarHandle`, `findStaticVarHandle`, `bind`), `LambdaMetafactory` and `ConstantBootstraps` called directly, `MethodType.fromMethodDescriptorString`, method references to those methods (Paper rewrites the `invokedynamic` implementation handle, so Eris does), and the class bytes given to `ClassLoader#defineClass`; plus the labelled supersets (3-argument `forName`, `ClassLoader.loadClass`).
  - Names built at run time and receivers known only at run time follow Paper.
  - Switch `[plugins] reflection-remap` (default true) and `-Dpaper.disablePluginRemapping`.
  - The differential against Paper (`ReflectionDifferentialTest`, 54 probes, strict) prints identical lines on both servers apart from the two labelled supersets.
  - Not covered, as on Paper: `Lookup#defineClass(byte[])` (Paper builds that rewrite and drops it), `findConstructor`, condy bootstrap arguments, names read back from reflection, `getClass().getName()` parsing, JDK-internal reflection.
  - Not yet: the nightly gate update (C4).

- Per-plugin NMS access decided automatically (a curated list of tested plugins, then a conservative scan of the jar; `nms-plugins` forces it, `nms-deny` blocks it, `nms-auto = false` turns it off, in `[plugins]` of `eris.toml`); Paper identity for tested jars only (`paper-identity`, `paper-identity-deny`, `paper-identity-auto`); Spigot-mapped plugins are remapped at load and reflective lookups (`Class`, `MethodHandles.Lookup`, method references, `defineClass` bytes) are mapped at run time as Paper does (L1: Spigot remapper done, nightly gate open)

## Packets

**Goal:** ProtocolLib-style plugins read and write packets without breaking NeoForge's network negotiation with modded clients.

**Current stage:** in progress (track N3): ProtocolLib enables and the tests of the [ProtocolLib section](plugins.md) pass as recorded there; T4 (a real NeoForge client behind ProtocolLib) has not run.

Missing:
- [x] ADR-018 for packet access written (proposed 2026-12-21; owner question Q1 gates only Phase B).
- [x] Netty pipeline access for NMS-granted plugins, with the PLAY handler names recorded (T0).
- [x] `NegotiationGuard` (D2): one WARN for a connection stuck in CONFIGURATION.
- [ ] All gaps of `docs/PLUGIN-ROADMAP.md` 5.3b closed. G1, G2, G5 and the send half of G3 are fixed; the inbound half of G3 waits for T4. G4 is a ProtocolLib defect, documented and not worked around (ADR-018 C.3).
- [ ] Still open for plugin messaging (ADR-037): the mod-channel differential step D2 (a GameTest covers its core), a real Velocity (D5) and a run with the real Forgified Fabric API.
- [ ] ProtocolLib listener on chat and player-info packets on ATM10 with a modded client.

- In progress: ProtocolLib 5.3.0 enables, its chat and tab-list listeners and rewrites reach the client as on Paper; a real NeoForge client behind it is not tested, and its listeners see NeoForge's `auxiliary_light_data` play payload as a configuration packet (a ProtocolLib defect, ADR-018); Java newer than 21 needs no action; its world converter and world-key reads match Paper (ADR-012)

## Plugin messaging

- `Player#sendPluginMessage`, `PluginMessageListener` and `PlayerRegisterChannelEvent` work through a raw payload the platform uses only where the game would discard the message (ADR-037; `BungeeCord` and `bungeecord:main` mapped as on Paper; the client brand can be listened for); PLAY phase only, a mod channel wins however the mod registers it; the proxy conversation matches Paper build 133 (D1), a real Velocity is not run yet

## Members and behaviour Eris adds

- One member is added to a game class: the public static `MinecraftServer#getServer()` accessor (ADR-018, an exception to the CraftBukkit-member rule of ADR-012 M5). ProtocolLib finds the server through it by reflection; it returns NeoForge's own `ServerLifecycleHooks.getCurrentServer()`, adds no field and changes no behaviour, and a member of the same signature added by a mod wins.
- ProtocolLib with the NMS grant finds `Level#world` and `Level#getWorld()`, which CraftBukkit adds and Eris does not, through its own reflective calls, rewritten to the facade (ADR-012); the game class is unchanged. `Field.get` and `Method.invoke` on those two members throw, and writing the field throws.
- With the NMS grant, direct calls of `getBukkitEntity`, `getWorld` and `getCraftServer` work through any game class and through subclasses in the plugin's own jar. Unlike Paper, `getBukkitEntity` answers null for an entity that is not in its world (an online player excepted), as for an entity a plugin creates and never adds (ADR-012).
- Known limit while a plugin with the NMS grant is enabled, in the configuration phase only: a packet sent from the network thread is handed to the server thread and sent later, so it is encoded after `send` has returned (ADR-018 E.4). A mod that releases or reuses a buffer inside its payload right after such a send works on NeoForge and breaks here.
- Stage 1 (phases F0–F4) is done: the single jar prepares and starts NeoForge 1.21.1 in-process with the Eris platform and loads basic Paper plugins.
- Parity with official NeoForge is checked by `:testkit:systemTest` on Windows and Linux; ATM10 runs are opt-in (`docs/BASELINE.md`).
- Performance budgets (zero allocation on idle hot paths, boot time and idle MSPT against official NeoForge) are gated nightly (`.github/workflows/nightly.yml`).
- Paper behaviour is compared against a pinned Paper 1.21.1 build with the same plugin jars (differential tests).

## Reflection remapping notes (plugin compatibility)

- Reflective lookups of Spigot-mapped plugins are mapped at run time as Paper does. Eris is a superset in three labelled cases, each turning a Paper `ClassNotFoundException` into a success: the 3-argument `Class.forName` and `ClassLoader.loadClass` (direct calls), and a `Class::forName` method reference that is invoked by code outside the plugin (Paper resolves through the first non-hidden caller frame, Eris through the loader of the class holding the reference).
- Classes that contain such calls gain private static synthetic members whose names start with `eris$reflect$` (`eris$reflect$forName`, `eris$reflect$defineClass$N`). They are visible to `getDeclaredMethods()` and `Method#isSynthetic()` is true, like javac's `lambda$` and `access$` members; Paper adds none. The prefix is reserved to Eris.

## Minecraft 26.1

**Goal:** the same suite green on Minecraft 26.1 (`versions/mc-26.1`).

**Current stage:** not started (phase F7). Everything version-specific already lives in `versions/mc-1.21.1/`, so the port is limited to the `boot`, `platform` and `paper` modules of the new version.
