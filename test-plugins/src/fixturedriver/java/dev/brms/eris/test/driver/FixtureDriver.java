// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.test.driver;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Properties;
import java.util.logging.Logger;

/**
 * Fixture library (coordinates {@code dev.brms.eris.test:fixture-driver:1.0}): a JDBC driver for
 * {@code jdbc:fixture:} URLs that registers itself when its class is initialised, as the PostgreSQL
 * driver does, and ships its {@code META-INF/services/java.sql.Driver} entry. It stands in for a
 * driver a plugin pulls in through {@code libraries:}.
 */
public final class FixtureDriver implements Driver {

    static {
        try {
            DriverManager.registerDriver(new FixtureDriver());
        } catch (SQLException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @Override
    public Connection connect(String url, Properties info) throws SQLException {
        if (!acceptsURL(url)) {
            return null;
        }
        throw new SQLException("fixture driver reached");
    }

    @Override
    public boolean acceptsURL(String url) {
        return url != null && url.startsWith("jdbc:fixture:");
    }

    @Override
    public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
        return new DriverPropertyInfo[0];
    }

    @Override
    public int getMajorVersion() {
        return 1;
    }

    @Override
    public int getMinorVersion() {
        return 0;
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
