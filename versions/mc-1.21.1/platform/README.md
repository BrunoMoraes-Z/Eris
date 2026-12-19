# platform (Minecraft 1.21.1, NeoForge 21.1.268)

The part of Eris that runs inside the game, loaded by FML next to the user's mods. Package
`dev.brms.eris.mc1211.platform`. Only this module imports Minecraft and NeoForge classes; it never
references a Paper class (the plugin layer is reached through `PluginBinding`, ADR-007).

An Eris server without plugins must be indistinguishable from official NeoForge, in logs and in
tick cost: with no jar in `plugins/` the platform logs one line at common setup, registers
`/eris`, and does one directory check at `ServerAboutToStart`.

## Contents

| Class | Role |
|---|---|
| `ErisPlatform` | `@Mod` entry point: `/eris` registration, lifecycle listeners |
| `PluginService` | Plugin lifecycle: layer extraction, `ServiceLoader`, start at `ServerAboutToStart`, stop at `ServerStopping` |
| `ErisCommand` | `/eris version`, `/eris plugins`, `/eris status` |
| `bridge/ErisGameBridge` | `GameBridge` for 1.21.1: players, console, text, commands, ticks, hooks |
| `bridge/PermissionService`, `bridge/McPermissions` | Permission registry, always installed; mods register through `eris-permission-api` (docs/PERMISSION-MODS.md) |
| `mixin/*`, `MixinAudit`, `PlatformHooks` | Mixin policy, proof that Mixins were applied |

## Hook call-site rule

Every hook the platform fires has the same shape, so a server without plugins pays one volatile
read and allocates nothing:

```java
if (hook.hasSubscribers()) {      // one volatile read
    Event event = new Event(...); // allocation only when someone listens
    hook.fire(event);             // never throws: handler failures are logged and isolated
}
```

Never build the event before the check. `SimpleHookPoint` (`bridge-api`) implements both calls.
NeoForge listeners are registered when the bridge is created, which happens only when `plugins/`
holds a jar. `ServerTickEvent.Pre` is registered on the first tick subscription.

## Hybrid events (ADR-008)

| Hook | NeoForge source | Notes |
|---|---|---|
| join | `PlayerLoggedInEvent` | main thread, after the player is in the world |
| quit | `PlayerLoggedOutEvent` | fires before removal from the player list; the bridge wrapper is dropped after the hook |
| chat | `ServerChatEvent`, `EventPriority.LOW`, not received when a mod cancelled it | main thread (`handleChat` goes through `server.execute`); `setCanceled`, and `setMessage` only when the text changed |

## Commands

See ARCHITECTURE 8.1 (`RegisterCommandsEvent` timing and dynamic registration).

## Tests

- `./gradlew :versions:mc-1.21.1:platform:runGameTestServer` boots a real server with the `hello`
  and `failing` fixture plugins in `run/gametest/plugins` and checks: plugin states, layer
  isolation, a plugin command through the dispatcher, `/eris plugins`, a joining mock player.
