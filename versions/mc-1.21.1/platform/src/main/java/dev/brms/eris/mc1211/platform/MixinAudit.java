// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Records which Eris Mixins Mixin actually applied, so {@code /eris status} and tests can prove the
 * chain works. Written by the Mixin config plugin at class-transform time, never by a hook.
 */
public final class MixinAudit {

    private static final Set<String> APPLIED = ConcurrentHashMap.newKeySet();

    private MixinAudit() {}

    /** Records that {@code mixinClass} was applied to {@code targetClass}. */
    public static void applied(String targetClass, String mixinClass) {
        APPLIED.add(simple(mixinClass) + " -> " + targetClass);
    }

    /** Whether at least one application of {@code mixinSimpleName} was recorded. */
    public static boolean isApplied(String mixinSimpleName) {
        return APPLIED.stream().anyMatch(entry -> entry.startsWith(mixinSimpleName + " -> "));
    }

    /** One-line summary for {@code /eris status}. */
    static String describe() {
        return "mixins applied: " + new TreeSet<>(APPLIED);
    }

    private static String simple(String className) {
        return className.substring(className.lastIndexOf('.') + 1);
    }
}
