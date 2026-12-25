// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

/**
 * The explicit Mixin priority of the ADR-058 PvP hooks, below the default 1000 that mods use. A
 * higher priority of {@code @ModifyReturnValue} runs later ({@link ProtectionMixinPriority}), and a
 * plugin's world setting (Multiverse-Core sets PvP on in every world by default) must not override
 * a mod that refuses PvP: mods get the last word.
 */
final class PvpMixinPriority {

    static final int VALUE = 900;

    private PvpMixinPriority() {}
}
