// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.loader.LayerFiles;
import dev.brms.eris.plugin.loader.PluginLayerLoader;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Gap G1 of ProtocolLib: the Paper API finds {@code RegistryAccess} with {@code
 * ServiceLoader.load(Class)}, which reads the thread context loader, and a Netty thread holds the
 * game loader, not the layer. The thread here holds a loader that sees nothing (the game loader
 * cannot see the layer either); the holder class is loaded from the real layer directory.
 */
class ApiHoldersTest {

    private static final String HOLDER = "io.papermc.paper.registry.RegistryAccess";

    private PluginLayerLoader layer() throws Exception {
        Path dir = Path.of(System.getProperty("eris.layerDir"));
        List<Path> jars;
        try (InputStream index = Files.newInputStream(dir.resolve("layer.sha256"))) {
            jars =
                    LayerFiles.parseIndex(new String(index.readAllBytes())).stream()
                            .map(entry -> dir.resolve(entry.name()))
                            .toList();
        }
        return new PluginLayerLoader(jars, ClassLoader.getPlatformClassLoader());
    }

    /** Runs {@code body} on a new thread whose context loader is a loader that sees nothing. */
    private static Object onForeignThread(java.util.concurrent.Callable<Object> body)
            throws Exception {
        AtomicReference<Object> result = new AtomicReference<>();
        Thread thread =
                new Thread(
                        () -> {
                            try {
                                result.set(body.call());
                            } catch (Throwable t) {
                                result.set(t);
                            }
                        },
                        "foreign-netty");
        thread.setContextClassLoader(new URLClassLoader(new URL[0], null));
        thread.start();
        thread.join();
        return result.get();
    }

    private static Object registryAccess(ClassLoader layer) throws Exception {
        Class<?> type = Class.forName(HOLDER, true, layer);
        Method method = type.getMethod("registryAccess");
        try {
            return method.invoke(null);
        } catch (java.lang.reflect.InvocationTargetException e) {
            return e.getCause();
        }
    }

    @Test
    void withoutTheInitialisationTheForeignThreadFindsNoRegistryAccess() throws Exception {
        try (PluginLayerLoader layer = layer()) {
            Object outcome = onForeignThread(() -> registryAccess(layer));

            assertThat(outcome).isInstanceOf(IllegalStateException.class);
            assertThat(((Throwable) outcome).getMessage()).contains("No RegistryAccess");
        }
    }

    @Test
    void afterTheInitialisationTheForeignThreadFindsTheErisRegistryAccess() throws Exception {
        try (PluginLayerLoader layer = layer()) {
            // The layer start: one thread, the layer as context loader.
            Class<?> holders =
                    Class.forName("dev.brms.eris.mc1211.paper.ApiHolders", true, layer);
            Method initialise =
                    holders.getDeclaredMethod("initialise", ClassLoader.class, System.Logger.class);
            initialise.setAccessible(true);
            ClassLoader before = Thread.currentThread().getContextClassLoader();
            initialise.invoke(null, layer, System.getLogger("test"));
            assertThat(Thread.currentThread().getContextClassLoader()).isSameAs(before);

            Object outcome = onForeignThread(() -> registryAccess(layer));

            assertThat(outcome).isNotInstanceOf(Throwable.class);
            assertThat(outcome.getClass().getName()).endsWith("ErisRegistryAccess");
        }
    }

    @Test
    void everyOneArgumentServiceLoaderHolderOfTheApiIsListed() {
        assertThat(ApiHolders.HOLDERS).hasSize(6).contains(HOLDER + "Holder");
    }
}
