// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

/**
 * Lets ProtocolLib 5.3.0 run on a Java newer than the Java 21 it was built for. Its bundled,
 * relocated ByteBuddy rejects an unknown Java version, and ProtocolLib generates a class for every
 * new connection, so the server then closes each connection, server list pings included, and logs
 * nothing. ByteBuddy's own opt-in property, under the relocated name, lifts the check. Only the
 * relocated name is set: the ByteBuddy of mods is not affected.
 */
public final class NewerJavaSupport {

    static final String PROPERTY = "com.comphenix.net.bytebuddy.experimental";

    private static final int BASE_JAVA = 21;

    private NewerJavaSupport() {}

    /**
     * Call before any plugin class is loaded. Does nothing on Java 21, without ProtocolLib, or when
     * the property is already set (the server owner's value wins).
     */
    public static void prepare(boolean protocolLib, System.Logger logger) {
        prepare(protocolLib, Runtime.version().feature(), logger);
    }

    static void prepare(boolean protocolLib, int javaFeature, System.Logger logger) {
        if (!protocolLib || javaFeature <= BASE_JAVA || System.getProperty(PROPERTY) != null) {
            return;
        }
        System.setProperty(PROPERTY, "true");
        logger.log(
                System.Logger.Level.INFO,
                "Java "
                        + javaFeature
                        + " is newer than Java "
                        + BASE_JAVA
                        + ": Eris set -D"
                        + PROPERTY
                        + "=true so that ProtocolLib can accept connections. Java "
                        + BASE_JAVA
                        + " is the tested version.");
    }
}
