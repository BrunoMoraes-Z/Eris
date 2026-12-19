# plugin-runtime

Plugin engines with no Minecraft and no Paper dependency: descriptors, dependency graph, class
loaders, event bus, scheduler and failure boundary. Depends only on `bridge-api` and the JDK.

| Package | Content |
|---|---|
| `descriptor` | `paper-plugin.yml` / `plugin.yml` mapped to `PluginDescriptor` records (Bukkit's validation rules) |
| `graph` | `DependencyGraph`: deterministic topological order, cycle detection, transitive rejection |
| `loader` | `PluginClassLoader`: parent (plugin layer), own jar, then declared dependencies only (ADR-007) |
| `event` | `EventBus`: copy-on-write arrays per type, `LambdaMetafactory` invokers, no allocation per dispatch |
| `scheduler` | `Scheduler`: sync tasks on the `TickSource`, async tasks on a bounded platform-thread pool |
| `boundary` | `FailureBoundary`: catch, time, count, trip after N failures per window |
| root | `PluginRuntime`: discovery, load/enable/disable orchestration, cleanup |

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
- Event registrations are owned by the plugin's `FailureBoundary`, which is how
  `EventBus.unregisterAll` finds them when the plugin is disabled.
