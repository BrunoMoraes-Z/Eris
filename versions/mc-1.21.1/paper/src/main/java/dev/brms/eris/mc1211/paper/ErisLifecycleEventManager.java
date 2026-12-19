// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedLifecycleEventManager;

/**
 * Plugin lifecycle events (Brigadier command registration through {@code getLifecycleManager()})
 * are not implemented in F4a; registering a handler throws a clear error.
 */
final class ErisLifecycleEventManager extends UnsupportedLifecycleEventManager {}
