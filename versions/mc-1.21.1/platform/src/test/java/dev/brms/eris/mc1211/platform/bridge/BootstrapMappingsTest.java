// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BootstrapMappingsTest {

    private final List<String> warnings = new ArrayList<>();
    private final System.Logger logger =
            new System.Logger() {
                @Override
                public String getName() {
                    return "test";
                }

                @Override
                public boolean isLoggable(Level level) {
                    return true;
                }

                @Override
                public void log(
                        Level level,
                        java.util.ResourceBundle bundle,
                        String format,
                        Object... params) {
                    if (level == Level.WARNING) {
                        warnings.add(java.text.MessageFormat.format(format, params));
                    }
                }

                @Override
                public void log(
                        Level level, java.util.ResourceBundle bundle, String msg, Throwable t) {
                    if (level == Level.WARNING) {
                        warnings.add(msg);
                    }
                }
            };

    @BeforeEach
    @AfterEach
    void clean() {
        System.getProperties().remove(BootstrapMappings.KEY);
    }

    private static void publish(Object value) {
        System.getProperties().put(BootstrapMappings.KEY, value);
    }

    @Test
    void keyMatchesTheAmendment() {
        assertThat(BootstrapMappings.KEY).isEqualTo("eris.bridge.reobfTiny");
    }

    @Test
    void absentPropertyGivesEmptyWithoutLogging() {
        assertThat(new BootstrapMappings(logger).reobfTiny()).isEmpty();
        assertThat(warnings).isEmpty();
    }

    @Test
    void wrongTypeGivesEmpty() {
        publish("not a supplier");
        assertThat(new BootstrapMappings(logger).reobfTiny()).isEmpty();
    }

    @Test
    void supplierReturningWrongResultTypeGivesEmpty() {
        publish((Supplier<Object>) () -> "a string");
        assertThat(new BootstrapMappings(logger).reobfTiny()).isEmpty();
        publish((Supplier<Object>) () -> Optional.of("a string, not a Path"));
        assertThat(new BootstrapMappings(logger).reobfTiny()).isEmpty();
    }

    @Test
    void emptyResultGivesEmpty() {
        publish((Supplier<Optional<Path>>) Optional::empty);
        assertThat(new BootstrapMappings(logger).reobfTiny()).isEmpty();
        assertThat(warnings).isEmpty();
    }

    @Test
    void throwingSupplierGivesEmptyWithOneWarning() {
        AtomicInteger calls = new AtomicInteger();
        publish(
                (Supplier<Optional<Path>>)
                        () -> {
                            calls.incrementAndGet();
                            throw new IllegalStateException("boom");
                        });
        BootstrapMappings mappings = new BootstrapMappings(logger);
        assertThat(mappings.reobfTiny()).isEmpty();
        assertThat(mappings.reobfTiny()).isEmpty();
        assertThat(warnings).hasSize(1);
        assertThat(warnings.get(0)).contains("boom");
        assertThat(calls).hasValue(1);
    }

    @Test
    void validPathIsReturned() {
        Path file = Path.of("reobf.tiny");
        publish((Supplier<Optional<Path>>) () -> Optional.of(file));
        assertThat(new BootstrapMappings(logger).reobfTiny()).contains(file);
    }

    @Test
    void propertyIsReadLazilyAndSupplierCalledOnce() {
        AtomicInteger calls = new AtomicInteger();
        Path file = Path.of("reobf.tiny");
        publish(
                (Supplier<Optional<Path>>)
                        () -> {
                            calls.incrementAndGet();
                            return Optional.of(file);
                        });
        BootstrapMappings mappings = new BootstrapMappings(logger);
        assertThat(calls).hasValue(0);
        assertThat(mappings.reobfTiny()).contains(file);
        assertThat(mappings.reobfTiny()).contains(file);
        assertThat(calls).hasValue(1);
    }

    @Test
    void propertyPublishedAfterConstructionIsStillSeen() {
        BootstrapMappings mappings = new BootstrapMappings(logger);
        publish((Supplier<Optional<Path>>) () -> Optional.of(Path.of("late")));
        assertThat(mappings.reobfTiny()).contains(Path.of("late"));
    }
}
