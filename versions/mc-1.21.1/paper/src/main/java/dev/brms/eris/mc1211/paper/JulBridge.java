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

    @Override
    public void publish(LogRecord record) {
        System.Logger.Level level = map(record.getLevel());
        if (!target.isLoggable(level)) {
            return;
        }
        target.log(level, prefix + formatter.formatMessage(record), record.getThrown());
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
