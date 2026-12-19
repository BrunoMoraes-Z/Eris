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
