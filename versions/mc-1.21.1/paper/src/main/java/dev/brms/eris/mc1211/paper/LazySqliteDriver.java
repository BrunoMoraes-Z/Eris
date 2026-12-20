// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * Registers SQLite with {@code DriverManager} without loading it. {@code DriverManager} finds
 * drivers through the system class loader's service files, and the SQLite driver lives in the
 * plugin layer, so a plugin that calls {@code DriverManager.getConnection("jdbc:sqlite:...")}
 * without {@code Class.forName} (it works on Paper, where the driver is on the class path) would
 * get "No suitable driver". Loading the real class eagerly would initialise slf4j in the layer,
 * which has no binding and prints a notice on every boot with a plugin, so this shim answers for
 * {@code jdbc:sqlite:} URLs and loads the real driver (and its native library) only on the first
 * connection.
 */
final class LazySqliteDriver implements Driver {

    private static final String PREFIX = "jdbc:sqlite:";
    private static final String DRIVER = "org.sqlite.JDBC";

    private final ClassLoader layer;
    private volatile Driver real;

    private LazySqliteDriver(ClassLoader layer) {
        this.layer = layer;
    }

    /** Registers the shim when the layer holds the SQLite driver. */
    static void register(ClassLoader layer) {
        if (layer.getResource("org/sqlite/JDBC.class") == null) {
            return;
        }
        try {
            DriverManager.registerDriver(new LazySqliteDriver(layer));
        } catch (SQLException e) {
            // Registration only fails for a null driver.
        }
    }

    private Driver real() throws SQLException {
        Driver driver = real;
        if (driver == null) {
            try {
                driver =
                        (Driver)
                                Class.forName(DRIVER, true, layer)
                                        .getDeclaredConstructor()
                                        .newInstance();
            } catch (ReflectiveOperationException | LinkageError e) {
                throw new SQLException("The SQLite driver cannot be loaded", e);
            }
            real = driver;
        }
        return driver;
    }

    @Override
    public Connection connect(String url, Properties info) throws SQLException {
        return acceptsURL(url) ? real().connect(url, info) : null;
    }

    @Override
    public boolean acceptsURL(String url) {
        return url != null && url.startsWith(PREFIX);
    }

    @Override
    public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) throws SQLException {
        return acceptsURL(url) ? real().getPropertyInfo(url, info) : new DriverPropertyInfo[0];
    }

    @Override
    public int getMajorVersion() {
        return 3;
    }

    @Override
    public int getMinorVersion() {
        return 46;
    }

    @Override
    public boolean jdbcCompliant() {
        return false;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        throw new SQLFeatureNotSupportedException();
    }
}
