// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.scheduler;

/**
 * An async task body the server does not wait for when it stops: what a plugin runs on Paper's
 * {@code AsyncScheduler}, which has its own pool and is not part of {@code
 * CraftServer#waitForAsyncTasksShutdown}. It is not interrupted either.
 */
@FunctionalInterface
public interface DetachedTask extends Runnable {}
