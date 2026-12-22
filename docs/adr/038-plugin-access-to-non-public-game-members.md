# ADR-038: Access of granted plugins to game members that Paper made public

- Status: **Proposed** (design by `eris-architect`). Nothing here is implemented.
- Date: 2026-12-22
- Relates to: ADR-007 (`PluginClassTransformer` seam), ADR-011 (licence tiers), ADR-012 (facade, M5 shims), ADR-013 (NMS grant), ADR-017 (remap stage, reflection redirects), ADR-018 (A2: access transformers), ADR-024 (load-time rewrite), ADR-036 (automatic grant), ARCHITECTURE 4, 6.2, 8.3
- Evidence tags: **[verified]** measured, or read at the source, for this ADR; **[inferred]** not tested, verify during implementation.

## Context

DecentHolograms 2.10.2 loads on Eris with an NMS grant, then throws on every join and quit: `IllegalAccessError: ... tried to access private field net.minecraft.network.Connection.channel`. The field is public in Paper build 133. NMS plugins are compiled against Paper's or CraftBukkit's server, where many members are wider than in vanilla. NeoForge widens a different and smaller set.

### How large the gap is [verified]

Bytecode comparison of Paper build 133 (`paper-1.21.1.jar`) with the NeoForge 21.1.268 runtime: the official-name server jar, overlaid with `neoforge-21.1.268-server.jar`, plus NeoForge's `accesstransformer.cfg` and Eris's own. 6128 `net/minecraft` classes exist in both. Synthetic members are excluded.

| | Classes | Constructors | Fields | Methods |
|---|---|---|---|---|
| Wider on Paper than in vanilla | 27 | 18 | 502 | 344 |
| Of those, NeoForge is at least as wide | 8 | 6 | 14 | 10 |
| Wider on NeoForge than in vanilla (Eris's own lines included) | 29 | 141 | 90 | 104 |
| **Narrower on NeoForge than on Paper** | **19** | **18** | **490** | **334** |
| `final` on NeoForge, not on Paper | 1 | - | 44 | 3 |
| Only on Paper, public or protected | 56 (all nested) | 67 | 324 | 1300 |

- The gap row compares Paper with NeoForge directly, so it also counts a few members whose access is not a Paper change against vanilla. It is not row 1 minus row 2.
- Of the 44 final fields, 9 are public on NeoForge, so only a write to them fails.
- Of the 334 methods, 136 are private, 31 package-private and 167 protected on NeoForge.
- The three "final" methods belong to the record `ChunkStep` and look like a compiler difference **[inferred]**.
- The last row is a different problem: those members do not exist on NeoForge, so no access change helps.

### What real plugins need [verified, with limits]

38 distinct plugin jars were scanned (39 files, one FAWE jar twice): the investigation set, which includes every plugin pinned in `local/cache/service-plugins`. Spigot-mapped jars were read through the same `reobf.tiny` the remapper uses. Only code that can run on 1.21.1 is counted: for versioned adapters, the newest one not above 1.21.1, chosen by package or class name.

**39 distinct members** exist on NeoForge, are inaccessible there and are accessible on Paper. They come from 12 distinct jars of 9 plugins.

| Plugin | Inaccessible members | Paper-only members still missing |
|---|---|---|
| DecentHolograms 2.10.2 | 1 (`Connection.channel`) | 0 |
| FancyNpcs 2.9.2.334 | 21 | 12 |
| FastAsyncWorldEdit 2.16.3 / 2.12.2 | 10 / 9 | 36 / 30 |
| Axiom 6.0.1 | 5 | 11 |
| dynmap 3.7-beta-8 | 3 | 2 |
| WorldEdit 7.3.6, 7.3.9, 7.3.10-beta-01 | 2 | 9 |
| TAB 6.3.0 | 2 | 3 |
| ImageFrame 2026.1.7 | 2 | 2 |
| squaremap 1.3.2 | 1 | 7 |
| FancyHolograms 2.9.1.174 | 0 | 3 |

- Shapes: instance and static field reads, two instance field writes (one, `Player.gameProfile`, is final on NeoForge), private, package-private and protected method calls, and one private constructor (`ClientboundBlockEntityDataPacket`, FAWE 2.16.3).
- Not needed by any scanned jar: a write to a field that is public but final on NeoForge, a class that is not public, an override of a private or package-private method, a `super(...)` call to a private constructor, a method reference to such a member, a class file older than version 51 at such a site, or a non-public type in the member's descriptor.
- Paper-only: 58 distinct members, 56 after removing two that Eris already serves (`MinecraftServer.getServer()`, ADR-018; `teleport(Location)`, ADR-012 M5). They keep going through ADR-012.
- Reflection with a constant class and name: `getDeclaredField` or `getDeclaredMethod` reaches 3 non-public members (FAWE). `getField` or `getMethod` reaches none. Names or classes computed at run time are invisible to the scan.

## Options

**(a) Curated access transformer for the members plugins use.** Simple and fast. But it changes the game for every mod, also on a server without plugins, and each new plugin that needs a new member fails until the next Eris release. Rejected as the general answer. It remains the tool for a non-public *class* (Decision 7).

**(b) Access transformer for everything Paper widened.** Rejected. ARCHITECTURE 8.3 forbids broad access transformers, for reasons that were measured on ATM10 (468 mod jars, 634 with nested jars) **[verified]**:
  - *Accidental overrides.* 7 classes from 5 mods declare a non-private instance method with the same name and descriptor as one of 6 private or package-private methods on the list: Productive Bees (`Bee.setHasStung`, `setHasNectar`), Ad Astra (`Creeper.explodeCreeper`), Enderman Overhaul, L_Ender's Cataclysm and Draconic Evolution. These are unrelated methods today. Once the game method is public, the mod's method can override it and change game behaviour **[the behaviour change is inferred]**.
  - *Mixin.* An `@Overwrite` that is narrower than its target throws `InvalidMixinException` unless the mod's config sets `conformVisibility` (read in `MixinPreProcessorStandard#conformVisibility`). ModernFix overwrites `Biome.getTemperature`, which is on the list; it survives only because it sets that flag. `@Shadow`, `@Accessor` and `@Invoker` on a widened member are not a known problem **[inferred]**.
  - *Reflection filters.* Code that selects members by modifier sees a different class.
  - *Licence.* The list would be derived from Paper and CraftBukkit access files. Eris is GPL-3.0, so this may be possible, but it needs its own provenance ruling under ADR-011.

**(c) Rewrite only the plugin's bytecode, from a list of known members.** Mods and the game stay untouched, but the list has the same release problem as (a).

**(d) Rewrite only the plugin's bytecode, with no list (chosen).** As (c), but the rewriter looks at the game class itself: if the member exists but the plugin may not use it that way, the access goes through a method handle.

## Decision

Option (d). For a plugin that holds the full NMS grant, a load-time transformer replaces each access that NeoForge's class would refuse with an `invokedynamic` that links once to that member.

1. **When a site is rewritten.** The owner resolves to a `net/minecraft/` class, the member is found by the JVM's own lookup order (class, superclasses, interfaces), and either it is not public or the site is a `putfield` on a final instance field. Nothing is compared with Paper, so no Paper-derived list exists in the repository or the jar.
   - This also covers members that Paper keeps private. A plugin compiled against Paper has no such access, and a granted plugin can already reach them by reflection.
   - A protected member stays a direct access when the site's owner is the class being transformed, which is always legal. Otherwise it is rewritten, even in a subclass: the verifier rejects a whole class that uses a protected member through a receiver of another type.
   - If the owner is the class being transformed, its own members are checked first, then its superclass. Any other plugin class as owner is left unchanged, because the index reads only game classes. The scan found no such site.
   - `com.mojang.*` is excluded: no plugin needs it, and Brigadier internals are off limits (CLAUDE.md).
2. **Which bytes are read.** `GameClassBytes` (ADR-017 Amendment B) returns the class before access transformers and Mixins are applied **[inferred]**. A member widened later is then rewritten needlessly, which is harmless. A member added by a Mixin is not found and stays a direct call, which is correct.
3. **Linking.** The bootstrap method is a public static method in the plugin layer, like `SpigotReflection`. It loads the owner through the calling class's own loader, so the ADR-013 grant still decides visibility. It refuses owners outside `net.minecraft`, finds the declared member, calls `setAccessible(true)` and returns a `ConstantCallSite`. This is public JDK API on game classes, not on loader internals. A member that is missing at link time throws `NoSuchFieldError` or `NoSuchMethodError`, as a direct access would.
4. **Shapes.**

   | Original | Rewritten |
   |---|---|
   | `getfield`, `putfield`, `invokevirtual`, `invokeinterface` | `invokedynamic` with the receiver as first argument; virtual dispatch is kept |
   | `getstatic`, `putstatic`, `invokestatic` | `invokedynamic` with the same operands |
   | `putfield` on a final instance field | same; reflection allows it for normal classes |
   | `new`, `dup`, arguments, `invokespecial <init>` | the call becomes a factory; `dup_x2`, `pop`, `pop2` drop the two unused references |
   | method reference (`Conn::hidden`) | the handle points to a private synthetic bridge in the plugin class |

   Left unchanged: `putstatic` on a static final field, `super(...)`, `super.method()`, any other constructor layout, and class files older than version 51.
5. **Order and failure.** It runs last, after `NmsShimRewriter`. The two never match the same site: shims handle members that do not exist, this handles members that do. A class that cannot be processed is defined unchanged with one ERROR (ADR-012 M5 rule 4). A second pass changes nothing.
6. **Reflection by the plugin.**
   - `getDeclaredField` or `getDeclaredMethod` with `setAccessible(true)` needs no work: the game module is automatic, so its packages are open (see "Still to verify").
   - `getField` and `getMethod` on a member that is public only on Paper keep failing, as does `getDeclaredField` without `setAccessible`. No scanned plugin is known to need it. A general fallback would make lookups succeed that fail on Paper, and plugins use failed lookups to detect versions. If a real plugin needs one, add a row for that member in `SpigotReflection`, with evidence.
7. **Non-public classes.** A call site cannot name a class the plugin may not access, so the 19 classes Paper widened are not covered. If a real plugin needs one, add a single access transformer line for that class, as ADR-022 did for `ChunkMap$TrackedEntity`.

### Prototype [verified on JDK 21.0.5, outside the repository]

- A toy game jar was loaded as an automatic module, and a plugin compiled against its public variant was run against the private one. Unmodified it failed with `IllegalAccessError`. Rewritten, it printed the same output as against the public variant for every shape of item 4 except `invokeinterface`, which was not exercised, and exceptions thrown by the game method arrived unwrapped. A non-public class in a descriptor failed, which confirms item 7.
- A field read through the call site cost the same as a direct read in a simple timing loop (0.34 against 0.39 ns; not JMH).
- Rewriting whole jars against the real game classes:

| Jar | Classes | Mention `net/minecraft/` | Sites | Game classes read | Time |
|---|---|---|---|---|---|
| FAWE 2.16.3 | 3747 | 793 | 239 | 213 (3.1 MB) | 195 to 257 ms |
| FancyNpcs | 4557 | 372 | 216 | 182 (2.8 MB) | 65 ms |
| squaremap | 4263 | 82 | 2 | 94 (1.9 MB) | 47 to 66 ms |
| Axiom | 895 | 98 | 7 | 137 (2.6 MB) | 29 to 39 ms |

These counts include adapters for other game versions. A server only pays for classes it loads.

## Cost

- **No plugins, or no granted plugin:** zero. The transformer is not installed, no game class is read and nothing changes for mods.
- **Granted plugin:** one byte scan per class; a class that mentions `net/minecraft/` is parsed; each game class involved is read once and parsed without its method code. Budget: under 300 ms in total for a FAWE-sized jar and under 4 MB for the member index, both to be measured in the implementation.
- **Per call:** none expected after the JIT compiles the site.

## Work per module

| Module | Owner | Work |
|---|---|---|
| `versions/mc-1.21.1/paper` | `paper-plugin-engineer` | `GameMemberIndex` (names, descriptors and access flags from `GameClassBytes`; thread-safe, no locks held while reading). `NmsAccessRewriter` (items 1, 4, 5). `NmsMemberAccess` (public bootstrap, item 3). Add it as the fourth transformer in `PluginTransformers`. No Minecraft type, only strings |
| same, wiring | `paper-plugin-engineer` | `PaperPluginHost#nmsGranted` is set only by `remapStage(...)`, and `PaperBinding#mappings` returns before that call when `remap-spigot = false`. Set the grant predicate and `GameClassBytes` whenever NMS access exists. This also fixes `NmsShimRewriter`, which is off in that configuration today |
| `versions/mc-1.21.1/craftbukkit` | `paper-plugin-engineer` | Add `org.bukkit.craftbukkit.CraftEquipmentSlot#getNMS(EquipmentSlot)`. DecentHolograms' 1.21.1 adapter calls it in `EntityPacketsBuilder`, and the facade has no such class. Without it, hologram lines that show an item or a head on an entity fail next |
| `test-plugins`, compat database | `paper-plugin-engineer` | Pin DecentHolograms 2.10.2 (sha256 `99bc2b7b0af7846cc45d5800ea0acfae6846d479e048b8e5995c5afa53df27be`; record its source URL) and add its ADR-036 entry once the differential passes (rule 3a) |
| `testkit` | `stability-perf-engineer` | The acceptance differential and the measurements below |
| `plugin-runtime`, `bridge-api`, `platform`, `boot`, `bootstrap*`, `ReleaseManifest` | - | No change |

`docs/ARCHITECTURE.md`, `docs/PLUGIN-ROADMAP.md` and the README compatibility table are updated when this ADR is accepted and implemented.

## Tests

1. **Unit** (`versions/mc-1.21.1/paper`, synthetic game classes in a wide and a narrow variant): every row of item 4, including `long` and `double` operands, a constructor with a conditional argument and one whose result is discarded; virtual dispatch to a subclass; a protected member through another receiver type, and one through the class itself with a non-public type in its descriptor (must stay direct); a write to a public final field; a plugin class that declares the same name; each "left unchanged" case; second pass returns the same array; an unreadable class; a bootstrap call with a foreign owner is refused.
2. **Isolation:** without a grant, and in the facade-only tier, the transformer is absent.
3. **GameTest:** a granted fixture reads `Connection.channel`, writes `Player.gameProfile` on a throwaway player and calls a private method on the real, Mixin-applied classes.
4. **Wiring:** a Mojang-mapped granted plugin with `remap-spigot = false` is rewritten.
5. **Acceptance, on real servers:** `DecentHologramsDifferentialTest` runs Paper build 133 and Eris with the pinned jar and nothing configured. A client joins, a hologram with a text line, an item line and a head line is created, one line is edited, the client leaves and rejoins. Required: the client receives the same spawn, metadata, equipment and remove packets on both servers (entity ids normalised), and neither log has an `IllegalAccessError` or other plugin exception. One manual look with a real client confirms the hologram is visible.
6. **Regression:** `ParityTest` and `MixinAuditTest` unchanged; the SkinsRestorer and ProtocolLib tests stay green.

## Consequences

- DecentHolograms loses its known access failure, and it is the only one of the nine with no Paper-only game member left. The other eight plugins lose their access errors but still need the ADR-012 members in the table before they work fully. This ADR does not claim them as compatible.
- WorldEdit and FAWE keep their `off` verdict (ADR-036), so nothing changes for them now.
- A granted plugin can write private game state by mistake. That risk already comes with the grant (ADR-012); this makes it behave as on Paper.
- The rewritten call appears as a method-handle frame in some stack traces.
- Later JDKs restrict writes to final fields. Eris runs on Java 21; recheck for 26.1.

## Not supported

Paper-only members (ADR-012 shims); non-public classes; overriding a private or package-private game method; `super(...)` to a non-public constructor; a non-public member reached through another plugin class as the site's owner; writes to static final fields; `getField` or `getMethod` on such members; classes a plugin defines at run time or loads from its own nested or downloaded jars.

## Owner choice

**Should any non-public game member be reachable by a granted plugin, or only members on a reviewed list?** Default and recommendation: any. A list would add a release per plugin and no protection, because the same plugin can already use reflection.

## Still to verify

- Linking on a running server with the real game classes. That the game module is open is read from bytecode: FML's `ProductionServerProvider` builds the game jar with `ModJarMetadata`, whose descriptor is an automatic module. The existing GameTest helper `ExperienceOrbs` calls `setAccessible` on the private `ExperienceOrb.count`, but in the development layout. The prototype used a toy module.
- That `GameClassBytes` returns NeoForge's patched class and not the unpatched one when both jars hold it.
- Every other call of DecentHolograms' adapter at run time: only its static references were checked.
