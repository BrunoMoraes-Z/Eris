# ADR-013: Plugin class visibility of Minecraft (amends ADR-007)

- Status: proposed (design from `eris-architect`; the "NMS early" priority is user-decided, see ADR-012)
- Date: 2026-12-19
- Amends: ADR-007 (plugin layer sees only `bridge`, `plugin`, JDK)

## Context

ADR-007 keeps Minecraft invisible to the plugin layer, which protects mod stability. ADR-012 needs plugin code to call `net.minecraft.*` through `getHandle()`. Roadmap guard-rail G4 already proposes a `ParentPolicy` object in `PluginLayerLoader`.

## Decision

1. Default unchanged: a plugin cannot load `net.minecraft.*`, `com.mojang.*`, `io.netty.*`, Guava or Gson from the game layer.
2. A **per-plugin NMS grant**, set in `eris.toml` (`[nms] plugins = ["WorldEdit", ...]`; format to be added to ADR-003) or by a future plugin manifest key, adds an allow-list overlay to that plugin's class loader only: `net.minecraft.*`, `com.mojang.authlib/brigadier/datafixers/serialization`, `io.netty.*`, `it.unimi.dsi.fastutil.*`; `com.google.*` only if the Guava/Gson spike (below) says it is safe.
3. Delegation target: the class loader of a platform class, obtained with `Class#getClassLoader()` (public API). No reflection on ModLauncher/FML (CLAUDE.md rule).
4. Optional auto-grant list shipped for well-known plugins (WorldEdit, ProtocolLib, SkinsRestorer) is off by default; the server owner confirms.
5. Log one line at enable for each granted plugin.

## Consequences

- ADR-007's guarantee remains the default; the grant is explicit and auditable.
- Needs a spike (N1): two copies of Guava/Gson (layer and FML). Mitigation sketched in roadmap 4.4.
- Verify before accepting: that plugin-visible Minecraft classes are the transformed (Mixin-applied) ones; Netty handler names on NeoForge (ADR-018).
