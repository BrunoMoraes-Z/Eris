// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Sends {@code java.util.logging} records of the server logger (and so of every plugin logger,
 * whose parent it is) to the platform's {@link System.Logger}, so plugin output lands in the server
 * log in the server's format instead of on stderr in the JDK's.
 */
final class JulBridge extends Handler {

    private final System.Logger target;
    private final String prefix;
    private final SimpleFormatter formatter = new SimpleFormatter();
    private final ThreadLocal<Boolean> publishing = new ThreadLocal<>();

    private JulBridge(System.Logger target, String prefix) {
        this.target = target;
        this.prefix = prefix;
    }

    /**
     * Detaches {@code logger} from the default console handlers and routes it to {@code target}.
     */
    static JulBridge install(Logger logger, System.Logger target) {
        return install(logger, target, "");
    }

    /**
     * Like {@link #install(Logger, System.Logger)}, with {@code prefix} put before every message: a
     * plugin logger is not a child of the server logger (it hangs off the root logger), and Paper
     * prints its messages as {@code [PluginName] text}.
     */
    static JulBridge install(Logger logger, System.Logger target, String prefix) {
        JulBridge bridge = new JulBridge(target, prefix);
        logger.setUseParentHandlers(false);
        logger.addHandler(bridge);
        return bridge;
    }

    /**
     * Routes the JUL root logger to {@code target}, as Paper does: {@code
     * DedicatedServer#initServer} (1.21.1 build 133, read from the bytecode of {@code
     * paper-1.21.1.jar}) clears the root handlers and adds {@code ForwardLogHandler}, which
     * forwards every record to log4j. Without it a plugin that logs through a global logger ({@code
     * Logger.getLogger("some.name")}, WorldGuard's {@code com.sk89q.worldguard}) prints on stderr
     * in the JDK's two-line format and bypasses the server log. Only the JDK's {@link
     * java.util.logging.ConsoleHandler}s and an earlier bridge are removed (a handler a mod added
     * stays), so calling this twice leaves one bridge. Called only when the plugin layer starts,
     * never on a server without plugins. Known difference: Paper keeps the JUL logger name as the
     * log4j logger name, here every record goes to the {@code eris} logger.
     */
    static JulBridge installRoot(Logger root, System.Logger target) {
        for (Handler handler : root.getHandlers()) {
            if (handler instanceof java.util.logging.ConsoleHandler
                    || handler instanceof JulBridge) {
                root.removeHandler(handler);
            }
        }
        JulBridge bridge = new JulBridge(target, "");
        root.addHandler(bridge);
        return bridge;
    }

    @Override
    public void publish(LogRecord record) {
        if (publishing.get() == Boolean.TRUE) {
            return; // the target logs through JUL itself (the JDK default): do not loop
        }
        System.Logger.Level level = map(record.getLevel());
        if (!target.isLoggable(level)) {
            return;
        }
        publishing.set(Boolean.TRUE);
        try {
            target.log(level, prefix + formatter.formatMessage(record), record.getThrown());
        } finally {
            publishing.remove();
        }
    }

    @Override
    public void flush() {}

    @Override
    public void close() {}

    private static System.Logger.Level map(Level level) {
        int value = level.intValue();
        if (value >= Level.SEVERE.intValue()) {
            return System.Logger.Level.ERROR;
        } else if (value >= Level.WARNING.intValue()) {
            return System.Logger.Level.WARNING;
        } else if (value >= Level.INFO.intValue()) {
            return System.Logger.Level.INFO;
        } else if (value >= Level.FINE.intValue()) {
            return System.Logger.Level.DEBUG;
        }
        return System.Logger.Level.TRACE;
    }
}
