// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/**
 * Log events for a test, always taken from the root configuration.
 *
 * <p>Never call {@code addAppender} on a named core {@code Logger}: log4j then creates a
 * configuration for that name, copies the root's {@code additivity="false"} and keeps it after the
 * appender is removed, so the logger writes nowhere for the rest of the server's life.
 */
public final class LogCapture {

    private static final AtomicInteger NEXT = new AtomicInteger();

    private LogCapture() {}

    /** Every event that reaches the root, until {@link #release}. */
    public static Appender root(Consumer<LogEvent> events) {
        // A second appender under a name already in use is silently not added.
        String name = "eris-test-capture-" + NEXT.incrementAndGet();
        Appender appender =
                new AbstractAppender(name, null, null, true, Property.EMPTY_ARRAY) {
                    @Override
                    public void append(LogEvent event) {
                        events.accept(event);
                    }
                };
        appender.start();
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        context.getConfiguration().getRootLogger().addAppender(appender, null, null);
        context.updateLoggers();
        return appender;
    }

    /** The events of one logger, by its exact name. */
    public static Appender named(String logger, Consumer<LogEvent> events) {
        return root(event -> {
            if (logger.equals(event.getLoggerName())) {
                events.accept(event);
            }
        });
    }

    public static void release(Appender appender) {
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        context.getConfiguration().getRootLogger().removeAppender(appender.getName());
        context.updateLoggers();
        appender.stop();
    }

    /** Whether no test gave this logger a configuration of its own. */
    public static boolean followsRoot(String logger) {
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        return !context.getConfiguration().getLoggerConfig(logger).getName().equals(logger);
    }
}
