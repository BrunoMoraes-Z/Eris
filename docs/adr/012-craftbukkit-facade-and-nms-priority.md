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
- **Permissions and LuckPerms**: `CraftHumanEntity#perm` is `protected volatile PermissibleBase` (not final, so reflection and the bridge threads see replacements); while it is the permissible Eris created, checks go through the permission bridge; a replacement is honoured for plugin calls and as the PLUGIN provider's answer for mod-side checks. That answer is asked inside the failure boundary of the plugin that owns the replacement's class (unknown owner or failure: no answer), tested with a throwing permissible.
- **LuckPerms verdict (source read, LuckPerms master `BukkitConnectionListener` and `PermissibleInjector`)**: the field shape and the routing are ready, but **LuckPerms will not inject on Eris yet**. It loads user data in `AsyncPlayerPreLoginEvent` and injects in `PlayerLoginEvent` at `LOWEST` priority (`handleLoggedIn`, then `PermissibleInjector.inject`); a player without data at that point is denied. Eris fires neither event today (M1 gap in PROGRESS), and the `Player` wrapper exists only from the join hook. Needed: login and pre-login events backed by a wrapper that exists at login, plus the grant (LuckPerms does `Class.forName("org.bukkit.craftbukkit.entity.CraftHumanEntity")` from its own loader, so it needs the NMS grant until a facade-only tier exists).
