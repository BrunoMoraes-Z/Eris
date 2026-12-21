// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Routes the JUL root logger to the server log, as Paper does: {@code DedicatedServer#initServer}
 * (1.21.1 build 133, read from the bytecode of {@code paper-1.21.1.jar}) clears the root handlers
 * and adds {@code ForwardLogHandler}, which forwards every record to log4j under the record's
 * logger name. Without it a plugin that logs through a global logger ({@code
 * Logger.getLogger("some.name")}, WorldGuard's {@code com.sk89q.worldguard}) prints on stderr in
 * the JDK's two-line format and bypasses the server log.
 *
 * <p>With plugin jars present, JUL output that reaches the root's JDK {@link
 * java.util.logging.ConsoleHandler} therefore moves from stderr to the server log (ARCHITECTURE
 * 9.4). Rules, so that a mod or a library keeps what it has:
 *
 * <ul>
 *   <li>only the JDK's {@code ConsoleHandler}s are displaced; a handler a mod added stays;
 *   <li>the logger name of each record is kept (a log4j logger per name, cached);
 *   <li>nothing becomes more visible than it is today: the console handler passes {@code INFO} and
 *       above, so lower levels ({@code CONFIG}, {@code FINE}, {@code FINER}, {@code FINEST}) are
 *       dropped, and never reach {@code debug.log};
 *   <li>install and uninstall are serialised; uninstall puts back a displaced handler only when it
 *       is absent and a second uninstall does nothing.
 * </ul>
 *
 * Installed only when the plugin layer starts, never on a server without plugins. A record that
 * arrives while the sink itself logs through JUL (the JDK's default {@code System.Logger}, as in
 * unit tests) is dropped instead of looping.
 */
final class JulRootBridge extends Handler {

    /** Where a record goes: logger name, JUL level (already {@code >= INFO}), text, throwable. */
    interface Sink {
        void log(String loggerName, Level level, String message, Throwable thrown);
    }

    private static final Object LOCK = new Object();

    private final Sink sink;
    private final SimpleFormatter formatter = new SimpleFormatter();
    private final List<Handler> displaced = new ArrayList<>();
    private final ThreadLocal<Boolean> publishing = new ThreadLocal<>();
    private boolean installed;

    private JulRootBridge(Sink sink) {
        this.sink = sink;
    }

    /** A sink that logs through one {@code System.Logger}, for when log4j is not there. */
    static Sink systemLogger(System.Logger target) {
        return (name, level, message, thrown) ->
                target.log(
                        level.intValue() >= Level.SEVERE.intValue()
                                ? System.Logger.Level.ERROR
                                : level.intValue() >= Level.WARNING.intValue()
                                        ? System.Logger.Level.WARNING
                                        : System.Logger.Level.INFO,
                        message,
                        thrown);
    }

    /** A sink that forwards to log4j, one cached logger per JUL logger name. */
    static Sink log4j() {
        ConcurrentHashMap<String, org.apache.logging.log4j.Logger> loggers =
                new ConcurrentHashMap<>();
        return (name, level, message, thrown) -> {
            org.apache.logging.log4j.Logger logger =
                    loggers.computeIfAbsent(
                            name == null ? "" : name,
                            org.apache.logging.log4j.LogManager::getLogger);
            int value = level.intValue();
            if (value >= Level.SEVERE.intValue()) {
                logger.error(message, thrown);
            } else if (value >= Level.WARNING.intValue()) {
                logger.warn(message, thrown);
            } else {
                logger.info(message, thrown);
            }
        };
    }

    /** The log4j sink when log4j is on the class path, else {@code fallback}'s. */
    static Sink best(System.Logger fallback) {
        try {
            Class.forName(
                    "org.apache.logging.log4j.LogManager",
                    false,
                    JulRootBridge.class.getClassLoader());
            return log4j();
        } catch (ClassNotFoundException | LinkageError e) {
            return systemLogger(fallback);
        }
    }

    static JulRootBridge install(Logger root, Sink sink) {
        synchronized (LOCK) {
            JulRootBridge bridge = new JulRootBridge(sink);
            for (Handler handler : root.getHandlers()) {
                if (handler instanceof java.util.logging.ConsoleHandler) {
                    bridge.displaced.add(handler);
                    root.removeHandler(handler);
                } else if (handler instanceof JulRootBridge older) {
                    bridge.displaced.addAll(older.displaced);
                    older.displaced.clear();
                    older.installed = false;
                    root.removeHandler(handler);
                }
            }
            root.addHandler(bridge);
            bridge.installed = true;
            return bridge;
        }
    }

    /** Removes this bridge and puts back each displaced handler that is absent; once only. */
    void uninstall(Logger root) {
        synchronized (LOCK) {
            if (!installed) {
                return;
            }
            installed = false;
            root.removeHandler(this);
            for (Handler handler : displaced) {
                if (!Arrays.asList(root.getHandlers()).contains(handler)) {
                    root.addHandler(handler);
                }
            }
            displaced.clear();
        }
    }

    @Override
    public void publish(LogRecord record) {
        // The displaced ConsoleHandler passed INFO and above: stay exactly as visible.
        if (record.getLevel().intValue() < Level.INFO.intValue()
                || publishing.get() == Boolean.TRUE) {
            return;
        }
        publishing.set(Boolean.TRUE);
        try {
            sink.log(
                    record.getLoggerName(),
                    record.getLevel(),
                    formatter.formatMessage(record),
                    record.getThrown());
        } finally {
            publishing.remove();
        }
    }

    @Override
    public void flush() {}

    @Override
    public void close() {}
}
