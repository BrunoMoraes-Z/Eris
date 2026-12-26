// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

/**
 * The explicit priority of the ADR-057 horse hooks. They change a value the game computes, and for
 * {@code @ModifyReturnValue} the lower priority runs earlier, so a value below the default 1000
 * leaves mods the last word.
 */
final class HorseMixinPriority {

    static final int VALUE = 900;

    private HorseMixinPriority() {}
}
