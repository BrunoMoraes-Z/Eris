// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** World lifecycle hook points. All fire on the main thread. */
public interface WorldHooks {

    @AnyThread
    HookPoint<WorldLoad> load();

    @AnyThread
    HookPoint<WorldUnload> unload();
}
