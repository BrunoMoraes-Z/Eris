# Architecture decision records

Each significant decision gets one file: `NNN-short-title.md`, numbered in order and never renumbered. A superseded ADR stays in place with status `superseded by ADR-NNN`.

## Index

| ADR | Title | Status |
|---|---|---|
| [001](001-license.md) | Project licence | Accepted |
| [002](002-in-process-boot.md) | NeoForge runs in the bootstrap's process | Accepted (mechanism to confirm in F1) |
| 003 | Configuration and lock formats (`eris.toml`, `.eris/lock.json`) | Accepted in ARCHITECTURE.md §7, file pending |
| 004 | Paper API scope per phase; bootstrapper and registries; NMS/CraftBukkit policy | Open |
| 005 | Per-version strategy: copy-and-diverge + promotion into shared modules | Open |
| 006 | Reserved (former launcher packaging topic, obsolete since Eris became a single server jar) | — |
| [007](007-plugin-class-loading.md) | Plugin class loading | Accepted |
| [008](008-hybrid-events.md) | Hybrid event semantics | Accepted |
| [009](009-threading-model.md) | Threading model (Amendment A: the pre-login hook; Amendment C: the async pool at stop) | Accepted |
| 010 | Mixin policy | Draft in ARCHITECTURE.md §8.3 |
| [011](011-licence-and-code-reuse-policy.md) | Licence and third-party code reuse policy | Accepted (legal points flagged) |
| [012](012-craftbukkit-facade-and-nms-priority.md) | CraftBukkit facade module and early NMS access | Accepted |
| [013](013-plugin-nms-class-visibility.md) | Plugin class visibility of Minecraft (amends 007) | Proposed (implemented in N1, sign-off pending); decision 4 superseded by ADR-036 |
| [014](014-permission-bridge.md) | Bidirectional permission bridge | Accepted; Amendment D (live plugin registry, defaults against explicit grants, mods on a replaced permissible; D.8 the permission plugin governs over a permission mod) implemented; D.9 implemented; Amendment E (select `eris:bridge` automatically) proposed, awaiting the owner; Amendment F (vanilla commands follow Paper's defaults while plugins are present) implemented |
| [015](015-modded-content-and-world-naming.md) | Modded items/blocks and world naming | Accepted |
| [016](016-fake-player-and-machine-event-policy.md) | Plugin control over fake-player and machine events | Superseded by ADR-040 |
| [017](017-spigot-mapped-plugin-remapper.md) | Spigot-mapped plugin remapper (L1): licences, per-jar stage, cache |  Accepted |
| [019](019-entity-persistent-data.md) | Persistent data of entities: Paper's `BukkitValues` format, kept through save, load, dimension change and respawn; `EntityBridge#persistentData`. Amendment A: block entities (signs, chests, hoppers) under `PublicBukkitValues` | Platform half implemented (also without plugins, confirmed by the owner); binding implemented. Amendment A: contract only |
| [018](018-packet-access-and-netty-pipeline.md) | Packet access and the Netty pipeline (ProtocolLib): real channel for NMS-granted plugins, `MinecraftServer#getServer` accessor Mixin as an exception to the M5 member rule, `CraftChatMessage`, negotiation guard (no payload hiding, decided by owner 2026-12-21), configuration send queue and pong hold for granted plugins (Amendments C to E) | Accepted |
| [020](020-items-and-inventories.md) | Items, inventories and the Material strategy (M3) | Accepted (amended after the architect review) |
| [021](021-bundled-spark.md) | Bundled spark profiler (replaces `/timings`) | Implemented |
| [022](022-blocks-and-player-state.md) | Blocks, block events and player state (M3 block half; Amendment E: chunk capture, biome, pending loot; Amendment G: piston move reaction; Amendment H: opening a book; Amendment I: placements of several blocks; Amendment J: refused placements and items) | Accepted |
| [023](023-same-name-command-policy.md) | Same-name command policy (plugin beats vanilla, mod beats plugin) | Accepted, reviewed |
| [024](024-legacy-api-class-rewrite.md) | Legacy API class rewrite (`InventoryView` and the enum-to-interface types) | Accepted |
| [025](025-entity-owner-tamed-shooter-contract.md) | Entity owner, tamed state and projectile shooter | Accepted (shooterBlock deferred) |
| [026](026-plugin-libraries.md) | Plugin libraries (`libraries:`, paper `loader:`) and JDBC drivers (MySQL, SQLite as on Paper) | Accepted |
| [027](027-mob-target-leash-and-dispenser-source.md) | Mob target, leash and the dispenser block source and `BlockDispenseEvent` (settles ADR-025 decisions 5 and 6) | Accepted |
| [028](028-mod-veto-and-plugin-event-precedence.md) | Mod veto and plugin event precedence: cancelled events reach plugins, sticky mod veto, one LOW bridge listener, re-entrancy guard | Accepted |
| [029](029-material-enum-extension-and-tag-isolation.md) | Material enum extension (stage 2, mandatory) and tag isolation; amends ADR-015 decision 2 and ADR-020 decision 3; Amendment A: classes changed at build time, saved data, WorldEdit, tracks | Accepted; tracks 1 (saved data), 2 (constants) and 5 (states on demand) implemented |
| [030](030-player-movement-events.md) | Player movement events (`PlayerMoveEvent`) and plugin authority over player movement, teleport and dimension change; reverses ADR-028 sections 3-4 for this domain | Accepted |
| [031](031-plugin-cancel-is-final.md) | A plugin cancel is final against mods for every bridged event; per-domain switches in `[plugins.veto]`; amends ADR-028 decision 3 | Accepted |
| [032](032-single-eris-config-file.md) | One commented `eris.toml` in the server root for every Eris setting, a `[bukkit]` table, no `bukkit.yml`; migration of `config/eris/*`; Amendment A: served Bukkit/Spigot/Paper config views, aliases, permission nodes | Accepted |
| [033](033-custom-world-generators-and-bukkit-yml-worlds.md) | Custom world generators; `bukkit.yml` `worlds` section is read-write and authoritative (the one exception to eris.toml) | Proposed |
| [034](034-dispatch-command-and-join-quit-messages.md) | `Server#dispatchCommand` for vanilla and mod commands (owner query, sender mapping) and the join and quit message write-back | Accepted |
| [035](035-live-profile-write-and-paper-identity.md) | `PlayerBridge#setProfileProperties` for `Player#setPlayerProfile` (Paper's refresh sequence, mod-safety) and the Paper identity probe (stay non-Paper; per-plugin list only when needed) | Accepted |
| [036](036-automatic-nms-grant-and-paper-identity.md) | Automatic NMS grant and Paper identity: six `[plugins]` keys, deny and force lists, a curated database (exact jar hash, or a later version of the same plugin), a conservative bytecode scan (grant only), a facade-only tier; supersedes ADR-013 decision 4, amends ADR-017 and ADR-035 item 2 | Accepted |
| [037](037-plugin-messaging-bridge.md) | Plugin messaging bridge (`Player#sendPluginMessage`, `PluginMessageEvent` source, BungeeCord/Velocity channels) over NeoForge payloads, never shadowing a mod channel; `PluginMessagingBridge` in `bridge-api` | Accepted |
| [039](039-world-protection-events.md) | World-protection events for WorldGuard and GriefPrevention: fire, fluids, buckets, hoppers, hangings, object damage, commands; decided at the action site; contracts and tracks | Accepted for the scope; contracts, fire, fluids, buckets, hoppers and commands implemented, the rest pending |
| [040](040-mod-machines-in-protected-land.md) | Mod machines (fake players) in plugin-protected land: owned machines act with their player's rights, shared identities are refused by default, a player's own spell counts as his own action, only protection plugins are asked; an operator's machine keeps his command level and commands of mod blocks are logged; `/eris fakeplayers`; supersedes ADR-016 | Accepted; partly implemented |
| [041](041-plugin-command-argument-completion.md) | Argument completion of plugin commands (`Command#tabComplete`, `TabCompleter`, `TabCompleteEvent`) through the Brigadier `args` node; `CommandHandler#complete` in `bridge-api` | Accepted; implemented, review pending |
| [043](043-player-action-events.md) | Player action events: game mode, food level, health regain, item consume, bed enter and leave, shearing (player and dispenser), fishing; hooked on the result of the NeoForge event or at the action site; contracts and tracks | Proposed; contracts landed, game mode, food and health implemented, the rest pending |
| [044](044-item-entities-and-death-drops.md) | Item entities and death drops: `ItemSpawnEvent`, `ItemMergeEvent`, `ItemDespawnEvent`, and the real drops in `EntityDeathEvent`/`PlayerDeathEvent`, the latter with the full inventory still in place; closes GriefPrevention's unlocked death drops | Implemented, Amendment A included; no-plugin parity and test pack green |
| [045](045-entity-world-change-events.md) | Mobs and other entities changing the world: `EntityChangeBlockEvent`, `EntityBreakDoorEvent`, `EntityInteractEvent`, `EntityBlockFormEvent`; `EntityWorldHooks` in `bridge-api` | Proposed; M1 implemented (mobs, their Bukkit events and the differential), M2 not |
| [048](048-item-meta-subtypes-and-item-pdc.md) | `ItemMeta` subtypes by item key and the item persistent data container in Paper's layout (`custom_data.PublicBukkitValues`) | Accepted |
| [049](049-inventory-stacks-hold-the-stack-object.md) | Inventory stacks hold the game's stack object instead of a slot, as Paper: `LiveStack` in `bridge-api`; ends item loss in plugins that save, clear and restore without cloning; replaces `DeathSlots` | Implemented; gate passed, mod containers checked at bridge level only |
| [050](050-weather-and-entity-state-events.md) | Weather and entity state events: rain, thunder, lightning, combust, tame, transform, zap, creeper power; contracts, tracks and differential rows. Mob targets wait for entity persistent data | Proposed; not implemented |
| [051](051-entity-calls-without-the-facade.md) | Entity calls without the CraftBukkit facade: nearby entities, age, passengers, loot tables, origin, create then add; contracts and tracks | Accepted; P1 and B1 implemented |
| [052](052-mob-target-events.md) | Mob target events (`EntityTargetEvent`, `EntityTargetLivingEntityEvent`): decided on the result of `CommonHooks#onLivingChangeTarget`, reasons by notes, `TEMPT`; supersedes row 20 of ADR-028 and ADR-031 | Implemented; no-plugin parity and test pack pending |
| [053](053-boss-bars.md) | Boss bars: Bukkit, keyed and Adventure bars over the game's own boss events; viewers matched by UUID | Implemented; accepted differences in section 6 |
| [054](054-ban-writes.md) | Bans written by plugins: profile and IP bans in the game's own lists, names resolved without blocking, a ban of an unknown name waits for the lookup; `ServerInfoBridge` and `ProfileBridge` | Accepted; P1 and B1 implemented, no differential |
| [055](055-world-writes-power-and-facade-text.md) | World writes (biome, chunk refresh, game rules), redstone power, `giveExp` with mending, the live world folder, and `CraftPlayer` forwarding every Adventure default the binding implements | Accepted; implemented |
| [056](056-player-audience.md) | Adventure on players: action bar, titles, sounds and the tab list header and footer as components; the server as an audience; the missing Bukkit forms and `World#playSound` | Accepted; implemented |
| [057](057-modded-entity-types-and-biomes.md) | Entity types and biomes of mods as real `EntityType` and `Biome` constants, from Paper API classes changed at build time | Accepted; track 1 implemented |
| [058](058-scoreboards.md) | Scoreboards: the main one shared with mods and commands, private ones per player; what Multiverse-Core needs to load (difficulty, per-dimension PvP, spawn); contracts and tracks | Proposed; track T1 implemented |
| [059](059-worldedit-fast-adapter.md) | WorldEdit 7.3.9 with its v1_21 adapter: call-site shims, `WorldInitEvent`, `Server#getTags`, watchdog class, then the database grant; `//regen` last, on a temporary level of its own; modded blocks through ADR-029 | Proposed; tracks A, B, C and G implemented, database verdict on; track F (`//regen`) implemented |
| [061](061-essentials-createkit-nbt.md) | EssentialsX `/createkit` stores items as NBT by default, through its public item resolver API | Accepted; implemented |
| [062](062-vehicles-and-riding.md) | Vehicle damage, destroy, enter, exit and move events, riding, `Boat` and mod vehicles by class; the lectern and egg events | Accepted; contracts only |
| [064](064-portal-and-growth-events.md) | Portal travel and creation, growing, fading, leaf decay, trees and bone meal | Accepted; platform side implemented, bindings and G3 pending |
| [065](065-projectile-events.md) | Projectile hit, bow, splash and lingering potion events; the area effect cloud | Accepted; implemented on the platform side, bindings pending |
| [066](066-entity-and-world-method-batch.md) | Next batch of Paper API methods: entity state, attributes, combat and line of sight (track E); ray traces, particles, forced chunks, dimension facts, spawn settings and trees (track W); contracts and tracks; plugin chunk tickets (Amendment A, implemented) | Proposed; contracts only except Amendment A |
| [067](067-pickup-mining-command-and-login-hooks.md) | Block destroy and damage, item and arrow pickup, console, RCON and command block commands, spawn location at login; player latency and respawn; contracts and tracks | Accepted; blocks and pickups implemented |
| [068](068-worlds-created-by-plugins.md) | Worlds created, loaded and unloaded by plugins (`createWorld`, `unloadWorld`, Multiverse): an unregistered level in Paper's folder layout with the server's own generator; unload, contracts and tracks | Accepted; T1 implemented (storage and level data), nothing creates a world yet |
| [069](069-statistics-recipes-command-list-and-ping.md) | Offline statistics, recipe listing, command list, server ping and game event for plugins | Accepted; the command list and the server ping are implemented, contracts for recipes and game events landed |
| [070](070-event-families.md) | Events by family: inventory, enchantment, world, border, server, command, packet, raid, profile, vehicle; contracts, deferred events and tracks; the members of `Raider` (Amendment A, implemented) | Accepted |
| [071](071-entity-player-block-events.md) | Entity, player and block events: the remaining 211, grouped by hook site, with contracts and tracks |
| [072](072-entity-player-world-method-batch.md) | Second batch of Paper API methods, ranked by use: entity marks, item use, player state, client-only packets, blocks, server, worlds, stored data and spawn rules; contracts, hooks, refusals, pieces; the rule for a spawn by class |

## Template

```markdown
# ADR-NNN: Title

- Status: proposed | accepted | superseded by ADR-NNN
- Date: YYYY-MM-DD

## Context
What forces the decision, with sources.

## Options
1. ...
2. ...

## Decision
What was chosen and why.

## Consequences
What changes, what it costs, what must be verified.
```
