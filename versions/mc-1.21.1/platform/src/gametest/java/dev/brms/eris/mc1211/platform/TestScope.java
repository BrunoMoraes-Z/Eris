// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.gametest.GameTestHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Narrows the GameTest server to the classes of {@code -Peris.scope} (docs/TESTING.md).
 *
 * <p>NeoForge 1.21.1 only filters GameTests by namespace. The server's entry point hands the live
 * list of {@link GameTestRegistry#getAllTestFunctions()} to {@code GameTestServer.create}, which
 * copies it after the data packs are loaded, so the list is narrowed while they load. Test names
 * are unique across classes (checked by {@code TestAreasTest}).
 */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
final class TestScope {

    private static final String PROPERTY = "eris.test.gametestClasses";

    private static final Logger LOGGER = LoggerFactory.getLogger(ErisPlatform.MOD_ID);

    private TestScope() {}

    @SubscribeEvent
    static void onAddReloadListeners(AddReloadListenerEvent event) {
        String classes = System.getProperty(PROPERTY);
        if (classes == null) {
            return;
        }
        Set<String> names = testNames(classes);
        GameTestRegistry.getAllTestFunctions().removeIf(test -> !names.contains(test.testName()));
        LOGGER.info(
                "Test scope: {} GameTests selected", GameTestRegistry.getAllTestFunctions().size());
    }

    private static Set<String> testNames(String classes) {
        Set<String> names = new HashSet<>();
        for (String name : classes.split(",")) {
            Class<?> type;
            try {
                type = Class.forName(name, false, TestScope.class.getClassLoader());
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("Unknown GameTest class in the scope: " + name, e);
            }
            for (Method method : type.getDeclaredMethods()) {
                if (method.isAnnotationPresent(GameTest.class)) {
                    String prefix =
                            GameTestHooks.prefixGameTestTemplate(method)
                                    ? type.getSimpleName() + "."
                                    : "";
                    names.add((prefix + method.getName()).toLowerCase(Locale.ROOT));
                }
            }
        }
        return names;
    }
}
