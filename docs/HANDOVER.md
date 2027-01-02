# Open work at the pause of 2027-01-02

What was unfinished when work stopped, the errors found and the next step of each track. Delete an entry when its branch lands, and this file when it is empty. Every branch below is on the remote.

## Ready but for a measurement

- **`feature/ev-h1-physics`** (`BlockPhysicsEvent`, and a faster call of every event handler). Reviewed and verified. Owed before it lands, with nothing else running: two repetitions of `PhysicsPerfTest` (about 21 minutes each) and `TestPackPhysicsPerfTest` with WorldGuard. Commands: ADR-071, "Owed before H1 lands". One run so far, milliseconds per tick in a very heavy redstone scene with no listener, an empty one and WorldGuard: Paper 10.7, 11.0, 14.1; Eris 9.1, 15.3, 18.1. The owner decided on 2027-01-02: no switch in `eris.toml` (ADR-071, choice 4), so that a protection cannot be lost by it. `.claude/agents/paper-plugin-engineer.md` line 16 still says `LambdaMetafactory`.

## Needs a test or a review

- **`feature/ev-e6-beacon`** (beacon and container lock events). Tests green after a hang and a duplication at a chunk unload were fixed. **Open risk, test it first:** with only a beacon listener, a handler that reads a neighbour chunk at every deactivation may keep the departing chunk loading and unloading for ever. If so, apply track K's throttle (`askedUnloads`, `hold`). `isLocked` and `getLock` still throw for vanilla containers and need a contract (key `Lock` in `blockEntityData`). Then review.
- **`fix/listener-reads`** (entity reads that answer instead of throwing). The review's two blocking points are fixed: an invented arrow, trident or falling block made plugins lose or double items, so those reads throw again. Needs a short second review: creeper ignited and fuse, the TNT cart, "can be picked up", item health, and the neutral values already on main (villager profession, fish colours).

## Work in progress

- **`feature/close-reasons`** (why a window was closed; a close on teleport). GameTests and unit tests pass. `DeathCloseDifferentialTest` fails in 2 of 10 new rows: a plugin opens a chest's inventory and the block is removed (Paper does not close, Eris closes with `CANT_USE`); a disconnect with a plugin window open (Paper `CANT_USE`, Eris `DISCONNECT`). Check `checkReachable` and the disconnect path in the Paper jar, then fix or document. Merge main first.
- **`feature/api-b1-player-state`** (38 player methods, ADR-072 piece B1). All written. Not run: two test fixes, the new case of `PlayerStateDifferentialTest`, `MixinAuditTest`. Next: `spotlessCheck`, platform and paper tests, scope `players,blocks`, both system tests; then review.
- **`feature/api-c2-server`** (37 server methods, piece C2). All written, nothing verified. The last run stopped in `paper:compileJava` on `-Werror` (raw types in `ErisServer`, removal warnings on `DataPackManager`); the suppressions were added afterwards and not run. Next: platform, paper and craftbukkit tests, `ServerApiGameTests`, `ServerHookGameTests`, `ServerEventDifferentialTest`, `MixinAuditTest`; then review.
- **`fix/dispenser-rocket`** (a question, not a known fault). In a WorldGuard fixture a dispenser with a rocket fired on Paper and not on Eris within 8 ticks. Not reproduced: in a GameTest it fires. The differential probe is not valid yet, because Paper does not fire in it either. Next: copy the first fixture exactly (stone platform, dispenser at y=209) until Paper fires, record ticks and chunk state for 40 ticks, then add WorldGuard.

## Designed, not implemented

- **`feature/api-entity-batch`** (ADR-072): contracts for 348 methods in 11 pieces, and Amendment A with pieces D1 to D3 for true reads of entity contents. D1 (arrows, tridents, falling blocks, dropped items) comes first. B1 and C2 stand on this branch.
- **Recipes registered by plugins** need an ADR. Notes: `addRecipe` appends and a known key throws `IllegalStateException`; clients hear only through `updateRecipes` or the resend flag. Direction: an overlay applied with the public `RecipeManager#replaceRecipes`, one rebuild per batch, applied again after a reload through `AddReloadListenerEvent`, no Mixin. To verify: mods that react only to `OnDatapackSyncEvent`. **Decided by the owner (2027-01-02): as on Paper.** Plugins can add and remove recipes, and a reload drops what they added until they add it again, for example on `ServerResourcesReloadedEvent`. In build 133 (`javap`) `RecipeManager#apply` builds new tables from the data packs only, nothing adds the recipes of plugins again, and `resetRecipes` is that same reload. So the overlay above is not applied again after a reload.
  - **Recipes of mods and of KubeJS must survive.** Servers change recipes with KubeJS scripts. Every write of a plugin starts from the table as it stands now, after the mods and KubeJS have changed it, and changes only the keys it names; it never rebuilds from the data packs. After a reload the scripts' changes are there again and only the plugins' are gone.
  - **Order after a reload:** the event plugins add their recipes on comes after the mods and KubeJS are done, or their recipes would be overwritten. [to verify] how KubeJS for 1.21.1 hooks the recipe load; it is not in the 76 mod test pack, so a test server with it is needed, with a script that adds, changes and removes recipes.
  - **Same result or same key:** a plugin that names a key of KubeJS or a mod removes that recipe, as the owner wants; adding a known key fails as on Paper.
  - **Decided by the owner (2027-01-02):** `clearRecipes` removes the game's own recipes and those of plugins and spares those of mods and KubeJS (Paper empties the whole table); they go only when a plugin names them one by one. A difference to document.
- **Block state and item meta reads** need an ADR. Notes: extend `blockEntityData`, but read and write single fields, because today's write saves and reloads the whole block entity with its items. Item meta needs no contract and can start first.

- **NMS for plugins** stays a goal (owner, 2027-01-02), with no list of plugins to aim at. Next: the report tool that lists, per jar, the CraftBukkit and NMS members that are present, missing, shimmed or not accessible, run on public plugins that use NMS; then the gaps it shows.

## Event tracks left (ADR-071)

E3 (slime, turtle, witch), E4 (dragon, piglin, villager), E5 (other mob states), R2, H2 (redstone), H3, H4 and CH (chat). Pieces G4, G6 and G9 of the gaps; G6 is in the beacon branch.

## Also open

- `TradeStationDifferentialTest` failed once on 2027-01-02 and passed when repeated on the same commit. On Eris the client's click did not open the anvil in two cases (`anvil-watch`, `anvil-cancel`) and the stonecutter in one (`cutter-watch`), and the anvil block was gone (`AIR`) at the end of the two; the cases after them worked, with no error in the log. Why the block was gone is not explained: look there first if it fails again (does the anvil fall, is the chunk or the player's position late?).
- The full regression has not run since before 2026-12-31.
- Hooks already on main were not all checked for asking inside a walk of a live list (a handler that sends a player to another world stopped the server in one new track).
- Side by side runs of the two servers of a differential were written and never tried, for lack of free memory, and are not on main.
- If FastAsyncWorldEdit is ever supported, the limit on large tags as patterns (ADR-029, A6) is part of its acceptance.
