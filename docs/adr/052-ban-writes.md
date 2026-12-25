# ADR-052: Bans written by plugins

- Status: Accepted; the contract, the platform track (P1) and the binding track (B1) are implemented. The system track (S1, the differential script against Paper) is not built
- Date: 2026-12-25
- Relates to: ADR-009 (threads), ADR-032 Amendment A (`[proxy]` flags), ARCHITECTURE sections 1, 4 and 9.2
- Evidence: Paper facts were read with `javap` in 1.21.1 build 133, game facts in the NeoForge 21.1.268 patched sources. Nothing was run

## Context

`Server#getBanList` throws for `NAME` and `PROFILE`. The IP list can be read, but its `addBan`, `pardon`, `save` and `remove` throw too. So do `OfflinePlayer#ban`, `Player#ban` and `Player#banIp`, and with them the older `banPlayer`, `banPlayerIP` and `banPlayerFull`. Essentials, GriefPrevention and WorldGuard need these calls.

### What Paper does

- `NAME` and `PROFILE` give the same list, `CraftProfileBanList`, over the game's `UserBanList`. There are no real name bans: the key is the UUID.
- **`addBan`** replaces an existing ban, saves at once and **does not kick**. A blank or null reason or source becomes the game's default (`Banned by an operator.`, `(Unknown)`). A null expiry is permanent. An expiry in the past is removed by the same save. A null target or a profile without a UUID throws `IllegalArgumentException`.
- **`Player#ban`** kicks with the reason, unless the caller passes `false`. `OfflinePlayer#ban` never kicks. The default method `OfflinePlayer#banPlayer` bans by **name** and does kick.
- **Entries** are copies. The setters change only the copy, `save()` writes it, `remove()` pardons.
- **Names** go through `GameProfileCache#get(String)`, which asks Mojang on the calling thread when the name is not cached or its entry is older than a month. When there is no account, an online-mode server gets nothing and `addBan` returns null **without a word**; an offline-mode server bans the offline UUID of the name. `getBanEntry`, `isBanned` and `pardon` also accept a UUID as text, `addBan` does not.
- Nothing in the list checks the thread. Paper made its map concurrent. The game's map, which Eris uses, is a plain `HashMap`.

### What is different in NeoForge

- **An expired ban breaks one login.** `StoredUserList#contains` ignores the expiry, `get` removes expired entries first. `PlayerList#canPlayerLogin` calls `isBanned` and then `get(...).getReason()`, so the first login after the expiry ends in a `NullPointerException` and "Internal server error". The next one works. The IP list has the same fault. `/ban` cannot set an expiry, so the game hardly ever meets this; with temporary bans from plugins every banned player would. Paper fixed it in `contains`.
- The game's `GameProfileCache#get(String)` asks Mojang even in offline mode, and stores the offline profile when that fails.

### What is wrong for bans in Eris today

- `ProfileBridge#cached(String)` returns the first match and looks in the operator, whitelist and ban lists first. Those keep old names. If A was banned as `Foo` and renamed, and B is `Foo` now, it answers A.
- `Server#getOfflinePlayer(String)` gives an unknown name its offline UUID. In online mode a ban of that UUID stops nobody.
- `OfflinePlayerBridge#isBanned` calls the game's `isBanned`, so it counts an expired ban.

## Options for an unknown name on the main thread

1. Ask Mojang and wait, as Paper and `/ban` do. Rejected: it can stop the server for seconds.
2. Throw. Rejected: `/ban <never joined>` of a plugin would fail with an error.
3. Ban the offline UUID, or return null. Rejected: the ban is silently useless.
4. **Ask in the background and ban when the answer arrives, with a log line for every outcome.** Chosen.

## Decision

### 1. Contract

```java
record ProfileBan(UUID uuid, BanEntry entry)            // entry.target() is the name, may be empty
// ServerInfoBridge
@MainThread List<ProfileBan> profileBans();
@MainThread void banProfile(ProfileBan ban);
@MainThread boolean pardonProfile(UUID uuid);
@MainThread void banIp(BanEntry ban);
@MainThread boolean pardonIp(String address);
// ProfileBridge
@MainThread Optional<ProfileData> currentOwner(String name);
@AnyThread  CompletableFuture<Optional<ProfileData>> lookup(String name);
```

The Javadoc is the contract. The defaults throw, as in ADR-051, because a neutral answer would lose a ban. The last track makes the methods abstract and removes `bannedNames()`, which `profileBans()` replaces and no binding code calls.

A single ban is read from `profileBans()`; the common question at join, `isBanned(profile)`, uses `OfflinePlayerBridge#isBanned`. The two IP methods are here because `Player#banIp` and `banPlayerFull` need them: without them `banPlayerFull` would ban the profile and then throw.

### 2. Who holds a name

`currentOwner` answers, in this order:

1. The online player with that name.
2. Otherwise it collects every UUID recorded under the name: the three lists, and the player data files whose cached profile has the name. If there is exactly one, its **cached profile** has the name and its data file was written in the last 30 days, that is the owner. The limit matches the month after which Paper asks Mojang again.
3. On a server without authentication and without a proxy that forwards Mojang identities, a UUID that is the offline UUID of its recorded name never changes hands, so its age does not matter. If several differ only in case, the exact spelling wins.
4. Otherwise empty.

The binding uses it for every call that takes a name:

| Call | Owner known | Owner unknown |
|---|---|---|
| `addBan(name)` | ban the UUID | Mojang identity: section 3. Otherwise: ban the offline UUID of the name |
| `getBanEntry(name)`, `isBanned(name)` | by UUID | by the name stored in the list; the newest if several |
| `pardon(name)` | by UUID | by the name stored in the list if there is one match; several: pardon none and log a WARN with the UUIDs; none: one WARN per name, saying that nothing was pardoned |

- "Mojang identity" means `onlineMode()`, or `[proxy] bungeecord`, or `[proxy.velocity] enabled` with `online-mode` (Paper's `isProxyOnlineMode`).
- A UUID as text is taken as the UUID, in `addBan` too. Paper's `addBan` loses that ban; this is a deliberate difference.
- With Mojang identity, a profile whose UUID is the offline UUID of its own name came from `getOfflinePlayer(<unknown name>)`. The list treats it as the name, in all four operations, unless a player with that UUID is online.

### 3. A ban that waits for Mojang

- `addBan` returns null, which the API allows, and logs one INFO: the ban of `<name>` waits for the profile lookup.
- The binding keeps the request by lower-case name, on the main thread only. A second `addBan` of the name replaces it. `pardon` of the name removes it.
- **Found:** ban the UUID with the original creation time, reason, source and expiry, and log INFO with name and UUID. A player with that UUID who is online by now joined during the wait and is kicked with the ban text. On Paper the login would have been refused.
- **No account, or no answer:** WARN "`<name>` was NOT banned", with the reason.
- **Server stops first:** one WARN naming each open request.
- Until then `isBanned(name)` is false, because the ban is not in force.

### 4. Threads

- On the main thread everything runs at once. Elsewhere, reads and writes use the hop of the IP list (`ErisServer#readOnMainThread`). A write that times out still runs on a later tick, and the exception must say so. While the server stops the call throws, so the caller knows.
- `Player#ban` off the main thread writes the ban first and then throws `Asynchronous player kick!`, as on Paper.

### 5. Expired bans at login

The two existing wraps of `canPlayerLogin` (login and configuration phase) first call `getBans().get(profile)` and `getIpBans().get(address)`, which drop expired entries, when `PlatformHooks.LOGIN` is active, that is, while plugins run. No new Mixin. With no plugins the game keeps its own behaviour, fault included.

## Tracks

**P1 merges first.** B1 can be written against the fakes at the same time.

### P1, platform (`neoforge-platform-engineer`)

- `McServerInfo`: the five methods over `getPlayerList().getBans()` and `getIpBans()`. Always build a new `UserBanListEntry` or `IpBanListEntry` and call `add` or `remove`, which save. Blank reason and source go in as null. An empty name in `banProfile` is filled from `McOfflinePlayers#nameOf`. `requireMainThread` on each.
- `McOfflinePlayers`: `isBanned` through `get(profile) != null`; the search behind `currentOwner`.
- `McProfiles`: `currentOwner`, and `lookup(name)` with `getProfileRepository().findProfilesByNames` on `Util.nonCriticalIoPool()`. Never `GameProfileCache#get(String)` or `getAsync`: they store an offline profile on failure. An invalid name (`StringUtil#isValidPlayerName`) is empty without a request. `ProfileNotFoundException` is empty; any other exception completes the future exceptionally (authlib 6.0.54 passes both to the same callback, after its retries, which sleep).
- `LoginFlow` and the two login Mixins: section 5.
- GameTests: ban, replace, pardon, and the JSON file after each; default reason and source; an expired ban is absent from `profileBans()` and `isBanned`; `/pardon` lifts a plugin's ban and `profileBans()` shows a `/ban`; a login after the expiry of a profile ban and of an IP ban succeeds the first time, and an unexpired one is refused with reason and date; `currentOwner` for an online player, a recent one, an old one, a stale ban-list name, two holders, and offline mode in another case; every main-thread method throws off the thread; `lookup` with a fake repository for found, not found and failure.

### B1, binding (`paper-plugin-engineer`)

- New `ErisProfileBanList` (implements `ProfileBanList`) with its entry, and a small class for the open requests of section 3, closed with the binding.
- `ErisServer#getBanList`: `NAME` and `PROFILE` for both overloads, with Paper's messages. `banIP` and `unbanIP` if they throw.
- `ErisIpBanList`: `addBan`, `pardon`, `save`, `remove`.
- `ErisOfflinePlayer` and `ErisPlayer`: `ban`, `banIp` (all overloads). Override `banPlayer(String, Date, String, boolean)` to ban the player's own profile, not the name, so that a stale name never picks someone else; keep its kick.
- Every write and pardon refreshes `PlayerCache.Known#banned`.
- Entry details from Paper: dates are copied; `setExpiration` turns `1899-12-31T04:00:00Z` into permanent; `save()` with a null creation date uses now; a blank reason or source is saved as the default (Paper keeps an empty string).
- Unit tests on the fakes: each row of the table in section 2; every outcome of section 3, including replace, pardon while waiting, join while waiting and stop while waiting; the profile of `getOfflinePlayer(<unknown>)`; null and missing-UUID messages; `Player#ban` with and without kick; `banPlayerFull` writes both bans and kicks; an off-thread ban and an off-thread call while stopping.

### S1, system (`stability-perf-engineer`)

- One differential script against Paper: ban by name, by profile, with an expiry, by `Player#ban`; the join is refused with the same text; `/banlist`, `/pardon`, `/ban` and the plugin agree; `banned-players.json` is equal without the dates; the ban survives a restart; a temporary ban ends and the first join works.
- The existing no-plugin parity run stays green.

### As built (B1)

- A pardon by UUID while a ban of an unknown name waits is remembered: if Mojang's answer names that UUID, nothing is banned.
- A ban of the same UUID written while the lookup ran (a `/ban`, or a plugin's ban by UUID or player) stays; the older waiting one is dropped.
- `banPlayerFull` is overridden: the address is read before the first kick, after which the player has none and the API default would lose the IP ban.
- A waiting ban kicks through `Player#kickPlayer`, so a plugin that cancels `PlayerKickEvent` keeps the player online until the next login.

- `getOfflinePlayer(name)`, `getOfflinePlayerIfCached` and `getPlayerUniqueId` ask `currentOwner` first. What only the directory or the cache knows may be a former holder: the UUID is kept for reads, but `ban`, `banPlayer`, and a ban or pardon of its `getPlayerProfile()` go by the name, as in section 2. Off the main thread every such result is unproven.

- A list entry keeps the name it was made with. When the profile cache knows its player by another name, `currentOwner` and the directory's search by name ignore it.
- The offline UUID rule of section 2 applies only when every UUID recorded under the name is an offline UUID: a login plugin that gives Mojang UUIDs without a proxy flag must not be pinned to an old offline one.
- Name searches reuse one listing of the player data directory for 5 seconds, adding whoever joins or quits meanwhile. The proxy flags are read once.
- `OfflinePlayer#isBanned` off the main thread waits 250 ms for the tick and then answers from the cache.

- A profile with only a name, completed from the cache (`completeFromCache`, `complete`), takes the current owner. When only the cache's match answers it takes that UUID and is unproven, like the offline player above.

## Consequences

- No new hook, Mixin or idle cost. The calls cost something only when a plugin makes them.
- One list for everything, so the commands, the file and the login check always agree with the plugins.
- **Known gaps.**
  - A `/pardon` while a lookup is pending does not reach the waiting ban: after `/ban` and `/pardon`, or a lone `/pardon` (which only says that the player is not banned), the answer still bans. The binding does not see vanilla commands, and seeing them needs a new bridge hook. `/pardon` again after the INFO line that reports the ban. A plugin's pardon does cancel it.
  - An IPv6 address ban is saved but never matches at login: the game cuts the address at the first colon. Vanilla and Paper do the same. A WARN says so when a plugin writes one.
  - An offline-mode server behind BungeeCord with `bungeecord = true` counts as Mojang identity: the ban of a name nobody is proven to hold waits for Mojang and can land on a Mojang UUID that never joins, or not at all.
  - With a login plugin that gives Mojang UUIDs and no proxy flag, a ban by name of a player nothing proves to hold it lands on the offline UUID and stops nobody. A WARN names the other UUID recorded under the name, when the directory has one.
  - A UUID from `getPlayerUniqueId(name)`, or a profile a plugin builds itself from an unproven UUID, is banned as that UUID.
  - A player banned under an old name cannot be pardoned by the new name; the WARN says so and the old name or the UUID works. A temporary ban that is still in the file after the plugins were removed breaks one login, which is the game's own fault. `/ban` and `/pardon` still ask Mojang on the main thread, as in the game.

## Compared with the reference projects

Arclight, Mohist and Youer carry CraftBukkit and so its blocking lookup and silent null **[not checked in their sources]**. Eris takes Paper's list semantics and avoids those two.
