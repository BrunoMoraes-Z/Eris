// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.plugin.Plugin;

/**
 * The plugin that is calling into the binding right now, found by the class loader of the nearest
 * plugin frame on the stack (ADR-035 Amendment A, ruling 2). Read when the plugin calls, before a
 * call is queued, so a call that runs on a later tick still names the right plugin.
 */
final class CallerPlugin {

    private CallerPlugin() {}

    /** Where the name comes from; tests replace it, as there is no plugin loader in a unit test. */
    static volatile java.util.function.Supplier<String> source = CallerPlugin::walk;

    /** The name of the calling plugin, or null when no plugin code is on the stack. */
    static String name() {
        return source.get();
    }

    private static String walk() {
        return StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE)
                .walk(frames ->
                        frames.map(StackWalker.StackFrame::getDeclaringClass)
                                .map(Class::getClassLoader)
                                .filter(PaperPluginClassLoader.class::isInstance)
                                .map(loader -> ((PaperPluginClassLoader) loader).getPlugin())
                                .filter(java.util.Objects::nonNull)
                                .map(Plugin::getName)
                                .findFirst()
                                .orElse(null));
    }
}
