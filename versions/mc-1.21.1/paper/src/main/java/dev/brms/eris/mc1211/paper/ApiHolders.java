// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.List;

/**
 * Initialises, at plugin-layer start, every Paper API holder that finds its implementation with
 * {@code ServiceLoader.load(Class)}. That overload reads the <em>thread context class loader</em>,
 * and a thread the plugin layer does not own (a Netty thread; the context loader there is the game
 * loader, shared with mods) cannot see the services file of this binding. A holder that is first
 * touched on such a thread fails once and stays failed for the life of the JVM: {@code
 * RegistryAccessHolder} leaves {@code org.bukkit.Registry} unusable, which is how ProtocolLib's
 * first inbound packet (ProtocolLib initialises {@code PacketContainer}, so {@code Material#isAir},
 * so {@code Registry.<clinit>}, on the Netty thread) used to refuse every player at login.
 *
 * <p>The holders are initialised here with the layer as context loader, and the context loader of
 * no other thread is touched. The list is the complete set of one-argument {@code
 * ServiceLoader.load} callers of paper-api 1.21.1 (found with {@code javap -c} over the jar);
 * {@code ServerBuildInfo} goes through Adventure's {@code Services}, which uses the interface's own
 * loader, so it does not depend on the context loader. A holder that finds no service (Eris
 * provides none for the brigadier, lifecycle, registry-event and feature-flag providers) caches an
 * empty {@code Optional}, which is what the first touch on the server thread would cache as well.
 * Only runs when a plugin layer exists, so with no plugins it costs nothing.
 */
final class ApiHolders {

    /** Paper API classes whose static initialiser calls {@code ServiceLoader.load(Class)}. */
    static final List<String> HOLDERS =
            List.of(
                    "io.papermc.paper.registry.RegistryAccessHolder",
                    "io.papermc.paper.registry.event.RegistryEventTypeProvider",
                    "io.papermc.paper.plugin.lifecycle.event.types.LifecycleEventTypeProvider",
                    "io.papermc.paper.command.brigadier.MessageComponentSerializerHolder",
                    "io.papermc.paper.command.brigadier.argument.VanillaArgumentProvider",
                    "io.papermc.paper.world.flag.FeatureFlagProvider");

    private ApiHolders() {}

    /**
     * Runs every holder's static initialiser with {@code layer} as the context loader of the
     * current thread; the previous context loader is restored. A holder that is not in the layer (a
     * different API build) is skipped.
     */
    static void initialise(ClassLoader layer, System.Logger logger) {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(layer);
        try {
            for (String holder : HOLDERS) {
                try {
                    Class.forName(holder, true, layer);
                } catch (ClassNotFoundException absent) {
                    // Another API build does not have this holder.
                } catch (Exception | LinkageError t) {
                    logger.log(
                            System.Logger.Level.WARNING,
                            "Eris could not initialise the Paper API holder " + holder,
                            t);
                }
            }
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}
