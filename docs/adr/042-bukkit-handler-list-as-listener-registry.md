# ADR-042: Bukkit's HandlerList is the listener registry

- Status: **Accepted** (architect decision 2026-12-24; nothing here needs the owner). Implemented 2026-12-24; see the implementation notes at the end.
- Date: 2026-12-24
- Relates to: ADR-028 and ADR-031 (cancel-aware dispatch, final verdicts), ADR-030 (movement gate), ADR-009 (threading), ARCHITECTURE 6.2
- Evidence tags: **[verified]** read in the `paper-api-1.21.1-R0.1-SNAPSHOT` jar (javap) or in this repository; **[to verify]** at implementation.

## Context

Plugin listeners live in `EventBus` (plugin-runtime), not in Bukkit's `HandlerList`. So `HandlerList.unregisterAll(Listener|Plugin)`, `unregisterAll()`, `getRegisteredListeners()`, `getRegisteredListeners(Plugin)`, `getHandlerLists()` and the per-list `register`, `registerAll`, `unregister` act on lists Eris never reads **[verified]**: PlaceholderAPI and EssentialsX call `unregisterAll`, WorldGuard's `HandlerTracer` reads the registrations, so a listener a plugin removes keeps receiving events.

Facts from the API jar **[verified]**: `HandlerList` is a real, non-final class and the API jar contains its implementation. Every instance adds itself to a static `allLists`; the static methods only walk `allLists`. A list keeps one `ArrayList` per `EventPriority` and a volatile baked `RegisteredListener[]` (null after any mutation, rebuilt by `bake()` inside `getRegisteredListeners()`); baking allocates once per mutation, never on a read of a baked list. `register` throws `IllegalStateException` for a duplicate in the same priority slot. `unregister(Plugin)` compares with `Plugin#equals`, `unregister(Listener)` with `Listener#equals`. The lists are created by static fields of the event classes, so Eris cannot subclass them or intercept a mutation. Paper's `fireEvent` reads `event.getHandlers().getRegisteredListeners()`, skips a listener whose plugin is not enabled, and calls `RegisteredListener#callEvent`, which skips a cancelled event when `ignoreCancelled` is set.

Also found in the code **[verified]**: the lazy hooks of `PaperBinding` (`lazy(...)`, `subscribedHooks`) only ever subscribe. Only the login, move and inventory hooks unsubscribe (`follow`). "A hook with no listener switches off" is therefore also a gap today, for every other event.

## Options

1. **Mirror.** Keep the bus as dispatcher and add shadow `RegisteredListener`s to the `HandlerList`. Rejected: a plugin's `unregister` cannot be seen (no interception point), so the mirror and the bus drift, and a `RegisteredListener` a plugin registers by hand never reaches the bus.
2. **Bytecode-rewrite plugin calls** to `HandlerList` into Eris methods. Rejected: a second transformer for one API, still blind to reflective calls, more risk than option 3.
3. **Make the `HandlerList` the only registry and dispatch from it, as Paper does.** Chosen.

## Decision

1. **Registration.** `ErisPluginManager.registerEvents` and `registerEvent` create an `ErisRegisteredListener extends RegisteredListener` (plugin, listener, priority, `ignoreCancelled`, an `EventExecutor` that applies the `parameter.isInstance` filter and calls the bound `EventInvoker`) and register it with `registrationList(type).register(...)`. `registrationList` is a `ClassValue<HandlerList>` that finds the registration class (existing `findRegistrationClass`) and reads its static `getHandlerList` once. Invalid-handler messages stay as they are.
2. **Dispatch.** `dispatch` reads `event.getHandlers().getRegisteredListeners()` (Paper's own read) and runs each listener through its plugin's `FailureBoundary`. `ErisRegisteredListener` implements `EventInvoker`, so the boundary call allocates nothing; a listener that is not an `ErisRegisteredListener` (a plugin registered it on the list by hand) runs through `boundaryOf(rl.getPlugin())` with one lambda per call (rare path, accepted). Rules kept from Paper: skip when `!plugin.isEnabled()`, skip a cancelled event for an `ignoreCancelled` listener, order by `EventPriority` ordinal then registration order. The veto variant (ADR-028: mark cancelled first, re-assert after every handler, skip `ignoreCancelled`) moves from `EventBus.postVetoed` into the manager, unchanged in behaviour.
3. **Queries.** `hasListeners(type)` is `registrationList(type).getRegisteredListeners().length != 0`; `hasCancelAwareListeners(type)` loops the baked array for `!isIgnoringCancelled()` (veto path only). No allocation unless a list was mutated since the last read; with no plugins nothing is registered and the cost stays a `ClassValue` lookup, one volatile read and a length check.
4. **Removal.** `PluginRuntime.cleanup` keeps calling `events.unregisterAll(plugin.boundary())`. Its parameter type becomes a new one-method interface `ListenerRegistry { void unregisterAll(Object owner); }` in plugin-runtime (`EventBus` implements it, its tests and benchmarks are untouched; it is not deleted here). `ErisPluginManager` implements it for the Paper binding: it finds the `LoadedPlugin` whose boundary is `owner` and calls `HandlerList.unregisterAll(bukkitPlugin)`. This covers disabling after a failure, which does not pass through `disablePlugin`.
5. **Hooks switch off.** Replace `subscribedHooks` (set) by a map hook to `Subscription` and add `reconcileHooks()` (synchronized): for every lazy hook, wanted = any of its events `hasListeners`; subscribe when wanted and absent, `close()` when unwanted and present; it also calls `refreshLoginHooks` and `refreshInventoryHooks`. It runs (a) from `listenerRegistered` for the one hook concerned (as today), (b) from `onDisable`, and (c) from `onTick` every 20 ticks, because a plugin's `HandlerList.unregister*` or a hand-made `register` is invisible to Eris. Consequence: a hook of a hand-registered listener subscribes up to one second late (known difference, recorded in PROGRESS); a removed listener stops costing the game within one second, and in between the hook's own `hasListeners` check exits early, so behaviour is already right. All remaining subscriptions are closed at shutdown as before.
6. **Contracts.** No change to `bridge-api`, bootstrap ports or `ReleaseManifest`. The `plugin-runtime` change is the `ListenerRegistry` interface only (internal, mine to make). Paper API stays confined to `versions/*/paper`.

## Consequences

- `HandlerList` static and instance methods behave as on Paper, including `getRegisteredListeners()` returning the `RegisteredListener`s of every plugin, and `HandlerList.unregisterAll()` clearing every plugin listener.
- `EventBus` register and dispatch code is no longer used by the Paper binding. It stays for the runtime's tests and the benchmarks; remove it in a later cleanup once the benchmarks measure the manager.
- A static `allLists` entry exists per loaded event class, as on Paper; `unregisterAll(plugin)` at cleanup is what releases the plugin class loader, so the cleanup call is load-bearing (leak test below).
- Threading is unchanged: `HandlerList` mutations are synchronized, reads are one volatile array. Async events read the same array.
- ErisRegisteredListener is a `RegisteredListener`, so `Plugin#equals` removal and `getRegisteredListeners(Plugin)` work.

## Risks

- A `RegisteredListener` a plugin registers by hand throws from its executor with `EventException`; the boundary must treat it like any listener throwable **[to verify]** against `FailureBoundary#invoke`.
- `runtime.plugins()` must still contain the plugin while `cleanup` runs, for the owner lookup **[to verify]**; otherwise pass the `LoadedPlugin` instead of the boundary.
- Subscribe/unsubscribe churn of a platform hook that is costly to install (ADR-030's per-packet gate) when a plugin toggles listeners rapidly; one second granularity bounds it.

## Compared with the reference projects

Adopted from Paper: the `HandlerList` as the single registry, `event.getHandlers()` dispatch, the enabled-plugin skip, `RegisteredListener#callEvent` semantics. Adopted from Arclight, Mohist, Magma (they run CraftBukkit's own plugin manager): the registry is the Bukkit one so plugins that read it work. Avoided: a parallel registry (Eris's current state), and any reflection on `HandlerList` internals.

## Implementation steps (for `paper-plugin-engineer`)

Branch `feature/handler-list`. Files: `ErisPluginManager`, `PaperBinding` (hook map, `reconcileHooks`, the tick call), new `ErisRegisteredListener` (package-private, paper module), `plugin-runtime`'s `ListenerRegistry` and the one-word type change in `PluginRuntime`. Do not touch `FiredEvents` or the hook code of events.

1. Add `ListenerRegistry`; `PluginRuntime` takes it; `EventBus implements ListenerRegistry`. Plugin-runtime tests stay green unchanged.
2. Add `ErisRegisteredListener` and `registrationList` as in decisions 1 to 3; rewrite `registerEvents`, `registerEvent`, `dispatch`, `hasListeners`, `hasCancelAwareListeners`; delete the `bus` field. Keep `registrationClasses` for `onRegistration` callbacks.
3. Implement `ListenerRegistry.unregisterAll` in the manager (decision 4); `PaperBinding` passes the manager to `PluginRuntime` where it passed the bus (check the constructor order, the manager needs `attach(runtime)` as today).
4. Hooks (decision 5). Make the `lazy` registration remember each hook's event classes.
5. Update the `ErisPluginManager` Javadoc, `docs/PROGRESS.md` (remove the open item, add the one-second known difference and the hand-registered caveat), the README compatibility table if it lists it, ARCHITECTURE section 9 (one paragraph next to "Plugin command arguments"), and the ADR status.

## Tests

Unit, paper module (real `HandlerList`, no server): after `registerEvents` the listener is in `getRegisteredListeners()` of the event's list and in `HandlerList.getRegisteredListeners(plugin)`; `unregisterAll(listener)`, `unregisterAll(plugin)`, `unregisterAll()` each stop delivery and empty the lists; `list.unregister(rl)` and `list.register(new RegisteredListener(...))` by hand deliver, in priority order, through the boundary (a throwing hand-made listener is isolated and counted); `ignoreCancelled`, subclass-event filtering (a handler on `BlockBreakEvent` of a registration class shared with a subclass), veto re-assert and the ADR-028 cancel-aware tests of `EventBusTest` re-expressed on the manager; a disabled plugin's listener is skipped; disabling removes the listeners and, with a `WeakReference` to a throwaway class loader, the loader is collectable.
Hooks: a test with a fake `lazy` hook shows subscribe on first registration, `close()` after `HandlerList.unregisterAll(plugin)` once `reconcileHooks` runs (call it directly, and once through 20 ticks), and re-subscribe on a new registration; the login, move and inventory hooks also follow.
Parity and performance: with no listener, `callEvent` and `hasListeners` of a loaded event allocate zero bytes (`ThreadMXBean` allocated bytes over 1e6 calls, as `IdlePathsAllocationTest`); with one listener, dispatch allocates nothing for an `ErisRegisteredListener`; extend the `EventBusBenchmark` or add a manager benchmark and keep within the existing budget. No-plugin parity: the existing no-plugin system test stays green and no hook is subscribed with zero plugins.
Differential against Paper (testkit `systemTest`, pattern of `BlockDropsDifferentialTest` and `DifferentialRun`, Paper build 133): a test plugin registers two listeners for one event (different priorities, one `ignoreCancelled`), and on command prints: `getRegisteredListeners()` size and priority order for that event and for `getRegisteredListeners(plugin)`, then calls `HandlerList.unregisterAll(listenerA)` and fires the event again, then `unregisterAll(plugin)` and fires again, then registers a hand-made `RegisteredListener` and fires, then `HandlerList.getHandlerLists().stream().anyMatch(l -> l.getRegisteredListeners().length > 0)`. The output of Eris and Paper must be equal line by line. Put the plugin in `test-plugins`.

## Implementation notes (2026-12-24)

- Both `[to verify]` risks are settled: `FailureBoundary#invoke` catches any `Throwable`, and `runtime.plugins()` still holds the plugin during `cleanup`.
- Paper's `registerEvent` does not filter by class (`PaperEventManager` wraps the plugin's executor in `TimedEventExecutor`, which calls it unchanged; only the executors of `@EventHandler` methods filter). Decision 1 is amended: only `@EventHandler` methods get the `parameter.isInstance` filter; `registerEvent` hands the executor over unfiltered, as Paper does, because registrations are now visible and a plugin that registers one class of a shared list only when the list has no registration of its own would otherwise lose events.
- Decision 4: a registration made by hand with a null or throwing `Plugin` makes `HandlerList.unregisterAll(plugin)` throw. The cleanup catches it, logs, and removes the plugin's listeners list by list.
- The manager has no JMH benchmark: `benchmarks` may not depend on the Paper API. `HandlerListAllocationTest` in the paper module holds the allocation budget; dispatch time is not measured.
- Decision 2 runs a hand-made listener through `boundaryOf(rl.getPlugin())`, which throws for a `Plugin` Eris did not load (a plugin may implement the interface). The manager looks the boundary up without throwing and, for an unknown plugin, calls the listener and logs what it throws.
