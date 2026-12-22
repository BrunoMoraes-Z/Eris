# ADR-007: Plugin class loading

- Status: accepted
- Date: 2026-12-19

## Context

Paper plugins and NeoForge mods depend on conflicting library versions (Guava, Gson, Adventure, snakeyaml). The FML game layer must stay identical to official NeoForge (ARCHITECTURE §4, §9.5). The Eris platform is a NeoForge mod, so it lives in the game layer and can only see `bridge-api` and `plugin-runtime`.

## Options

1. Shared class path with package filters (the Arclight approach).
2. One filtered plugin-layer class loader, plus one class loader per plugin.
3. JPMS module layers for plugins.

## Decision

Option 2.

- A filtered `PluginLayerLoader` holds the Paper API, Adventure, snakeyaml, their dependencies and the Paper binding. Its parent exposes only `dev.brms.eris.bridge.*`, `dev.brms.eris.plugin.*` and the JDK; every other class request fails with `ClassNotFoundException`. Plugins therefore never see Minecraft, mod classes or the Guava/Gson/Log4j that FML supplies.
- Each plugin gets a `PluginClassLoader` whose parent is the layer loader; plugins see each other only through declared dependencies.
- The platform reaches the binding only through `ServiceLoader` (service interface in `plugin-runtime`) and the `bridge-api` interfaces; it never references a Paper class.
- Layer jars are shipped as data files (`eris/plugin-layer/*.jar`), never as mod jars: on the FML module path they would enter the game layer.
- The thread context class loader is set to the layer loader for calls into plugins (at the failure boundary).

## Consequences

- No library version competition between plugins and mods.
- Plugins cannot call mod or Minecraft classes directly; mod access requires a bridge API. This is intentional.
- Plugins that expect server-supplied libraries (Guava, Log4j) need them in the layer.
- The context class loader must be managed on every call into plugin code.
- A small cross-layer call cost.
- Required test: `Bukkit.class.getClassLoader()` is the layer loader, and no `org.bukkit` class is loadable from the mod class loader.

## Implementation notes (F4b)

- The parent gate sends `dev.brms.eris.bridge.*` and `dev.brms.eris.plugin.*` to the game layer and everything else to the JDK platform class loader only. **Observed (2026-12-22, on real servers; awaiting an architect's decision):** the platform class loader also resolves some modules of the boot layer, so every plugin can see `cpw.mods.securejarhandler`, `cpw.mods.bootstraplauncher`, `JarJarFileSystems` and all of ASM. ModLauncher, FML, Mixin and nightconfig stay hidden, and Minecraft is hidden without a grant. This replaces the prefix list `java.*`/`javax.*`: whether a name is a JDK class is decided by the platform loader, so `jdk.*`, `sun.*` and `org.w3c.*` JDK classes are visible (Guava needs `sun.misc.Unsafe`) and jsr305's `javax.annotation` is not (it comes from the layer's own jar).
- Embedding and extraction, the `PluginBinding` service and the context class loader are described in ARCHITECTURE 9.5. Leak test: `Bukkit.class.getClassLoader()` is the layer loader, `org.bukkit.Bukkit` is not loadable from the mod class loader and Minecraft is not loadable from the layer (GameTest `pluginLayerDoesNotLeak`).
- Known cost: the embedded layer is about 30 MB, mostly fastutil (23 MB). It is only extracted when plugins exist. Slimming it (fastutil, the Maven resolver chain) is possible once the plugin API surface is known.
- Known gap: slf4j-api and log4j-api are in the layer without a binding, as on Paper without its logger setup; a plugin that uses them may print their "no provider" notice. Routing them to the server log is a follow-up.
- The extraction directory `<server>/.eris/runtime/plugin-layer/` is owned by Eris and is never a user-facing directory: `LayerFiles` deletes any jar in it that is not in the embedded index (stale jars), so nothing a user puts there survives. Plugins go in `plugins/`; libraries a plugin needs belong in its own jar or in `plugins/`, never in the layer directory.
- Context class loader: the failure boundary installs the layer loader around every call into plugin code and restores the previous one in a `finally` (tested for events, tasks, lifecycle steps and commands, also when the plugin throws or changes the loader itself). `PluginService` additionally sets it around `ServiceLoader` lookup, `binding.start` and `binding.close`: that is Eris/binding code outside any plugin boundary (Paper API initialisation uses `ServiceLoader`), so the boundary does not cover it and the two are not duplicates.

## Amendment (2026-12-20, ADR-021): the spark API

When a spark mod is loaded (the bundled copy or the pack's own), the plugin-layer gate also delegates exactly the package `me.lucko.spark.api.` to the game layer (the prefix list travels in the platform's `BuiltIn` for spark, so `plugin-runtime` names no mod; `PluginService` adds it only if `ModList.isLoaded("spark")`). The API is MIT licensed and depends on jspecify only, so no Minecraft type crosses the gate; `Spark`, `SparkProvider` and the statistics types stay single classes, which is what makes `SparkProvider.get()` return the instance spark registered. Nothing else of spark (`me.lucko.spark.common.`, the relocated libraries, `me.lucko.spark.bukkit.`) is visible to plugins; `me.lucko.spark.apix.` is not matched. Without a spark mod the gate is unchanged. Covered by `ParentPolicyTest` and by `SparkBundledTest` (a fixture plugin compiled against the API reads `SparkProvider.get()` and the service in a real server).

## Amendment (2026-12-20, milestone M4): class groups, the server's log4j and plugin enable stages

Decided with the architect after the first M4 slice; each point comes from running the real GriefPrevention, ChestShop and Vault (ADR-011 tier C).

1. **Class groups follow Paper's descriptor split.** Paper gives a legacy `plugin.yml` plugin a `SpigotPluginClassLoaderGroup`, whose lookup falls back to the classes of every loaded plugin; a `paper-plugin.yml` plugin gets an access-backed group of its declared dependencies only (`ConfiguredPluginClassLoader`). Eris does the same: a `plugin.yml` plugin falls back to every loaded plugin (legacy or paper) as the last step of its lookup, a `paper-plugin.yml` plugin keeps the strict declared-dependency rule. Vault finds an optional economy plugin by class name only through the legacy fallback. **Eris deviation:** the fallback asks the other loader for a class only when the class bytes are in that plugin's own jar (`findResource` first), so a class it got from an NMS grant or the gate stub (defined by its loader as well) never leaks to a plugin without the grant. Failed and disabled plugins leave the lookup (`closeLoader` removes them). Tests: `PaperBindingEndToEndTest` (a legacy plugin sees an undeclared legacy plugin and a paper plugin; a paper plugin sees no undeclared plugin), and the `craftplayergrantedandungranted` GameTest (no grant leak).
2. **log4j is the server's.** `org.apache.logging.log4j.` (api, spi, core) is delegated to the game layer through the gate, as the spark API is, and no log4j jar is packed in the plugin layer. NeoForge 1.21.1 ships log4j 2.22.1 (checked in a server's `libraries/`). A plugin that extends a core class (ChestShop's log filter) therefore acts on the real log context, as on Paper. Without a game layer (a unit harness) the lookup finds no class, which is acceptable. Test: `ParentPolicyTest#log4jIsTheServersOwnForEveryPlugin`; ChestShop enables in `ProtectionDifferentialTest`.
3. **Static `@EventHandler` methods** are bound with no receiver by `ListenerInvokers`, as Bukkit's `Method.invoke(listener, event)` does.
4. **Plugin enable stages.** The platform loads every plugin at `ServerAboutToStartEvent` (where plugin and command permission nodes are still gathered, ADR-014), enables the `load: STARTUP` plugins right then, and the default `load: POSTWORLD` plugins at `ServerStartingEvent`, after the levels exist (`PluginBinding#enable(LoadStage)`). A STARTUP `onEnable` sees an empty `Bukkit.getWorlds()`, as on Paper before the worlds load. A plugin that a STARTUP plugin depends on (hard or soft, loaded before it) is promoted to STARTUP and the promotion is logged, rather than the dependent failing. This deliberately differs from Paper build 133, whose `CraftServer#enablePlugins(PluginLoadOrder)` only filters by stage and enables a STARTUP plugin before a POSTWORLD dependency has run its `onEnable`; Eris also promotes soft dependencies, so a promoted dependency sees an empty `getWorlds()` too. `plugin.yml` commands register when the plugin loads, as Bukkit does, so their permission nodes exist at the gather; a plugin that fails after loading gives them back (`PluginInstance#discard`). Tests: `PluginRuntimeTest` (stages and promotion), `GhostCommandsTest`, and `ProtectionDifferentialTest` (GriefPrevention builds its claim modes from `getWorlds()` in a POSTWORLD `onEnable`).

## Amendment (2026-12-20, milestone M4 slice 2): the SQLite driver and the legacy class rewrite

1. **sqlite-jdbc is in the plugin layer.** Paper puts `org.xerial:sqlite-jdbc` (3.46.0.0 in build 133, `libraries/org/xerial/sqlite-jdbc`) on the server class path, and plugins rely on it without bundling a driver: ChestShop opens its `users.db` and `items.db` through a relocated ORMLite and `Class.forName("org.sqlite.JDBC")`, and on Eris, which had no driver, `NameManager.load` failed with `Driver class was not found for SQLite database` (swallowed by `printStackTrace`) and every shop creation ended in `UNKNOWN_PLAYER`. The driver (Apache-2.0, checked in the jar's pom; the SQLite engine inside is public domain) is added as a `runtimeOnly` dependency of the Paper binding, so it travels in the layer (about 13 MB with the native libraries of every platform) and never in the game layer. It registers with `DriverManager` from the layer loader and plugin loaders see it through their parent. Paper also ships `mysql-connector-j` 8.4.0 (and protobuf-java 3.25.1); they are added alongside sqlite-jdbc by ADR-026 (decision 6) after the owner confirmed the licence route on 2026-12-20. This replaces the earlier decision not to add them.
2. **The legacy API class rewrite** (ADR-024) runs in the plugin's own class loader through the `PluginClassTransformer` seam; ASM resolves to NeoForge's boot-layer copy (9.10.1), which the platform class loader behind the gate serves (ADR-024).

sqlite-jdbc extracts its native library to `java.io.tmpdir` when a plugin first opens a database (property `org.sqlite.tmpdir` overrides the directory); with no plugin, or a plugin that never opens SQLite, the driver is never loaded and nothing is written. The extracted file is named per run and is the driver's own concern, as on Paper.

## Amendment (2026-12-20, ADR-026): plugin libraries are a third loader tier

Paper plugins can bring libraries (`libraries:` in `plugin.yml`, a `loader:` class in `paper-plugin.yml` or `paper-plugin-loader:` in `plugin.yml`). They get a loader of their own, between the layer and the plugin, so the two tiers above are now three:

```
JDK platform loader
  ^
PluginLayerLoader (Paper API, Adventure, drivers: mysql, sqlite)   [parent gate unchanged]
  ^
LibraryClassLoader(P)     a URLClassLoader over P's resolved jars; parent = PluginLayerLoader
  ^ (consulted by, not parent of)
PluginClassLoader(P)      parent = PluginLayerLoader; holds LibraryClassLoader(P)
```

- Lookup in `PluginClassLoader`: the layer (parent), the plugin's own jar, then `LibraryClassLoader(P)`, then the plugin's declared dependencies (their own jar, then their libraries) and last the global group. This is Paper's order for both of its loaders (`PluginClassLoader#loadClass0` and `PaperPluginClassLoader#loadClass`, build 133: parent and own jar, libraries, then the group). `getResource` and `getResources` ask the library jars after the plugin's own.
- A library never sees the plugin's classes (its parent is the layer) and the layer wins over a library that carries the same class name, so a library cannot replace the Paper API or Adventure. The thread context class loader stays the layer loader.
- One library loader per plugin that declares libraries or a loader class; none otherwise, so a plugin without libraries has the two loaders it had before. It is closed with the plugin's loader.
- Nothing about the game layer changes: the Maven Resolver chain, the `MavenLibraryResolver` replacement and the drivers are layer jars (`runtimeOnly` of the Paper binding), never mods, and plugin downloads go to `<server>/.eris/plugin-libraries/`, outside every lock root.
- Drivers: `jdbc:mysql:` and `jdbc:sqlite:` are served by `LazyDriver` shims that the binding registers with `DriverManager` before the first plugin loads; the real drivers load on the first connection. The game layer and mods never see the shims (`DriverManager` filters drivers by the caller's class loader). A driver that arrives as a plugin library lives in that plugin's `LibraryClassLoader` and is registered by the plugin, as on Paper.
- The embedded layer is now about 53 MB (the "about 30 MB" of the implementation notes above predates sqlite-jdbc and ADR-026: mysql 2.5 MB, protobuf 1.9 MB, httpclient 0.8 MB, the rest 0.1 MB). It is extracted only when plugins exist.
- The class `io.papermc.paper.plugin.loader.library.impl.MavenLibraryResolver` is the Eris replacement packed at the root of the binding jar, which is first on the layer class path (`LayerFiles.extract` keeps the index order; `LayerShadowTest` proves it against the real layer). Details and the licence of the derived class: ADR-026 decision 3 and `docs/THIRD-PARTY.md`.

