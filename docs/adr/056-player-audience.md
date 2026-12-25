# ADR-056: Action bar, titles, sounds and tab list texts

- Status: Accepted; implemented, unit tests and GameTests green
- Date: 2026-12-25
- Relates to: ADR-009 (threads), ADR-012 (facade), ADR-022 (presentation packets), ADR-053 (server audience), ADR-055 (facade defaults)
- Evidence: Paper facts were read with `javap` in 1.21.1 build 133 and adventure-api 4.17.0, game facts in the NeoForge 21.1.268 patched sources. No server was run.

## Context

| Call on a player | Today |
|---|---|
| Adventure `sendActionBar`, `showTitle`, `sendTitlePart`, `clearTitle`, `playSound`, `stopSound`, `sendPlayerListHeader`, `sendPlayerListFooter`, `sendPlayerListHeaderAndFooter` | an empty default of `Audience`: **lost silently**, with or without the facade |
| `spigot().sendMessage(ACTION_BAR, ...)` | the position is ignored: the text lands in the chat |
| `sendTitle(Title)`, the seeded `playSound(Location, ...)` | works, but loses hex colours, or the seed |
| Other Bukkit and BungeeCord forms (list in section 4), all of `World#playSound` | unsupported |
| `Bukkit.getServer()` as an audience | throws, `audiences()` is missing |

`resetTitle()` is abstract in `Player` and already works.

## Decision

### 1. Contract

The Javadoc is the contract. All are `@MainThread`.

| Type | New methods |
|---|---|
| `PlayerBridge` | `sendActionBar`, `setTitleTimes`, `sendTitleComponent`, `sendSubtitleComponent`, `setTabListComponents`, `playSound` at a place and from an entity, both with a seed |
| `WorldBridge` | `playSound` at a place and from an entity |

- **Texts are JSON components**, as in ADR-053. Legacy and BungeeCord forms are converted in the binding.
- `clearTitle` and `stopSound` already fit. `setTabListHeaderFooter` and the seedless `playSound` are deleted when their replacements land.
- **The seed is always given.** The binding picks a random one when the plugin gives none.

### 2. Platform

- Packets only, except the tab list: `ServerPlayer#setTabListHeaderFooter` keeps the state mods read. It sends nothing when both texts are unchanged; Paper sends again.
- Sound holders are resolved as today: the registry entry, else a direct holder for a resource pack's sound.
- The world forms call `ServerLevel#playSeededSound`, so NeoForge's `PlayLevelSoundEvent` fires. Paper bypasses it for string keys and for entities, and sends entity sounds to everyone who tracks the entity instead of those in range. Eris prefers the path mods can see.

### 3. Binding: Adventure

- `showTitle` is **one** queued action: times (only when not null), subtitle, title. A null `Duration` is -1, any other is `toMillis() / 50`. `sendTitlePart` checks null with `part` and `value`, and an unknown part is `IllegalArgumentException("Unknown TitlePart")`.
- **All three `sendPlayerList*` component methods are overridden.** The header default of `Audience` sends an empty footer and would wipe the one that is set; Paper keeps it.
- **One tab state.** Two `Component` fields replace the strings and serve the string, BungeeCord and Adventure forms and the getters. The queued action reads the fields when it runs, so the last write wins.
- `Sound.Source` is mapped with a switch: `RECORD`, `BLOCK` and `PLAYER` are `RECORDS`, `BLOCKS` and `PLAYERS` in the bridge.
- `playSound(Sound)` plays at the player's position when it runs. An emitter is `Sound.Emitter.self()` or an entity, a facade one included; anything else is `IllegalArgumentException("Sound emitter must be an Entity or self(), but was: " + emitter)`.
- Off the server thread the player calls use `AsyncGuard.run`. The checks above run before anything is queued. `World#playSound` throws off the server thread like Paper (`AsyncGuard.catchOp`, `play sound`).
- `ErisServer#audiences()` is the console and the online players, built at each call: `getOnlinePlayers()` is a copy, so Paper's cached iterable would go stale. `World` needs nothing: its default forwards to `getPlayers()`.

### 4. Binding: Bukkit and BungeeCord forms

- `sendActionBar` (3 forms; null or empty text is ignored for strings), `setTitleTimes`, `setSubtitle` (2), BungeeCord `showTitle` (4), `updateTitle`, `setPlayerListHeaderFooter` (2), `playerListHeader()`, `playerListFooter()`.
- `playSound(Entity, ...)` (6), `stopSound(Sound)`, `stopSound(Sound, SoundCategory)`, `stopSound(SoundCategory)`, `stopAllSounds`. The seeded forms pass their seed. A null place, entity, sound or category plays nothing.
- `World#playSound` (12).
- `sendTitle(Title)` goes through the component methods. `updateTitle` sends the subtitle only when there is one; `sendTitle(Title)` sends an empty one.
- All eight `Player.Spigot#sendMessage` forms; `ACTION_BAR` goes to the action bar, every other position to the chat.

### 5. Facade

`CraftPlayer` forwards every new default by hand; `FacadeDefaultsTest` already fails without them. That test cannot see a default that `ErisPlayer` itself lacks, which is this ADR's bug. A new unit test therefore walks the `void` methods of `Audience` with a default and requires each to be overridden by `ErisPlayer`, to be an overload that ends in one that is, or to be on a named list of open calls.

## Acceptance

| Item | Test |
|---|---|
| Packets | GameTests: each method sends the expected packet with a hex colour, a hover text and a translatable component; nothing after the player left; the tab list texts are visible through `ServerPlayer#getTabListHeader` |
| World sounds | GameTests: a player in range hears, one out of range does not, a cancelled `PlayLevelSoundEvent` is silent, a mod's sound and an unregistered key, seed passed on |
| Binding | Every `Sound.Source`, title order and null times, header alone keeps the footer, last value wins, emitters, all forms of section 4, off-thread calls |
| Server audience | Console and players get a message; a player who joined later is included |
| Facade | `FacadeDefaultsTest`, and the same calls on a `CraftPlayer` reach the bridge |
| Silent defaults | The test of section 5 |

## Consequences

- No hook, no Mixin, no access transformer: a server without plugins is untouched.
- Platform, binding and facade land together. A binding alone would turn silent calls into exceptions.
- Known differences: off-thread calls run in the next tick with one warning, where Paper sends at once; `World#playSound(Sound, x, y, z)` of Adventure reaches every player of the world, and the client drops what is out of range; `stopSound` without a category stops every category, where Paper's Bukkit forms stop only `MASTER`; translatable texts are translated by the client only (ADR-053).
- A `null` BungeeCord part (title, subtitle, action bar) is not sent. `stopSound(Sound, null)` stops the sound in every category, as the `String` form does. The legacy `sendTitle(String, ...)` forms are unchanged and drop `§x` hex colours.
- Still open: `playerListName(Component)` throws. `deleteMessage`, `sendResourcePacks`, `removeResourcePacks` and `clearResourcePacks` do nothing, silently; they are the list of the new test.
- **Tab list texts in `PlayerLoginEvent`.** The player has no connection yet. As on Paper, the call does not throw, the binding keeps the texts, nothing is sent at join, and they go out with the next tab list call. The platform must not call NeoForge's method without a connection: it would store the texts and then send nothing for the same texts later.
- **A side no plugin set replaces a mod's text.** `setTabListComponents` always replaces both parts, so a plugin that sets only the header clears a footer a mod set through `ServerPlayer#setTabListHeaderFooter`, and the reverse. Keeping it needs a bridge contract that tells "never set" from "cleared"; not done.
- A null `Component` action bar sends an empty one, as Paper does.

## Rejected

- **One nullable `showTitle(title, subtitle, times)`.** `sendTitlePart` would pass two nulls each time.
- **Serialising to legacy text over the existing methods.** Loses hex colours, hover and translations.
- **`@AnyThread` sends.** Safe for a packet, but a title sent from a task could overtake a queued `clearTitle`.
