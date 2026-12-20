// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * Registers a JDBC driver of the plugin layer with {@code DriverManager} without loading it. {@code
 * DriverManager} finds drivers through the system class loader's service files, and the drivers
 * Paper puts on its class path (SQLite, MySQL) live in the plugin layer here, so a plugin that
 * calls {@code DriverManager.getConnection("jdbc:mysql:...")} without {@code Class.forName} (it
 * works on Paper) would get "No suitable driver". Loading the real class eagerly would initialise
 * slf4j in the layer, which has no binding and prints a notice on every boot with a plugin, and
 * would start the MySQL driver's abandoned-connection cleanup thread. So this shim answers for the
 * driver's URL prefixes and loads the real driver (and, for SQLite, its native library) only on the
 * first connection. ADR-007 amendment (SQLite), ADR-026 decision 7 (MySQL).
 *
 * <p>{@code DriverManager} hands a driver to a caller only when the caller's class loader resolves
 * the driver's class name to the same class: the shim is a class of the plugin layer, so plugins
 * see it and the game layer and mods never do.
 */
final class LazyDriver implements Driver {

    /** One driver of the layer: its class, the URL prefixes it accepts and its version. */
    record Spec(String driverClass, List<String> prefixes, int major, int minor) {}

    static final Spec SQLITE = new Spec("org.sqlite.JDBC", List.of("jdbc:sqlite:"), 3, 46);

    /**
     * The URL schemes of {@code ConnectionUrl.Type} that Connector/J 8.4.0 accepts as JDBC ({@code
     * jdbc:mysql:} also covers the load-balance, replication and failover forms; {@code mysqlx:} is
     * the X DevAPI, which is not a JDBC URL).
     */
    static final Spec MYSQL =
            new Spec("com.mysql.cj.jdbc.Driver", List.of("jdbc:mysql:", "jdbc:mysql+srv:"), 8, 4);

    private final ClassLoader layer;
    private final Spec spec;
    private volatile Driver real;

    private LazyDriver(ClassLoader layer, Spec spec) {
        this.layer = layer;
        this.spec = spec;
    }

    /**
     * Registers a shim for every driver the layer holds, and returns them so they can be removed.
     */
    static List<Driver> registerAll(ClassLoader layer) {
        List<Driver> registered = new ArrayList<>();
        for (Spec spec : List.of(SQLITE, MYSQL)) {
            if (layer.getResource(spec.driverClass().replace('.', '/') + ".class") == null) {
                continue;
            }
            try {
                LazyDriver shim = new LazyDriver(layer, spec);
                DriverManager.registerDriver(shim);
                registered.add(shim);
            } catch (SQLException e) {
                // Registration only fails for a null driver.
            }
        }
        return registered;
    }

    /**
     * Removes the shims and the real drivers they loaded (binding close), so a restarted server
     * does not keep the old layer reachable through {@code DriverManager}.
     */
    static void deregister(List<Driver> shims) {
        for (Driver shim : shims) {
            Driver loaded = shim instanceof LazyDriver lazy ? lazy.real : null;
            for (Driver driver :
                    loaded == null ? new Driver[] {shim} : new Driver[] {shim, loaded}) {
                try {
                    DriverManager.deregisterDriver(driver);
                } catch (SQLException e) {
                    // Nothing left to do.
                }
            }
        }
    }

    /**
     * The real driver, loaded once. Initialising its class registers an instance with {@code
     * DriverManager} (both drivers do); that one is used, so there is a single instance and closing
     * the binding can deregister it. Only a driver that did not register itself gets a new
     * instance.
     */
    private synchronized Driver real() throws SQLException {
        Driver driver = real;
        if (driver == null) {
            try {
                Class<?> type = Class.forName(spec.driverClass(), true, layer);
                for (Driver registered : java.util.Collections.list(DriverManager.getDrivers())) {
                    if (registered.getClass() == type) {
                        driver = registered;
                        break;
                    }
                }
                if (driver == null) {
                    driver = (Driver) type.getDeclaredConstructor().newInstance();
                }
            } catch (ReflectiveOperationException | LinkageError e) {
                throw new SQLException("The driver " + spec.driverClass() + " cannot be loaded", e);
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
        if (url == null) {
            return false;
        }
        for (String prefix : spec.prefixes()) {
            if (url.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) throws SQLException {
        return acceptsURL(url) ? real().getPropertyInfo(url, info) : new DriverPropertyInfo[0];
    }

    @Override
    public int getMajorVersion() {
        return spec.major();
    }

    @Override
    public int getMinorVersion() {
        return spec.minor();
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
