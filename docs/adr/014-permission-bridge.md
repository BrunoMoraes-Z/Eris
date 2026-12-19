# ADR-014: Bidirectional permission bridge

- Status: accepted for the requirement (user decision 2026-12-19); resolution algorithm and handler wiring proposed, pending the spike named below
- Date: 2026-12-19
- Relates to: ADR-008, roadmap M1, ARCHITECTURE section 10 (FTB Ranks in ATM10)

## Context

User requirement: plugins (Vault/LuckPerms style) must be able to manage permissions of plugins **and** of mods; mods' permission systems (NeoForge `PermissionAPI`, FTB Ranks as in ATM10) must be able to manage permissions of plugins **and** of other mods.

NeoForge 1.21.1 facts **[verified]** at source ([PermissionAPI.java](https://raw.githubusercontent.com/neoforged/NeoForge/1.21.1/src/main/java/net/neoforged/neoforge/server/permission/PermissionAPI.java), [IPermissionHandler.java](https://raw.githubusercontent.com/neoforged/NeoForge/1.21.1/src/main/java/net/neoforged/neoforge/server/permission/handler/IPermissionHandler.java), [PermissionGatherEvent.java](https://raw.githubusercontent.com/neoforged/NeoForge/1.21.1/src/main/java/net/neoforged/neoforge/server/permission/events/PermissionGatherEvent.java)):
- Exactly one handler is active. `PermissionGatherEvent.Handler` lets mods add `IPermissionHandlerFactory`s keyed by `ResourceLocation`; the active one is chosen by the `permissionHandler` value in NeoForge's server config, falling back to `DefaultPermissionHandler`.
- Nodes are typed `PermissionNode<T>` and must be registered through `PermissionGatherEvent.Nodes` before querying; querying an unregistered node throws `UnregisteredPermissionException`. Initialisation happens once at server start (`initializePermissionAPI`, internal).
- Queries: `PermissionAPI.getPermission(ServerPlayer, PermissionNode<T>, PermissionDynamicContext...)` and `getOfflinePermission(UUID, ...)`.
- Which event bus the gather events use: not stated in the source read; **[inferred]** `NeoForge.EVENT_BUS` (the code posts there), verify.
- How FTB Ranks plugs in (its own handler factory vs vanilla permission-level hooks): **[inferred]**, must be read at source.

Bukkit side: `Permissible`/`PermissibleBase`, `PermissionAttachment`, `PluginManager` permission registry with defaults (true/false/op/notop), plus Vault `Permission` providers registered via `ServicesManager` (works, roadmap 1.2).

## Options

1. Mod side authoritative only: plugins cannot grant anything to mods.
2. Plugin side authoritative only: FTB Ranks nodes ignored (breaks ATM10 setups).
3. **One bridge, ordered providers, explicit ownership per node** (chosen).

## Decision

1. A single authoritative `PermissionsBridge` in `bridge-api` with one method family: `Tri check(PermissionSubject subject, String node)` (`TRUE`, `FALSE`, `UNDEFINED`), `Tri` for subject UUID (offline allowed), and `void setOp(UUID, boolean)`. All callers go through it: Bukkit `hasPermission`, command Brigadier `requires`, NeoForge permission queries.
2. Providers (each answers `Tri`):
   - **MOD**: the active NeoForge `IPermissionHandler`, queried only for nodes registered in `PermissionAPI.getRegisteredNodes()`; only `Boolean` nodes are bridged (typed non-boolean nodes stay mod-only, documented).
   - **PLUGIN**: Bukkit permissibles: attachments, plugin-registered providers (LuckPerms/Vault), then `plugin.yml` defaults.
   - **OP/DEFAULT**: vanilla op level and node defaults.
3. **Resolution (priority and conflicts)**, configurable in `eris.toml` as `[permissions] order = ["plugin", "mod", "default"]` for plugin-owned nodes and `["mod", "plugin", "default"]` for mod-owned nodes (a node's owner is the side that registered it, mod nodes from `PermissionGatherEvent.Nodes`, plugin nodes from `plugin.yml`/`registerPermission`):
   - Walk the owner's order; the first provider that returns non-`UNDEFINED` wins.
   - An explicit `FALSE` from a provider earlier in the order beats a `TRUE` later; no provider overrides an earlier explicit answer. Default `UNDEFINED` falls to defaults.
   - Ops keep working: `OP/DEFAULT` grants op-default nodes (Bukkit `op` defaults and vanilla command levels) so a bridge bug cannot lock operators out of mod commands (mod stability).
   - Cross-management: a PLUGIN-side permission manager may answer for a mod-owned node (via the Eris handler below); a MOD-side manager may answer for a plugin-owned node because plugin nodes are registered as nodes (point 4).
4. **Mods see plugin permissions**: for every permission declared in `plugin.yml` or `registerPermission`, Eris registers a `PermissionNode<Boolean>` (name scheme `bukkit.<plugin>.<node>` or plugin node as-is: **to decide in the spike**) in `PermissionGatherEvent.Nodes`. Limitation: nodes must exist when the event fires; permissions a plugin invents dynamically after that point are visible to PLUGIN providers only. Plugin load order versus the gather event must be checked (**inferred**: plugins load after server start, in which case plugin nodes cannot be registered unless Eris pre-scans `plugin.yml` before the event).
5. **Plugins see mod permissions**: `hasPermission("some.mod.node")` asks MOD when the node is registered; unregistered nodes answer `UNDEFINED`, never throw.
6. **Handler wiring**: Eris never replaces the configured handler by default (FTB Ranks stays in charge in ATM10). Optional `eris:bridge` handler factory, selectable through the NeoForge config, delegating to a configured native handler and calling the Eris chain so plugin managers can influence mod checks. Handler factories are collected during the gather event; whether Eris can obtain another mod's factory to delegate to it (and ordering between mods) is unverified: spike.
7. Zero cost: with no plugins the bridge is not installed and `PermissionAPI` is untouched. Per-check cost with plugins: provider calls are cached per (subject, node) for the current tick and invalidated on attachment change.

## Consequences

- Both directions are possible, but limited by NeoForge's typed, pre-registered nodes (point 4) and one-active-handler design.
- Needs a spike in M1: read FTB Ranks' handler registration at source, confirm bus and node-name format, test with LuckPerms-style fixture plugin plus a test mod registering a node.
- Another ADR may be needed if the node-name scheme leaks into persisted data (LuckPerms stores strings).
