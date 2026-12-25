# ADR-013: Plugin class visibility of Minecraft (amends ADR-007)

- Status: proposed; implemented in N1 and awaiting `eris-architect` sign-off on the two deviations listed in the implementation notes (design from `eris-architect`; the "NMS early" priority is user-decided, see ADR-012).
- Date: 2026-12-19
- Amends: ADR-007 (plugin layer sees only `bridge`, `plugin`, JDK)

## Context

ADR-007 keeps Minecraft invisible to the plugin layer, which protects mod stability. ADR-012 needs plugin code to call `net.minecraft.*` through `getHandle()`. Roadmap guard-rail G4 already proposes a `ParentPolicy` object in `PluginLayerLoader`.

## Decision

1. Default unchanged: a plugin cannot load `net.minecraft.*`, `com.mojang.*`, `io.netty.*`, Guava or Gson from the game layer.
2. A **per-plugin NMS grant**, set in `eris.toml` (`[nms] plugins = ["WorldEdit", ...]`; format to be added to ADR-003) or by a future plugin manifest key, adds an allow-list overlay to that plugin's class loader only: `net.minecraft.*`, `com.mojang.authlib/brigadier/datafixers/serialization`, `io.netty.*`, `it.unimi.dsi.fastutil.*`; `com.google.*` only if the Guava/Gson spike (below) says it is safe.
3. Delegation target: the class loader of a platform class, obtained with `Class#getClassLoader()` (public API). No reflection on ModLauncher/FML (CLAUDE.md rule).
4. ~~Optional auto-grant list shipped for well-known plugins (WorldEdit, ProtocolLib, SkinsRestorer) is off by default; the server owner confirms.~~ **Superseded by ADR-036** (2026-12-21): a curated, evidence-backed database and a conservative scan decide the grant automatically (`[plugins] nms-auto`), with `nms-deny` and `nms-plugins` as controls.
5. Log one line at enable for each granted plugin.

## Consequences

- ADR-007's guarantee remains the default; the grant is explicit and auditable.
- Needs a spike (N1): two copies of Guava/Gson (layer and FML). Mitigation sketched in roadmap 4.4.
- Verify before accepting: that plugin-visible Minecraft classes are the transformed (Mixin-applied) ones; Netty handler names on NeoForge (ADR-018).

**ADR-059 (2026-12-25).** The full-grant overlay also serves exactly `org.spigotmc.WatchdogThread`, a class of the facade jar. The facade-only tier does not, and no other name of `org.spigotmc` is added.

## Implementation notes (N1, 2026-12-19)

**Grant mechanism (decided).** The only way to grant is an admin allow-list file, `<server>/config/eris/nms-plugins.txt`: one plugin name per line, `#` comments, names case-insensitive (`NmsGrants`). The `[nms]` table in `eris.toml` named above is deferred until the `eris.toml` loader exists (ADR-003 file pending); the allow-list file then becomes its default location. A manifest key (`plugin.yml`/`paper-plugin.yml`) is **not** implemented: a key the plugin sets itself would let any jar opt out of ADR-007, so a key could at most produce an INFO hint, and the `ClassNotFoundException` message already names the allow-list. The secure default is therefore "no file, no grant, no facade". The grant is by plugin name (a name is self-declared in the descriptor; the threat model is accidental exposure, because whoever can write `plugins/` can also write `config/`).

**Topology.** Neither existing loader can hold the facade (it extends the binding, which needs the Paper API of the plugin layer, and returns `net.minecraft` types from `getHandle()`, which the plugin layer must never see). A third loader, `FacadeLoader`, sits between: facade packages from its own jar (child first), `net.minecraft.*`/`com.mojang.*`/`io.netty.*` from the game layer through `ClassLoader#loadClass` on the platform's own loader (public API), everything else from the plugin layer. It is created only when the allow-list is not empty; its jar is a data file `eris/craftbukkit/` in the platform jar, extracted to `.eris/runtime/craftbukkit/` (not under `plugin-layer/`, whose extraction deletes unknown jars). A granted plugin's loader gets a `ParentPolicy.Overlay` that serves the facade and Minecraft classes after the plugin layer failed; an ungranted plugin gets a `ClassNotFoundException` whose message names the plugin and the allow-list (a `NoClassDefFoundError` at its call site, which its failure boundary catches like any other `Error`). The platform logs one INFO line per granted plugin at enable.

**Guava/Gson/library spike (verified, GameTest `NmsGameTests`).** With the allow-list non-empty and the plugin layer left as it is (parent-first, its own jars), a granted plugin that asks for Minecraft's data fails at the first call whose descriptor names a library type:
- `GameProfile#getProperties()` assigned to a Guava `Multimap`: `IncompatibleClassChangeError: Class com.mojang.authlib.properties.PropertyMap does not implement the requested interface com.google.common.collect.Multimap` (two Guava copies: the layer's and the game's).
- `getServer().getCommands().getDispatcher()` typed with Brigadier: `LinkageError: loader constraint violation ... com.mojang.brigadier.CommandDispatcher ... a different class with the same name was previously loaded by 'MC-BOOTSTRAP'` (layer Brigadier 1.2.9 from the Paper API's dependencies, game Brigadier 1.3.10).

Versions, read from the booted server (`libraries/` of the Eris test server) and the layer listing: Guava 32.1.2-jre and Gson 2.10.1 are the same in both; Brigadier 1.2.9 (layer, Paper API dependency) vs 1.3.10 (game); fastutil 8.5.6 (layer) vs 8.5.12 (game); JOML 1.10.5 in both. Decision: while the facade is active, the plugin layer's gate (`ParentPolicy.GAME_LIBRARY_PREFIXES`: `com.google.common`, `com.google.thirdparty`, `com.google.gson`, `it.unimi.dsi.fastutil`, `com.mojang.brigadier`, `org.joml`) serves those packages from the game layer **for the whole layer**, so Paper API, binding, plugins and Minecraft agree on one copy, as on Paper. Verified: the same GameTest passes, the Multimap and Brigadier calls work, and `facadeIsIsolated` asserts that each of the five classes is identical from the layer and from the game layer. Cost and risks: (1) with at least one grant, ungranted plugins also get the game's copies of these libraries (a plugin that ships its own relocated copy is unaffected); (2) the Paper API depends on Brigadier 1.2.9 and fastutil 8.5.6 and the game ships 1.3.10 and 8.5.12, so an API method that exists only in the older build would fail: none was found in the implemented subset, re-run the GameTests when the binding starts to use Brigadier (Paper command API); (3) `log4j-api`, `slf4j-api`, `commons-lang3` stay in the layer (not part of Minecraft signatures that plugins touch; unverified for NMS-heavy plugins).

**Deviations that need the architect's decision:** (a) library sharing departs from ADR-007 ("plugins never see the Guava/Gson FML supplies") for the whole layer as soon as any grant exists; (b) `ErisServer` and `ErisPlayer` became public (ADR-012 notes). Both are implemented and tested; this ADR stays proposed until the architect accepts or redirects them.

**Not done here:** a facade-only tier (CraftBukkit visible, Minecraft not). LuckPerms needs a grant even though it never touches NMS, because it does `Class.forName("org.bukkit.craftbukkit.entity.CraftHumanEntity")` from its own loader. **Done later (ADR-036 item 5, 2026-12-21):** the tier exists (`FacadeLoader#facadeOnlyOverlay`), is assigned by the compatibility database (`nms = "facade"`) and is verified with LuckPerms 5.5.96. It is a visibility boundary, not a security one: a plugin that holds a facade object can still reach Minecraft through that object's class loader (ADR-036 item 5).

## Note (ADR-059 track A): one NeoForge class for the facade loader

The `setBlockState` shim of ADR-059 reads the block snapshots NeoForge captures, so `FacadeLoader` also takes `net.neoforged.neoforge.common.util.BlockSnapshot` from the game layer, by exact name (`ParentPolicy#FACADE_GAME_CLASSES`). No overlay consults the list: a plugin, with or without a grant, sees NeoForge exactly as before. Awaiting `eris-architect` review.
