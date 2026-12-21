// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Redirects the reflective call sites of a plugin class to {@link SpigotReflection} (ADR-017
 * Amendment C, phases 1 and 2). It does not change any name: it only replaces the call with a call
 * of a static method that maps the name at run time. The list is Paper build 133's, read from its
 * rewrite rules, plus the two labelled supersets:
 *
 * <ul>
 *   <li>{@code invokestatic Class.forName(String)}: becomes {@code SpigotReflection.forName(String,
 *       Class)} with the class literal of the class that holds the call pushed first, so the proxy
 *       loads with that class's loader (what the original call used) and needs no stack walk;
 *   <li>{@code Class.getField}, {@code getDeclaredField}, {@code getMethod}, {@code
 *       getDeclaredMethod}; {@code MethodHandles.Lookup} {@code findStatic}, {@code findVirtual},
 *       {@code findSpecial}, {@code findClass}, {@code findGetter}, {@code findSetter}, {@code
 *       findStaticGetter}, {@code findStaticSetter}, {@code findVarHandle}, {@code
 *       findStaticVarHandle}, {@code bind}: the receiver becomes the first argument of the static
 *       method, so the stack layout does not change. {@code findConstructor} has no name and Paper
 *       has no rule for it;
 *   <li>{@code invokestatic} of {@code LambdaMetafactory.metafactory} and {@code altMetafactory},
 *       of {@code ConstantBootstraps.getStaticFinal} (both overloads), {@code fieldVarHandle} and
 *       {@code staticFieldVarHandle}, and of {@code MethodType.fromMethodDescriptorString(String,
 *       ClassLoader)}: same descriptor, other owner;
 *   <li>a method reference that compiles to an {@code invokedynamic} whose bootstrap method is
 *       {@code LambdaMetafactory} and whose implementation handle (bootstrap argument 1) is one of
 *       the targets above: the handle becomes a handle of the proxy method (Paper does the same,
 *       checked in {@code MethodRewriteRule}). For {@code Class::forName} the handle points at a
 *       synthetic bridge method {@code eris$reflect$forName} that the class gains, so that the
 *       loader stays the loader of the class holding the reference. Method references to the two
 *       supersets (3-argument {@code forName}, {@code loadClass}) are left alone, as Paper leaves
 *       them. Condy bootstrap arguments and plain {@code ldc} method handles are not touched (Paper
 *       has no visitor for them);
 *   <li>{@code defineClass} of a class loader subclass (the four {@code ClassLoader} shapes, and
 *       the two {@code CodeSource} shapes of a {@code SecureClassLoader} subclass; see {@link
 *       Rewrite#defineCandidate}): the call becomes a call of a private static synthetic bridge
 *       that passes the bytes through {@link SpigotReflection#definedBytes} and then makes the
 *       original call, so the bridge has the same access to the protected method as the call it
 *       replaces. {@code Lookup#defineClass(byte[])} is <b>not</b> redirected: Paper builds that
 *       rewrite and drops it (a discarded value in {@code DefineClassRule#rewrite});
 *   <li>the labelled supersets of Amendment C 2.2, direct calls only: {@code invokestatic
 *       Class.forName(String, boolean, ClassLoader)} and {@code invokevirtual
 *       ClassLoader.loadClass(String)}, the latter only when the call's owner is exactly {@code
 *       java/lang/ClassLoader} (subclass-typed owners, {@code invokespecial} and overrides are left
 *       alone).
 * </ul>
 *
 * <p>Class files older than version 49 cannot push a class constant with {@code ldc}, so they are
 * not rewritten (counted in {@link #skippedOldClassFiles()}).
 *
 * <p>Cost: a class whose bytes contain none of the hint names (one pass over the bytes, no
 * allocation), and no direct call of the two {@code metafactory} methods (a constant-pool walk,
 * also without allocation), is returned as the very same array, with no ASM parse. The rewrite adds
 * one to {@code max_stack} of a method that has a redirected {@code forName(String)}, adds the
 * bridges, and recomputes nothing else: no frame is recomputed, so the rewrite itself loads no
 * class. (The {@code defineClass} test of {@link Rewrite#defineCandidate} loads a superclass, never
 * initialising it, and only for a class that has such a call.) The rewrite is idempotent: methods
 * named {@code eris$reflect$...} are not rewritten, and a bridge is never added twice. Stateless
 * apart from two counters; thread safe.
 */
public final class ReflectionRedirects implements PluginClassTransformer {

    /** Paper's name for the switch ({@code ReflectionRemapper} of build 133). */
    private static final String PAPER_SWITCH = "paper.disablePluginRemapping";

    private static final String PROXY = "dev/brms/eris/mc1211/paper/SpigotReflection";
    private static final String CLASS = "java/lang/Class";
    private static final String LOADER = "java/lang/ClassLoader";
    private static final String SECURE_LOADER = "java/security/SecureClassLoader";
    private static final String LOOKUP = "java/lang/invoke/MethodHandles$Lookup";
    private static final String LAMBDA_FACTORY = "java/lang/invoke/LambdaMetafactory";
    private static final String CONSTANT_BOOTSTRAPS = "java/lang/invoke/ConstantBootstraps";
    private static final String METHOD_TYPE = "java/lang/invoke/MethodType";
    private static final String FOR_NAME_1 = "(Ljava/lang/String;)Ljava/lang/Class;";
    private static final String FOR_NAME_3 =
            "(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;";
    private static final String BRIDGE_PREFIX = "eris$reflect$";
    private static final String FOR_NAME_BRIDGE = BRIDGE_PREFIX + "forName";
    private static final String DEFINE_BRIDGE = BRIDGE_PREFIX + "defineClass$";
    private static final String BYTES_RANGE = "([BII)[B";
    private static final String BYTES_BUFFER = "(Ljava/nio/ByteBuffer;)[B";
    private static final String BUFFER = "Ljava/nio/ByteBuffer;";

    private enum Kind {
        STATIC,
        VIRTUAL
    }

    /**
     * One redirected method: the proxy method it becomes (a virtual row gains the receiver as its
     * first parameter) and the kind of call. A method reference to a row is redirected too: all of
     * Paper's rows allow it.
     */
    private record Row(String proxyName, String proxyDescriptor, Kind kind) {}

    private static final Map<String, Row> ROWS = new HashMap<>();

    private static void row(String owner, String name, String descriptor, Kind kind) {
        String proxy =
                kind == Kind.STATIC ? descriptor : "(L" + owner + ";" + descriptor.substring(1);
        ROWS.put(key(owner, name, descriptor), new Row(name, proxy, kind));
    }

    private static String key(String owner, String name, String descriptor) {
        return owner + '.' + name + descriptor;
    }

    static {
        String fieldOfClass = "(Ljava/lang/String;)Ljava/lang/reflect/Field;";
        row(CLASS, "getField", fieldOfClass, Kind.VIRTUAL);
        row(CLASS, "getDeclaredField", fieldOfClass, Kind.VIRTUAL);
        String methodOfClass = "(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;";
        row(CLASS, "getMethod", methodOfClass, Kind.VIRTUAL);
        row(CLASS, "getDeclaredMethod", methodOfClass, Kind.VIRTUAL);

        String handle = ")Ljava/lang/invoke/MethodHandle;";
        String find = "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/invoke/MethodType;";
        row(LOOKUP, "findStatic", find + handle, Kind.VIRTUAL);
        row(LOOKUP, "findVirtual", find + handle, Kind.VIRTUAL);
        row(LOOKUP, "findSpecial", find + "Ljava/lang/Class;" + handle, Kind.VIRTUAL);
        row(LOOKUP, "findClass", "(Ljava/lang/String;)Ljava/lang/Class;", Kind.VIRTUAL);
        String field = "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/Class;";
        for (String name :
                new String[] {"findGetter", "findSetter", "findStaticGetter", "findStaticSetter"}) {
            row(LOOKUP, name, field + handle, Kind.VIRTUAL);
        }
        row(LOOKUP, "findVarHandle", field + ")Ljava/lang/invoke/VarHandle;", Kind.VIRTUAL);
        row(LOOKUP, "findStaticVarHandle", field + ")Ljava/lang/invoke/VarHandle;", Kind.VIRTUAL);
        row(
                LOOKUP,
                "bind",
                "(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/invoke/MethodType;" + handle,
                Kind.VIRTUAL);

        String bootstrap = "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;";
        row(
                LAMBDA_FACTORY,
                "metafactory",
                bootstrap
                        + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                        + "Ljava/lang/invoke/CallSite;",
                Kind.STATIC);
        row(
                LAMBDA_FACTORY,
                "altMetafactory",
                bootstrap
                        + "Ljava/lang/invoke/MethodType;[Ljava/lang/Object;)"
                        + "Ljava/lang/invoke/CallSite;",
                Kind.STATIC);
        row(
                CONSTANT_BOOTSTRAPS,
                "getStaticFinal",
                bootstrap + "Ljava/lang/Class;Ljava/lang/Class;)Ljava/lang/Object;",
                Kind.STATIC);
        row(
                CONSTANT_BOOTSTRAPS,
                "getStaticFinal",
                bootstrap + "Ljava/lang/Class;)Ljava/lang/Object;",
                Kind.STATIC);
        String varHandle =
                bootstrap
                        + "Ljava/lang/Class;Ljava/lang/Class;Ljava/lang/Class;)"
                        + "Ljava/lang/invoke/VarHandle;";
        row(CONSTANT_BOOTSTRAPS, "fieldVarHandle", varHandle, Kind.STATIC);
        row(CONSTANT_BOOTSTRAPS, "staticFieldVarHandle", varHandle, Kind.STATIC);
        row(
                METHOD_TYPE,
                "fromMethodDescriptorString",
                "(Ljava/lang/String;Ljava/lang/ClassLoader;)Ljava/lang/invoke/MethodType;",
                Kind.STATIC);
    }

    /** The four {@code ClassLoader} shapes of {@code defineClass} (Paper's own list). */
    private static final Set<String> LOADER_DEFINE_DESCRIPTORS =
            Set.of(
                    "([BII)Ljava/lang/Class;",
                    "(Ljava/lang/String;[BII)Ljava/lang/Class;",
                    "(Ljava/lang/String;[BIILjava/security/ProtectionDomain;)Ljava/lang/Class;",
                    "(Ljava/lang/String;Ljava/nio/ByteBuffer;Ljava/security/ProtectionDomain;)"
                            + "Ljava/lang/Class;");

    /** The two {@code SecureClassLoader} shapes. */
    private static final Set<String> SECURE_DEFINE_DESCRIPTORS =
            Set.of(
                    "(Ljava/lang/String;Ljava/nio/ByteBuffer;Ljava/security/CodeSource;)"
                            + "Ljava/lang/Class;",
                    "(Ljava/lang/String;[BIILjava/security/CodeSource;)Ljava/lang/Class;");

    /**
     * The names whose presence makes a class worth parsing. A name is a plain substring of the
     * class bytes (the constant pool holds names as modified UTF-8, which is ASCII for these), so a
     * false positive costs one parse and a false negative cannot happen. {@code bind} is matched as
     * a whole constant-pool entry (tag 1, length 4) because the bare word is too common.
     */
    private static final byte[][] HINTS = {
        ascii("forName"),
        ascii("loadClass"),
        ascii("getDeclaredField"),
        ascii("getField"),
        ascii("getDeclaredMethod"),
        ascii("getMethod"),
        ascii("findStatic"),
        ascii("findVirtual"),
        ascii("findSpecial"),
        ascii("findClass"),
        ascii("findGetter"),
        ascii("findSetter"),
        ascii("findVarHandle"),
        ascii("getStaticFinal"),
        ascii("fieldVarHandle"),
        ascii("staticFieldVarHandle"),
        ascii("fromMethodDescriptorString"),
        ascii("defineClass"),
        {1, 0, 4, 'b', 'i', 'n', 'd'}
    };

    /** The hints that start with a given byte, so one pass over the class looks at few of them. */
    private static final byte[][][] HINTS_BY_FIRST_BYTE = new byte[256][][];

    static {
        for (byte[] hint : HINTS) {
            int first = hint[0] & 0xff;
            byte[][] known = HINTS_BY_FIRST_BYTE[first];
            byte[][] grown = known == null ? new byte[1][] : Arrays.copyOf(known, known.length + 1);
            grown[grown.length - 1] = hint;
            HINTS_BY_FIRST_BYTE[first] = grown;
        }
    }

    private static final byte[] UTF8_METAFACTORY = ascii("metafactory");
    private static final byte[] UTF8_ALT_METAFACTORY = ascii("altMetafactory");
    private static final byte[] UTF8_LAMBDA_FACTORY = ascii(LAMBDA_FACTORY);

    private final AtomicInteger skippedOld = new AtomicInteger();
    private final AtomicInteger rewritten = new AtomicInteger();

    /**
     * Whether the redirects are on for a server: {@code [plugins] reflection-remap} in {@code
     * eris.toml} beside the plugins directory (default true), and {@code
     * -Dpaper.disablePluginRemapping=true} (Paper's switch) turns it off. {@code remap-spigot =
     * false} does not: Mojang-mapped plugins build {@code v1_21_R1} names too.
     */
    public static boolean enabled(java.nio.file.Path pluginsDirectory) {
        return systemEnabled()
                && PluginsConfig.flag(
                        pluginsDirectory,
                        "reflection-remap",
                        dev.brms.eris.meta.config.ErisConfigDefaults.REFLECTION_REMAP);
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

    /** What {@link SpigotReflection#definedBytes} runs: the redirects over defined bytes. */
    private static final ReflectionRedirects DEFINED =
            new ReflectionRedirects(
                    "<defineClass bytes>",
                    System.getLogger("dev.brms.eris.plugin.reflection"),
                    true);

    /**
     * Paper's {@code ReflectionRemapper#processClass} for the bytes a plugin class loader defines
     * itself: the reflection rewrite only. A failure keeps the bytes and is logged every time, as
     * Paper does (the bytes have no class name to dedupe on).
     */
    static byte[] processDefined(byte[] classBytes) {
        return DEFINED.transform("<defineClass bytes>", classBytes);
    }

    private final String plugin;
    private final System.Logger log;
    private final java.util.Set<String> reported =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private final boolean reportEvery;

    private ReflectionRedirects(String plugin, System.Logger log) {
        this(plugin, log, false);
    }

    private ReflectionRedirects(String plugin, System.Logger log, boolean reportEvery) {
        this.plugin = plugin;
        this.log = log;
        this.reportEvery = reportEvery;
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
            Rewrite rewrite = new Rewrite(writer, reader.getClassName(), existingMethods(reader));
            reader.accept(rewrite, 0);
            if (!rewrite.changed) {
                return classBytes;
            }
            rewritten.incrementAndGet();
            return writer.toByteArray();
        } catch (RuntimeException failed) {
            if (reportEvery || reported.add(className)) {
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

    /** The {@code name + descriptor} of every method the class already declares. */
    private static Set<String> existingMethods(ClassReader reader) {
        Set<String> methods = new java.util.HashSet<>();
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            int access,
                            String name,
                            String descriptor,
                            String signature,
                            String[] exceptions) {
                        methods.add(name + descriptor);
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return methods;
    }

    private static int major(byte[] bytes) {
        return ((bytes[6] & 0xff) << 8) | (bytes[7] & 0xff);
    }

    /**
     * Cheap byte test: does the class mention any of the reflective method names, or call one of
     * the two {@code LambdaMetafactory} bootstrap methods directly. No allocation.
     */
    static boolean mayReflect(byte[] bytes) {
        for (int i = 0; i < bytes.length; i++) {
            byte[][] candidates = HINTS_BY_FIRST_BYTE[bytes[i] & 0xff];
            if (candidates == null) {
                continue;
            }
            for (byte[] hint : candidates) {
                if (matchesAt(bytes, i, hint)) {
                    return true;
                }
            }
        }
        return callsMetafactoryDirectly(bytes);
    }

    private static boolean matchesAt(byte[] hay, int at, byte[] needle) {
        if (at + needle.length > hay.length) {
            return false;
        }
        for (int j = 1; j < needle.length; j++) {
            if (hay[at + j] != needle[j]) {
                return false;
            }
        }
        return true;
    }

    // The name "metafactory" is in every class that has a lambda (the bootstrap method handle), so
    // it is not a hint. A direct call is an invokestatic of the same Methodref, so the check finds
    // that constant-pool entry and looks for its use as an operand. A false positive only costs
    // one parse.

    private static boolean callsMetafactoryDirectly(byte[] b) {
        if (b.length < 12 || indexOf(b, UTF8_LAMBDA_FACTORY) < 0) {
            return false;
        }
        if (indexOf(b, UTF8_METAFACTORY) < 0 && indexOf(b, UTF8_ALT_METAFACTORY) < 0) {
            return false;
        }
        int factoryName = poolFind(b, POOL_UTF8, UTF8_LAMBDA_FACTORY, 0, 0);
        int factoryClass = factoryName == 0 ? 0 : poolFind(b, POOL_CLASS, null, factoryName, 0);
        if (factoryClass == 0) {
            return false;
        }
        return usesMethod(b, factoryClass, UTF8_METAFACTORY)
                || usesMethod(b, factoryClass, UTF8_ALT_METAFACTORY);
    }

    private static boolean usesMethod(byte[] b, int ownerClass, byte[] name) {
        int nameIndex = poolFind(b, POOL_UTF8, name, 0, 0);
        int nameAndType = nameIndex == 0 ? 0 : poolFind(b, POOL_NAME_AND_TYPE, null, nameIndex, 0);
        int methodRef =
                nameAndType == 0 ? 0 : poolFind(b, POOL_METHOD_REF, null, ownerClass, nameAndType);
        if (methodRef == 0) {
            return false;
        }
        byte high = (byte) (methodRef >> 8);
        byte low = (byte) methodRef;
        for (int i = 0; i + 2 < b.length; i++) {
            if (b[i] == (byte) Opcodes.INVOKESTATIC && b[i + 1] == high && b[i + 2] == low) {
                return true;
            }
        }
        return false;
    }

    private static final int POOL_UTF8 = 0;
    private static final int POOL_CLASS = 1;
    private static final int POOL_NAME_AND_TYPE = 2;
    private static final int POOL_METHOD_REF = 3;

    /**
     * Walks the constant pool for the first entry of a kind: a Utf8 equal to {@code text}; a Class
     * whose name index is {@code a}; a NameAndType whose name index is {@code a}; a Methodref with
     * class index {@code a} and name-and-type index {@code c}. Returns its index, or 0 when there
     * is none or the pool is malformed. No allocation.
     */
    private static int poolFind(byte[] b, int mode, byte[] text, int a, int c) {
        int count = u2(b, 8);
        int at = 10;
        for (int index = 1; index < count; index++) {
            if (at >= b.length) {
                return 0;
            }
            switch (b[at] & 0xff) {
                case 1 -> {
                    int length = u2(b, at + 1);
                    if (mode == POOL_UTF8
                            && length == text.length
                            && at + 3 + length <= b.length
                            && equalAt(b, at + 3, text)) {
                        return index;
                    }
                    at += 3 + length;
                }
                case 3, 4, 9, 11, 17, 18 -> at += 5;
                case 5, 6 -> {
                    at += 9;
                    index++;
                }
                case 7 -> {
                    if (mode == POOL_CLASS && u2(b, at + 1) == a) {
                        return index;
                    }
                    at += 3;
                }
                case 8, 16, 19, 20 -> at += 3;
                case 10 -> {
                    if (mode == POOL_METHOD_REF && u2(b, at + 1) == a && u2(b, at + 3) == c) {
                        return index;
                    }
                    at += 5;
                }
                case 12 -> {
                    if (mode == POOL_NAME_AND_TYPE && u2(b, at + 1) == a) {
                        return index;
                    }
                    at += 5;
                }
                case 15 -> at += 4;
                default -> {
                    return 0;
                }
            }
        }
        return 0;
    }

    private static boolean equalAt(byte[] hay, int at, byte[] needle) {
        for (int j = 0; j < needle.length; j++) {
            if (hay[at + j] != needle[j]) {
                return false;
            }
        }
        return true;
    }

    private static int u2(byte[] b, int at) {
        if (at + 1 >= b.length) {
            return 0;
        }
        return ((b[at] & 0xff) << 8) | (b[at + 1] & 0xff);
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

    // ---- the class hierarchy test of Paper's DefineClassRule ------------------------------------

    /**
     * Whether {@code internalName} is {@code target} or a subclass of it, with Paper's answer for a
     * class it cannot see: yes. Build 133 builds the rule with {@code assumeClassLoader = true},
     * and its class info provider only sees classes the server's own loader can load, so a plugin's
     * own classes are assumed. Resolved here without initialising the class (Paper's provider
     * initialises it).
     */
    private static boolean isSubclassOf(String internalName, String target) {
        if (internalName.equals(target)) {
            return true;
        }
        Class<?> type;
        try {
            type =
                    Class.forName(
                            internalName.replace('/', '.'),
                            false,
                            ReflectionRedirects.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError unknown) {
            return true;
        }
        try {
            return Class.forName(target.replace('/', '.'), false, null).isAssignableFrom(type);
        } catch (ClassNotFoundException impossible) {
            return false;
        }
    }

    // ---- the rewrite
    // -----------------------------------------------------------------------------

    /** A bridge method to add: the receiver type it takes and the call it makes. */
    private record DefineBridge(String name, String receiver, String descriptor) {}

    private static final class Rewrite extends ClassVisitor {

        private final String owner;
        private final Set<String> existing;
        private boolean isInterface;
        private int version;
        private String superName;
        private boolean forNameBridge;
        private final Map<String, DefineBridge> defineBridges = new LinkedHashMap<>();
        boolean changed;

        Rewrite(ClassVisitor next, String owner, Set<String> existing) {
            super(Opcodes.ASM9, next);
            this.owner = owner;
            this.existing = existing;
        }

        @Override
        public void visit(
                int version,
                int access,
                String name,
                String signature,
                String superName,
                String[] interfaces) {
            this.version = version & 0xffff;
            this.isInterface = (access & Opcodes.ACC_INTERFACE) != 0;
            this.superName = superName;
            super.visit(version, access, name, signature, superName, interfaces);
        }

        @Override
        public MethodVisitor visitMethod(
                int access, String name, String descriptor, String signature, String[] exceptions) {
            MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
            if (next == null || name.startsWith(BRIDGE_PREFIX)) {
                return next; // our own bridges are never rewritten again
            }
            return new Calls(next);
        }

        @Override
        public void visitEnd() {
            if (forNameBridge && !existing.contains(FOR_NAME_BRIDGE + FOR_NAME_1)) {
                writeForNameBridge();
            }
            for (DefineBridge bridge : defineBridges.values()) {
                writeDefineBridge(bridge);
            }
            super.visitEnd();
        }

        private void writeForNameBridge() {
            MethodVisitor m =
                    super.visitMethod(
                            Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                            FOR_NAME_BRIDGE,
                            FOR_NAME_1,
                            null,
                            new String[] {"java/lang/ClassNotFoundException"});
            m.visitCode();
            m.visitVarInsn(Opcodes.ALOAD, 0);
            m.visitLdcInsn(Type.getObjectType(owner));
            m.visitMethodInsn(
                    Opcodes.INVOKESTATIC,
                    PROXY,
                    "forName",
                    "(Ljava/lang/String;Ljava/lang/Class;)Ljava/lang/Class;",
                    false);
            m.visitInsn(Opcodes.ARETURN);
            m.visitMaxs(2, 1);
            m.visitEnd();
        }

        /**
         * The bridge of one {@code defineClass} call shape. Straight-line code (no frame needed):
         * copy and redirect the bytes, then make the original call with the new array at offset 0.
         * Locals: the receiver, the original parameters, then the new array.
         */
        private void writeDefineBridge(DefineBridge bridge) {
            Type[] parameters = Type.getArgumentTypes(bridge.descriptor());
            MethodVisitor m =
                    super.visitMethod(
                            Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                            bridge.name(),
                            bridgeDescriptor(bridge),
                            null,
                            null);
            m.visitCode();
            boolean named = parameters[0].getSort() == Type.OBJECT;
            int bytes = named ? 2 : 1; // local slot of the byte[] or ByteBuffer argument
            boolean buffer = parameters[bytes - 1].getDescriptor().equals(BUFFER);
            int fresh = parameters.length + 1;
            m.visitVarInsn(Opcodes.ALOAD, bytes);
            if (buffer) {
                m.visitMethodInsn(Opcodes.INVOKESTATIC, PROXY, "definedBytes", BYTES_BUFFER, false);
            } else {
                m.visitVarInsn(Opcodes.ILOAD, bytes + 1);
                m.visitVarInsn(Opcodes.ILOAD, bytes + 2);
                m.visitMethodInsn(Opcodes.INVOKESTATIC, PROXY, "definedBytes", BYTES_RANGE, false);
            }
            m.visitVarInsn(Opcodes.ASTORE, fresh);
            m.visitVarInsn(Opcodes.ALOAD, 0);
            if (named) {
                m.visitVarInsn(Opcodes.ALOAD, 1);
            }
            m.visitVarInsn(Opcodes.ALOAD, fresh);
            int next;
            if (buffer) {
                m.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        "java/nio/ByteBuffer",
                        "wrap",
                        "([B)Ljava/nio/ByteBuffer;",
                        false);
                next = bytes + 1;
            } else {
                m.visitInsn(Opcodes.ICONST_0);
                m.visitVarInsn(Opcodes.ALOAD, fresh);
                m.visitInsn(Opcodes.ARRAYLENGTH);
                next = bytes + 3;
            }
            if (next <= parameters.length) {
                m.visitVarInsn(Opcodes.ALOAD, next); // the protection domain or the code source
            }
            m.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    bridge.receiver(),
                    "defineClass",
                    bridge.descriptor(),
                    false);
            m.visitInsn(Opcodes.ARETURN);
            m.visitMaxs(8, fresh + 1);
            m.visitEnd();
        }

        private static String bridgeDescriptor(DefineBridge bridge) {
            return "(L" + bridge.receiver() + ";" + bridge.descriptor().substring(1);
        }

        /**
         * Paper's {@code DefineClassRule} for a call {@code o.defineClass(descriptor)} made from
         * this class: a non-static call of a {@code ClassLoader} shape, from a class whose
         * superclass is a class loader, on a receiver typed as this class or as a class loader.
         */
        private boolean defineCandidate(int opcode, String o, String descriptor) {
            if (opcode != Opcodes.INVOKEVIRTUAL && opcode != Opcodes.INVOKESPECIAL) {
                return false;
            }
            boolean secure = SECURE_DEFINE_DESCRIPTORS.contains(descriptor);
            if (!secure && !LOADER_DEFINE_DESCRIPTORS.contains(descriptor)) {
                return false;
            }
            if (superName == null) {
                return false;
            }
            String target = secure ? SECURE_LOADER : LOADER;
            return isSubclassOf(superName, target) && (o.equals(owner) || isSubclassOf(o, target));
        }

        /**
         * The bridge for a call. A super call ({@code invokespecial}) has this class as its
         * receiver; any other call keeps the type javac gave it, so the bridge verifies exactly as
         * the call did, protected access included.
         */
        private DefineBridge defineBridge(int opcode, String o, String descriptor) {
            String receiver = opcode == Opcodes.INVOKESPECIAL ? owner : o;
            String key = receiver + '|' + descriptor;
            DefineBridge bridge = defineBridges.get(key);
            if (bridge == null) {
                int n = defineBridges.size();
                while (hasMemberNamed(DEFINE_BRIDGE + n)) {
                    n++;
                }
                bridge = new DefineBridge(DEFINE_BRIDGE + n, receiver, descriptor);
                defineBridges.put(key, bridge);
            }
            return bridge;
        }

        /** Whether the class declares a method of that name, or an earlier bridge took it. */
        private boolean hasMemberNamed(String name) {
            for (String method : existing) {
                if (method.startsWith(name + "(")) {
                    return true;
                }
            }
            for (DefineBridge bridge : defineBridges.values()) {
                if (bridge.name().equals(name)) {
                    return true;
                }
            }
            return false;
        }

        private final class Calls extends MethodVisitor {

            private boolean pushedClass;

            Calls(MethodVisitor next) {
                super(Opcodes.ASM9, next);
            }

            @Override
            public void visitMethodInsn(
                    int opcode, String o, String name, String descriptor, boolean itf) {
                if (!itf && redirectCall(opcode, o, name, descriptor)) {
                    return;
                }
                super.visitMethodInsn(opcode, o, name, descriptor, itf);
            }

            private boolean redirectCall(int opcode, String o, String name, String descriptor) {
                if (opcode == Opcodes.INVOKESTATIC && o.equals(CLASS) && name.equals("forName")) {
                    if (descriptor.equals(FOR_NAME_1)) {
                        // Stack: name. The class literal goes on top; the proxy takes both.
                        super.visitLdcInsn(Type.getObjectType(owner));
                        pushedClass = true;
                        redirect(
                                "forName",
                                "(Ljava/lang/String;Ljava/lang/Class;)Ljava/lang/Class;");
                        return true;
                    }
                    if (descriptor.equals(FOR_NAME_3)) {
                        redirect("forName", descriptor); // labelled superset
                        return true;
                    }
                    return false;
                }
                if (opcode == Opcodes.INVOKEVIRTUAL
                        && o.equals(LOADER)
                        && name.equals("loadClass")
                        && descriptor.equals(FOR_NAME_1)) {
                    redirect(
                            "loadClass",
                            "(Ljava/lang/ClassLoader;Ljava/lang/String;)Ljava/lang/Class;");
                    return true; // labelled superset
                }
                Row row = ROWS.get(key(o, name, descriptor));
                if (row != null) {
                    int expected =
                            row.kind() == Kind.STATIC
                                    ? Opcodes.INVOKESTATIC
                                    : Opcodes.INVOKEVIRTUAL;
                    if (opcode != expected) {
                        return false;
                    }
                    redirect(row.proxyName(), row.proxyDescriptor());
                    return true;
                }
                if (name.equals("defineClass") && defineCandidate(opcode, o, descriptor)) {
                    DefineBridge bridge = defineBridge(opcode, o, descriptor);
                    changed = true;
                    super.visitMethodInsn(
                            Opcodes.INVOKESTATIC,
                            owner,
                            bridge.name(),
                            bridgeDescriptor(bridge),
                            isInterface);
                    return true;
                }
                return false;
            }

            private void redirect(String name, String descriptor) {
                changed = true;
                super.visitMethodInsn(Opcodes.INVOKESTATIC, PROXY, name, descriptor, false);
            }

            @Override
            public void visitInvokeDynamicInsn(
                    String name, String descriptor, Handle bootstrap, Object... arguments) {
                if (bootstrap.getOwner().equals(LAMBDA_FACTORY)
                        && arguments.length > 1
                        && arguments[1] instanceof Handle implementation) {
                    Handle replacement = redirectHandle(implementation);
                    if (replacement != null) {
                        arguments = arguments.clone();
                        arguments[1] = replacement;
                        changed = true;
                    }
                }
                super.visitInvokeDynamicInsn(name, descriptor, bootstrap, arguments);
            }

            private Handle redirectHandle(Handle h) {
                if (h.isInterface()) {
                    return null;
                }
                if (h.getTag() == Opcodes.H_INVOKESTATIC
                        && h.getOwner().equals(CLASS)
                        && !(isInterface && version < Opcodes.V1_8)
                        && h.getName().equals("forName")
                        && h.getDesc().equals(FOR_NAME_1)) {
                    forNameBridge = true;
                    return new Handle(
                            Opcodes.H_INVOKESTATIC,
                            owner,
                            FOR_NAME_BRIDGE,
                            FOR_NAME_1,
                            isInterface);
                }
                Row row = ROWS.get(key(h.getOwner(), h.getName(), h.getDesc()));
                if (row == null) {
                    return null;
                }
                int expected =
                        row.kind() == Kind.STATIC
                                ? Opcodes.H_INVOKESTATIC
                                : Opcodes.H_INVOKEVIRTUAL;
                if (h.getTag() != expected) {
                    return null;
                }
                return new Handle(
                        Opcodes.H_INVOKESTATIC,
                        PROXY,
                        row.proxyName(),
                        row.proxyDescriptor(),
                        false);
            }

            @Override
            public void visitMaxs(int maxStack, int maxLocals) {
                super.visitMaxs(pushedClass ? maxStack + 1 : maxStack, maxLocals);
                pushedClass = false;
            }
        }
    }
}
