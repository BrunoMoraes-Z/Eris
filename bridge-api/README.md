# bridge-api

The minimal contract between the in-game platform (`versions/*/platform`) and the plugin side
(`plugin-runtime`, `versions/*/paper`). JDK only; it imports neither Minecraft, NeoForge, Paper nor
Adventure, and it does not import `plugin-runtime`.

Scope for F4a is what the Paper binding needs for the fixture plugin and nothing else: server info,
online players, command registration, a tick source, and join/quit/chat hooks.

## Rationale

- **Identity is `UUID` plus names.** No game object crosses the boundary.
- **Text.** `sendMessage(String)` carries legacy-formatted text; `sendComponent(String)` carries a
  Minecraft JSON text component. JSON is the one rich-text form that is lossless, that Minecraft
  already parses, that Adventure's Gson serializer already produces, and that needs no dependency.
  The alternatives (an Adventure `Component`, or a custom component model) would either pull
  Adventure into the game layer or duplicate it.
- **Commands.** The platform owns the dispatcher (Brigadier in-game); the binding only supplies a
  `(sender, label, args) -> boolean` handler. `CommandHandler#complete` answers argument completion
  (ADR-041); its default is no completion, so the handler stays a functional interface.
- **Hooks.** `HookPoint<E>` is fire-by-platform, subscribe-by-binding. `hasSubscribers()` lets a
  platform hook return before it builds an event object, which is what makes the no-plugin path
  free (ARCHITECTURE section 4, principle 2). `PlayerChat` is mutable because Paper handlers may
  rewrite or cancel a message.
- **Ticks.** `TickSource` is subscribed once by the scheduler and called on the main thread at the
  start of each tick, matching where Paper runs its scheduler heartbeat.
- **Hook cost.** `SimpleHookPoint` is the reference `HookPoint`: copy-on-write handlers behind one
  volatile field. `hasSubscribers()` is one volatile read, `fire` iterates a snapshot, neither
  allocates (test: `SimpleHookPointTest`), and a throwing handler is logged and skipped so it never
  reaches the code that fired the hook. `Subscription.close()` is idempotent, never throws and may
  be called from any thread.
- **Threads.** Every method carries `@MainThread` or `@AnyThread`, enforced by a test.

Known gap: Paper's `PlayerJoinEvent` carries a mutable join message; NeoForge fires its login event
after the message is decided, so the hook carries no join message.
