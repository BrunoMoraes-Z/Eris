# ADR-008: Hybrid event semantics

- Status: accepted (per-event details verified as each hook is implemented)
- Date: 2026-12-19

## Context

Mods use the NeoForge event bus; plugins use Bukkit/Paper events. Cancellation and rewrites must be consistent between both worlds (ARCHITECTURE §9.4).

## Options

1. Bukkit events only through Mixins.
2. Fire plugin hooks from the NeoForge event, at a defined priority.
3. A separate, parallel event bus.

## Decision

Option 2.

- The platform subscribes to the NeoForge event at a fixed, documented priority and fires the `bridge-api` `HookPoint`.
- After the hook returns, the platform applies the outcome on the NeoForge event (for chat: `setCanceled`, `setMessage`).
- If a mod already cancelled the event, the hook is skipped (Bukkit `ignoreCancelled` semantics are handled in the binding).
- Where NeoForge has no event, a Mixin hook fires the same `HookPoint` (NeoForge event first, then MixinExtras; never `@Overwrite`/`@Redirect`; explicit priority).
- Every hook is gated by `HookPoint.hasSubscribers()`: `if (hook.hasSubscribers()) { build event; fire }`, so a server without plugins pays one volatile read.

## Consequences

- Mods and plugins see each other's cancellations through the official NeoForge path.
- The order is documented and tested per hook.
- Mods that fire events off the main thread are handled in the platform.
- Paper's async variants (for example `AsyncChatEvent`) are decided per event; NeoForge's `ServerChatEvent` thread behaviour must be verified before the chat hook is finalised.
