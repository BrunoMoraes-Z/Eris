// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

/**
 * The explicit Mixin priority of the ADR-039 world-protection hooks, above the default 1000 that
 * mods use (Supplementaries wraps the fire spread {@code setBlock} at 1000).
 *
 * <p>What the priority does depends on the injector, seen with probe Mixins of a lower and a higher
 * priority ({@code FireGameTests#spreadWrapOrder}, {@code #valueHooksRunInPriorityOrder}):
 *
 * <ul>
 *   <li>{@code @WrapWithCondition} is decided before any {@code @WrapOperation} of the same call is
 *       entered, whatever the priorities, so a refused call runs no mod wrapper.
 *   <li>{@code @ModifyReturnValue}: the higher priority runs later, so Eris has the last word.
 *   <li>{@code @ModifyExpressionValue}: the higher priority runs <em>earlier</em>. Those hooks
 *       therefore also set {@link #VALUE_ORDER}, which applies them before the hooks of mods (the
 *       default order is 1000), so they run after them and a mod cannot turn a refusal back into a
 *       "yes".
 * </ul>
 */
final class ProtectionMixinPriority {

    static final int VALUE = 1_000_000;

    /** The injector {@code order} of the Eris {@code @ModifyExpressionValue} hooks. */
    static final int VALUE_ORDER = 100;

    private ProtectionMixinPriority() {}
}
