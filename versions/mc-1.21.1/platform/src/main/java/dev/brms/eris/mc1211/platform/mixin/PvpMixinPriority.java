// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

/**
 * The explicit Mixin priority of the ADR-058 PvP hooks, below the default 1000 that mods use. A
 * higher priority of {@code @ModifyReturnValue} runs later ({@link ProtectionMixinPriority}), so a
 * mod that changes what {@code ServerPlayer#isPvpAllowed} answers gets the last word over a
 * plugin's world setting. A mod that refuses PvP through {@code
 * MinecraftServer#setPvpAllowed/isPvpAllowed} does not: the hooked method asks the server there,
 * and a plugin's per-level value replaces the answer (Multiverse-Core sets PvP on in every world by
 * default).
 */
final class PvpMixinPriority {

    static final int VALUE = 900;

    private PvpMixinPriority() {}
}
