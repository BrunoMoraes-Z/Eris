// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

/**
 * The explicit priority of the ADR-057 minecart movement hooks. They change a value the game
 * computes, and mods keep the last word over it, so Eris runs before the hooks of mods. The two
 * velocity hooks depend on that: they replace the value instead of scaling it.
 *
 * <p>The two injectors order differently ({@link ProtectionMixinPriority}): for
 * {@code @ModifyReturnValue} the lower priority runs earlier, hence {@link #VALUE} below the
 * default 1000. For {@code @ModifyExpressionValue} what is applied later runs earlier, hence {@link
 * #VALUE_ORDER} above the default 1000.
 */
final class MinecartMixinPriority {

    static final int VALUE = 900;

    /** The injector {@code order} of the {@code @ModifyExpressionValue} hooks. */
    static final int VALUE_ORDER = 1100;

    private MinecartMixinPriority() {}
}
