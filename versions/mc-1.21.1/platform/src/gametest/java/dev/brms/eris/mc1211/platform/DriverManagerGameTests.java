// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.plugin.LoadedPlugin;
import java.lang.reflect.Method;
import java.sql.Driver;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-026 decision 7: {@code DriverManager} and the drivers of the plugin layer.
 *
 * <p>The static initialiser below runs when this class is loaded, which is when the GameTest
 * framework collects the tests, before the server exists and so before any plugin loads: it
 * initialises {@code DriverManager} in the game layer first, the order in which a mod could have
 * done it. The plugin still has to find the MySQL and SQLite drivers (the layer registers them
 * itself and does not rely on the JDK's once-per-JVM scan), and the game layer must see the same
 * drivers it saw before the plugins started.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DriverManagerGameTests {

    private static final boolean PLUGINS_ACTIVE_AT_CLASS_INIT = PluginService.active();
    private static final List<String> DRIVERS_AT_CLASS_INIT = drivers();

    private DriverManagerGameTests() {}

    private static List<String> drivers() {
        // The game layer's own view; DriverManager hides what this class loader cannot load.
        Enumeration<Driver> all = DriverManager.getDrivers();
        List<String> names = new ArrayList<>();
        for (Driver driver : Collections.list(all)) {
            names.add(driver.getClass().getName());
        }
        Collections.sort(names);
        return names;
    }

    @GameTest(template = "empty")
    public static void driverManagerWasInitialisedBeforeAnyPluginLoaded(GameTestHelper helper) {
        if (PLUGINS_ACTIVE_AT_CLASS_INIT) {
            helper.fail(
                    "Plugins were already running when this class was initialised, so the test does"
                            + " not prove the order it claims");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theGameLayerSeesTheSameDriversWithPlugins(GameTestHelper helper) {
        if (!PluginService.active()) {
            helper.fail("This test needs the fixture plugins");
        }
        List<String> now = drivers();
        if (!now.equals(DRIVERS_AT_CLASS_INIT)) {
            helper.fail(
                    "The game layer's drivers changed with plugins running: "
                            + DRIVERS_AT_CLASS_INIT
                            + " -> "
                            + now);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPluginFindsMysqlAndSqliteAfterTheGameLayerInitialisedDriverManager(
            GameTestHelper helper) throws ReflectiveOperationException {
        LoadedPlugin plugin = null;
        for (LoadedPlugin candidate : PluginService.plugins()) {
            if (candidate.name().equals("DriverUser")) {
                plugin = candidate;
            }
        }
        if (plugin == null || plugin.classLoader() == null) {
            helper.fail("The DriverUser fixture plugin is not loaded");
            return;
        }
        Class<?> type =
                Class.forName(
                        "dev.brms.eris.fixture.driveruser.DriverUserPlugin",
                        true,
                        plugin.classLoader());
        Method report = type.getMethod("report");
        String text = (String) report.invoke(null);
        if (text.contains("no suitable driver")
                || !text.contains("mysql=CommunicationsException")) {
            helper.fail("MySQL was not found or did not try to connect: " + text);
        }
        if (!text.contains("sqlite=answered 42")) {
            helper.fail("SQLite did not answer: " + text);
        }
        helper.succeed();
    }
}
