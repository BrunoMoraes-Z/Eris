# ADR-024: Legacy API class rewrite (classes that became interfaces)

- Status: accepted (architect, M4 slice 2, with the failure policy, the switch and the status changes below)
- Date: 2026-12-20
- Relates to: ADR-007 (the `PluginClassTransformer` seam), ADR-011 (tier C, licences), ADR-017 (reserved: the Spigot-mapping remapper, a different and later transformer)

Evidence tags: **[verified]** read in the pinned Paper build 133 jar (`local/systemtest/paper-base/versions/1.21.1/paper-1.21.1.jar`, `javap -c -p`) or in the paper-api 1.21.1 jar, at the coordinator's request for this ADR; no Paper source text was copied and the rewriter below was written from the JVM specification and the observed behaviour only.

## Context

Plugins built against Minecraft 1.20.6 or older call `InventoryView` with `invokevirtual`, because it was an abstract class. In 1.21 it is an interface, so the first call fails with `IncompatibleClassChangeError`. ChestShop 3.12.2 (`PlayerTeleport`, `InventoryView#getTopInventory`) fails this way on Eris and its teleport handler stops working. EssentialsX 2.21.0 is already compiled against the interfaces (`InterfaceMethod` in `javap`) except for one class that needs the same treatment.

How Paper build 133 handles it **[verified]**:

- `Bukkit.getUnsafe().processClass(PluginDescriptionFile, String path, byte[] classBytes)` is called by `org.bukkit.plugin.java.PluginClassLoader` for every class it defines; `CraftMagicNumbers#processClass` runs `org.bukkit.craftbukkit.util.Commodore#convert(bytes, pluginName, ApiVersion, activeCompatibilities)` on it (an exception is logged at SEVERE and the original bytes are used). Only the `Paper.DisableOldApiSupport` switch (`DISABLE_OLD_API_SUPPORT`) turns the rewrite off; the plugin's `api-version` does not gate the interface rewrite (it gates other rules, such as material renames).
- `Commodore` has a static table `CLASS_TO_INTERFACE`: `org/bukkit/inventory/InventoryView` maps to `org/bukkit/craftbukkit/inventory/CraftAbstractInventoryView` (an abstract class implementing `InventoryView`), and `Villager$Type`, `Villager$Profession`, `Frog$Variant`, `Cat$Type`, `MapCursor$Type` and `block/banner/PatternType` map to the marker `NOP` (they were enums and are interfaces now).
- For a method call whose owner is in the table: `INVOKESPECIAL` (and the method handle kind `H_INVOKESPECIAL`) gets the replacement class as owner; `INVOKEVIRTUAL` becomes `INVOKEINTERFACE`, `H_INVOKEVIRTUAL` becomes `H_INVOKEINTERFACE`, and the interface flag is set. The class visitor also swaps the superclass of a class that extends an owner of the table. Static calls of the old enums (`values`, `valueOf`) are rerouted by separate reroute rules that are not part of this ADR.
- Paper keeps the rewritten bytes only in memory and runs the rewrite on every class load. It has no cache for it (`PluginRemapper` and `RemappedPluginIndex`, which cache Spigot-mapped plugin jars on disk, never call `Commodore`).
- Paper's `CraftAbstractInventoryView` implements `setItem/getItem/setCursor/getCursor/getInventory/convertSlot/getSlotType/close/countSlots/setProperty` on top of the subclass's `getTopInventory/getBottomInventory/getPlayer/getType`.

## Options

1. Rewrite at class load in the plugin class loader, through the existing `PluginClassTransformer` seam (chosen).
2. Rewrite a plugin jar once and keep the result on disk (Paper's remapper approach for Spigot-mapped plugins).
3. Provide a compatibility shim class named `org.bukkit.inventory.InventoryView`. Impossible: the paper-api class of that name is an interface and the plugin layer has exactly one.

## Decision

Option 1, in `versions/mc-1.21.1/paper` as `LegacyApiRewriter` (a `PluginClassTransformer`), installed by `PaperPluginHost` for every plugin loader. Scope differs from Paper in one respect: Paper runs `Commodore` only for `plugin.yml` plugins (`org.bukkit.plugin.java.PluginClassLoader` calls `UnsafeValues#processClass`; the loader of `paper-plugin.yml` plugins, `PaperClassloaderBytecodeModifier`, runs only the reflection remapper), while Eris rewrites both descriptor kinds; a `paper-plugin.yml` plugin built before 1.21 therefore works on Eris and not on Paper, which is harmless. It knows `org.bukkit` names, so it does not belong in `plugin-runtime`.

**Which call sites.** For every owner of the table (`InventoryView` and the six enum-to-interface types of 1.21):

- `invokevirtual` becomes `invokeinterface` (interface flag set); method handles of kind `H_INVOKEVIRTUAL` in the bootstrap arguments of an `invokedynamic` (method references and lambdas) become `H_INVOKEINTERFACE`.
- For `InventoryView` only: `extends InventoryView` becomes `extends dev.brms.eris.mc1211.paper.ErisAbstractInventoryView`, and `invokespecial` on it (constructor and `super.method()` calls) and `H_INVOKESPECIAL` handles take that class as owner. This is the Eris counterpart of `CraftAbstractInventoryView`; it lives in the plugin layer, so every plugin loader sees it. Known difference: its `getSlotType` is `CONTAINER` or `QUICKBAR`, where Paper refines the type per inventory.
- The same transformer backs `UnsafeValues#processClass`, so a plugin that calls it gets the same bytes.
- Not rewritten: static calls of the old enums, `getstatic` constants (they resolve on an interface), and anything else Paper's reroute rules handle (materials, field renames, `EnumEvil`). Those need their own decision when a target plugin needs them.

**Where, and safety.** The rewrite runs in the plugin's own `PluginClassLoader.findClass`, on the bytes of the plugin's jar only. Mod classes, the plugin layer and the JDK never pass through it. A `RuntimeException` from the rewrite (a class file ASM cannot read) is handled as Paper does (`CraftMagicNumbers#processClass`): one SEVERE log line per plugin and class, naming both, and the class is defined with its original bytes (`LegacyApiRewriter#forPlugin`). A class that needs the rewrite then fails later with the `IncompatibleClassChangeError`, but only when that code runs.

**Switch.** Paper turns the whole old-API support off with `-Dpaper.disableOldApiSupport=true` (the constant `DISABLE_OLD_API_SUPPORT` in `CraftMagicNumbers`, build 133). Eris honours the same property and adds `[plugins] legacy-api-rewrite = true|false` in `eris.toml` (default true), read by the Paper binding beside the plugins directory; off installs the identity transformer, so the plain `URLClassLoader` path is used, and one INFO line says so.

**Seam parity.** With a real transformer, `findClass` no longer takes the `URLClassLoader` path for any class, so it must define the same things. It already defined the code source (jar URL, no signers: plugin jars are not signed). It now also defines the package from the jar manifest (`definePackage(name, manifest, jarUrl)`, as `URLClassLoader` does), so `Package#getImplementationVersion` and sealing behave the same. Covered by `LegacyApiRewriterTest` (manifest and code source through a loader that uses the rewriter).

**ASM.** `org.ow2.asm:asm:9.7.1` (BSD-3-Clause, GPL-3.0 compatible; checked in the artifact's pom). paper-api 1.21.1 already depends on `asm`, `asm-commons` and `asm-tree` 9.7.1, so the plugin layer already holds them (the layer is the paper binding's runtime class path); Eris declares `asm` as an explicit `implementation` dependency pinned to that version so the layer keeps one copy. NeoForge's own ASM (modlauncher, game layer) is not used: the gate does not delegate `org.objectweb.asm` and it must not, since plugins would then see the loader's copy. ASM 9.7.1 reads class files up to Java 23; a newer class file could not be loaded by the runtime anyway (Java 21).

**Cost and no cache.** The rewriter first scans the class bytes for the `org/bukkit/` owner names (one pass, no allocation) and returns the same array when none occurs; only a class that mentions an owner goes through ASM, and the same array is returned again when the pass changed nothing. No frame computation (`COMPUTE_FRAMES` would call `getCommonSuperClass`, which loads classes from inside `defineClass`; changing the opcode does not change the stack). Measured on the target jars (all classes, single thread, warm; `LegacyApiRewriter#transform` over every class entry): ChestShop 1010 classes, 2 prefilter hits, 1 changed, 5 ms; EssentialsX 2068 classes, 33 hits, 1 changed, 15 ms (22 ms cold); GriefPrevention 120 classes, 1 ms; Vault and PlaceholderAPI under 3 ms. A boot cache would cost more in code and risk (invalidation, file locks on Windows) than the milliseconds it saves, and Paper has none either. Without plugins nothing of this runs.

## Consequences

- ChestShop's teleport listener loads. Plugins built before 1.21 that call `InventoryView` work; plugins that extend it get the Eris base class.
- An extra layer-visible class (`ErisAbstractInventoryView`), public because the plugin's rewritten subclass links to it.
- `PluginClassLoader` now defines packages from the manifest on the transformer path.
- Tests: `LegacyApiRewriterTest` (synthetic class files built the pre-1.21 way fail with `IncompatibleClassChangeError` unrewritten and work rewritten: invokevirtual, method reference, subclass with super call; identity of unchanged classes; every owner is an interface in the shipped paper-api; a real ChestShop class; loader parity) and the protection differential.
- Open: the rewrite of the static members of the six enum types, and the other Paper compatibility rules, when a plugin on the target list needs them.
