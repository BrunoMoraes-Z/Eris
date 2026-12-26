# 🔌 Target plugins: details

[⬅ Progress dashboard](../PROGRESS.md)

**Goal:** each plugin behaves exactly as on Paper. A plugin counts as done when a differential test (pinned Paper 1.21.1 build 133 vs Eris, same jars) shows no difference.

**Current stage:**

- 2 of 9 match Paper (Vault, PlaceholderAPI); the nine are the list of PLUGIN-ROADMAP section 2 without FastAsyncWorldEdit, and LuckPerms is extra.
- WorldGuard matches in its scripted run, movement included; SkinsRestorer applies skins with 2 documented differences; WorldEdit with its adapter matches Paper for vanilla blocks (`WorldEditDifferentialTest`) and edits mod blocks (ADR-059, checked from the console) and FastAsyncWorldEdit is refused cleanly (it needs the NMS adapter, track N2); EssentialsX matches for the M3 command list; GriefPrevention and ChestShop match Paper in the M4 protection scenario (`ProtectionDifferentialTest`, claims and their extension to buried buildings, the livestock, pet and arrow rules, admin and chest shops with real trades) with and without an NMS grant (facade entities keep the shape interfaces, ADR-036 Amendment B); both stay below "done" until their wider command and event surface is driven.

## Vault 1.7.3

**Needs:** M1

- Done: 0 differences in 33 steps (`ServicesDifferentialTest`)

## PlaceholderAPI 2.11.7

**Needs:** M1

- Done: 0 differences in 33 steps (`ServicesDifferentialTest`)

## EssentialsX + Spawn

**Needs:** M3

- Done for the M3 list: enables with 0 differences (4 steps) and the bot runs `/sethome`, `/home`, `/tppos`, `/tp x y z`, `/back`, `/setspawn`, `/spawn`, `/heal`, `/feed`, `/fly`, `/gamemode`, `/time`, `/weather`, `/kit`, `/msg` with 0 differences against Paper build 133 (`EssentialsDifferentialTest`, 29 steps, no grant needed).
- The call-site report shows 13 unsupported calls left on implemented types (95 before this branch; list in PLUGIN-ROADMAP).
- A plugin command takes a vanilla name, as on Paper (ADR-023).
- Not driven yet: `/tpa`, `/nick`, `/balance`, `/pay`, `/invsee`, signs.
- A client-typed `/gamemode creative` reaches EssentialsX and `/minecraft:gamemode survival` reaches vanilla on both servers with 0 differences (`aClientTypedGamemodeReachesEssentialsOnPaperAndOnEris`, 5 steps; ADR-023).

## GriefPrevention 16.18.5

**Needs:** M4

- Enables and a player joins with 0 differences (`ProtectionDifferentialTest`, 6 steps with Vault, EssentialsX and ChestShop).
- The scenario run matches Paper with 0 differences, with and without an NMS grant, and logs no exception: a new claim is extended down to planks, a chest or a barrel buried deep under it, to the same Y as on Paper (-60, -62 and -61 in the run), and a claim with nothing buried gets the same bottom from the terrain (-45) (ADR-022 Amendment E).
- A build made only of modded blocks does not extend a claim (seen while they were the placeholder material; not re-run since ADR-029 gave them constants).
- The steps also cover an administrative claim and a private claim made with the golden shovel (the plugin's own messages are compared), a non-owner refused to break, place and open a container, a trusted owner allowed, `/trust` run.
- The driver calls the Bukkit events itself; the game-side firing is covered by GameTests.
- The livestock rule matches since the entity sub-interfaces (`Animals`, `Monster`, `Creature`, `Mob`), and since ADR-025 the pet and arrow rules too: `Tameable` (owner, tamed state; wolf, cat, parrot, horses, modded animals) and `Projectile` (shooter) are offered, a tamed wolf of a stranger, the bot's own wolf, a player-shot arrow and an arrow without a shooter match Paper (`ProtectionDifferentialTest`).
- Fire spreading, burning and lightning fire are refused in a claim as on Paper (lava still lights fire in a claim on both servers, and the wool survives) (`FireProtectionDifferentialTest`, ADR-039, with `FireSpreads` and `FireDestroys` on; a stranger's fire charge is refused after the ignite event, which GriefPrevention does not cancel).
- Modded entity keys take their interfaces from the bridge's category and tameable flag.
- The pet step found that `hasPlayedBefore` of a brand-new online player was `true` (Paper decides it at join; GriefPrevention's fresh-spawn PvP protection depends on it); fixed.
- ADR-027 (Paper binding, track 1): `Mob#getTarget`/`setTarget`, `setAI`/`hasAI`, the leash members (`PaperLeashable` shapes), a dispenser-fired projectile's `BlockProjectileSource` and `BlockDispenseEvent` (cancel, item, velocity) are bound over the bridge and unit-tested against a fake bridge (`MobAiLeashDispenseTest`); the platform side exists (dispenser Mixins, `DispenserAndTargetGameTests`), the differential steps are pending.
- `Chunk#getChunkSnapshot`, `World#getBiome`/`Block#getBiome` and the pending loot of containers (`Lootable`) are bound over the bridge and unit-tested (`ChunkSnapshotTest`).
- Fluids and buckets (2026-12-22, `FluidProtectionDifferentialTest`): the scripted stages end as on Paper.
- This needed two fixes without which the plugin let a stranger through: `Waterlogged` block data and `BlockType#getItemType`.
- Hoppers (2026-12-23, `HopperProtectionDifferentialTest`): a hopper leaves an item alone that carries the lock GriefPrevention puts on death drops, as on Paper.
- A real death locks its drops (ADR-044, `ItemProtectionDifferentialTest`: merges, hoppers, a stranger and the owner behave as on Paper).

## ChestShop 3.12.2

**Needs:** M4

- Enables with 0 differences (log4j from the game layer, static handlers, Vault resolves the EssentialsX economy).
- The shop scenario matches Paper with 0 differences (24 steps in `ProtectionDifferentialTest`): an admin shop and a player's shop on a chest are created through `SignChangeEvent`, then bought from and sold to by the bot through Vault and the EssentialsX economy; the stack, the chest stock, both balances and ChestShop's own pre-transaction outcomes are compared.
- It needed the `InventoryView` class-to-interface rewrite (ADR-024), `Block#breakNaturally`, the SQLite driver in the plugin layer (Paper ships sqlite-jdbc) and the children of default permissions expanded into node defaults

## WorldEdit 7.3.9

**Needs:** M4, N2, ADR-059

- Loads its `v1_21` Paperweight adapter by the database verdict and matches Paper build 133 (`WorldEditDifferentialTest`: edit commands, block properties, schematics, block entities, entities, biomes, a feature, a pasted chest minecart, `//move` into unloaded chunks; the only differences are duplications Paper has).
- A long edit survives the watchdog down to a point (`WorldEditWatchdogTest`, ADR-059).
- Mod blocks have block types and states on demand (ADR-029): edits, undo and mod containers were checked from the console on the test pack (ADR-059, "Mod blocks with states on demand"), not on every mod block.
- Open: `//regen`, a real client on the test pack (a protocol bot clicked with every mod item as a default stack and with filled containers, no error; a backpack with contents was not tried), the wand and brushes

## FastAsyncWorldEdit 2.16.3

**Needs:** N2

- Does not run without NMS, and Eris refuses it cleanly (`FastAsyncWorldEditDifferentialTest`): its Paper-mapped jar stops in `onLoad` with its own message ("You are attempting to run the Paper FAWE jar on a Spigot server") because `PaperSupport.isPaper()` is false, Eris isolates it (`Eris enabled 1 of 2 plugin(s)`), the other plugin enables, a player joins and the server stops with exit code 0.
- Even past that check FAWE has no generic path: its edit queue reads chunks through the NMS adapter.
- The adapter's call sites are listed in `docs/PLUGIN-ROADMAP.md` as input for N2

## WorldGuard 7.0.12

**Needs:** M4

- Enables with the same log lines as Paper and no extra error, and the scripted region run matches Paper build 133 with no difference since WorldEdit loads its adapter (`WorldGuardDifferentialTest`, 59 lines: two regions defined with WorldEdit selections, flags `build`, `use`, `pvp`, `entry`, `exit`, `mob-spawning`, `chest-access`, `greeting`, `farewell`, then a non-member breaks, places, opens a chest, uses a door, button and lever, hits a cow, spawns mobs, enters and leaves (PvP is not proven: the hit on a player agrees vacuously), and the normalised `regions.yml` is compared).
- The driver fires most Bukkit events itself, but movement is real since ADR-030: the bot client walks with position packets across the region borders, and entry deny, exit deny, greeting, farewell and a refused plugin or console `/tp` into the region equal Paper.
- Needed: `Server#getSpawnRadius` (interim, from server.properties), `playEffect` (no-op), `isGliding`/`isSwimming` (interim false), the `CUSTOM` spawn reason of `World#spawnEntity` and an invalid entity for a cancelled spawn, and the JUL root logger routed to the server log.
- Bridge proposals P1-P3 in the roadmap.
- Fire in a region: `FireProtectionDifferentialTest` (ADR-039).
- Hoppers (2026-12-23, `HopperProtectionDifferentialTest`): a protected chest, a double chest with one half in a region, a hopper minecart and a dropper keep their items as on Paper, and a denied hopper is broken as on Paper with the default configuration.
- Chest boats and mod vehicles have no holder, so they are not judged.
- Fluids and buckets (2026-12-22, `FluidProtectionDifferentialTest`, `water-flow` and `lava-flow` deny): the scripted stages end as on Paper; the known differences are in PLUGIN-ROADMAP.

## SkinsRestorer 15.12.7

**Needs:** M5 (API path), N2 (NMS path, done)

- Runs on Eris through its NMS path and applies skins offline (`SkinsRestorerDifferentialTest`, 2 tests, the plugin holds the NMS grant, no network: skins seeded into its file storage).
- Enabling matches Paper with 0 differences; a join with a stored skin and `/skin set` compare the textures property the server reads (value and signature hashes), the `Player Info Update` and `Player Info Remove` a second client receives, what the player is sent itself (remove, add, respawn, position, health) and the success message, with 2 documented differences, each pinned in the test, both from one thing that does not depend on the plugin: a stationary second client is paired with the entity only after a section change on Eris.
- The compatibility database gives SkinsRestorer the Paper identity (ADR-036), so it picks `ModernPaperSkinRefresher` on both servers.
- It needed `SimplePluginManager` as the server's plugin manager, run-time commands bridged to the dispatcher (`ErisCommandMap`), `Entity#getScheduler`, seeded `playSound`, `getMappingsVersion`, `hidePlayer`/`showPlayer` for the facade player, `VanillaCommandWrapper#getListener` and an NMS shim for the CraftBukkit-added `teleport(Location)`.
- `Player#setPlayerProfile` is implemented for profile properties (ADR-035; a change of name or UUID is refused); the differential drives the NMS path only

## ProtocolLib 5.3.0

**Needs:** N3

- Enables and a client joins (`ProtocolLibEnableTest`).
- Pipeline (T0), chat and player-info listeners with rewrites (T1, T2, differential against Paper build 133), an off-thread chunk lookup in a listener (T5) and the detect-and-warn `NegotiationGuard` (D2) are tested.
- Fixed: G1 (`ApiHolders`, `ProtocolLibFirstJoinTest`), G2 (`org.spigotmc.SpigotConfig` served to ProtocolLib only, ADR-035 Amendment E), G5 (plugin messaging, ADR-037), and the send half of G3, the configuration packet order and kicks (ADR-018 Amendments C.2 and E: `ModMismatchDisconnectTest`, `ProtocolLibConfigOrderTest`, `ConfigSendOrderNoGrantTest`, GameTests).
- Not proven: the inbound half of G3 (the pong hold, GameTests only) until a real NeoForge client runs behind ProtocolLib (T4).
- Known and not worked around: G4, a ProtocolLib defect that types NeoForge's `auxiliary_light_data` play payload as a configuration packet (ADR-018 C.3; `ProtocolLibPayloadPhasesTest` keeps that case disabled).
- Not tested: a modded client (T4), ATM10.
- A newer Java (checked on 25) needs no action from the server owner: Eris sets the ByteBuddy opt-in property before ProtocolLib loads (`ProtocolLibStatusPingTest`, run with `-Deris.test.java` for the newer JDK).
- Its world converter and world-key reads work: ProtocolLib's reflective lookups of `Level#world` and `Level#getWorld()` are answered by the facade (ADR-012; `ProtocolLibWorldsDifferentialTest`).
- Writing a world key stores the overworld whatever world is given, as on Paper.

## Multiverse-Core 5.9.0

**Needs:** ADR-058 T1 (loading), T2 and T3 (scoreboards)

- Loads (not one of the nine, no Paper differential): with the real jar it enables, imports the three vanilla dimensions, lists them with `/mv list` and keeps them over a second boot, without a stack trace or ERROR line, and leaves difficulty, `spawnChunkRadius` and the world spawn as they were (`MultiverseLoadTest`, Eris only).
- Not tested: mod dimensions (test pack), the commands beyond `/mv list`, teleporting with players.
- Not working: `/mv create`, `import`, `clone` and `unload` (no `Server#createWorld`), portal and advancement settings (events not fired).
- The scoreboard API (ADR-058 T3) answers as Paper does in `ScoreboardDifferentialTest`; scoreboard packets are not compared with Paper

## LuckPerms 5.5.96

**Needs:** N1 (facade-only tier, ADR-036 item 5)

- Matches Paper build 133 with 0 differences in 25 compared steps, with no configuration (`LuckPermsDifferentialTest`): enable (H2 storage, its libraries downloaded or seeded from `local/cache/luckperms-libs-5.5.96`), then, with `ErisBot` online, `/lp user ... permission set` and `unset`, a denial, a wildcard, a group chain with inheritance (`staff`, `admin`, `parent add` and `remove`), `/lp sync` and the H2 file, each followed by `Player#hasPermission` and `isPermissionSet`; no ERROR line on either server.
- The compatibility database gives LuckPerms the facade-only tier: it sees the CraftBukkit facade (it reflects on `CraftHumanEntity#perm`, the only CraftBukkit name in the jar) but not Minecraft, gets no NMS shim and no remap, so no mappings download; identity off.
- A second test (Eris only) checks ADR-014 with the real plugin: a `command.gamemode` node granted by `/lp` while the player stays online lets the player's own vanilla `/gamemode` run, and the revoke takes it back without a rejoin.
- Found by this test: the bridge looked up the owner of a replaced permissible through the class's own loader, but LuckPerms defines its classes in a jar-in-jar child loader, so the bridge never asked it and mod-side checks saw nothing; the lookup now walks up the parent chain to the plugin loader (`ErisPermissions#owningLoader`).
- Known differences: Paper registers LuckPerms' Brigadier tab-completion data through `CommandRegisteredEvent`, which Eris does not fire; the facade is on server-wide while LuckPerms is installed (one WARN names it).
- A third test compares `plugin.yml` defaults with Paper (ADR-014 Amendment D): 18 nodes (`true`, `false`, `op`, `not op`, true, false, undeclared and nested children, nodes added in `onEnable` and after the injection, `setDefault`, `removePermission`, an undeclared name) in six operator phases, each with `hasPermission` (both overloads), `isPermissionSet` and the subscriptions, all equal.
- `LuckPermsMessagesTest` compares with Paper what the players are told and what is kept: with an operator online, four `/lp` changes from the console, a `/lp` change typed by the operator and one typed after the client changed its language are all read back after a server restart, the operator's and a non-operator's (with `luckperms.user.info`) replies arrive in the client, and `Player#locale()`/`getLocale()` follow the client settings (`en_us`, `pt_br`, `x_y_z_w`).
- Before `Player#locale()` existed, every LuckPerms message to a player threw.
- `/lp` argument tab completion matches Paper build 133 for `/lp `, `/lp us`, `/lp user ErisOp ` and `/lp user ErisOp permission ` typed by an operator (`lpCompletesItsArgumentsOnPaperAndOnEris`; `AsyncTabCompleteEvent` is not fired).
- Known gaps on LuckPerms' paths (their consequences are read from the 5.5.96 bytecode, not run): `PlayerLocaleChangeEvent`, `ServerCommandEvent`, `RemoteServerCommandEvent` and `PlayerGameModeChangeEvent` are not fired (so LuckPerms' `commands-allow-op: false` blocks `/op` and `/deop` typed by a player, through `PlayerCommandPreprocessEvent`, but not from the console or RCON, which it handles in the two server command events (read from the bytecode, not run); its context-change signal on a game mode change does not happen); `Server#selectEntities` is missing, which only matters with `resolve-command-selectors: true`; entities other than players now answer `hasPermission` (never as operator), so the earlier gap for `/execute as` on a mob is closed in the code, not re-tested with LuckPerms; the web editor was not tested.
- `LuckPermsNoticeTest` checks the one start-up line about `PermissionAPI` mods.
- A fourth (Eris only) sets a mod provider against the real LuckPerms on a mod node, a command node and a plugin node: an explicit grant or denial, `*` included, wins; with no LuckPerms entry the mod decides, for operators too (owner decision of 2026-12-22).
- `FacadeTierBootTest` boots facade-only, full and mixed sets: the negotiation guard and the remap stage exist only with a full grant (ADR-036 Amendment C.6).

LuckPerms (not in the list, but common; one of the five essential plugins) replaces the player's `Permissible` through `CraftHumanEntity`, so it needs the CraftBukkit facade (N1); it runs on the facade-only tier (row above).

## Summary as of the last check

- 2 of 9 match Paper (Vault, PlaceholderAPI)
- Multiverse-Core 5.9.0 (not one of the nine) loads and lists the three vanilla worlds, but `/mv create`, `import`, `clone` and `unload` do not work yet (the scoreboard API works, its packets not yet compared with Paper)
- WorldEdit 7.3.9 loads its own `v1_21` adapter with no setting and edits vanilla blocks as on Paper (`//set`, `//copy`, `//paste`, `//undo`, `//move` with entities, schematics
- ADR-059)
- mod blocks can be named, set, copied, moved and undone (checked on the test pack from the console with a few mod containers, not on every mod block), and `//regen` does not work
- FastAsyncWorldEdit needs that adapter (NMS) and is refused cleanly with its own message
- GriefPrevention and ChestShop match Paper in the M4 protection scenario, including the extension of a new claim down to player blocks, a chest and a barrel buried under it (claims
- a build made only of modded blocks does not extend one
- the livestock, pet and arrow rules, shops with real trades through Vault and EssentialsX) with or without an NMS grant (the facade's entities keep the `Animals`/`Monster`/`Tameable`/`Projectile` interfaces)
- WorldGuard 7.0.12 enables and its scripted region run (define, flags, build, use, chest, pvp, mob-spawning, entry, exit, greeting, farewell, `regions.yml`) matches Paper build 133 apart from a documented counter, with movement driven by real packets from the bot client (ADR-030: region entry and exit deny, greeting, farewell, and a refused plugin or console `/tp` into a denied region equal Paper) and the other events driven by a fixture
- EssentialsX matches for the M3 command list (`/sethome`, `/home`, `/spawn`, `/setspawn`, `/back`, `/tp`, `/heal`, `/feed`, `/fly`, `/gamemode`, `/time`, `/weather`, `/kit`, `/msg` run through the dispatcher
- a plugin command takes a vanilla name, as on Paper, ADR-023)
- SkinsRestorer 15.12.7 (with the NMS grant, offline) applies a stored skin at login and `/skin set` at run time, and the textures the server reads, the tab-list packets a second client receives and the messages match Paper apart from 2 documented differences, both from entity pairing (a stationary second client is paired with the player's entity only after a section change on Eris)
- LuckPerms 5.5.96 runs with no configuration (compatibility database, facade-only tier) and its scripted run (user and group permissions with inheritance, `/lp sync`, H2 storage) matches Paper build 133 with 0 differences, its answers for 18 `plugin.yml` default and child nodes (operator and non-operator, `/op`, `/deop`, `Player#setOp`, nodes added, changed and removed at run time) equal Paper's, a node it grants or revokes reaches the game's command check, its replies reach an operator and a non-operator and changes made with an operator online survive a restart, as on Paper (`/lp` argument tab completion matches Paper for the lines tried), and against a permission mod's answers LuckPerms wins where it has an explicit entry and the mod decides where it has none (the facade-only tier is a visibility boundary, not a security one)
