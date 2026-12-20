// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.Tri;

/**
 * The rule that turns the value of a {@code PermissionAPI} handler into a bridge answer (ADR-014
 * Amendment B). No Minecraft types, so it is unit-tested directly.
 */
final class NodeAnswers {

    private NodeAnswers() {}

    /**
     * A handler cannot say "no opinion": it returns the node's default resolver value when it has
     * no entry (FTB Ranks does). That value is therefore not an answer; only a different value is
     * an explicit grant or denial. An explicit entry that equals the default cannot be told apart
     * from silence: the chain then continues to the plugin providers and ends at the default
     * provider, which gives the same value unless a plugin decided otherwise.
     *
     * @param value what the handler returned, or null
     * @param fallback what the node's default resolver gives for the same subject
     */
    static Tri explicit(Boolean value, Boolean fallback) {
        if (value == null || value.equals(fallback)) {
            return Tri.UNDEFINED;
        }
        return Tri.of(value);
    }
}
