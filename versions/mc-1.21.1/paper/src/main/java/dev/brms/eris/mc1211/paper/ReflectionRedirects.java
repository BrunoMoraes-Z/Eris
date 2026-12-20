// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Redirects the reflective call sites of a plugin class to {@link SpigotReflection} (ADR-017
 * Amendment C, phase 1). It does not change any name: it only replaces the call with a call of a
 * static method that maps the name at run time. The call sites, matched on opcode, owner, name and
 * descriptor exactly:
 *
 * <ul>
 *   <li>{@code invokestatic Class.forName(String)}: becomes {@code SpigotReflection.forName(String,
 *       Class)} with the class literal of the class that holds the call pushed first, so the proxy
 *       loads with that class's loader (what the original call used) and needs no stack walk;
 *   <li>{@code invokestatic Class.forName(String, boolean, ClassLoader)};
 *   <li>{@code invokevirtual ClassLoader.loadClass(String)}, redirected only when the call's owner
 *       is exactly {@code java/lang/ClassLoader}. Subclass-typed owners such as {@code
 *       URLClassLoader}, an {@code invokespecial} (a loader delegating to its own super) and
 *       overrides are left alone. Paper redirects no {@code loadClass} at all, so even the
 *       redirected form is a labelled superset (Amendment C 2.2);
 *   <li>{@code invokevirtual Class.getField}, {@code getDeclaredField}, {@code getMethod} and
 *       {@code getDeclaredMethod}: the receiver becomes the first argument of the static method, so
 *       the stack layout does not change.
 * </ul>
 *
 * <p>Not handled in this phase (a later track): the {@code MethodHandles.Lookup} family, {@code
 * ConstantBootstraps}, {@code MethodType.fromMethodDescriptorString}, class bytes given to {@code
 * defineClass}, and method references to the methods above (an {@code invokedynamic} handle). Class
 * files older than version 49 cannot push a class constant with {@code ldc}, so they are not
 * rewritten (counted in {@link #skippedOldClassFiles()}).
 *
 * <p>Cost: a class whose bytes contain none of the six method names is returned as the very same
 * array after one scan, with no ASM parse. The rewrite adds one to {@code max_stack} of a method
 * that has a redirected {@code forName(String)}, and nothing else: no frame is recomputed, so no
 * class is loaded from inside {@code defineClass}. Stateless apart from two counters; thread safe.
 */
public final class ReflectionRedirects implements PluginClassTransformer {

    /** Paper's name for the switch ({@code ReflectionRemapper} of build 133). */
    private static final String PAPER_SWITCH = "paper.disablePluginRemapping";

    private static final String PROXY = "dev/brms/eris/mc1211/paper/SpigotReflection";
    private static final String CLASS = "java/lang/Class";
    private static final String LOADER = "java/lang/ClassLoader";

    private static final byte[][] HINTS = {
        ascii("forName"),
        ascii("loadClass"),
        ascii("getDeclaredField"),
        ascii("getField"),
        ascii("getDeclaredMethod"),
        ascii("getMethod")
    };

    private final AtomicInteger skippedOld = new AtomicInteger();
    private final AtomicInteger rewritten = new AtomicInteger();

    /**
     * Whether the redirects are on for a server: {@code [plugins] reflection-remap} in {@code
     * eris.toml} beside the plugins directory (default true), and {@code
     * -Dpaper.disablePluginRemapping=true} (Paper's switch) turns it off. {@code remap-spigot =
     * false} does not: Mojang-mapped plugins build {@code v1_21_R1} names too.
     */
    public static boolean enabled(java.nio.file.Path pluginsDirectory) {
        return systemEnabled() && ErisToml.pluginsFlag(pluginsDirectory, "reflection-remap", true);
    }

    /** The system property half of {@link #enabled}. */
    static boolean systemEnabled() {
        return !Boolean.getBoolean(PAPER_SWITCH);
    }

    /**
     * The transformer of one plugin's loader, with Paper's failure policy ({@code
     * ReflectionRemapper#processClass}): a class that cannot be processed is logged once at WARN,
     * naming the plugin and the class, and keeps its bytes.
     */
    public static ReflectionRedirects forPlugin(String plugin, System.Logger log) {
        return new ReflectionRedirects(plugin, log);
    }

    private final String plugin;
    private final System.Logger log;
    private final java.util.Set<String> reported =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private ReflectionRedirects(String plugin, System.Logger log) {
        this.plugin = plugin;
        this.log = log;
    }

    /** How many class files were left alone because they predate class file version 49. */
    public int skippedOldClassFiles() {
        return skippedOld.get();
    }

    /** How many classes this instance has rewritten. */
    public int rewrittenClasses() {
        return rewritten.get();
    }

    @Override
    public byte[] transform(String className, byte[] classBytes) {
        if (!mayReflect(classBytes)) {
            return classBytes;
        }
        if (classBytes.length < 8 || major(classBytes) < Opcodes.V1_5) {
            skippedOld.incrementAndGet();
            if (reported.add("old:" + className)) {
                log.log(
                        System.Logger.Level.DEBUG,
                        "Reflection remapping skips class "
                                + className
                                + " of plugin "
                                + plugin
                                + ": class file version below 49");
            }
            return classBytes;
        }
        try {
            ClassReader reader = new ClassReader(classBytes);
            ClassWriter writer = new ClassWriter(reader, 0);
            Rewrite rewrite = new Rewrite(writer, reader.getClassName());
            reader.accept(rewrite, 0);
            if (!rewrite.changed) {
                return classBytes;
            }
            rewritten.incrementAndGet();
            return writer.toByteArray();
        } catch (RuntimeException failed) {
            if (reported.add(className)) {
                log.log(
                        System.Logger.Level.WARNING,
                        "Failed to process class "
                                + className
                                + " of plugin "
                                + plugin
                                + " for reflection remapping; defining it unchanged",
                        failed);
            }
            return classBytes;
        }
    }

    private static int major(byte[] bytes) {
        return ((bytes[6] & 0xff) << 8) | (bytes[7] & 0xff);
    }

    /** Cheap byte test: does the class mention any of the reflective method names at all. */
    static boolean mayReflect(byte[] bytes) {
        for (byte[] hint : HINTS) {
            if (indexOf(bytes, hint) >= 0) {
                return true;
            }
        }
        return false;
    }

    static int indexOf(byte[] hay, byte[] needle) {
        int last = hay.length - needle.length;
        byte first = needle[0];
        outer:
        for (int i = 0; i <= last; i++) {
            if (hay[i] != first) {
                continue;
            }
            for (int j = 1; j < needle.length; j++) {
                if (hay[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    private static final class Rewrite extends ClassVisitor {

        private final String owner;
        boolean changed;

        Rewrite(ClassVisitor next, String owner) {
            super(Opcodes.ASM9, next);
            this.owner = owner;
        }

        @Override
        public MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String[] exceptions) {
            MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
            return next == null ? null : new Calls(next);
        }

        private final class Calls extends MethodVisitor {

            private boolean pushedClass;

            Calls(MethodVisitor next) {
                super(Opcodes.ASM9, next);
            }

            @Override
            public void visitMethodInsn(
                    int opcode, String o, String name, String descriptor, boolean isInterface) {
                if (!isInterface) {
                    if (opcode == Opcodes.INVOKESTATIC
                            && o.equals(CLASS)
                            && name.equals("forName")) {
                        if (descriptor.equals("(Ljava/lang/String;)Ljava/lang/Class;")) {
                            // Stack: name. The class literal goes on top; the proxy takes both.
                            super.visitLdcInsn(Type.getObjectType(owner));
                            pushedClass = true;
                            redirect(
                                    "forName",
                                    "(Ljava/lang/String;Ljava/lang/Class;)Ljava/lang/Class;");
                            return;
                        }
                        if (descriptor.equals(
                                "(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;")) {
                            redirect("forName", descriptor);
                            return;
                        }
                    } else if (opcode == Opcodes.INVOKEVIRTUAL
                            && o.equals(LOADER)
                            && name.equals("loadClass")
                            && descriptor.equals("(Ljava/lang/String;)Ljava/lang/Class;")) {
                        redirect(
                                "loadClass",
                                "(Ljava/lang/ClassLoader;Ljava/lang/String;)Ljava/lang/Class;");
                        return;
                    } else if (opcode == Opcodes.INVOKEVIRTUAL && o.equals(CLASS)) {
                        String proxy = null;
                        switch (name) {
                            case "getField", "getDeclaredField" -> {
                                if (descriptor.equals(
                                        "(Ljava/lang/String;)Ljava/lang/reflect/Field;")) {
                                    proxy =
                                            "(Ljava/lang/Class;Ljava/lang/String;)"
                                                    + "Ljava/lang/reflect/Field;";
                                }
                            }
                            case "getMethod", "getDeclaredMethod" -> {
                                if (descriptor.equals(
                                        "(Ljava/lang/String;[Ljava/lang/Class;)"
                                                + "Ljava/lang/reflect/Method;")) {
                                    proxy =
                                            "(Ljava/lang/Class;Ljava/lang/String;[Ljava/lang/Class;)"
                                                    + "Ljava/lang/reflect/Method;";
                                }
                            }
                            default -> {}
                        }
                        if (proxy != null) {
                            redirect(name, proxy);
                            return;
                        }
                    }
                }
                super.visitMethodInsn(opcode, o, name, descriptor, isInterface);
            }

            private void redirect(String name, String descriptor) {
                changed = true;
                super.visitMethodInsn(Opcodes.INVOKESTATIC, PROXY, name, descriptor, false);
            }

            @Override
            public void visitMaxs(int maxStack, int maxLocals) {
                super.visitMaxs(pushedClass ? maxStack + 1 : maxStack, maxLocals);
                pushedClass = false;
            }
        }
    }
}
