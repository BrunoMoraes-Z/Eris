# plugin-runtime

Plugin engines with no Minecraft and no Paper dependency: descriptors, dependency graph, class
loaders, event bus, scheduler and failure boundary. Depends only on `bridge-api` and the JDK.

| Package | Content |
|---|---|
| `descriptor` | `paper-plugin.yml` / `plugin.yml` mapped to `PluginDescriptor` records (Bukkit's validation rules) |
| `graph` | `DependencyGraph`: deterministic topological order, cycle detection, transitive rejection |
| `loader` | `PluginClassLoader`: parent (plugin layer), own jar, then declared dependencies only (ADR-007); `PluginLayerLoader`: the filtered plugin layer; `LayerFiles`: verified, atomic extraction of the embedded layer jars |
| `event` | `EventBus`: copy-on-write arrays per type, one hidden invoker class per handler method, no allocation per dispatch |
| `scheduler` | `Scheduler`: sync tasks on the `TickSource`, async tasks on a bounded platform-thread pool |
| `boundary` | `FailureBoundary`: catch, time, count, trip after N failures per window |
| root | `PluginRuntime`: discovery, load/enable/disable orchestration, cleanup; `PluginBinding`: the service the plugin layer provides to the platform |

## Plugin layer (ADR-007)

`PluginLayerLoader` is generic: it takes the layer jars and the game-layer loader. Its parent gate
delegates `dev.brms.eris.bridge.*` and `dev.brms.eris.plugin.*` to the game layer and everything else
only to the JDK platform class loader, so JDK classes (including `sun.misc.Unsafe` for Guava) are
visible and no game-layer or mod class is. Observed on real servers (2026-12-22, awaiting an
architect's decision): that loader also resolves some boot-layer modules, so every plugin can see
`cpw.mods.securejarhandler`, `cpw.mods.bootstraplauncher`, `JarJarFileSystems` and all of ASM.
ModLauncher, FML, Mixin and nightconfig stay hidden, and Minecraft is hidden without a grant. `FailureBoundary` installs the layer loader as
the thread context class loader around every call into a plugin.

## YAML

The runtime does not bundle a YAML library. Parsing is delegated through `YamlTreeParser`, and the
Paper binding supplies **snakeyaml 2.2** (Apache-2.0, one-way compatible with GPL-3.0-only; licence
confirmed in the artifact's POM). snakeyaml belongs to the plugin layer (ARCHITECTURE 9.5), the same
version Paper API 1.21.1 declares, so it adds nothing new there and never enters the FML game layer.
Here it is a test dependency only.

## Notes

- Paper's `load: OMIT` (the `paper-plugin.yml` default) and `load: AFTER` impose no "ready first"
  requirement at load/enable time; only `BEFORE` does. Presence of required dependencies is checked
  by the graph.
- A repeating task whose owner tripped is not rescheduled.
- The runtime drops a disabled plugin's listeners through `ListenerRegistry`, naming the owner by
  its `FailureBoundary`. The Paper binding keeps listeners in Bukkit's `HandlerList` (ADR-042);
  `EventBus` is the registry used by the runtime's own tests and benchmarks.
