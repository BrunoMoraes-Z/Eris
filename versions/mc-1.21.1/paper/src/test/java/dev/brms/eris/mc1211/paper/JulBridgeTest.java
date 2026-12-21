// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class JulBridgeTest {

    private record Line(System.Logger.Level level, String message) {}

    private static final class Capture implements System.Logger {
        final List<Line> lines = new ArrayList<>();

        @Override
        public String getName() {
            return "capture";
        }

        @Override
        public boolean isLoggable(Level level) {
            return true;
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String msg, Throwable thrown) {
            lines.add(new Line(level, msg));
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            lines.add(new Line(level, format));
        }
    }

    @Test
    void childLoggersReachTheTargetAndNotTheConsole() {
        Capture capture = new Capture();
        Logger server = Logger.getLogger("test-server");
        JulBridge.install(server, capture);
        Logger plugin = Logger.getLogger("test-server.plugin");
        plugin.setParent(server);

        plugin.info("hello {0}");
        plugin.log(Level.WARNING, "careful");
        plugin.log(Level.SEVERE, "broken");

        assertThat(server.getUseParentHandlers()).isFalse();
        assertThat(capture.lines)
                .containsExactly(
                        new Line(System.Logger.Level.INFO, "hello {0}"),
                        new Line(System.Logger.Level.WARNING, "careful"),
                        new Line(System.Logger.Level.ERROR, "broken"));
    }

    @Test
    void globalLoggersReachTheTargetThroughTheRoot() {
        Capture capture = new Capture();
        Logger root = Logger.getLogger("");
        java.util.logging.Handler[] before = root.getHandlers();
        JulBridge bridge = null;
        try {
            JulBridge.installRoot(root, capture);
            bridge = JulBridge.installRoot(root, capture);

            Logger global = Logger.getLogger("test.global.plugin");
            global.info("loaded");
            global.log(Level.WARNING, "careful");

            assertThat(root.getHandlers()).hasSize(1);
            assertThat(capture.lines)
                    .containsExactly(
                            new Line(System.Logger.Level.INFO, "loaded"),
                            new Line(System.Logger.Level.WARNING, "careful"));
            bridge.uninstallRoot(root);
            assertThat(root.getHandlers()).containsExactly(before);
        } finally {
            if (bridge != null) {
                bridge.uninstallRoot(root);
            }
            for (java.util.logging.Handler handler : root.getHandlers()) {
                root.removeHandler(handler);
            }
            for (java.util.logging.Handler handler : before) {
                root.addHandler(handler);
            }
        }
    }
}
