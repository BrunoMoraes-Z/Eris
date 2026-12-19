// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.boundary;

/** A plugin lifecycle step that may throw. */
@FunctionalInterface
public interface ThrowingRunnable {
    void run() throws Throwable;
}
