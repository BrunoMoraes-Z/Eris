// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A payload that can describe an event a mod already cancelled (ADR-028). {@link
 * SimpleHookPoint#fire(Object)} reads it to deliver a vetoed payload only to the handlers that
 * subscribed with a {@code wantsCancelled} supplier answering true; plain handlers never see it.
 */
@MainThread
public interface Vetoable {

    /**
     * True when a mod cancelled the NeoForge event before the bridge ran. Fixed at construction.
     */
    boolean vetoed();
}
