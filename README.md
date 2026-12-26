# Eris

Eris is a **hybrid Minecraft server distribution**: one server jar that runs **NeoForge mods** and **Paper plugins** together, in the lineage of MCPC+, Thermos, Crucible, Magma, Mohist, Youer and Arclight.

```
java -Xmx8G -jar eris-1.21.1-<version>.jar nogui
```

> **Status:** pre-alpha, not production-ready. Full breakdown and checklists: [docs/PROGRESS.md](docs/PROGRESS.md).

## Compatibility at a glance

| Target | Status | Progress |
|---|---|---|
| NeoForge mods | Parity with official NeoForge verified on the real ATM10 pack (468 mods, soak, real player); heavy multi-player load not yet covered | `[########--]` |
| Paper API | 1194 of 4696 abstract methods (25.4%); typed block states for containers, furnaces, brewing stands and beds, and every block entity is a `TileState` (ADR-063); scoreboards (ADR-058); every minecart, a mod's included, is a `Minecart` with its members (ADR-057); boats, chest boats and other vehicles, mod ones included, have their types, and `leaveVehicle` works (ADR-062); `Server#getTags` for blocks and items and the watchdog class WorldEdit reads (ADR-059); action bar, titles, sounds and tab list texts (ADR-056); persistent data of signs, chests and hoppers (ADR-019 Amendment A); `Bukkit.dispatchCommand` runs vanilla and mod commands, RCON, command-block and entity senders reach plugins (ADR-034); M0, M1, M2 and M3 done (items, inventories, blocks, block data, Player basics); boss bars (Bukkit, keyed, Adventure; wither, dragon and raid bars not yet); biome, game rule and experience writes, redstone power queries (ADR-055); mod entity types and biomes have their own `EntityType` and `Biome` constants (ADR-057; not yet proven with real plugins and mods); mod items and blocks have their own `Material` constants, such as `FARMERSDELIGHT_WILD_POTATOES` (ADR-029; not yet tried with real mods and plugins; a config that lists `STRUCTURE_VOID` for "any mod item" no longer matches them; back up `plugins/` and `.eris/material-names.tsv` before updating); M4 in progress (interaction, damage, explosion, piston and sign events, `Sign` and `Chest` states) | `[##--------]` |
| Paper events | 95 of 402 events fire (projectile launch, egg throw and egg hatch; vehicle damage and destroy, so protection plugins keep boats, minecarts and their contents, ADR-062; mobs changing blocks, ADR-045: `EntityChangeBlockEvent`, `EntityBreakDoorEvent`, `EntityInteractEvent` with `PlayerInteractEvent(PHYSICAL)` for a trampling player, and `EntityBlockFormEvent`, with cancel, compared with Paper in `MobGriefingDifferentialTest` with WorldGuard and GriefPrevention; ADR-059: `WorldInitEvent`; ADR-052: `EntityTargetEvent` and `EntityTargetLivingEntityEvent`, matching Paper in `EntityStateDifferentialTest`, GriefPrevention's lure mark included; ADR-050: `EntityCombustEvent` with its by-block and by-entity forms, `EntityTameEvent`, `EntityTransformEvent`, `EntityZapEvent`, `PigZapEvent` and `CreeperPowerEvent`, compared with Paper and WorldGuard in `EntityStateDifferentialTest`; `WeatherChangeEvent`, `ThunderChangeEvent` and `LightningStrikeEvent`, matching Paper with WorldGuard in `WeatherDifferentialTest`; ADR-043: `PlayerGameModeChangeEvent`, `FoodLevelChangeEvent` and `EntityRegainHealthEvent`, matching Paper in a differential test; `PlayerItemConsumeEvent`, `PlayerBedEnterEvent`, `PlayerBedLeaveEvent`, `PlayerShearEntityEvent`, `BlockShearEntityEvent` and `PlayerFishEvent`, with cancel and edits, compared with Paper in `ConsumeAndBedDifferentialTest` and `ShearAndFishDifferentialTest`; ADR-044: `ItemSpawnEvent`, `ItemMergeEvent` and `ItemDespawnEvent`, and `EntityDeathEvent`/`PlayerDeathEvent` with the real drops, matching Paper in `ItemProtectionDifferentialTest` with GriefPrevention, whose death locks now work; the player's event has the full inventory, so grave plugins work; keep inventory and cancelling a death are not supported; placing and breaking paintings and item frames, and damage to frames, armor stands and end crystals, with cancel, matching Paper in scripted stages with WorldGuard and GriefPrevention; typed commands and `Player#chat`, with cancel and rewrite, and argument completion of plugin commands, matching Paper in scripted stages apart from the documented differences; hoppers, hopper minecarts and droppers moving items and a hopper picking up a dropped item, with cancel, matching Paper in scripted stages with WorldGuard and GriefPrevention; mod pipes are not seen; fire: ignite, burn and the spread of fire, with cancel, matching Paper in scripted WorldGuard and GriefPrevention stages; fluid flow, the blocks two fluids form and filling or emptying a bucket, with cancel, matching Paper in scripted stages with the two plugins apart from the documented differences; dispense and block drop items; player move with cancel and `to` rewrite, interact, interact entity, damage, explosion, piston and sign change with cancel; block break and place with cancel; async pre-login, login, join, quit, kick, chat, plugin enable/disable, server load, service register/unregister; world load/unload, entity spawn/death/teleport, player teleport/changed world/respawn; inventory open/close/click/drag/creative, item drop/pickup, held item). Stacks read from an inventory hold the game's stack object, as on Paper (ADR-049), so saving, clearing and restoring without cloning keeps the items (checked by unit and GameTests, not yet by a differential of its own) | `[#---------]` |
| Target plugins | 2 of 9 match Paper (Vault, PlaceholderAPI); Multiverse-Core 5.9.0 (not one of the nine) loads and lists the three vanilla worlds, but `/mv create`, `import`, `clone` and `unload` do not work yet (the scoreboard API works, its packets not yet compared with Paper); WorldEdit 7.3.9 loads its own `v1_21` adapter with no setting and edits vanilla blocks as on Paper (`//set`, `//copy`, `//paste`, `//undo`, `//move` with entities, schematics; ADR-059); mod blocks can be named, set, copied, moved and undone (checked on the test pack from the console with a few mod containers, not on every mod block), and `//regen` does not work; FastAsyncWorldEdit needs that adapter (NMS) and is refused cleanly with its own message; GriefPrevention and ChestShop match Paper in the M4 protection scenario, including the extension of a new claim down to player blocks, a chest and a barrel buried under it (claims; a build made only of modded blocks does not extend one; the livestock, pet and arrow rules, shops with real trades through Vault and EssentialsX) with or without an NMS grant (the facade's entities keep the `Animals`/`Monster`/`Tameable`/`Projectile` interfaces); WorldGuard 7.0.12 enables and its scripted region run (define, flags, build, use, chest, pvp, mob-spawning, entry, exit, greeting, farewell, `regions.yml`) matches Paper build 133 apart from a documented counter, with movement driven by real packets from the bot client (ADR-030: region entry and exit deny, greeting, farewell, and a refused plugin or console `/tp` into a denied region equal Paper) and the other events driven by a fixture; EssentialsX matches for the M3 command list (`/sethome`, `/home`, `/spawn`, `/setspawn`, `/back`, `/tp`, `/heal`, `/feed`, `/fly`, `/gamemode`, `/time`, `/weather`, `/kit`, `/msg` run through the dispatcher; a plugin command takes a vanilla name, as on Paper, ADR-023); SkinsRestorer 15.12.7 (with the NMS grant, offline) applies a stored skin at login and `/skin set` at run time, and the textures the server reads, the tab-list packets a second client receives and the messages match Paper apart from 2 documented differences, both from entity pairing (a stationary second client is paired with the player's entity only after a section change on Eris); LuckPerms 5.5.96 runs with no configuration (compatibility database, facade-only tier) and its scripted run (user and group permissions with inheritance, `/lp sync`, H2 storage) matches Paper build 133 with 0 differences, its answers for 18 `plugin.yml` default and child nodes (operator and non-operator, `/op`, `/deop`, `Player#setOp`, nodes added, changed and removed at run time) equal Paper's, a node it grants or revokes reaches the game's command check, its replies reach an operator and a non-operator and changes made with an operator online survive a restart, as on Paper (`/lp` argument tab completion matches Paper for the lines tried), and against a permission mod's answers LuckPerms wins where it has an explicit entry and the mod decides where it has none (the facade-only tier is a visibility boundary, not a security one) | `[##--------]`; GriefPrevention is no longer disabled when a panda, hoglin or polar bear is damaged (entity persistent data, ADR-019, `EntityDataProtectionDifferentialTest`) |
| spark profiler | Bundled (spark 1.10.124, ADR-021): `/spark` for TPS, MSPT, health and profiling, off with `[spark] enabled = false` in `eris.toml`; a spark mod in `mods/` wins and the bundled copy steps aside; plugins see its API and the Bukkit spark plugin is refused | `[##########]` |
| Plugin libraries | `libraries:` of `plugin.yml`, `loader:` of `paper-plugin.yml` (Maven Resolver, `JarLibrary`) and the MySQL and SQLite drivers Paper ships behave as on Paper in the differential tests; downloads go to `.eris/plugin-libraries/` (settings in `[libraries]` of `eris.toml`), Postgres is not shipped, as on Paper | `[########--]` |
| Permissions | Plugins and mods manage each other's permissions, any permission mod can plug in; every command node (mod and plugin) checked through the bridge; with plugins, vanilla commands follow Paper's permission defaults (operators get all of them, `/list` and `/random` close for non-operators) | `[########--]` |
| CraftBukkit | 30 of the 784 top-level class names of Paper present, compared by name against the pinned jar, among them `CraftServer`, `CraftWorld`, `CraftChunk`, the entity, block, item and inventory classes; how many are functional was not re-measured (`VanillaCommandWrapper` has only `getListener`) | `[#---------]` |
| NMS | Per-plugin NMS access decided automatically (a curated list of tested plugins, then a conservative scan of the jar; `nms-plugins` forces it, `nms-deny` blocks it, `nms-auto = false` turns it off, in `[plugins]` of `eris.toml`); Paper identity for tested jars only (`paper-identity`, `paper-identity-deny`, `paper-identity-auto`); Spigot-mapped plugins are remapped at load and reflective lookups (`Class`, `MethodHandles.Lookup`, method references, `defineClass` bytes) are mapped at run time as Paper does (L1, in progress) | `[##--------]` |
| Plugin messaging | `Player#sendPluginMessage`, `PluginMessageListener` and `PlayerRegisterChannelEvent` work through a raw payload the platform uses only where the game would discard the message (ADR-037; `BungeeCord` and `bungeecord:main` mapped as on Paper; the client brand can be listened for); PLAY phase only, a mod channel wins however the mod registers it; the proxy conversation matches Paper build 133 (D1), a real Velocity is not run yet | `[####------]` |
| Packets | In progress: ProtocolLib 5.3.0 enables, its chat and tab-list listeners and rewrites reach the client as on Paper; a real NeoForge client behind it is not tested, and its listeners see NeoForge's `auxiliary_light_data` play payload as a configuration packet (a ProtocolLib defect, ADR-018); Java newer than 21 needs no action; its world converter and world-key reads match Paper (ADR-012) | `[#####-----]` |
| Minecraft 26.1 | Not started | `[----------]` |

- One member is added to a game class: the public static `MinecraftServer#getServer()` accessor (ADR-018, an exception to the CraftBukkit-member rule of ADR-012 M5). ProtocolLib finds the server through it by reflection; it returns NeoForge's own `ServerLifecycleHooks.getCurrentServer()`, adds no field and changes no behaviour, and a member of the same signature added by a mod wins.
- ProtocolLib with the NMS grant finds `Level#world` and `Level#getWorld()`, which CraftBukkit adds and Eris does not, through its own reflective calls, rewritten to the facade (ADR-012); the game class is unchanged. `Field.get` and `Method.invoke` on those two members throw, and writing the field throws.
- With the NMS grant, direct calls of `getBukkitEntity`, `getWorld` and `getCraftServer` work through any game class and through subclasses in the plugin's own jar. Unlike Paper, `getBukkitEntity` answers null for an entity that is not in its world (an online player excepted), as for an entity a plugin creates and never adds (ADR-012).
- Known limit while a plugin with the NMS grant is enabled, in the configuration phase only: a packet sent from the network thread is handed to the server thread and sent later, so it is encoded after `send` has returned (ADR-018 E.4). A mod that releases or reuses a buffer inside its payload right after such a send works on NeoForge and breaks here.
- Stage 1 (phases F0–F4) is done: the single jar prepares and starts NeoForge 1.21.1 in-process with the Eris platform and loads basic Paper plugins.
- Parity with official NeoForge is checked by `:testkit:systemTest` on Windows and Linux; ATM10 runs are opt-in (`docs/BASELINE.md`).
- Performance budgets (zero allocation on idle hot paths, boot time and idle MSPT against official NeoForge) are gated nightly (`.github/workflows/nightly.yml`).
- Paper behaviour is compared against a pinned Paper 1.21.1 build with the same plugin jars (differential tests).

### Reflection remapping notes (plugin compatibility)

- Reflective lookups of Spigot-mapped plugins are mapped at run time as Paper does. Eris is a superset in three labelled cases, each turning a Paper `ClassNotFoundException` into a success: the 3-argument `Class.forName` and `ClassLoader.loadClass` (direct calls), and a `Class::forName` method reference that is invoked by code outside the plugin (Paper resolves through the first non-hidden caller frame, Eris through the loader of the class holding the reference).
- Classes that contain such calls gain private static synthetic members whose names start with `eris$reflect$` (`eris$reflect$forName`, `eris$reflect$defineClass$N`). They are visible to `getDeclaredMethods()` and `Method#isSynthetic()` is true, like javac's `lambda$` and `access$` members; Paper adds none. The prefix is reserved to Eris.

## Try it (development)

```
./gradlew build
mkdir server && cp distribution/build/libs/eris-1.21.1-*.jar server/ && cd server
java -jar eris-1.21.1-*.jar nogui      # first start downloads, installs and stops at the EULA
# read and accept the Minecraft EULA in eula.txt, then start again
java -jar eris-1.21.1-*.jar nogui
```

Drop Paper plugins (public API only) into `plugins/`. Console commands: `eris version`, `eris status`, `eris plugins`.

## Goals

- **Mod stability first.** Without plugins, an Eris server behaves like official NeoForge: same game behaviour, no new warnings or errors, same tick cost.
- **Performance.** Zero-cost hooks when no plugin is listening; budgets enforced by tests.
- **Paper plugins** through an implementation of the public Paper API, followed by a CraftBukkit layer and NMS access for the many plugins that need them.
- **Fast ports** to new game versions: everything version-specific lives in `versions/mc-<version>/`.

## Target

| | |
|---|---|
| Minecraft | 1.21.1 (next: 26.1) |
| Loader | NeoForge 21.1.x, pinned per release |
| Plugins | Paper API 1.21.1 |
| Java | 21 |

## Documentation

- [Compatibility progress](docs/PROGRESS.md): what works today and what is left.
- [Plugin roadmap](docs/PLUGIN-ROADMAP.md): Paper API, CraftBukkit and NMS plans.
- [Writing a permission mod for Eris](docs/PERMISSION-MODS.md).
- [Architecture](docs/ARCHITECTURE.md): the source of truth.
- [Architecture decision records](docs/adr/README.md).
- [Porting guide](docs/PORTING.md).
- [Contributor and agent rules](CLAUDE.md).

## Building

Requires JDK 21 (the Gradle wrapper downloads Gradle itself):

```
./gradlew build
```

## Legal

Eris is licensed under the [GNU General Public License v3.0](LICENSE).

Eris does not contain or redistribute Minecraft. The server jar downloads the official Minecraft server and NeoForge from their official sources on first start, and you must accept the [Minecraft EULA](https://aka.ms/MinecraftEULA) yourself. Eris is not affiliated with Mojang, Microsoft, NeoForged or PaperMC.

## Server files Eris owns

- `eris.toml`: every Eris setting, written with a comment above each key on the first start (ADR-032).
- `eris.toml.lock`: an empty file Eris locks while it edits `eris.toml`, so two writers never lose each other's change. Leave it in place; it is safe to ignore in version control.
