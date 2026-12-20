// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.driveruser;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-026 decision 7): what {@code DriverManager} gives a plugin. MySQL and SQLite are
 * server drivers (on Paper's class path, in Eris's plugin layer), so no {@code Class.forName} is
 * needed. The fixture driver, when the plugin declares it as a library ({@code DriverLib}), is only
 * visible after {@code Class.forName}, as on Paper. {@code DriverUser} declares no library and runs
 * in the GameTest server, which reads {@link #report()}.
 */
public final class DriverUserPlugin extends JavaPlugin {

    @Override
    public void onLoad() {
        // A plugin's onLoad runs before any enable: the drivers must already be there.
        getServer().getConsoleSender().sendMessage(getName() + " load: mysql=" + mysql());
    }

    @Override
    public void onEnable() {
        getServer().getConsoleSender().sendMessage(getName() + " enable: " + report());
    }

    /** What this plugin sees; also called by the GameTest server through reflection. */
    public static String report() {
        String fixtureBefore = fixture();
        String fixtureAfter;
        try {
            Class.forName(
                    "dev.brms.eris.test.driver.FixtureDriver",
                    true,
                    DriverUserPlugin.class.getClassLoader());
            fixtureAfter = fixture();
        } catch (ClassNotFoundException e) {
            fixtureAfter = "absent";
        }
        return "mysql="
                + mysql()
                + " sqlite="
                + sqlite()
                + " fixtureBeforeForName="
                + fixtureBefore
                + " fixtureAfterForName="
                + fixtureAfter;
    }

    /** Port 1 refuses at once: a driver was found and failed to connect, or none was found. */
    private static String mysql() {
        try {
            DriverManager.getConnection(
                            "jdbc:mysql://127.0.0.1:1/eris?connectTimeout=2000&socketTimeout=2000")
                    .close();
            return "connected";
        } catch (SQLException e) {
            String message = String.valueOf(e.getMessage());
            if (message.startsWith("No suitable driver")) {
                return "no suitable driver";
            }
            return e.getClass().getSimpleName() + ": " + message.split("\n")[0];
        }
    }

    private static String sqlite() {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:");
                Statement statement = connection.createStatement();
                var rows = statement.executeQuery("select 41 + 1")) {
            rows.next();
            return "answered " + rows.getInt(1);
        } catch (SQLException e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    private static String fixture() {
        try {
            DriverManager.getConnection("jdbc:fixture:x").close();
            return "connected";
        } catch (SQLException e) {
            return String.valueOf(e.getMessage());
        }
    }
}
