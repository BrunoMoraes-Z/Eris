// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.ConsoleHandler;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

/** The JUL root bridge: Paper's ForwardLogHandler, kept mod-friendly. */
class JulRootBridgeTest {

    record Line(String logger, Level level, String message) {}

    /** A private root, so the test never touches the real one. */
    private static Logger anonymousRoot() {
        // Any logger holds handlers like the root does; an anonymous one keeps the real root alone.
        Logger root = Logger.getAnonymousLogger();
        root.setUseParentHandlers(false);
        for (Handler handler : root.getHandlers()) {
            root.removeHandler(handler);
        }
        return root;
    }

    @Test
    void theLoggerNameIsKeptAndLowLevelsStayHidden() {
        List<Line> lines = new ArrayList<>();
        Logger root = anonymousRoot();
        root.addHandler(new ConsoleHandler());
        JulRootBridge.install(
                root, (name, level, message, thrown) -> lines.add(new Line(name, level, message)));

        root.setLevel(Level.ALL);
        LogRecord info = new LogRecord(Level.INFO, "loaded {0}");
        info.setParameters(new Object[] {"x"});
        info.setLoggerName("com.sk89q.worldguard");
        root.log(info);
        LogRecord warn = new LogRecord(Level.WARNING, "careful");
        warn.setLoggerName("some.mod");
        root.log(warn);
        for (Level quiet : List.of(Level.CONFIG, Level.FINE, Level.FINER, Level.FINEST)) {
            LogRecord record = new LogRecord(quiet, "hidden");
            record.setLoggerName("some.mod");
            root.log(record);
        }

        assertThat(lines)
                .containsExactly(
                        new Line("com.sk89q.worldguard", Level.INFO, "loaded x"),
                        new Line("some.mod", Level.WARNING, "careful"));
    }

    @Test
    void aModHandlerSurvivesAndUninstallRestoresTheConsoleOnce() {
        Logger root = anonymousRoot();
        Handler mod =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {}

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        ConsoleHandler console = new ConsoleHandler();
        root.addHandler(mod);
        root.addHandler(console);

        JulRootBridge bridge = JulRootBridge.install(root, (n, l, m, t) -> {});
        assertThat(root.getHandlers()).contains(mod, bridge).doesNotContain(console);

        bridge.uninstall(root);
        assertThat(root.getHandlers()).containsExactlyInAnyOrder(mod, console);

        bridge.uninstall(root); // a second call is a no-op
        assertThat(root.getHandlers()).containsExactlyInAnyOrder(mod, console);
    }

    @Test
    void installingTwiceKeepsOneBridgeAndTheDisplacedHandler() {
        Logger root = anonymousRoot();
        ConsoleHandler console = new ConsoleHandler();
        root.addHandler(console);

        JulRootBridge.install(root, (n, l, m, t) -> {});
        JulRootBridge second = JulRootBridge.install(root, (n, l, m, t) -> {});
        assertThat(root.getHandlers()).containsExactly(second);

        second.uninstall(root);
        assertThat(root.getHandlers()).containsExactly(console);
    }

    @Test
    void aConsoleHandlerAddedMeanwhileIsNotAddedTwice() {
        Logger root = anonymousRoot();
        ConsoleHandler console = new ConsoleHandler();
        root.addHandler(console);
        JulRootBridge bridge = JulRootBridge.install(root, (n, l, m, t) -> {});

        root.addHandler(console); // someone put the same handler back
        bridge.uninstall(root);

        assertThat(List.of(root.getHandlers())).containsOnlyOnce(console);
    }
}
