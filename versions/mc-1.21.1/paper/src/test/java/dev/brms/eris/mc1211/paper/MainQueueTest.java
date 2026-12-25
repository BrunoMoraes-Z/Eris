// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class MainQueueTest {

    private final List<Throwable> logged = new ArrayList<>();
    private final List<String> ran = new ArrayList<>();
    private final MainQueue queue = new MainQueue(() -> false, logger());

    private Logger logger() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        logged.add(record.getThrown());
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                });
        return logger;
    }

    @Test
    void aTaskThatThrowsAnErrorDoesNotStopTheOthers() {
        Error linkage = new NoSuchMethodError("gone");
        Error overflow = new StackOverflowError();
        queue.execute(() -> {
            throw linkage;
        });
        queue.execute(() -> {
            throw overflow;
        });
        queue.execute(() -> ran.add("after"));

        queue.drain();

        assertThat(ran).containsExactly("after");
        assertThat(logged).containsExactly(linkage, overflow);
    }

    @Test
    void outOfMemoryIsThrownOnAndTheRestStaysQueued() {
        Error fatal = new OutOfMemoryError("test");
        queue.execute(() -> {
            throw fatal;
        });
        queue.execute(() -> ran.add("after"));

        assertThatThrownBy(queue::drain).isSameAs(fatal);
        assertThat(ran).isEmpty();

        queue.drain();
        assertThat(ran).containsExactly("after");
    }
}
