// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/**
 * Switches the platform's armed flag on for the GameTests that need it. The GameTest server has a
 * granted plugin of its own, so the flag and the pong port that were there before are restored.
 * Tests of one batch share ticks, hence the count.
 */
final class TestArming {

    private static int holders;
    private static boolean before;

    private TestArming() {}

    static synchronized void arm() {
        if (holders++ == 0) {
            before = NegotiationGuardState.grantedPluginEnabled();
            NegotiationGuardState.set(true);
        }
    }

    static synchronized void disarm() {
        if (--holders == 0) {
            NegotiationGuardState.set(before);
        }
    }
}
