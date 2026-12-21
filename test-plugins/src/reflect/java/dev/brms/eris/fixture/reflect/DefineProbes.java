// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.reflect;

import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.InvocationTargetException;
import java.nio.ByteBuffer;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.SecureClassLoader;
import java.util.Properties;

/**
 * The bytes handed to {@code defineClass} (ADR-017 Amendment C, phase 2). {@code DefinePayload} is
 * a class of this jar that is never loaded by name: its raw bytes are read as a resource and
 * defined by the loaders below. Its only code is a plain {@code Class.forName(name)}, so the probe
 * prints what that call did, and the call resolves a Spigot name only when the bytes were rewritten
 * on the way through {@code defineClass}.
 */
final class DefineProbes {

    /** Defines {@code DefinePayload} through each {@code ClassLoader} shape. */
    public static final class Plain extends ClassLoader {
        Plain(ClassLoader parent) {
            super(parent);
        }

        @SuppressWarnings("deprecation") // the shape under test
        Class<?> a(byte[] bytes) {
            return defineClass(bytes, 0, bytes.length);
        }

        Class<?> b(String name, byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }

        Class<?> c(String name, byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length, (ProtectionDomain) null);
        }

        Class<?> d(String name, byte[] bytes) {
            return defineClass(name, ByteBuffer.wrap(bytes), (ProtectionDomain) null);
        }
    }

    /** The two {@code CodeSource} shapes of {@code SecureClassLoader}. */
    public static final class Secure extends SecureClassLoader {
        Secure(ClassLoader parent) {
            super(parent);
        }

        Class<?> e(String name, byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length, (CodeSource) null);
        }

        Class<?> f(String name, byte[] bytes) {
            return defineClass(name, ByteBuffer.wrap(bytes), (CodeSource) null);
        }
    }

    private static final String PAYLOAD = "dev.brms.eris.fixture.reflect.DefinePayload";

    private final ReflectPlugin plugin;
    private final Properties names;
    private final ClassLoader loader;

    DefineProbes(ReflectPlugin plugin, Properties names, ClassLoader loader) {
        this.plugin = plugin;
        this.names = names;
        this.loader = loader;
    }

    private byte[] payload() throws IOException {
        try (InputStream in = loader.getResourceAsStream(PAYLOAD.replace('.', '/') + ".class")) {
            if (in == null) {
                throw new IOException("payload class missing");
            }
            return in.readAllBytes();
        }
    }

    /** Runs {@code run(spigotLevelName)} of a defined payload and prints the class it found. */
    private String run(Class<?> payload) throws Exception {
        try {
            Class<?> found =
                    (Class<?>)
                            payload.getMethod("run", String.class)
                                    .invoke(null, names.getProperty("class.level"));
            return found.getSimpleName();
        } catch (InvocationTargetException e) {
            throw (Exception) e.getCause();
        }
    }

    void run() {
        plugin.probe("P60", () -> run(new Plain(loader).b(PAYLOAD, payload())));
        plugin.probe("P61", () -> run(new Plain(loader).a(payload())));
        plugin.probe("P62", () -> run(new Plain(loader).c(PAYLOAD, payload())));
        plugin.probe("P63", () -> run(new Plain(loader).d(PAYLOAD, payload())));
        plugin.probe("P64", () -> run(new Secure(loader).e(PAYLOAD, payload())));
        plugin.probe("P65", () -> run(new Secure(loader).f(PAYLOAD, payload())));
        // Paper builds a rewrite for Lookup#defineClass(byte[]) and drops it (a discarded value in
        // DefineClassRule), so these bytes reach the JVM as they are. The payload is defined into
        // this plugin's own loader; it is never loaded from the jar.
        plugin.probe("P66", () -> run(MethodHandles.lookup().defineClass(payload())));
    }
}
