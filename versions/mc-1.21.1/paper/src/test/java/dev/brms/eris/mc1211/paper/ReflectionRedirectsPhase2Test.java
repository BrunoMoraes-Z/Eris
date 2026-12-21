// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.management.ThreadMXBean;
import dev.brms.eris.plugin.remap.ReflectionIndex;
import dev.brms.eris.plugin.remap.ReflectionIndexTesting;
import dev.brms.eris.plugin.remap.TinyMappings;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Phase 2 of the call-site rewriter (ADR-017 Amendment C, track C3): the {@code
 * MethodHandles.Lookup} family, the direct bootstrap calls, {@code fromMethodDescriptorString},
 * method references, and the bytes handed to {@code defineClass}. The plugin classes are compiled
 * with javac at test time (so the {@code invokedynamic} shapes are the real ones), rewritten,
 * defined in a loader of their own and run against an index whose "game" classes are nested types
 * of this test.
 */
class ReflectionRedirectsPhase2Test {

    /** A game class: Spigot names are in the index below. */
    public static class Game {
        public int count;
        public static final int LIMIT = 7;
        public static final Game INSTANCE = new Game();
        public final String label = "x";

        public static int twice(int value) {
            return value * 2;
        }

        public int bump(int value) {
            return value + 1;
        }

        public String unmapped() {
            return "u";
        }
    }

    /** A functional interface whose single method has a different Spigot name. */
    public interface Namer {
        String name();
    }

    private static String internal(Class<?> type) {
        return type.getName().replace('.', '/');
    }

    /** Spigot names: net/minecraft/spigot/Game (count=n, LIMIT=L, label=l, twice=t, bump=b). */
    private static ReflectionIndex index() throws IOException {
        String text =
                "tiny\t2\t0\tmojang+yarn\tspigot\n"
                        + "c\t"
                        + internal(Game.class)
                        + "\tnet/minecraft/spigot/Game\n"
                        + "\tf\tI\tcount\tn\n"
                        + "\tf\tI\tLIMIT\tL\n"
                        + "\tf\tL"
                        + internal(Game.class)
                        + ";\tINSTANCE\tI\n"
                        + "\tf\tLjava/lang/String;\tlabel\tl\n"
                        + "\tm\t(I)I\ttwice\tt\n"
                        + "\tm\t(I)I\tbump\tb\n"
                        + "c\t"
                        + internal(Namer.class)
                        + "\tnet/minecraft/spigot/Namer\n"
                        + "\tm\t()Ljava/lang/String;\tname\tc\n";
        return ReflectionIndex.of(
                TinyMappings.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))));
    }

    @TempDir Path dir;

    @BeforeEach
    void publish() throws IOException {
        ReflectionIndexTesting.publish(index());
    }

    @AfterEach
    void clear() {
        ReflectionIndexTesting.clear();
    }

    // ---- fixtures --------------------------------------------------------------------------

    private static final String LOOKUPS =
            """
            package com.x;
            import java.lang.invoke.*;
            public class Lookups {
                public static MethodHandle virtual(Class<?> c, String n, MethodType t) throws Exception {
                    return MethodHandles.lookup().findVirtual(c, n, t);
                }
                public static MethodHandle stat(Class<?> c, String n, MethodType t) throws Exception {
                    return MethodHandles.lookup().findStatic(c, n, t);
                }
                public static MethodHandle special(Class<?> c, String n, MethodType t, Class<?> k) throws Exception {
                    return MethodHandles.lookup().findSpecial(c, n, t, k);
                }
                public static MethodHandle ctor(Class<?> c, MethodType t) throws Exception {
                    return MethodHandles.lookup().findConstructor(c, t);
                }
                public static MethodHandle getter(Class<?> c, String n, Class<?> t) throws Exception {
                    return MethodHandles.lookup().findGetter(c, n, t);
                }
                public static MethodHandle setter(Class<?> c, String n, Class<?> t) throws Exception {
                    return MethodHandles.lookup().findSetter(c, n, t);
                }
                public static MethodHandle staticGetter(Class<?> c, String n, Class<?> t) throws Exception {
                    return MethodHandles.lookup().findStaticGetter(c, n, t);
                }
                public static MethodHandle staticSetter(Class<?> c, String n, Class<?> t) throws Exception {
                    return MethodHandles.lookup().findStaticSetter(c, n, t);
                }
                public static VarHandle varHandle(Class<?> c, String n, Class<?> t) throws Exception {
                    return MethodHandles.lookup().findVarHandle(c, n, t);
                }
                public static VarHandle staticVarHandle(Class<?> c, String n, Class<?> t) throws Exception {
                    return MethodHandles.lookup().findStaticVarHandle(c, n, t);
                }
                public static MethodHandle bind(Object o, String n, MethodType t) throws Exception {
                    return MethodHandles.lookup().bind(o, n, t);
                }
                public static Class<?> findClass(String n) throws Exception {
                    return MethodHandles.lookup().findClass(n);
                }
                public static MethodType descriptor(String d, ClassLoader l) {
                    return MethodType.fromMethodDescriptorString(d, l);
                }
                public static Object staticFinal4(String n, Class<?> t, Class<?> d) {
                    return ConstantBootstraps.getStaticFinal(MethodHandles.lookup(), n, t, d);
                }
                public static Object staticFinal3(String n, Class<?> t) {
                    return ConstantBootstraps.getStaticFinal(MethodHandles.lookup(), n, t);
                }
                public static VarHandle fieldVarHandle(String n, Class<?> d, Class<?> t) {
                    return ConstantBootstraps.fieldVarHandle(MethodHandles.lookup(), n, VarHandle.class, d, t);
                }
                public static VarHandle staticFieldVarHandle(String n, Class<?> d, Class<?> t) {
                    return ConstantBootstraps.staticFieldVarHandle(MethodHandles.lookup(), n, VarHandle.class, d, t);
                }
                public static String hello() { return "hello"; }
                public static Object namer(Class<?> iface, String method) throws Throwable {
                    MethodHandle impl = MethodHandles.lookup().findStatic(Lookups.class, "hello", MethodType.methodType(String.class));
                    CallSite site = LambdaMetafactory.metafactory(
                            MethodHandles.lookup(), method, MethodType.methodType(iface),
                            MethodType.methodType(String.class), impl, MethodType.methodType(String.class));
                    return site.getTarget().invoke();
                }
                public static Object altNamer(Class<?> iface, String method) throws Throwable {
                    MethodHandle impl = MethodHandles.lookup().findStatic(Lookups.class, "hello", MethodType.methodType(String.class));
                    CallSite site = LambdaMetafactory.altMetafactory(
                            MethodHandles.lookup(), method, MethodType.methodType(iface),
                            MethodType.methodType(String.class), impl, MethodType.methodType(String.class), 0);
                    return site.getTarget().invoke();
                }
                public static Object altMissing(Class<?> iface) throws Throwable {
                    return LambdaMetafactory.altMetafactory(MethodHandles.lookup(), "name", MethodType.methodType(iface));
                }
                public static Object defined(byte[] bytes) throws Exception {
                    return MethodHandles.lookup().defineClass(bytes);
                }
            }
            """;

    private static final String REFS =
            """
            package com.x;
            import java.lang.invoke.*;
            import java.lang.reflect.*;
            public class Refs {
                interface ForName { Class<?> apply(String n) throws Exception; }
                interface ForName3 { Class<?> apply(String n, boolean i, ClassLoader l) throws Exception; }
                interface Load { Class<?> apply(ClassLoader l, String n) throws Exception; }
                interface Get { Method apply(Class<?> c, String n, Class<?>... p) throws Exception; }
                interface Field1 { Field apply(Class<?> c, String n) throws Exception; }
                interface Find { MethodHandle apply(MethodHandles.Lookup l, Class<?> c, String n, MethodType t) throws Exception; }
                public static Class<?> forNameRef(String n) throws Exception { ForName f = Class::forName; return f.apply(n); }
                public static Class<?> forName3Ref(String n, ClassLoader l) throws Exception { ForName3 f = Class::forName; return f.apply(n, true, l); }
                public static Class<?> loadRef(ClassLoader l, String n) throws Exception { Load f = ClassLoader::loadClass; return f.apply(l, n); }
                public static Method getMethodRef(Class<?> c, String n) throws Exception { Get f = Class::getMethod; return f.apply(c, n, int.class); }
                public static Field getDeclaredFieldRef(Class<?> c, String n) throws Exception { Field1 f = Class::getDeclaredField; return f.apply(c, n); }
                public static MethodHandle findVirtualRef(Class<?> c, String n, MethodType t) throws Exception { Find f = MethodHandles.Lookup::findVirtual; return f.apply(MethodHandles.lookup(), c, n, t); }
                public static Class<?> lambdaBody(String n) throws Exception { ForName f = x -> Class.forName(x); return f.apply(n); }
            }
            """;

    private static final String DEFINERS =
            """
            package com.x;
            import java.nio.ByteBuffer;
            import java.security.*;
            public class Definers {
                public static class Plain extends ClassLoader {
                    public Plain(ClassLoader parent) { super(parent); }
                    public Class<?> a(byte[] b) { return defineClass(b, 0, b.length); }
                    public Class<?> b(String n, byte[] b) { return defineClass(n, b, 0, b.length); }
                    public Class<?> c(String n, byte[] b) { return defineClass(n, b, 0, b.length, (ProtectionDomain) null); }
                    public Class<?> d(String n, byte[] b) { return defineClass(n, ByteBuffer.wrap(b), (ProtectionDomain) null); }
                }
                public static class Secure extends SecureClassLoader {
                    public Secure(ClassLoader parent) { super(parent); }
                    public Class<?> e(String n, byte[] b) { return defineClass(n, b, 0, b.length, (CodeSource) null); }
                    public Class<?> f(String n, byte[] b) { return defineClass(n, ByteBuffer.wrap(b), (CodeSource) null); }
                }
                public static class Sub extends Plain {
                    public Sub(ClassLoader parent) { super(parent); }
                    public Class<?> viaSuper(String n, byte[] b) { return super.defineClass(n, b, 0, b.length); }
                }
                public static class NotALoader {
                    public Class<?> defineClass(String n, byte[] b, int o, int l) { return null; }
                    public Class<?> call(String n, byte[] b) { return defineClass(n, b, 0, b.length); }
                }
            }
            """;

    private static final String PAYLOAD =
            """
            package com.x;
            public class Payload {
                public static Class<?> run(String name) throws Exception { return Class.forName(name); }
            }
            """;

    private static final String LAMBDAS =
            """
            package com.x;
            public class OnlyLambdas {
                public static Runnable make(String s) { return () -> System.out.println(s); }
                public static java.util.function.Function<String, Integer> len() { return String::length; }
            }
            """;

    /** Compiles the given sources (class name to text) and returns every class file by name. */
    private Map<String, byte[]> compile(Map<String, String> sources) throws IOException {
        return compile(sources, new String[0]);
    }

    private Map<String, byte[]> compile(Map<String, String> sources, String... extra)
            throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).as("a JDK is needed to compile the fixtures").isNotNull();
        Path src = Files.createTempDirectory(dir, "src");
        Path out = Files.createTempDirectory(dir, "out");
        List<String> arguments =
                new ArrayList<>(List.of("-proc:none", "-nowarn", "-d", out.toString()));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = src.resolve(source.getKey().replace('.', '/') + ".java");
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            arguments.add(file.toString());
        }
        int status = compiler.run(null, null, null, arguments.toArray(new String[0]));
        assertThat(status).as("javac").isZero();
        Map<String, byte[]> classes = new HashMap<>();
        try (Stream<Path> files = Files.walk(out)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                String name =
                        out.relativize(file)
                                .toString()
                                .replace('\\', '.')
                                .replace('/', '.')
                                .replaceAll("\\.class$", "");
                classes.put(name, Files.readAllBytes(file));
            }
        }
        return classes;
    }

    private static final class Defining extends ClassLoader {
        private final Map<String, byte[]> bytes;

        Defining(Map<String, byte[]> bytes) {
            super(ReflectionRedirectsPhase2Test.class.getClassLoader());
            this.bytes = bytes;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] data = bytes.get(name);
            if (data == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, data, 0, data.length);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> own = findLoadedClass(name);
                if (own == null && bytes.containsKey(name)) {
                    own = findClass(name);
                }
                if (own != null) {
                    return own;
                }
            }
            return super.loadClass(name, resolve);
        }
    }

    /** The compiled classes after the transformer, defined by a loader of their own. */
    private Defining rewritten(Map<String, String> sources) throws IOException {
        Map<String, byte[]> out = new HashMap<>();
        ReflectionRedirects redirects = ReflectionRedirects.forPlugin("Plug", new QuietLogger());
        compile(sources).forEach((name, data) -> out.put(name, redirects.transform(name, data)));
        return new Defining(out);
    }

    private Map<String, byte[]> rewrittenBytes(Map<String, String> sources) throws IOException {
        Map<String, byte[]> out = new HashMap<>();
        ReflectionRedirects redirects = ReflectionRedirects.forPlugin("Plug", new QuietLogger());
        compile(sources).forEach((name, data) -> out.put(name, redirects.transform(name, data)));
        return out;
    }

    private static Object call(Class<?> type, String method, Object... args) throws Throwable {
        for (Method m : type.getMethods()) {
            if (m.getName().equals(method) && m.getParameterCount() == args.length) {
                try {
                    return m.invoke(null, args);
                } catch (java.lang.reflect.InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        }
        throw new IllegalArgumentException(method);
    }

    private static final String SPIGOT_GAME = "net.minecraft.spigot.Game";
    private static final String SPIGOT_NAMER = "net.minecraft.spigot.Namer";

    // ---- the Lookup family -----------------------------------------------------------------

    @Test
    void theLookupFamilyMapsSpigotNamesAndFindConstructorIsLeftAlone() throws Throwable {
        Class<?> lookups = rewritten(Map.of("com.x.Lookups", LOOKUPS)).loadClass("com.x.Lookups");
        MethodType intToInt = MethodType.methodType(int.class, int.class);

        MethodHandle virtual = (MethodHandle) call(lookups, "virtual", Game.class, "b", intToInt);
        assertThat((int) virtual.invoke(new Game(), 4)).isEqualTo(5);
        MethodHandle stat = (MethodHandle) call(lookups, "stat", Game.class, "t", intToInt);
        assertThat((int) stat.invoke(4)).isEqualTo(8);
        MethodHandle getter = (MethodHandle) call(lookups, "getter", Game.class, "n", int.class);
        Game game = new Game();
        game.count = 3;
        assertThat((int) getter.invoke(game)).isEqualTo(3);
        MethodHandle setter = (MethodHandle) call(lookups, "setter", Game.class, "n", int.class);
        setter.invoke(game, 9);
        assertThat(game.count).isEqualTo(9);
        MethodHandle staticGetter =
                (MethodHandle) call(lookups, "staticGetter", Game.class, "L", int.class);
        assertThat((int) staticGetter.invoke()).isEqualTo(7);
        // A final static field: the mapped name is found, then the JDK refuses to write it. The
        // unmapped name would have been a NoSuchFieldException.
        assertThatThrownBy(() -> call(lookups, "staticSetter", Game.class, "L", int.class))
                .isInstanceOf(IllegalAccessException.class);
        VarHandle varHandle = (VarHandle) call(lookups, "varHandle", Game.class, "n", int.class);
        assertThat((int) varHandle.get(game)).isEqualTo(9);
        VarHandle staticVarHandle =
                (VarHandle) call(lookups, "staticVarHandle", Game.class, "L", int.class);
        assertThat((int) staticVarHandle.get()).isEqualTo(7);
        MethodHandle bound = (MethodHandle) call(lookups, "bind", new Game(), "b", intToInt);
        assertThat((int) bound.invoke(1)).isEqualTo(2);
        assertThat((Class<?>) call(lookups, "findClass", SPIGOT_GAME)).isSameAs(Game.class);

        // A name no table knows passes through; the name of the Mojang side is not a Spigot name.
        MethodHandle plain =
                (MethodHandle)
                        call(
                                lookups,
                                "virtual",
                                Game.class,
                                "unmapped",
                                MethodType.methodType(String.class));
        assertThat((String) plain.invoke(new Game())).isEqualTo("u");
        assertThatThrownBy(() -> call(lookups, "virtual", Game.class, "t", intToInt))
                .isInstanceOf(IllegalAccessException.class); // mapped, but static: refused
        // findConstructor has no name: Paper has no rule, so the call is untouched.
        assertThat(
                        ((MethodHandle)
                                        call(
                                                lookups,
                                                "ctor",
                                                Game.class,
                                                MethodType.methodType(void.class)))
                                .type())
                .isEqualTo(MethodType.methodType(Game.class));
        List<String> calls =
                calls(rewrittenBytes(Map.of("com.x.Lookups", LOOKUPS)).get("com.x.Lookups"));
        assertThat(calls)
                .contains("INVOKEVIRTUAL java/lang/invoke/MethodHandles$Lookup.findConstructor");
        assertThat(calls).noneMatch(c -> c.contains("Lookup.findVirtual"));
    }

    @Test
    void findSpecialMapsTheNameBeforeTheAccessCheck() throws Throwable {
        Class<?> lookups = rewritten(Map.of("com.x.Lookups", LOOKUPS)).loadClass("com.x.Lookups");
        // The mapped method exists, so the JDK reaches the special-caller check and refuses; the
        // unmapped name would have been a NoSuchMethodException.
        assertThatThrownBy(() ->
                        call(
                                lookups,
                                "special",
                                Game.class,
                                "b",
                                MethodType.methodType(int.class, int.class),
                                lookups))
                .isInstanceOf(IllegalAccessException.class);
    }

    // ---- bootstrap methods called directly -------------------------------------------------

    @Test
    void metafactoryNamesTheInterfaceMethodWithItsMojangName() throws Throwable {
        Class<?> lookups = rewritten(Map.of("com.x.Lookups", LOOKUPS)).loadClass("com.x.Lookups");
        Namer namer = (Namer) call(lookups, "namer", Namer.class, "c");
        assertThat(namer.name()).isEqualTo("hello");
        Namer alt = (Namer) call(lookups, "altNamer", Namer.class, "c");
        assertThat(alt.name()).isEqualTo("hello");
        assertThatThrownBy(() -> call(lookups, "altMissing", Namer.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("illegal or missing argument");
    }

    @Test
    void constantBootstrapsMapFieldNamesOnTheDeclaringClass() throws Throwable {
        Class<?> lookups = rewritten(Map.of("com.x.Lookups", LOOKUPS)).loadClass("com.x.Lookups");
        assertThat(call(lookups, "staticFinal4", "L", int.class, Game.class)).isEqualTo(7);
        assertThat(call(lookups, "staticFinal3", "I", Game.class)).isSameAs(Game.INSTANCE);
        VarHandle field = (VarHandle) call(lookups, "fieldVarHandle", "n", Game.class, int.class);
        Game game = new Game();
        game.count = 4;
        assertThat((int) field.get(game)).isEqualTo(4);
        VarHandle staticField =
                (VarHandle) call(lookups, "staticFieldVarHandle", "L", Game.class, int.class);
        assertThat((int) staticField.get()).isEqualTo(7);
    }

    @Test
    void methodTypeDescriptorSegmentsAreMappedAsClassNames() throws Throwable {
        Class<?> lookups = rewritten(Map.of("com.x.Lookups", LOOKUPS)).loadClass("com.x.Lookups");
        ClassLoader loader = ReflectionRedirectsPhase2Test.class.getClassLoader();
        MethodType mapped =
                (MethodType)
                        call(
                                lookups,
                                "descriptor",
                                "(Lnet/minecraft/spigot/Game;I[Lnet/minecraft/spigot/Game;)Ljava/lang/String;",
                                loader);
        assertThat(mapped)
                .isEqualTo(
                        MethodType.methodType(String.class, Game.class, int.class, Game[].class));
        MethodType plain = (MethodType) call(lookups, "descriptor", "(IJ)V", loader);
        assertThat(plain).isEqualTo(MethodType.methodType(void.class, int.class, long.class));
        // A malformed segment is reported by the JDK, as it would have been.
        assertThatThrownBy(() -> call(lookups, "descriptor", "(Lnet/minecraft/x)V", loader))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---- method references (invokedynamic) -------------------------------------------------

    @Test
    void methodReferencesToRedirectedTargetsAreRedirectedLikeInPaper() throws Throwable {
        Map<String, byte[]> bytes = rewrittenBytes(Map.of("com.x.Refs", REFS));
        List<String> handles = bootstrapHandles(bytes.get("com.x.Refs"));
        assertThat(handles)
                .as("handles of java.lang.Class that Paper rewrites are gone")
                .noneMatch(h ->
                        h.startsWith("H_INVOKESTATIC java/lang/Class.forName(Ljava/lang/String;)"))
                .noneMatch(h -> h.contains("java/lang/Class.getMethod"))
                .noneMatch(h -> h.contains("java/lang/Class.getDeclaredField"))
                .noneMatch(h -> h.contains("MethodHandles$Lookup.findVirtual"));
        assertThat(handles)
                .contains(
                        "H_INVOKESTATIC com/x/Refs.eris$reflect$forName(Ljava/lang/String;)Ljava/lang/Class;",
                        "H_INVOKESTATIC dev/brms/eris/mc1211/paper/SpigotReflection.getMethod(Ljava/lang/Class;Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;")
                // What Paper does not redirect stays as compiled (the labelled supersets too).
                .contains(
                        "H_INVOKESTATIC java/lang/Class.forName(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;",
                        "H_INVOKEVIRTUAL java/lang/ClassLoader.loadClass(Ljava/lang/String;)Ljava/lang/Class;");

        Class<?> refs = new Defining(bytes).loadClass("com.x.Refs");
        assertThat((Class<?>) call(refs, "forNameRef", SPIGOT_GAME)).isSameAs(Game.class);
        assertThat(((Method) call(refs, "getMethodRef", Game.class, "b")).getName())
                .isEqualTo("bump");
        assertThat(
                        ((java.lang.reflect.Field)
                                        call(refs, "getDeclaredFieldRef", Game.class, "n"))
                                .getName())
                .isEqualTo("count");
        assertThat(
                        ((MethodHandle)
                                        call(
                                                refs,
                                                "findVirtualRef",
                                                Game.class,
                                                "b",
                                                MethodType.methodType(int.class, int.class)))
                                .type())
                .isEqualTo(MethodType.methodType(int.class, Game.class, int.class));
        // The body of a lambda is an ordinary invokestatic in a synthetic method.
        assertThat((Class<?>) call(refs, "lambdaBody", SPIGOT_GAME)).isSameAs(Game.class);
        // Not redirected, as in Paper: the 3-argument forName and loadClass references.
        ClassLoader loader = ReflectionRedirectsPhase2Test.class.getClassLoader();
        assertThatThrownBy(() -> call(refs, "forName3Ref", SPIGOT_GAME, loader))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> call(refs, "loadRef", loader, SPIGOT_GAME))
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    void theForNameReferenceLoadsWithTheLoaderOfTheClassHoldingIt() throws Throwable {
        Map<String, byte[]> bytes = rewrittenBytes(Map.of("com.x.Refs", REFS));
        Map<String, byte[]> only = new HashMap<>(bytes);
        only.put(
                "com.x.PluginOnly",
                compile(Map.of("com.x.PluginOnly", "package com.x; public class PluginOnly {}"))
                        .get("com.x.PluginOnly"));
        Defining loader = new Defining(only);
        Class<?> refs = loader.loadClass("com.x.Refs");
        Class<?> found = (Class<?>) call(refs, "forNameRef", "com.x.PluginOnly");
        assertThat(found.getClassLoader()).isSameAs(loader);
    }

    @Test
    void anInterfaceHoldingAForNameReferenceGainsAPrivateStaticBridge() throws Throwable {
        String source =
                """
                package com.x;
                public interface IfaceRef {
                    interface ForName { Class<?> apply(String n) throws Exception; }
                    static Class<?> find(String n) throws Exception {
                        ForName f = Class::forName;
                        return f.apply(n);
                    }
                }
                """;
        Map<String, byte[]> bytes = rewrittenBytes(Map.of("com.x.IfaceRef", source));
        List<String> handles = bootstrapHandles(bytes.get("com.x.IfaceRef"));
        assertThat(handles)
                .containsExactly(
                        "H_INVOKESTATIC com/x/IfaceRef.eris$reflect$forName(Ljava/lang/String;)Ljava/lang/Class;");
        Class<?> iface = new Defining(bytes).loadClass("com.x.IfaceRef");
        assertThat((Class<?>) call(iface, "find", SPIGOT_GAME)).isSameAs(Game.class);
    }

    // ---- idempotence, name clashes, loaders -------------------------------------------------

    private static byte[] twice(ReflectionRedirects redirects, String name, byte[] bytes) {
        byte[] once = redirects.transform(name, bytes);
        byte[] again = redirects.transform(name, once);
        assertThat(again).as(name + ": a second pass changes nothing").isSameAs(once);
        return again;
    }

    @Test
    void aSecondPassOverRewrittenBytesChangesNothingAndTheClassesStillWork() throws Throwable {
        for (String[] release : new String[][] {{}, {"--release", "8"}}) {
            Map<String, byte[]> compiled =
                    compile(Map.of("com.x.Definers", DEFINERS, "com.x.Refs", REFS), release);
            ReflectionRedirects redirects =
                    ReflectionRedirects.forPlugin("Plug", new QuietLogger());
            Map<String, byte[]> out = new HashMap<>();
            compiled.forEach((name, data) -> out.put(name, twice(redirects, name, data)));
            Defining plugin = new Defining(out);
            Object definer =
                    plugin.loadClass("com.x.Definers$Plain")
                            .getConstructor(ClassLoader.class)
                            .newInstance(ReflectionRedirectsPhase2Test.class.getClassLoader());
            Class<?> payload = payloadThrough(definer, "b", true);
            assertThat((Class<?>) payload.getMethod("run", String.class).invoke(null, SPIGOT_GAME))
                    .isSameAs(Game.class);
            Class<?> refs = plugin.loadClass("com.x.Refs");
            assertThat((Class<?>) call(refs, "forNameRef", SPIGOT_GAME)).isSameAs(Game.class);
        }
    }

    @Test
    void aClassThatAlreadyHasBridgeMembersIsRewrittenWithoutAClash() throws Throwable {
        String source =
                """
                package com.x;
                public class Pre extends ClassLoader {
                    interface ForName { Class<?> apply(String n) throws Exception; }
                    private static Class<?> eris$reflect$forName(String n) throws ClassNotFoundException {
                        return Class.forName(n, false, Pre.class.getClassLoader());
                    }
                    private static void eris$reflect$defineClass$0() {}
                    public Pre(ClassLoader parent) { super(parent); }
                    public Class<?> define(String n, byte[] b) { return defineClass(n, b, 0, b.length); }
                    public static Class<?> ref(String n) throws Exception { ForName f = Class::forName; return f.apply(n); }
                }
                """;
        ReflectionRedirects redirects = ReflectionRedirects.forPlugin("Plug", new QuietLogger());
        Map<String, byte[]> all = new HashMap<>();
        compile(Map.of("com.x.Pre", source)).forEach((n, d) -> all.put(n, twice(redirects, n, d)));
        byte[] bytes = all.get("com.x.Pre");
        List<String> names = new ArrayList<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int a, String n, String d, String s, String[] e) {
                                names.add(n + d);
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE);
        assertThat(names)
                .filteredOn(n -> n.startsWith("eris$reflect$"))
                .containsExactlyInAnyOrder(
                        "eris$reflect$forName(Ljava/lang/String;)Ljava/lang/Class;",
                        "eris$reflect$defineClass$0()V",
                        "eris$reflect$defineClass$1(Lcom/x/Pre;Ljava/lang/String;[BII)Ljava/lang/Class;");
        Class<?> pre = new Defining(all).loadClass("com.x.Pre");
        // The existing eris$reflect$forName is reused, not replaced: the class's own body ran
        // (it does not map), and the class loaded, which is what the clash handling guarantees.
        assertThatThrownBy(() -> call(pre, "ref", SPIGOT_GAME))
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    void aForNameReferenceHandedToCodeOutsideThePluginUsesTheHoldersLoader() throws Throwable {
        // Paper resolves through the first non-hidden frame above the holder, here the test's own
        // reflection call (the application loader), and fails; Eris uses the holder's loader. This
        // is a labelled superset of Paper (ADR-017 Amendment F item 4).
        String source =
                """
                package com.x;
                public class Handed {
                    public interface ForName { Class<?> apply(String n) throws Exception; }
                    public static ForName make() { return Class::forName; }
                }
                """;
        Map<String, byte[]> bytes = rewrittenBytes(Map.of("com.x.Handed", source));
        bytes.put(
                "com.x.PluginOnly",
                compile(Map.of("com.x.PluginOnly", "package com.x; public class PluginOnly {}"))
                        .get("com.x.PluginOnly"));
        Defining loader = new Defining(bytes);
        Object function = loader.loadClass("com.x.Handed").getMethod("make").invoke(null);
        Method apply = loader.loadClass("com.x.Handed$ForName").getMethod("apply", String.class);
        Class<?> found = (Class<?>) apply.invoke(function, "com.x.PluginOnly");
        assertThat(found.getClassLoader()).isSameAs(loader);
    }

    @Test
    void theDefineClassHierarchyCheckDoesNotInitialiseTheSuperclass() throws Throwable {
        System.clearProperty("eris.test.initbase");
        String source =
                """
                package com.x;
                public class Sub extends dev.brms.eris.mc1211.paper.InitBase {
                    public Class<?> d(byte[] b) { return defineClass(null, b, 0, b.length); }
                }
                """;
        byte[] out =
                ReflectionRedirects.forPlugin("Plug", new QuietLogger())
                        .transform(
                                "com.x.Sub", compile(Map.of("com.x.Sub", source)).get("com.x.Sub"));
        assertThat(calls(out)).anyMatch(c -> c.contains("eris$reflect$defineClass$0"));
        assertThat(System.getProperty("eris.test.initbase"))
                .as("the superclass was resolved but not initialised")
                .isNull();
    }

    @Test
    void anInterfaceFixtureFromJava8Works() throws Throwable {
        String source =
                """
                package com.x;
                public interface Old {
                    interface ForName { Class<?> apply(String n) throws Exception; }
                    static Class<?> find(String n) throws Exception { ForName f = Class::forName; return f.apply(n); }
                }
                """;
        ReflectionRedirects redirects = ReflectionRedirects.forPlugin("Plug", new QuietLogger());
        Map<String, byte[]> all = new HashMap<>();
        compile(Map.of("com.x.Old", source), "--release", "8")
                .forEach((n, d) -> all.put(n, twice(redirects, n, d)));
        Class<?> old = new Defining(all).loadClass("com.x.Old");
        assertThat((Class<?>) call(old, "find", SPIGOT_GAME)).isSameAs(Game.class);
    }

    // ---- defineClass -----------------------------------------------------------------------

    private Class<?> payloadThrough(Object definer, String method, boolean named) throws Throwable {
        byte[] payload = compile(Map.of("com.x.Payload", PAYLOAD)).get("com.x.Payload");
        Method m =
                named
                        ? definer.getClass().getMethod(method, String.class, byte[].class)
                        : definer.getClass().getMethod(method, byte[].class);
        Class<?> defined;
        try {
            defined =
                    (Class<?>)
                            (named
                                    ? m.invoke(definer, "com.x.Payload", payload)
                                    : m.invoke(definer, (Object) payload));
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause();
        }
        return defined;
    }

    @Test
    void everyDefineClassShapeOfALoaderSubclassPassesTheBytesThroughTheRedirects()
            throws Throwable {
        Map<String, byte[]> bytes = rewrittenBytes(Map.of("com.x.Definers", DEFINERS));
        Defining plugin = new Defining(bytes);
        ClassLoader parent = ReflectionRedirectsPhase2Test.class.getClassLoader();
        String[][] shapes = {
            {"com.x.Definers$Plain", "a"},
            {"com.x.Definers$Plain", "b"},
            {"com.x.Definers$Plain", "c"},
            {"com.x.Definers$Plain", "d"},
            {"com.x.Definers$Secure", "e"},
            {"com.x.Definers$Secure", "f"},
            {"com.x.Definers$Sub", "viaSuper"}
        };
        for (String[] shape : shapes) {
            Object definer =
                    plugin.loadClass(shape[0])
                            .getConstructor(ClassLoader.class)
                            .newInstance(parent);
            Class<?> payload = payloadThrough(definer, shape[1], !shape[1].equals("a"));
            // The payload was compiled with a plain Class.forName; the bytes the loader defined
            // were rewritten on the way, so the Spigot name resolves.
            assertThat(payload.getClassLoader()).as(shape[1]).isSameAs(definer);
            assertThat((Class<?>) payload.getMethod("run", String.class).invoke(null, SPIGOT_GAME))
                    .as(shape[1])
                    .isSameAs(Game.class);
        }
    }

    @Test
    void withoutTheRedirectsTheSameLoaderDefinesTheBytesUnchanged() throws Throwable {
        Defining plugin = new Defining(compile(Map.of("com.x.Definers", DEFINERS)));
        Object definer =
                plugin.loadClass("com.x.Definers$Plain")
                        .getConstructor(ClassLoader.class)
                        .newInstance(ReflectionRedirectsPhase2Test.class.getClassLoader());
        Class<?> payload = payloadThrough(definer, "b", true);
        assertThatThrownBy(() -> payload.getMethod("run", String.class).invoke(null, SPIGOT_GAME))
                .hasRootCauseInstanceOf(ClassNotFoundException.class);
    }

    @Test
    void aClassWhoseSuperclassIsNotALoaderIsLeftAlone() throws IOException {
        byte[] out =
                rewrittenBytes(Map.of("com.x.Definers", DEFINERS)).get("com.x.Definers$NotALoader");
        // NotALoader is a plain class: its superclass is Object, which Paper resolves and rejects.
        assertThat(calls(out))
                .anyMatch(c -> c.equals("INVOKEVIRTUAL com/x/Definers$NotALoader.defineClass"))
                .noneMatch(c -> c.contains("eris$reflect$defineClass"));
    }

    @Test
    void lookupDefineClassIsNotRedirectedBecausePaperDropsThatRewrite() throws Throwable {
        byte[] out = rewrittenBytes(Map.of("com.x.Lookups", LOOKUPS)).get("com.x.Lookups");
        assertThat(calls(out))
                .contains("INVOKEVIRTUAL java/lang/invoke/MethodHandles$Lookup.defineClass");
        assertThat(calls(out)).noneMatch(c -> c.contains("eris$reflect$defineClass"));
    }

    @Test
    void bridgesAreStraightLinePrivateStaticSynthetics() throws IOException {
        byte[] out = rewrittenBytes(Map.of("com.x.Definers", DEFINERS)).get("com.x.Definers$Plain");
        List<String> bridges = new ArrayList<>();
        new ClassReader(out)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int access, String name, String d, String s, String[] e) {
                                if (name.startsWith("eris$reflect$")) {
                                    bridges.add(
                                            ((access & Opcodes.ACC_PRIVATE) != 0 ? "private " : "")
                                                    + ((access & Opcodes.ACC_STATIC) != 0
                                                            ? "static "
                                                            : "")
                                                    + ((access & Opcodes.ACC_SYNTHETIC) != 0
                                                            ? "synthetic "
                                                            : "")
                                                    + name);
                                }
                                return null;
                            }
                        },
                        ClassReader.SKIP_FRAMES);
        assertThat(bridges).hasSize(4).allMatch(b -> b.startsWith("private static synthetic "));
    }

    // ---- cost ------------------------------------------------------------------------------

    @Test
    void aClassWithOnlyLambdasIsTheSameArrayWithoutAParse() throws IOException {
        Map<String, byte[]> compiled = compile(Map.of("com.x.OnlyLambdas", LAMBDAS));
        byte[] lambdas = compiled.get("com.x.OnlyLambdas");
        // The class mentions LambdaMetafactory.metafactory (the bootstrap method) and the lookup
        // type: neither is a hint.
        assertThat(ReflectionRedirects.mayReflect(lambdas)).isFalse();
        ReflectionRedirects redirects = ReflectionRedirects.forPlugin("Plug", new QuietLogger());
        assertThat(redirects.transform("com.x.OnlyLambdas", lambdas)).isSameAs(lambdas);
        assertThat(redirects.rewrittenClasses()).isZero();
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().threadId();
        for (int i = 0; i < 20_000; i++) {
            ReflectionRedirects.mayReflect(lambdas); // warm up
        }
        long before = bean.getThreadAllocatedBytes(id);
        for (int i = 0; i < 20_000; i++) {
            ReflectionRedirects.mayReflect(lambdas);
        }
        assertThat(bean.getThreadAllocatedBytes(id) - before)
                .as("bytes allocated")
                .isLessThan(2048);
    }

    @Test
    void aDirectMetafactoryCallMakesTheClassWorthParsing() throws IOException {
        byte[] lookups = compile(Map.of("com.x.Lookups", LOOKUPS)).get("com.x.Lookups");
        assertThat(ReflectionRedirects.mayReflect(lookups)).isTrue();
        // The direct call alone, with none of the other hint names, is enough.
        String only =
                """
                package com.x;
                import java.lang.invoke.*;
                public class Direct {
                    public static Object go(MethodHandles.Lookup l, MethodType t, MethodHandle h) throws Throwable {
                        return LambdaMetafactory.metafactory(l, "run", MethodType.methodType(Runnable.class), t, h, t);
                    }
                }
                """;
        byte[] direct = compile(Map.of("com.x.Direct", only)).get("com.x.Direct");
        assertThat(ReflectionRedirects.mayReflect(direct)).isTrue();
        assertThat(
                        calls(
                                ReflectionRedirects.forPlugin("Plug", new QuietLogger())
                                        .transform("com.x.Direct", direct)))
                .contains("INVOKESTATIC dev/brms/eris/mc1211/paper/SpigotReflection.metafactory");
    }

    @Test
    void theRewrittenBridgesLeaveANonReflectiveClassUntouched() throws IOException {
        Map<String, byte[]> compiled = compile(Map.of("com.x.Refs", REFS));
        ReflectionRedirects redirects = ReflectionRedirects.forPlugin("Plug", new QuietLogger());
        byte[] once = redirects.transform("com.x.Refs", compiled.get("com.x.Refs"));
        // Idempotent: nothing left to redirect, so the second pass returns the same array.
        assertThat(redirects.transform("com.x.Refs", once)).isSameAs(once);
    }

    // ---- helpers ---------------------------------------------------------------------------

    /** Every method call of a class as {@code OPCODE owner.name}. */
    private static List<String> calls(byte[] bytes) {
        List<String> out = new ArrayList<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int a, String n, String d, String s, String[] e) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            int op, String o, String name, String desc, boolean i) {
                                        out.add(opcodeName(op) + " " + o + "." + name);
                                    }
                                };
                            }
                        },
                        0);
        return out;
    }

    private static String opcodeName(int op) {
        return switch (op) {
            case Opcodes.INVOKEVIRTUAL -> "INVOKEVIRTUAL";
            case Opcodes.INVOKESTATIC -> "INVOKESTATIC";
            case Opcodes.INVOKESPECIAL -> "INVOKESPECIAL";
            default -> "INVOKEINTERFACE";
        };
    }

    /** The implementation handle (bootstrap argument 1) of every lambda or method reference. */
    private static List<String> bootstrapHandles(byte[] bytes) {
        List<String> out = new ArrayList<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int a, String n, String d, String s, String[] e) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitInvokeDynamicInsn(
                                            String name, String desc, Handle bsm, Object... args) {
                                        if (args.length > 1 && args[1] instanceof Handle h) {
                                            out.add(
                                                    tag(h.getTag())
                                                            + " "
                                                            + h.getOwner()
                                                            + "."
                                                            + h.getName()
                                                            + h.getDesc());
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return out;
    }

    private static String tag(int tag) {
        return switch (tag) {
            case Opcodes.H_INVOKESTATIC -> "H_INVOKESTATIC";
            case Opcodes.H_INVOKEVIRTUAL -> "H_INVOKEVIRTUAL";
            case Opcodes.H_INVOKESPECIAL -> "H_INVOKESPECIAL";
            case Opcodes.H_INVOKEINTERFACE -> "H_INVOKEINTERFACE";
            default -> "H_" + tag;
        };
    }

    private static final class QuietLogger implements System.Logger {
        @Override
        public String getName() {
            return "quiet";
        }

        @Override
        public boolean isLoggable(Level level) {
            return false;
        }

        @Override
        public void log(Level l, java.util.ResourceBundle b, String m, Throwable t) {}

        @Override
        public void log(Level l, java.util.ResourceBundle b, String f, Object... p) {}
    }
}
