// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

/** A listener that a test defines in a loader which does not see Eris, as a plugin's does not. */
public class IsolatedHandler {

    public void on(StringBuilder event) {
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            event.append(frame.getMethodName()).append('\n');
        }
    }
}
