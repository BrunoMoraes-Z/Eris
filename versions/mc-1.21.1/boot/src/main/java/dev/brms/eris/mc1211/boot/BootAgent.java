// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.boot;

import java.lang.instrument.Instrumentation;
import java.util.Optional;

/**
 * Java agent entry that captures the {@link Instrumentation} instance. The distribution jar
 * declares it as {@code Launcher-Agent-Class}; {@code -javaagent} reaches {@code premain}.
 *
 * <p>{@code Instrumentation.redefineModule} is the public API used to apply {@code --add-opens} and
 * {@code --add-exports} (ADR-002).
 */
public final class BootAgent {

    private static volatile Instrumentation instrumentation;

    private BootAgent() {}

    /** Entry used by {@code Launcher-Agent-Class} and by dynamic attach. */
    public static void agentmain(String agentArgs, Instrumentation inst) {
        instrumentation = inst;
    }

    /** Entry used by {@code -javaagent}. */
    public static void premain(String agentArgs, Instrumentation inst) {
        instrumentation = inst;
    }

    /** The captured instance, or empty if the JVM was not started with the agent. */
    public static Optional<Instrumentation> instrumentation() {
        return Optional.ofNullable(instrumentation);
    }
}
