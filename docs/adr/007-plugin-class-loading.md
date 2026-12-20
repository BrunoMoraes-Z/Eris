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

- The parent gate sends `dev.brms.eris.bridge.*` and `dev.brms.eris.plugin.*` to the game layer and everything else to the JDK platform class loader only. This replaces the prefix list `java.*`/`javax.*`: whether a name is a JDK class is decided by the platform loader, so `jdk.*`, `sun.*` and `org.w3c.*` JDK classes are visible (Guava needs `sun.misc.Unsafe`) and jsr305's `javax.annotation` is not (it comes from the layer's own jar).
- Embedding and extraction, the `PluginBinding` service and the context class loader are described in ARCHITECTURE 9.5. Leak test: `Bukkit.class.getClassLoader()` is the layer loader, `org.bukkit.Bukkit` is not loadable from the mod class loader and Minecraft is not loadable from the layer (GameTest `pluginLayerDoesNotLeak`).
- Known cost: the embedded layer is about 30 MB, mostly fastutil (23 MB). It is only extracted when plugins exist. Slimming it (fastutil, the Maven resolver chain) is possible once the plugin API surface is known.
- Known gap: slf4j-api and log4j-api are in the layer without a binding, as on Paper without its logger setup; a plugin that uses them may print their "no provider" notice. Routing them to the server log is a follow-up.
- The extraction directory `<server>/.eris/runtime/plugin-layer/` is owned by Eris and is never a user-facing directory: `LayerFiles` deletes any jar in it that is not in the embedded index (stale jars), so nothing a user puts there survives. Plugins go in `plugins/`; libraries a plugin needs belong in its own jar or in `plugins/`, never in the layer directory.
- Context class loader: the failure boundary installs the layer loader around every call into plugin code and restores the previous one in a `finally` (tested for events, tasks, lifecycle steps and commands, also when the plugin throws or changes the loader itself). `PluginService` additionally sets it around `ServiceLoader` lookup, `binding.start` and `binding.close`: that is Eris/binding code outside any plugin boundary (Paper API initialisation uses `ServiceLoader`), so the boundary does not cover it and the two are not duplicates.

## Amendment (2026-12-20, ADR-021): the spark API

When a spark mod is loaded (the bundled copy or the pack's own), the plugin-layer gate also delegates exactly the package `me.lucko.spark.api.` to the game layer (the prefix list travels in the platform's `BuiltIn` for spark, so `plugin-runtime` names no mod; `PluginService` adds it only if `ModList.isLoaded("spark")`). The API is MIT licensed and depends on jspecify only, so no Minecraft type crosses the gate; `Spark`, `SparkProvider` and the statistics types stay single classes, which is what makes `SparkProvider.get()` return the instance spark registered. Nothing else of spark (`me.lucko.spark.common.`, the relocated libraries, `me.lucko.spark.bukkit.`) is visible to plugins; `me.lucko.spark.apix.` is not matched. Without a spark mod the gate is unchanged. Covered by `ParentPolicyTest` and by `SparkBundledTest` (a fixture plugin compiled against the API reads `SparkProvider.get()` and the service in a real server).

## Amendment (2026-12-20, milestone M4): the global class group and log4j-core

Both changes come from running the real GriefPrevention, ChestShop and Vault (ADR-011 tier C) and are flagged for architect review.

- **Global class group.** The strict rule "a plugin never sees a plugin it did not declare" is replaced, as the last step of the lookup, by Paper's own behaviour: Paper's legacy plugin loader falls back to the classes of every loaded plugin (`PaperClassLoaderStorage`'s global group). Vault finds an optional economy plugin this way (`Class.forName("com.earth2me.essentials.api.Economy")` inside Vault) and never hooks it otherwise. The fallback asks only for classes that are in the other plugin's own jar (`findResource` first), so a class that plugin got from an NMS grant or the gate stub never leaks to a plugin without the grant (found by the `craftplayergrantedandungranted` GameTest). `PaperBindingEndToEndTest#pluginsSeeAnyLoadedPluginLikePapersGlobalClassGroup` replaces the old strict test.
- **log4j-core in the layer.** The layer carried `log4j-api` 2.17.1 without a core, and ChestShop extends `org.apache.logging.log4j.core.filter.AbstractFilter` (Paper ships log4j-core). `log4j-core` 2.17.1 (the version of the API already in the layer, Apache-2.0) is now a runtime dependency of the binding. It starts its own context in the layer, separate from the server's: a plugin's log filter attaches to that context and filters nothing of the server log. A route to the server's own log4j context stays a follow-up.
- **Static handler methods.** `ListenerInvokers` binds a static `@EventHandler` method with no receiver (ChestShop registers some), as Bukkit's `Method.invoke(listener, event)` does.
- **Plugins enable after the worlds.** The platform loads plugins at `ServerAboutToStartEvent` (where the permission nodes of plugins and commands are still gathered, ADR-014) and enables them at `ServerStartingEvent`, after the levels exist: Paper enables its default `POSTWORLD` plugins after the worlds, and `Bukkit.getWorlds()` was empty in `onEnable` before, so GriefPrevention (which builds its per-world claim modes there) disabled claims in every world. `PluginBinding#enable` is the new seam; commands of `plugin.yml` register when the plugin is loaded, as Bukkit does, so their permission nodes still exist when NeoForge gathers them. Plugin permissions registered dynamically in `onEnable` now come after that gather and are not mirrored as NeoForge nodes (ADR-014 follow-up).
