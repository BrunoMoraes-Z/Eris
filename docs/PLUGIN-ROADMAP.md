# Eris plugin-compatibility roadmap (Paper API, CraftBukkit, NMS)

> Status: revised 2026-12-19 after the user's answers (section 7, "Decisions taken"). Owner: `eris-architect`. Nothing here changes `docs/ARCHITECTURE.md`; the architect folds the decisions into ARCHITECTURE section 9/16/17 later. ADRs 011-016 are written (docs/adr/); 017-019 are reserved.
> **Milestone order changed**: the CraftBukkit facade and Mojang-mapped NMS access (tracks N1, N2) now start right after M1 and run in parallel with M2-M4; the Spigot-mapped remapper moved to an optional late stage (L1). Old labels M7 and M8 no longer exist; read them as N1/N2/N3/L1 below.
> Priority stays: mod stability > performance > plugin compatibility. Eris without plugins must equal official NeoForge (ARCHITECTURE sections 4, 10).
> Evidence tags: **[repo]** read in this repository today; **[verified]** read at the cited public source; **[inferred]** from knowledge of the project, not re-read now (verify before relying on it, ARCHITECTURE section 15 rule).

---

## 1. Current state

### 1.1 Measured numbers

`versions/mc-1.21.1/paper/build/reports/paper-binding/unsupported.txt` **[repo]**: 91 of 1008 stub methods implemented (9.0%).

| Generated base | Implemented | Note |
|---|---|---|
| `UnsupportedServer` | 19 / 211 | |
| `UnsupportedPlayer` | 12 / 645 | identity, name, messaging, permissions only |
| `UnsupportedConsoleSender` | 11 / 28 | |
| `UnsupportedUnsafeValues` | 1 / 54 | |
| `UnsupportedPluginManager` | 17 / 34 | events, permissions registry |
| `UnsupportedScheduler` | 31 / 35 | |
| `UnsupportedLifecycleEventManager` | 0 / 1 | |

**The 9% is misleading as a progress measure.** The metric only counts methods of the seven interfaces that have a generated stub. World, Block, BlockState, Chunk, Entity and every subtype, Inventory, ItemMeta, Scoreboard, BossBar, Team, PersistentDataContainer, Registry/RegistryAccess, Material-related factories and the roughly 400 event classes are not in the denominator at all. Real surface is several times larger. Milestone M0 below fixes the metric before any more code is written.

### 1.2 What works today, by area

| Area | State | Evidence |
|---|---|---|
| Plugin lifecycle (`plugin.yml`, `paper-plugin.yml`, bootstrap/loader, load/enable/disable, depend/softdepend/loadbefore graph, failure boundary) | Works | ARCHITECTURE 9.3, F4a-c; ATM10 soak with hello plugin |
| Class loading, isolation, `ConfiguredPluginClassLoader` check | Works | ADR-007; `PaperPluginClassLoader` |
| Commands (`getCommand`, `PluginCommand`, `CommandMap`, `dispatchCommand`, tab-complete wiring) | Registration and dispatch work; Brigadier-native; collision rule (`plugin:label`) | ARCHITECTURE 8.1, 9.4 |
| Scheduler (sync, async, delayed, repeating, `BukkitTask`) | 31/35; ticks on `ServerTickEvent.Pre` | `ErisScheduler` |
| Events: bus, priorities, `ignoreCancelled`, registration class lookup | Works for the 3 fired events | `ErisPluginManager`, `PaperBinding` |
| Events actually fired | `PlayerJoinEvent`, `PlayerQuitEvent`, `AsyncPlayerChatEvent` only | `PaperBinding` |
| Players | name, UUID, online, `sendMessage` (String, Component), `hasPermission`; everything else throws `UnsupportedOperationException` | `ErisPlayer` |
| Permissions | `PluginManager` permission registry (flat map); `hasPermission` goes through the bridge; no `PermissibleBase`, no attachments, no op/default handling beyond the bridge | `ErisPluginManager`, `SenderSupport` |
| `ServicesManager` | `SimpleServicesManager` from the API jar, so `Bukkit.getServicesManager()` works (needed by Vault) | `ErisServer` |
| Chat / Adventure | `Component` messages to a player and the console; `AsyncPlayerChatEvent` | `SenderSupport`; no `AsyncChatEvent` (Paper's) yet |
| Server info | name, version, Bukkit version, MC version, tick, logger, `isPrimaryThread`, build info | `ErisServer`, `ErisServerBuildInfo` |
| Worlds, blocks, chunks, entities, items, inventories | Nothing (no bridge interface, no stub base) | `bridge-api` has 15 types: Game, Player, Command, Tick, 3 hooks |
| PDC, scoreboards, boss bars, teams, advancements, recipes, loot, tags, registries | Nothing | |
| Configuration (`getConfig`, `saveDefaultConfig`, `YamlConfiguration`) | Works because it lives in the API jar, no server dependency | **[inferred]** (snakeyaml in layer, `JavaPlugin` code is API-side) |
| Plugin messaging (`Messenger`) | Nothing | |
| `UnsafeValues` | 1/54; `ItemFactory` (`Bukkit.getItemFactory()`) absent | `ErisUnsafeValues` |

---

## 2. Target plugins

Order set by the user: Vault, PlaceholderAPI, EssentialsX + EssentialsX Spawn, GriefPrevention, ChestShop, WorldEdit, WorldGuard, SkinsRestorer, ProtocolLib. Needs below are **[inferred]** from knowledge of these plugins unless a source is cited; the first task of each milestone's owner is to read the plugin's public source and replace the tag (`mc-internals-investigator`, read-only). "Differential" = same plugin jar, same script on Paper 1.21.1 and on Eris, normalised outputs compared with `testkit` (as in ParityTest/Atm10Test).

| Plugin | API areas needed | Milestone | Acceptance (differential Paper vs Eris) |
|---|---|---|---|
| **Vault** | `ServicesManager` (done), `PluginManager`, `Server.getOfflinePlayer`, permissions/economy provider registration, `Bukkit.getPluginManager().registerEvents`, listeners for `ServiceRegisterEvent`/`PluginEnableEvent`; no world access | M1 | Load; `/vault-info` output equal; a fixture provider plugin registers Economy/Permission/Chat, Vault resolves it |
| **PlaceholderAPI** | `PluginManager`, `OfflinePlayer`/`Player` identity, `Bukkit.getOnlinePlayers`, scheduler, config, `ServerLoadEvent`, expansion jar loading (own `URLClassLoader`, so `ClassLoader` parent behaviour matters), commands, `JavaPlugin#getDataFolder` | M1 | `/papi parse me %player_name%`, `%server_online%`, `%server_name%`, `%server_tps%` equal; ecloud-less expansions load from `expansions/` |
| **EssentialsX (+ Spawn)** | Large: `Player` (teleport, health/food, gamemode, flight, inventory, display name, ping, location, effects), `World`/`Location`, `OfflinePlayer` + `PlayerProfile`, `ItemStack`/`ItemMeta`/`Material` (kits, `/give`, `/item`), `Inventory` (`/invsee`), Vault hooks, scoreboards (nick/teams), `PlayerTeleportEvent`, `PlayerMoveEvent`, `PlayerRespawnEvent`, `PlayerCommandPreprocessEvent`, `AsyncPlayerPreLoginEvent`, `PlayerDeathEvent`, `EntityDamageEvent`, sign events, `Bukkit.getServer().getWorlds`, `getWorldContainer`. Has an internal compatibility layer that probes NMS and Paper classes by reflection, falling back when absent | M2 core, M3 for the rest | Script: join, `/sethome`, `/home`, `/tpa`, `/kit`, `/spawn`, `/setspawn`, `/nick`, `/msg`, `/balance`, `/pay` with a stub economy; compare responses and persisted `userdata/*.yml` |
| **GriefPrevention** | `Block`/`BlockState`/`Chunk`/`World`/`Location`, `ItemStack`/`Material` (tools, claim shovel), `Inventory` events, block/entity/explosion/piston/fluid/fire events (cancellable) with accurate cancellation propagation, `PlayerInteractEvent`, `Entity` subtypes (`Villager`, animals, `Projectile`), `Scheduler`, `Server#getOfflinePlayers`, optional WorldGuard/Vault hooks; stores data in files | M3 (blocks/items/entities) + M4 (events) | Fixture world: claim, trust, deny a break/place/container-open by an untrusted player; ledgers equal |
| **ChestShop** | `Block`/`BlockState` (signs, `Sign` sides in 1.20+), `Chest`/`Container` inventories, `InventoryHolder`, `ItemStack` serialisation (`ConfigurationSerializable`, `ItemMeta`), Vault economy (required), `SignChangeEvent`, `PlayerInteractEvent`, `InventoryMoveItemEvent`, async/sync scheduler, optional H2/SQLite via bundled drivers, bStats | M3 + M4 | Create a shop sign, buy and sell against the stub economy; item counts and balances equal |
| **WorldEdit** | Own Bukkit adapter (`worldedit-bukkit`) with version-specific adapters for 1.21.1: **uses NMS/CraftBukkit through its `bukkit-adapter` module** (`CraftBukkit` classes, `net.minecraft` world access); falls back to a slow generic Bukkit-API adapter when the adapter fails to load **[inferred; verify in `EngineHub/WorldEdit` `worldedit-bukkit/adapters`]**. Needs `World#getBlockAt`/`setBlockData`/`BlockData`, `Chunk`, `BlockState` NBT, `Player#getSelection` items, commands, a `SessionManager`, `ClipboardFormats` | M3 generic path; N2 for the fast NMS adapter | Generic fallback: `//pos1 //pos2 //set stone //undo //copy //paste` produce identical block counts and schematic bytes. NMS adapter arrives with N2 |
| **WorldGuard** | Requires WorldEdit; `RegionContainer`, a very large event surface (block, entity, player, inventory, vehicle, hanging, explosion, fluid, piston, potion), `Flag` handlers with exact cancellation semantics, `Player#getLocation`, `World#getName`, `Entity` subtypes, `Location`, `ProtectedRegion` YAML/SQL storage, `PlayerMoveEvent` (greeting/farewell flags), Paper events if present (`io.papermc.paper.event.*`) | M4 (+ M3) | Fixture world with regions and flags: build/use/pvp/entry/exit/mob-spawning decisions equal over a scripted run |
| **SkinsRestorer** | Bukkit module applies skins by editing the `GameProfile` properties and resending player info/respawn packets. On Paper it can use Paper API (`PlayerProfile#setProperty`, `Player#setPlayerProfile`) **[inferred]**; on others it uses NMS/CraftBukkit through its `multiver` modules and ProtocolLib-free NMS reflection **[inferred; repo directory listing shows `bukkit`, `shared`, `multiver`, `mappings` modules, [verified](https://github.com/SkinsRestorer/SkinsRestorer)]**. Needs `AsyncPlayerPreLoginEvent`/`PlayerJoinEvent`, `PlayerProfile`, Mojang HTTP API calls, commands, plugin messaging if proxy mode | M5 (Paper-API path) / N2 (NMS path) | Join with a pre-set skin: textures property on the `GameProfile` seen by a second protocol client equals Paper's (packet trace diff) |
| **ProtocolLib** | Heavy: reflection over `net.minecraft` (**[verified]** README: "every field, method and class is deduced by looking at field types"), Netty channel injection into each connection, `CraftPlayer`/`CraftServer` access, own packet-class tables; ships a Paper jar and a separate `ProtocolLib-Spigot.jar` compat artifact **[verified]** [README](https://github.com/dmulloy2/ProtocolLib) | N3 (after N1/N2), stretch | `ProtocolManager.addPacketListener` on `Server.CHAT`/`PlayerInfo`: packets observed equal; modifying a packet reaches the client |

Feasibility summary: Vault and PlaceholderAPI become feasible at M1; EssentialsX at M3; GriefPrevention, ChestShop, the generic WorldEdit path and WorldGuard at M4; SkinsRestorer (Paper API path) at M5; the NMS adapters from N2 and ProtocolLib at N3.

---

## 3. Paper API milestones

Principle for all milestones (ARCHITECTURE 6.2, 9.2, section 4 principle 6): the Paper binding stays free of Minecraft; every Minecraft fact enters through `bridge-api` and is implemented in `versions/mc-1.21.1/platform`. `bridge-api` identity is UUID or stable key (namespaced key string, block position triple), never a game object (9.2). Each new bridge interface goes through `eris-architect` first (CLAUDE.md). Every hook obeys ADR-008: NeoForge event first, then MixinExtras, never `@Overwrite`/`@Redirect`, `hasSubscribers()` early exit.

Exposure rule for performance: a Paper event that nobody listens to must cost one volatile read, and no Paper object must be created, so each hook is `if (hook.hasSubscribers())`. Wrapper objects (`ErisWorld`, `ErisBlock`, `ErisEntity`) are created lazily and cached per live game object through a `@Unique` duck field (ARCHITECTURE 8.3) rather than a global weak map, or kept as UUID-keyed lookups when the game object is not stable.

| M | Scope | Bridge contracts (new, in `bridge-api`) | NeoForge events / Mixin hooks | Risk (stability / perf) |
|---|---|---|---|---|
| **M0** Measure and scaffold | Replace the coverage metric with a full-API one (all `org.bukkit` interfaces and the `Server`-reachable factories, plus event classes with "fired / not fired"). Extend `StubGenerator` to World, Block, BlockState, Entity family, Inventory, ItemFactory, Scoreboard family, BossBar, Registry. `OverrideAuditTest` already exists; add a "stub reachable from a plugin call" table to the report | none | none | Low. Without it the 9% figure hides the real scope |
| **M1** Service plugins | Real `OfflinePlayer` and `getOfflinePlayer(UUID/String)`, `getOnlinePlayers`, PlayerProfile (name, uuid, properties), `Server` misc (`getMaxPlayers`, `getMotd`, `getIp/Port`, `getWorldContainer`, `getPluginsFolder`, `getTPS` (Paper), `broadcast`, `getBannedPlayers`, `isWhitelisted`), `PluginManager` remaining 17, `Messenger` (plugin messaging, channel registration only; `ClientboundCustomPayload` out stays `optional()` per 8.4), `Metadata` (`MetadataStore` in memory), `Permissible` (`PermissibleBase`, attachments, effective permissions, op, default values, `PermissionAttachment`) with `Permissible` calls routed through the bidirectional **permission bridge** (ADR-014; plugins manage plugin and mod nodes, mod handlers such as FTB Ranks manage plugin and mod nodes) | `OfflinePlayerBridge` (uuid, name, first/last played, op, banned, whitelisted), `ProfileBridge`, `PermissionsBridge` (check, op), `ServerInfoBridge` | NeoForge `PermissionAPI` (public, exists in 21.1; verify keys) for mod-side permission nodes; `ServerOpListEntry` read through `PlayerList` (no Mixin). Events: `PlayerLoginEvent`, `AsyncPlayerPreLoginEvent`, `PlayerKickEvent`, `ServerLoadEvent`, `PluginEnable/Disable` | Low. Permission semantics must not make mod commands reject ops; FTB Ranks in ATM10 already counts nodes (ARCHITECTURE 10) so reuse its precedent |
| **M2** Player and world read model | `World` (name, UUID, environment, spawn, time, weather, seed, `getWorlds`, height limits, game rules read), `Location`/`Vector` conversions, `Player` read/write basics (location, teleport on the main thread, health, food, gamemode, flying, display name, tab-list name, inventory access via M3, sounds, titles, action bar, `kick`, `sendPluginMessage`), `Server#getWorld`, `Bukkit.getWorlds`. EssentialsX core commands and Spawn start working | `WorldBridge` (by dimension key and UUID), `PlayerStateBridge`, `LocationRef` record (world key, xyz, yaw, pitch) | NeoForge: `PlayerEvent.PlayerRespawnEvent`, `PlayerChangedDimensionEvent`, `EntityTeleportEvent`, `LevelEvent.Load/Unload`, `LivingDeathEvent`. Hooks for `PlayerMoveEvent` have no NeoForge event: needs a Mixin on `ServerGamePacketListenerImpl#handleMovePlayer` (MixinExtras `@WrapOperation`/`@Inject`, `hasSubscribers()` early exit, **hot path**: one volatile read) | **Medium.** Teleport and world access across the Bukkit-main-thread contract (ADR-009 threading model open); dimension mods (ATM10) add worlds: `World` name must be the dimension key (decision in section 7). `PlayerMoveEvent` is the highest per-tick risk, gate it behind `hasSubscribers()` of its own hook, not of the player hooks |
| **M3** Blocks, items, inventories | `Material` mapping (vanilla enum plus a policy for modded items, see section 7), `ItemStack`, `ItemMeta` (display name, lore, enchants, custom model data, `PersistentDataContainer`, attribute modifiers, damage), `ItemFactory`, `Inventory`/`PlayerInventory`/`InventoryView`/`InventoryHolder`, `Block`, `BlockState`, `BlockData` (parse/serialise vanilla string form), `Chunk` (loaded, load/unload, force-load), `getBlockAt`/`setBlockData` with and without physics, `World#dropItem`, sign text, container blocks, `NamespacedKey` registries (`Registry.MATERIAL`, ENCHANTMENT, SOUND, BIOME, via `RegistryAccess`) | `BlockBridge` (by `WorldKey`+pos; get/set state as string; physics flag), `ItemBridge` (opaque `ItemSnapshot` = key + count + serialised data components as `Map`/`byte[]`; round trips through `ItemStack#serialize`), `InventoryBridge` (view of a container by handle id), `RegistryBridge` (key list per registry) | No events needed for reads. Writes use public `Level#setBlock`. Data-component conversion uses `DataComponentPatch` codecs (public, mod-aware) rather than hand-maintained meta fields so modded stacks round-trip losslessly | **High (correctness).** ItemStack data model (1.20.5+ data components) differs from the legacy `ItemMeta` view; losing a mod's component on an `ItemStack` round trip is a mod-stability bug (item dupe/loss). Rule: Eris never rewrites a stack unless a plugin called a setter; keep the native handle alongside the snapshot and write back only the patched components |
| **M4** Gameplay events | Cancellable events with exact semantics and ADR-008 ordering: `BlockBreak/Place/Burn/Ignite/Explode/Fade/Form/Spread/Piston*/Fluid`, `PlayerInteract(Entity)`, `PlayerBucket*`, `PlayerDropItem`, `PlayerPickupItem`/`EntityPickupItem`, `InventoryClick/Drag/Open/Close/MoveItem`, `EntityDamage(ByEntity)`, `EntityExplode`, `EntitySpawn/CreatureSpawn`, `EntityTarget`, `PlayerDeath`, `SignChange`, `PlayerCommandPreprocess`, `ServerCommand` | `HookPoint<...>` records per event family in `bridge-api`, each carrying UUID/key/position and a mutable outcome (cancel, new value) applied by the platform after the hook | NeoForge: `BlockEvent.BreakEvent`, `BlockEvent.EntityPlaceEvent`, `PlayerInteractEvent.*`, `LivingIncomingDamageEvent`/`LivingDamageEvent.*`, `ExplosionEvent.Detonate/Start`, `EntityJoinLevelEvent`, `FinalizeSpawn`, `ItemTossEvent`, `ItemEntityPickupEvent`, `PlayerContainerEvent`, `CommandEvent`, `ServerChatEvent`. Mixin only where missing: piston, fluid flow, block burn/fade/form, hopper transfer, inventory click detail | **High.** Each event adds a handler to a mod-visible bus (priority: documented once per ADR-008). Hopper, piston and fluid hooks are per-block-tick hot paths: must use `hasSubscribers()` first and allocate nothing otherwise. Compat risk: mods that call the same vanilla methods (machines placing blocks, fake players) fire these events with fake players; resolved by ADR-016: actor info on every hook, a plugin-registered `ActorPolicy` decides `SKIP`/`FIRE`/`ALLOW`/`DENY`, safe default `SKIP` (official NeoForge behaviour), per-mod override in `eris.toml` |
| **M5** Entities and presentation | Entity family (`Entity`, `LivingEntity`, `Player`, `Item`, `Projectile`, `Villager`, animals, `Mob` pathfinding minimal), spawn/remove, `getNearbyEntities`, attributes, potion effects, `Scoreboard`/`Team`/`Objective`, `BossBar` (`KeyedBossBar`), `PersistentDataContainer` for entities/players/chunks/items, `Advancement` read, `Player#sendBlockChange`, particles, `PlayerProfile#setProperty`, `setPlayerProfile` (SkinsRestorer Paper path), Adventure: `AsyncChatEvent`, `Audience`, titles, `BossBar`, `Component` serialisation | `EntityBridge` (UUID + type key; snapshot accessors), `ScoreboardBridge`, `BossBarBridge`, `PdcBridge` (bytes keyed by `NamespacedKey`, stored in the entity's persistent data tag) | PDC storage uses vanilla/NeoForge persistent data compounds (public), `EntityJoinLevelEvent`, `EntityLeaveLevelEvent`, scoreboard through `ServerScoreboard` (public) | **Medium-high.** PDC must be stored in a tag key that mods ignore and that survives an Eris-less boot: reuse `BukkitValues`-style compound **[inferred; Paper uses `PublicBukkitValues`]**, decide the key in the ADR so worlds stay portable |
| **M6** Compatibility depth | Remaining event families (vehicle, hanging, weather, world, raid, enchant, brew, furnace, villager trade), recipe API (`addRecipe`, `Bukkit.getRecipe`), loot tables read, structure/biome API, `Chunk` generation hooks (`ChunkGenerator`, `BiomeProvider`: lowest priority, interacts with worldgen mods), commands: `Commodore`-style legacy command parsing, `Bukkit#dispatchCommand` for mod commands, Paper-only API in `io.papermc.paper.*` that targets rely on. Coverage rises from the real plugin list, not from the interface list | per family | per family | Medium. Worldgen hooks are a mod-stability hazard (ATM10 worldgen mods); default off |

### 3.1 Parallel NMS/CraftBukkit tracks (user decision 6, ADR-012/013)

These run beside the Paper milestones; they are separate tracks with their own owner (`neoforge-platform-engineer` for handles and Mixins, `paper-plugin-engineer` for the facade module, `server-loader-engineer` not involved). Stability rule: the facade and the NMS grant are off unless a plugin is granted, so Eris without plugins still equals official NeoForge.

| Track | Starts | Scope | Acceptance |
|---|---|---|---|
| **N0** guard-rails | now, with M0 | G1-G5 and G8 (factory, `nativeHandle()`, `ParentPolicy`, transformer seam, version strings) | ArchUnit green; no behaviour change |
| **N1** facade core and NMS visibility | when M1 ends, parallel with M2 | Module `versions/mc-1.21.1/craftbukkit` (`CB_BINDING` profile); `CraftServer`, `CraftPlayer`, `CraftWorld` with `getHandle()`; per-plugin NMS grant overlay (ADR-013); Guava/Gson spike; `Bukkit.getServer().getClass()` and `getMinecraftVersion` sniffing; one fixture plugin that calls `((CraftPlayer) p).getHandle()` and reads `ServerPlayer` fields under a Mojang-mapped build | Fixture plugin passes with and without grant (without: clear error, no crash); `MixinAuditTest` on ATM10 green; zero-cost check with no plugin |
| **N2** items, blocks, data | alongside M3 and M4 | `CraftItemStack` (`asNMSCopy`/`asBukkitCopy`/`asCraftMirror`), `CraftMagicNumbers`, `CraftBlockData`/`CraftBlockState`, `CraftChunk`; members driven by a call-site report from WorldEdit, SkinsRestorer, EssentialsX bytecode | WorldEdit loads its fast adapter on 1.21.1 or falls back cleanly; `//set`/`//undo` parity |
| **N3** packets | after M5 | Netty channel access for NMS-granted plugins, optional `PacketBridge` (ADR-018, to write); NeoForge handler names verified first | ProtocolLib listener on `Server.CHAT`/`PlayerInfo`; custom mod payload negotiation unaffected on ATM10 |
| **L1** Spigot-mapped plugin remapper (optional, late) | only if a real plugin list needs it | ADR-017; mapping licences checked first (ADR-011 tier D); sunset when targets reach 26.1 | Not scheduled |

Cross-cutting prerequisite tracked with M2: **ADR-009 threading model** (Open). Bukkit plugins assume the main thread owns the world; NeoForge mods tick on the server thread too, but async mod threads exist. Every bridge method already carries `@MainThread`/`@AnyThread`; M2 needs a documented "call from async thread" policy (throw as Paper does for blocks, vs. queue as ADR-008 does for commands).

---

## 4. CraftBukkit layer stage (tracks N1/N2, early; ADR-012)

### 4.1 What plugins actually touch **[inferred, verify per plugin]**

| Touch | Typical user | Needed when |
|---|---|---|
| `((CraftPlayer) p).getHandle()` returning a `ServerPlayer` (field `connection`, `getGameProfile`, `ping`) | SkinsRestorer NMS path, ProtocolLib, EssentialsX (ping fallback), antiCheats | N1 |
| `Bukkit.getServer().getClass()` / package-name version detection (`org.bukkit.craftbukkit.v1_21_R1`). Paper 1.20.5+ no longer relocates the CraftBukkit package with a version suffix **[inferred, confirm from the 1.20.5 Paper changelog]**, so modern plugins use `Bukkit.getMinecraftVersion()` / `getBukkitVersion()` | Legacy and some modern plugins | M1/N0 (cheap: make `getBukkitVersion`/`getMinecraftVersion` right) |
| `CraftWorld#getHandle()` (`ServerLevel`), `CraftServer#getServer()` (`MinecraftServer`) , `CraftChunk#getHandle()` | WorldEdit adapter, WorldGuard, plugins with custom generators | N1/N2 |
| `CraftItemStack.asNMSCopy/asBukkitCopy/asCraftMirror` | Item plugins, ChestShop forks, custom-item libs | N1/N2 |
| `CraftMagicNumbers.getBlock/getItem/getMaterial` | WorldEdit adapter, mapping libs | N1/N2 |
| `CraftBlockData`, `CraftBlockState`, `CraftEntity` casts | WorldEdit, WorldGuard (a few), anti-cheat | N1/N2 |
| `CraftPersistentDataContainer`, `CraftNamespacedKey`, `CraftChatMessage` | Rare | N1/N2 |

### 4.2 Options

| Option | Description | Pros | Cons |
|---|---|---|---|
| **A. CraftBukkit-named classes backed by Eris** | In the plugin layer ship `org.bukkit.craftbukkit.CraftServer`, `CraftPlayer`, `CraftWorld`, `CraftItemStack`, `CraftMagicNumbers`, ... as the actual implementations of the Paper binding (renaming `ErisPlayer` to `CraftPlayer` etc.) with `getHandle()` returning `net.minecraft` objects | Plugins that cast keep working with no bytecode rewrite; the class names match what Paper prints | Binds the Paper binding to Minecraft classes, which the dependency rules forbid today (ARCHITECTURE 6.2); `getHandle()` return types force `net.minecraft.*` visibility in the plugin layer |
| **B. Thin CB facade over the existing binding** | Keep `Eris*` classes. Add a separate generated/hand-written layer of `org.bukkit.craftbukkit.*` classes that **extend/wrap** the `Eris*` ones, hold an opaque handle obtained from `bridge-api`, and expose `getHandle()` only | Binding stays Minecraft-free; the CB layer is optional, loaded only for plugins that need it; zero cost when absent | Two class hierarchies must stay in sync; `instanceof CraftPlayer` requires the real objects to be CB instances, so the factory must create `CraftPlayer` (subclass of `ErisPlayer`) when the layer is on |
| **C. Remapping/relocation of plugin bytecode** | Rewrite plugin references `org.bukkit.craftbukkit.vX_Y.*` to the Eris classes at load time (Arclight does this **[verified]** below) | Handles legacy version-suffixed packages (`v1_20_R3`) and Spigot-mapped NMS names | Needs a plugin transformer in the class loader; only needed for legacy plugins |

**Decided (ADR-012): B for the class model; C only for the version-suffix and obfuscated-name cases in the optional L1 stage.** Rationale: B keeps `versions/*/paper` Minecraft-free (rule 6.2), lets the CB layer be absent by default (priority 2: zero cost), and gives a place to put every Minecraft-typed signature. The CB layer is a new module `versions/mc-1.21.1/craftbukkit` that may import the Paper API **and** Minecraft (new ArchUnit profile `CB_BINDING`), which is a rules change recorded in ADR-012.

### 4.3 How the reference projects do it

| Project | CraftBukkit | Plugin remapping | Source |
|---|---|---|---|
| **Arclight** | Repository modules `arclight-common`, `arclight-fabric`, `arclight-forge`, `arclight-neoforge`, `arclight-paper-api`, plus `patches` and `upstream` (CraftBukkit and Spigot come from upstream with patches, Mixins on top) | `arclight-common/.../mod/util/remapper/` has `ArclightRemapper`, `ClassLoaderRemapper`, `PluginTransformer`, `ArclightRedirectAdapter`, `ArclightEnumExtender`, `PluginInheritanceProvider`, `RemappingClassLoader` | **[verified]** [repo tree](https://github.com/IzzelAliz/Arclight/tree/CelestialSpring/arclight-common/src/main/java/io/izzel/arclight/common/mod/util/remapper), [root](https://github.com/IzzelAliz/Arclight); what each class does is **[inferred from names]** (including that it extends enums such as `Material` at runtime for modded items) |
| **Youer** | `patches`, `coremods`, `projects` directories; README: "NeoForge Hybrid server implementing the Paper/Purpur API", lists CraftBukkit/Bukkit/Spigot each tied to an upstream commit; technical-stack table credits Arclight for "Plugin Remapping and Message" | Delegated to Arclight's approach | **[verified]** [repo](https://github.com/MohistMC/Youer). How CraftBukkit is applied (patch set vs bundled): **[inferred]**, source patches |
| **Mohist** (Forge 52 on 1.21.1, per ARCHITECTURE 2) | Source patches over CraftBukkit | Plugin remap | **[inferred]**; not re-read |

Takeaway: all three ship CraftBukkit code (GPL/LGPL-licensed upstream) either as patches or as a bundled fork. Eris cannot do that without leaving its "no Mojang code, implemented from scratch" model (ARCHITECTURE 1, CLAUDE.md). The CB layer therefore re-implements the *signatures plugins call* (not CraftBukkit's bodies): a documented, clean-room subset. The licence/origin policy is ADR-011 (tiered: GPL-3.0 API-side code may be reused with provenance; anything touching Minecraft is clean room; the 2014 DMCA history and the HTTP 451 on the original CraftBukkit repository are the reason).

### 4.4 Compatibility with the isolation rules

- **ADR-007** (plugin layer sees only `bridge`, `plugin` and JDK): the CB layer's `getHandle()` returns `net.minecraft.*` types, so the layer loader must be able to resolve them. Proposal: a **third, opt-in gate** in `PluginLayerLoader` for a curated allow-list (`net.minecraft.*`, `com.mojang.authlib/brigadier/datafixers`, `io.netty.*`, `it.unimi.dsi.fastutil.*`, `com.google.common.*` only if the plugin was granted `nms`), delegating to the class loader that loaded the platform (obtained via `Object.getClass().getClassLoader()`, public API; no reflection on ModLauncher). Per-plugin grant (`eris.toml` `[nms] plugins = [...]` or a manifest key) so that a plugin without the grant still cannot see Minecraft: the isolation guarantee of ADR-007 remains the default.
- **Guava/Gson clash**: once Minecraft classes are visible, their signatures mention FML's Guava/Gson/Log4j. The layer would then contain two copies. Mitigation: grant `com.google.*` from the game layer only to NMS-granted plugins' class loader and never to the layer's own jars; Paper-API classes that need layer Guava (e.g. `Multimap`) are already loaded in the layer, so the two worlds can talk only through `Object`, JDK types and `net.minecraft`/Mojang types. This is the hard part of the stage and is a spike (M6.5).
- **No-reflection rule** (CLAUDE.md): the CB layer is compiled against Minecraft and calls it directly, not by reflection. The handle comes from a bridge interface (`HandleProvider.handleOf(UUID) -> Object`) implemented in `platform`. No reflection on ModLauncher/FML/Mixin/Brigadier. Plugins themselves use reflection; that is the plugin's business and works as long as the names exist (sections 5.1, 5.2).
- **Mixin and mod stability**: `getHandle()` hands plugin code a live `ServerPlayer`; plugin code can corrupt it. Failure boundary (9.3) covers exceptions, not corruption. Mitigation: NMS grant is explicit, off by default, and logs one line per granted plugin at enable.

---

## 5. NMS stage (tracks N1-N3 early; L1 remapper optional and late)

### 5.1 What "Mojang-mapped access" means on NeoForge 1.21.1

- **Class names at runtime are Mojang names.** **[repo]**: `MinecraftServerMixin -> net.minecraft.server.MinecraftServer` is applied at runtime (ARCHITECTURE F3 result, `/eris status`), and the platform calls `server.getPlayerList()`, `server.getCommands().getDispatcher()` and `ServerPlayer` unrelocated in production (`versions/mc-1.21.1/platform/.../BrigadierCommands.java`). So class names and method names a plugin sees through the allow-listed gate are already Mojang-mapped, which is what Paper 1.20.5+ also exposes at runtime **[verified]**: "As of 1.20.5, Paper ships with a Mojang-mapped runtime instead of re-obfuscating the server to Spigot mappings"; Mojang-mapped plugins are not remapped, Spigot-mapped plugins are remapped on first load, and a plugin that does not declare a namespace is assumed Mojang-mapped ([Paper userdev docs](https://docs.papermc.io/paper/dev/userdev/)).
- Consequence: **a Mojang-mapped Paper plugin that touches `net.minecraft.*` needs no bytecode remapping on Eris, as long as the visible NMS code has the same member names and shapes as Paper's**. Paper patches vanilla (methods added/removed, fields renamed by Paper patches, e.g. `ServerPlayer#getBukkitEntity` is a CraftBukkit addition). Every Paper-only member (`getBukkitEntity`, `craftServer`, `level().getWorld()`, `getBukkitSender`) is missing in NeoForge's `net.minecraft`. The CB layer can only supply those through Mixin duck interfaces (`@Unique`), which plugins compile against as the original Paper-patched class, so they need bytecode redirects (option C) or Mixin-added methods on the vanilla classes (`implements CraftHandleAccess`). This is the real work of the stage and the reason to keep scope small: *support the Paper-patched members that plugins actually call*, derived from the target list.
- NeoForge also differs from Paper in vanilla internals (NeoForge patches, e.g. extra events and `IEntityExtension`); Mojang member names are shared, NeoForge additions only extend them.

### 5.2 Legacy Spigot-mapped / obfuscated plugins (deprioritised, stage L1)

User decision 7: follow Paper's direction (Mojang-mapped runtime, reobfuscated plugins unsupported from 26.1 **[verified]** [Paper userdev docs](https://docs.papermc.io/paper/dev/userdev/)). The remapper is optional and late; build it only if a concrete target plugin cannot be obtained Mojang-mapped. Mapping-file licences must be checked first (ADR-011 tier D).

| Need | Approach | Cost |
|---|---|---|
| Plugin built against `org.bukkit.craftbukkit.v1_20_R3.*` or Spigot-mapped `net.minecraft.server.*` / `net.minecraft.world.entity.player.EntityHuman` | Plugin bytecode remapper in `PaperPluginClassLoader`/`PluginClassLoader`: Spigot-mapped NMS names → Mojang names (mapping files from the public Mojang + Spigot (`BuildData`) mapping datasets; licence per ADR), CB package version suffix stripped, only for plugins that declare or are detected to need it. This is Arclight's `ClassLoaderRemapper`/`PluginTransformer` design **[verified names; mechanism inferred]** | High (mapping data, ASM-based `Remapper`, inheritance for mixed hierarchies, caches on disk keyed by plugin hash) |
| Plugins declaring `paperweight-mappings-namespace` (the manifest key is from Paper's Jar manifest convention, name **not confirmed** in the docs page read: **[inferred]**) | Read and select pipeline: `mojang` = pass-through (default, per the Paper docs above), `spigot` = remap | Low once the remapper exists |
| Pre-1.20.5 Paper behaviour (Paper reobf default until 26.1: docs say reobfuscated plugins stop working from 26.1) | Remapper is the only route; becomes unnecessary for 26.1 targets | informs the F7 port: do not invest in the Spigot path beyond the stage 8 target list |

### 5.3 Packets (ProtocolLib, SkinsRestorer, ViaVersion-style plugins)

- Packet classes under `net.minecraft.network.protocol.*` are Mojang-named in the NeoForge runtime (same basis as 5.1). ProtocolLib resolves them by field-type heuristics **[verified]** [README], so most of it is reflection against our visible classes; the part that cannot be reflection-free on our side is the **Netty pipeline hook** (`Connection.channel`, handler names `encoder`/`decoder`, `packet_handler`).
- How hybrids expose it **[inferred, not verified from Arclight/Youer source in this pass]**: they leave the vanilla pipeline untouched and hand the plugin the real `ServerPlayer.connection.connection.channel`, which is a real Netty `Channel`. ProtocolLib then injects by name. NeoForge's own network negotiation (ARCHITECTURE 8.4) lives in the same pipeline, so a plugin handler that reorders or drops packets can break mod payload negotiation. This is the single largest mod-stability risk in the whole stage.
- Eris plan: (1) no Eris-owned pipeline hook; (2) NMS grant gives access to the real channel with a documented warning; (3) a supported, safe subset via an Eris `PacketBridge` (observe/modify a whitelisted set of vanilla clientbound packets by wrapping at `Connection#send`, a hot path, so Mixin with `hasSubscribers()` gating) that does not let plugins touch custom payloads from mods; ProtocolLib compatibility is then evaluated against (2).
- Must check before the ADR: how NeoForge 21.1 pipeline handler names differ from vanilla (`neoforge:...` handlers) and whether ProtocolLib's injection handles them. Route: `mc-internals-investigator`.

### 5.4 Risks to mod stability

| Risk | Mitigation |
|---|---|
| Plugin mutates game objects off-thread or in the wrong order | NMS grant is opt-in; main-thread enforcement stays in the failure boundary |
| Duck-interface Mixins on core classes (`Entity`, `ServerPlayer`, `Level`, `ItemStack`) conflict with mod Mixins | Same MixinExtras policy (8.3); `MixinAuditTest` on ATM10 gates each added Mixin; every duck is `@Unique`, no behaviour change when no plugin |
| Plugin-visible `net.minecraft` makes plugins "see" mod-patched code | Documented; same as every hybrid |
| Transformer cost on plugin load | Cache per plugin-jar hash under `.eris/runtime/` |
| Licensing of mapping data | ADR names source and licence per file; no Mojang/Spigot source in the jar |

### 5.5 ADRs needed

Open today: 003, 004, 005, 009, 010; 006 reserved (docs/adr/README.md **[repo]**). Next free numbers are 011 and up.

| ADR | Title | Decides | Needed before |
|---|---|---|---|
Numbers were reassigned when the ADRs were written (earlier draft: 011 CB, 012 visibility, 013 remapper, 014 packets, 015 material, 016 PDC, 017 fake players).

| ADR | Title | Decides | Status / needed before |
|---|---|---|---|
| **004** (existing, open) | Paper API scope per phase; NMS/CraftBukkit policy | Superseded in substance by 011-013: NMS/CB is an early parallel track, not a non-goal; revise ARCHITECTURE section 3 bullet 3 | close with M0 |
| **009** (existing, open) | Threading model | Async-call policy for world/entity bridge methods | M2 |
| **010** (existing, open) | Mixin policy | Fold ADR-008 hook rules; duck-interface rules for M3-M5 and N1 | M2 |
| **011** | Licence and code reuse policy | Tiered reuse, clean room for Minecraft-facing code, legal flags | Accepted |
| **012** | CraftBukkit facade module and early NMS access | Option B, `CB_BINDING`, N1/N2 timing | Accepted |
| **013** | Plugin class visibility of Minecraft (amends 007) | Per-plugin NMS grant, `ParentPolicy` overlay | Proposed; needed before N1 |
| **014** | Bidirectional permission bridge | Providers, priority, handler wiring | Accepted (requirement), spike in M1 |
| **015** | Modded content and world naming | Key-based parallel API, `world`/`world_nether`/`world_the_end`, `namespace_path` | Accepted |
| **016** | Fake player and machine event policy | `ActorPolicy`, safe default `SKIP` | Accepted (requirement), API before M4 |
| 017 | Plugin remapper | Mappings, cache, sunset | Reserved; L1, optional |
| 018 | Packet access and Netty pipeline | `PacketBridge` vs raw channel | Reserved; before N3 |
| 019 | PDC storage format | tag key, portability | Reserved; before M5 |

---

## 6. Guard-rails to apply to the current code now

Concrete, cheap, and aimed at not blocking sections 4 and 5.

| # | Recommendation | Where | Reason |
|---|---|---|---|
| G1 | Keep every `Eris*` class and `Unsupported*` stub non-public in the API sense (package-private already for `ErisPlayer`; `ErisServer` is `public`: make it package-private or hide behind `Server` only) | `versions/mc-1.21.1/paper` | Plugins (and a future CB layer) must reach objects only through Bukkit interfaces; a later rename to `CraftServer`/`CraftPlayer` or a facade (option B) must not break anything that depended on `Eris*` types |
| G2 | Creation of Bukkit objects goes through one factory (`ErisObjects.player(PlayerBridge)`), not `new ErisPlayer(...)` scattered | paper | Option B swaps the factory to create `CraftPlayer extends ErisPlayer` only when the CB layer is present; keeps `instanceof` and identity (one wrapper per live player) correct |
| G3 | Add `Object nativeHandle()` (documented opaque, `@MainThread`) to every new bridge interface that represents a game object, starting with `PlayerBridge`, but no module outside `platform` and the future CB layer may use it. ArchUnit rule: only `versions/*/craftbukkit` may call `nativeHandle` | `bridge-api` (through `eris-architect`), `architecture-rules` | The CB layer needs the real object without the bridge exposing Minecraft types; adding it later changes every implementation |
| G4 | In `PluginLayerLoader`, make the parent gate a small policy object (`ParentPolicy`: allow-list of prefixes, per-plugin overlay) instead of hard-coded prefixes | `plugin-runtime` | ADR-012 adds an opt-in overlay; costs nothing now, avoids touching the security-sensitive gate twice |
| G5 | Keep plugin class loading behind `PluginClassTransformer` (identity today) hooked in `PaperPluginClassLoader#defineClass` | `plugin-runtime`, paper | L1 remapper has an existing seam; the identity transformer is free when no plugin needs it and is covered by the leak test |
| G6 | Do not make the Paper binding depend on `Material` identity beyond the API enum; route `Material` to key-string conversion through a single `MaterialMapping` class | paper | Policy for modded items (section 7 Q1) can then change without touching call sites |
| G7 | Make `bridge-api` hooks carry a stable key (`String` namespaced) for types, positions as a record, never `net.minecraft` | `bridge-api` | Already the rule (9.2); enforce for M3+ with an ArchUnit check that `bridge-api` has no type from `net.minecraft`/`com.mojang` (already in `CORE` profile) |
| G8 | Version reporting: implement `getBukkitVersion`, `getMinecraftVersion`, `getVersion` in Paper's real format (`1.21.1-R0.1-SNAPSHOT`, `git-Paper-<n> (MC: 1.21.1)`-compatible parsing); `Bukkit.getServer().getClass().getPackage().getName()` must not crash version sniffers | paper | Cheapest compat win; many plugins parse these strings |
| G9 | Make `StubGenerator` and `CoverageReport` emit a **machine-readable** file (JSON/TSV) plus an "interface -> implemented/total/reachable" breakdown, and have `testkit` publish it | `versions/*/paper/src/generator` | M0 requirement; also required to show progress per milestone |
| G10 | Differential harness: add `testkit` helper `PaperReference` that boots a pinned Paper 1.21.1 build next to Eris and runs one fixture script on both; start with the Vault/PAPI scripts | `testkit` | Section 2 acceptance depends on it; build it once, reuse for all nine plugins |

---

## 7. Effort and risk (rough, calendar weeks for one engineer-agent, review included)

| M | Effort | Risk | Unlocks |
|---|---|---|---|
| M0 metric and stubs | 1 | Low | honest progress, scope |
| M1 service plugins | 2-3 | Low | Vault, PlaceholderAPI |
| M2 player/world read model | 4-5 | Medium | EssentialsX core, Spawn |
| M3 blocks, items, inventories | 6-8 | High (item data) | EssentialsX full, ChestShop (partial), WorldEdit generic path |
| M4 gameplay events | 6-8 | High (hot paths, mod interplay) | GriefPrevention, ChestShop, WorldGuard, WorldEdit |
| M5 entities, PDC, scoreboards | 4-6 | Medium-high | SkinsRestorer (Paper path), WorldGuard full |
| M6 compat depth | ongoing | Medium | long tail |
| N0 guard-rails | 1 | Low | later tracks |
| N1 facade core + NMS visibility (parallel from M1 end) | 4-5 | High | NMS-casting plugins |
| N2 items/blocks/data handles (parallel with M3-M4) | 4-5 | High | WorldEdit adapter, SkinsRestorer NMS path |
| N3 packets | 4-6 | Very high (pipeline) | ProtocolLib |
| L1 remapper (optional, late) | 6-8 | High | legacy Spigot-mapped plugins |

Total to "F5 list works excluding ProtocolLib and NMS adapters" (M0-M5): about 24-32 weeks of agent time. This is an estimate, not a commitment; M3 and M4 will move most.

### Decisions taken (user, 2026-12-19) and what is still open

| # | Question | Decision | Record |
|---|---|---|---|
| 1 | Material enum vs modded content | Key-based parallel API first (`NamespacedKey`/`ItemType`); Arclight-style enum extension later, opt-in | ADR-015 |
| 2 | World naming | `world`, `world_nether`, `world_the_end`; modded `namespace_path` | ADR-015 |
| 3 | Fake players and machines | Plugins decide through an `ActorPolicy` API; safe default `SKIP`; zero cost without subscribers | ADR-016 |
| 4 | Licence and clean-room line | Delegated; tiered policy decided | ADR-011 (lawyer items below) |
| 5 | Reference Paper in CI | Yes, pinned 1.21.1 jar downloaded at test time, never shipped | G10, ADR-011 |
| 6 | NMS/CraftBukkit timing | As early as possible: tracks N0-N2 start with M1; ProtocolLib (N3) remains the late stretch | ADR-012, ADR-013, section 3.1 |
| 7 | Spigot remapper | Deprioritised to optional stage L1 | section 5.2, ADR-017 reserved |
| 8 | Permission authority | Bidirectional bridge; mod and plugin managers both effective | ADR-014 |

Still open:

1. **Lawyer or user**: signature re-implementation legality, mapping-file licences (Mojang, Spigot), `org.bukkit.craftbukkit` naming and "Paper" version strings, posture on downloading Paper in CI (ADR-011, last section).
2. **ADR-014 spike (M1)**: FTB Ranks handler registration, event bus of the gather events, node-name scheme, whether plugin nodes can be registered before `PermissionGatherEvent.Nodes` fires, and whether `eris:bridge` can delegate to another mod's handler factory.
3. **ADR-016**: exact NeoForge fake-player detection (`FakePlayer` class and mod machines that do not use it).
4. **ADR-013 spike**: Guava/Gson duplication; opt-in default (empty grant list, user confirms per plugin).
5. **Paper `Registry`/`ItemType` surface in 1.21.1** for the key API (ADR-015, verify in the API jar).
6. ProtocolLib and WorldEdit's fast adapter may still slip past the first F5 delivery (user answered by priority, not by date): treat as confirmed unless told otherwise.

### Needs verification (assign to `mc-internals-investigator`)

- Per target plugin: read the public source and replace every **[inferred]** in section 2.
- Paper 1.20.5 changelog: unversioned `org.bukkit.craftbukkit` package.
- FTB Ranks permission handler registration (ADR-014), NeoForge `FakePlayer` (ADR-016).
- Arclight `ClassLoaderRemapper` and `ArclightEnumExtender`: confirm mechanism; same for Youer/Mohist `getHandle` and `Material` extension.
- (Done, see ADR-014) NeoForge 1.21.1 `PermissionAPI` shape. Still to check: Netty pipeline handler names on NeoForge and how ProtocolLib injects.
- Whether the plugin layer can obtain a loader that sees `net.minecraft` through a public API from the platform (expected: `Class#getClassLoader`).
