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
    private final SimpleFormatter formatter = new SimpleFormatter();

    private JulBridge(System.Logger target) {
        this.target = target;
    }

    /**
     * Detaches {@code logger} from the default console handlers and routes it to {@code target}.
     */
    static JulBridge install(Logger logger, System.Logger target) {
        JulBridge bridge = new JulBridge(target);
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
        target.log(level, formatter.formatMessage(record), record.getThrown());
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
