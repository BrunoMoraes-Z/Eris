// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Handle returned by every registration; closing it undoes the registration.
 *
 * <p>Thread rules: {@link #close()} may be called from any thread, any number of times, and never
 * throws. Registrations are copy-on-write, so a call to a handler that is already running (or about
 * to be dispatched from a snapshot taken before the close) may still complete once after {@code
 * close()} returns; no new dispatch starts after that.
 */
@AnyThread
public interface Subscription extends AutoCloseable {

    /** Removes the registration. Idempotent. Does not throw. */
    @Override
    void close();
}
