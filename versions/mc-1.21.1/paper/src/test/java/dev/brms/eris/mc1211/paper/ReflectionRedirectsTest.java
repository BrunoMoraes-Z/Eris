// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.loader.PluginClassTransformer;
import dev.brms.eris.plugin.remap.ReflectionIndexTesting;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * The call-site rewriter over generated plugin classes (ADR-017 Amendment C, phase 1): what is
 * redirected and what is left alone, then the redirected classes are defined in a loader of their
 * own and run, so the whole path (rewriter, proxy, index) is exercised. Test groups: dynamic names,
 * runtime-receiver lookups, caller loader, shapes left unrewritten, zero cost, switches.
 */
class ReflectionRedirectsTest implements Opcodes {

    private static final String FIXTURE = "com/x/Fixture";
    private static final String PROXY = "dev/brms/eris/mc1211/paper/SpigotReflection";

    @TempDir Path dir;

    @AfterEach
    void clear() {
        ReflectionIndexTesting.clear();
        System.clearProperty("paper.disablePluginRemapping");
    }

    /** One static method per reflective call shape; each returns what the call returns. */
    private static byte[] fixture(int version) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(version, ACC_PUBLIC, FIXTURE, null, "java/lang/Object", null);
        method(
                cw,
                "forName1",
                "(Ljava/lang/String;)Ljava/lang/Class;",
                m -> {
                    m.visitVarInsn(ALOAD, 0);
                    m.visitMethodInsn(
                            INVOKESTATIC,
                            "java/lang/Class",
                            "forName",
                            "(Ljava/lang/String;)Ljava/lang/Class;",
                            false);
                    m.visitInsn(ARETURN);
                });
        method(
                cw,
                "forName3",
                "(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;",
                m -> {
                    m.visitVarInsn(ALOAD, 0);
                    m.visitVarInsn(ILOAD, 1);
                    m.visitVarInsn(ALOAD, 2);
                    m.visitMethodInsn(
                            INVOKESTATIC,
                            "java/lang/Class",
                            "forName",
                            "(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;",
                            false);
                    m.visitInsn(ARETURN);
                });
        method(
                cw,
                "load",
                "(Ljava/lang/ClassLoader;Ljava/lang/String;)Ljava/lang/Class;",
                m -> {
                    m.visitVarInsn(ALOAD, 0);
                    m.visitVarInsn(ALOAD, 1);
                    m.visitMethodInsn(
                            INVOKEVIRTUAL,
                            "java/lang/ClassLoader",
                            "loadClass",
                            "(Ljava/lang/String;)Ljava/lang/Class;",
                            false);
                    m.visitInsn(ARETURN);
                });
        for (String name : new String[] {"getField", "getDeclaredField"}) {
            method(
                    cw,
                    name,
                    "(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/reflect/Field;",
                    m -> {
                        m.visitVarInsn(ALOAD, 0);
                        m.visitVarInsn(ALOAD, 1);
                        m.visitMethodInsn(
                                INVOKEVIRTUAL,
                                "java/lang/Class",
                                name,
                                "(Ljava/lang/String;)Ljava/lang/reflect/Field;",
                                false);
                        m.visitInsn(ARETURN);
                    });
        }
        for (String name : new String[] {"getMethod", "getDeclaredMethod"}) {
            method(
                    cw,
                    name,
                    "(Ljava/lang/Class;Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;",
                    m -> {
                        m.visitVarInsn(ALOAD, 0);
                        m.visitVarInsn(ALOAD, 1);
                        m.visitVarInsn(ALOAD, 2);
                        m.visitMethodInsn(
                                INVOKEVIRTUAL,
                                "java/lang/Class",
                                name,
                                "(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;",
                                false);
                        m.visitInsn(ARETURN);
                    });
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private interface Body {
        void emit(MethodVisitor m);
    }

    private static void method(ClassWriter cw, String name, String desc, Body body) {
        MethodVisitor m = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, name, desc, null, null);
        m.visitCode();
        body.emit(m);
        m.visitMaxs(0, 0);
        m.visitEnd();
    }

    /** The calls a class makes: "opcode owner.name desc", for the interesting owners only. */
    private static List<String> calls(byte[] bytes) {
        List<String> out = new ArrayList<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int a, String n, String d, String s, String[] e) {
                                return new MethodVisitor(ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            int op, String o, String name, String desc, boolean i) {
                                        out.add(op + " " + o + "." + name + desc);
                                    }

                                    @Override
                                    public void visitLdcInsn(Object value) {
                                        out.add("ldc " + value);
                                    }
                                };
                            }
                        },
                        0);
        return out;
    }

    private static ReflectionRedirects redirects() {
        return ReflectionRedirects.forPlugin("Plug", new QuietLogger());
    }

    /** A loader that defines the given classes itself and delegates the rest to the test's. */
    private static final class Defining extends ClassLoader {
        Defining() {
            super(ReflectionRedirectsTest.class.getClassLoader());
        }

        Class<?> define(String name, byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }

    private static MethodHandle handle(
            Class<?> type, String name, Class<?> result, Class<?>... args)
            throws ReflectiveOperationException {
        return MethodHandles.lookup().findStatic(type, name, MethodType.methodType(result, args));
    }

    // ---- what is rewritten -----------------------------------------------------------------

    @Test
    void everyPhaseOneCallSiteIsRedirectedAndNothingElseChanges() {
        byte[] out = redirects().transform("com.x.Fixture", fixture(V21));
        List<String> calls = calls(out);
        assertThat(calls)
                .contains(
                        "ldc L" + FIXTURE + ";",
                        INVOKESTATIC
                                + " "
                                + PROXY
                                + ".forName(Ljava/lang/String;Ljava/lang/Class;)Ljava/lang/Class;",
                        INVOKESTATIC
                                + " "
                                + PROXY
                                + ".forName(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;",
                        INVOKESTATIC
                                + " "
                                + PROXY
                                + ".loadClass(Ljava/lang/ClassLoader;Ljava/lang/String;)Ljava/lang/Class;",
                        INVOKESTATIC
                                + " "
                                + PROXY
                                + ".getField(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/reflect/Field;",
                        INVOKESTATIC
                                + " "
                                + PROXY
                                + ".getDeclaredField(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/reflect/Field;",
                        INVOKESTATIC
                                + " "
                                + PROXY
                                + ".getMethod(Ljava/lang/Class;Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;",
                        INVOKESTATIC
                                + " "
                                + PROXY
                                + ".getDeclaredMethod(Ljava/lang/Class;Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;");
        assertThat(calls)
                .noneMatch(
                        c -> c.contains("java/lang/Class.") || c.contains("ClassLoader.loadClass"));
    }

    @Test
    void theRedirectedClassVerifiesAndMapsNamesBuiltAtRunTime() throws Throwable {
        ReflectionIndexTesting.publish(SpigotReflectionTest.index());
        Defining loader = new Defining();
        Class<?> fixture =
                loader.define(
                        "com.x.Fixture", redirects().transform("com.x.Fixture", fixture(V21)));
        String spigotClass = "net.minecraft." + "spigot." + "Base"; // not a literal of any class
        assertThat(
                        (Class<?>)
                                handle(fixture, "forName1", Class.class, String.class)
                                        .invoke(spigotClass))
                .isSameAs(SpigotReflectionTest.Base.class);
        assertThat(
                        (Class<?>)
                                handle(
                                                fixture,
                                                "forName3",
                                                Class.class,
                                                String.class,
                                                boolean.class,
                                                ClassLoader.class)
                                        .invoke(
                                                "org.bukkit.craftbukkit.v1_21_R1.Leaf",
                                                false,
                                                loader))
                .isSameAs(SpigotReflectionTest.Leaf.class);
        assertThat(
                        (Class<?>)
                                handle(
                                                fixture,
                                                "load",
                                                Class.class,
                                                ClassLoader.class,
                                                String.class)
                                        .invoke(loader, spigotClass))
                .isSameAs(SpigotReflectionTest.Base.class);
        // Receivers known only at run time, and members found through the walk.
        Class<?> receiver = Class.forName(SpigotReflectionTest.Leaf.class.getName());
        assertThat(
                        ((java.lang.reflect.Field)
                                        handle(
                                                        fixture,
                                                        "getField",
                                                        java.lang.reflect.Field.class,
                                                        Class.class,
                                                        String.class)
                                                .invoke(receiver, "f"))
                                .getName())
                .isEqualTo("baseField");
        assertThat(
                        ((java.lang.reflect.Field)
                                        handle(
                                                        fixture,
                                                        "getDeclaredField",
                                                        java.lang.reflect.Field.class,
                                                        Class.class,
                                                        String.class)
                                                .invoke(receiver, "lf"))
                                .getName())
                .isEqualTo("leafField");
        assertThat(
                        ((java.lang.reflect.Method)
                                        handle(
                                                        fixture,
                                                        "getMethod",
                                                        java.lang.reflect.Method.class,
                                                        Class.class,
                                                        String.class,
                                                        Class[].class)
                                                .invoke(receiver, "m", new Class<?>[] {int.class}))
                                .getName())
                .isEqualTo("baseMethod");
        assertThat(
                        ((java.lang.reflect.Method)
                                        handle(
                                                        fixture,
                                                        "getDeclaredMethod",
                                                        java.lang.reflect.Method.class,
                                                        Class.class,
                                                        String.class,
                                                        Class[].class)
                                                .invoke(receiver, "lm", new Class<?>[0]))
                                .getName())
                .isEqualTo("leafMethod");
        assertThatThrownBy(() ->
                        handle(
                                        fixture,
                                        "getDeclaredField",
                                        java.lang.reflect.Field.class,
                                        Class.class,
                                        String.class)
                                .invoke(receiver, "f"))
                .isInstanceOf(NoSuchFieldException.class);
    }

    @Test
    void theOneArgForNameUsesTheLoaderOfTheClassThatHoldsTheCall() throws Throwable {
        // PluginOnly exists only in the defining loader; SpigotReflection's loader cannot see it.
        ClassWriter only = new ClassWriter(0);
        only.visit(V21, ACC_PUBLIC, "com/x/PluginOnly", null, "java/lang/Object", null);
        only.visitEnd();
        Defining loader = new Defining();
        loader.define("com.x.PluginOnly", only.toByteArray());
        Class<?> fixture =
                loader.define(
                        "com.x.Fixture", redirects().transform("com.x.Fixture", fixture(V21)));
        Class<?> found =
                (Class<?>)
                        handle(fixture, "forName1", Class.class, String.class)
                                .invoke("com.x.PluginOnly");
        assertThat(found.getClassLoader()).isSameAs(loader);
        assertThatThrownBy(() ->
                        Class.forName(
                                "com.x.PluginOnly", true, SpigotReflection.class.getClassLoader()))
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    void aClassWithTheRedirectsAndNoIndexStillMapsTheVersionSegment() throws Throwable {
        Defining loader = new Defining();
        Class<?> fixture =
                loader.define(
                        "com.x.Fixture", redirects().transform("com.x.Fixture", fixture(V21)));
        assertThatThrownBy(() ->
                        handle(fixture, "forName1", Class.class, String.class)
                                .invoke("org.bukkit.craftbukkit.v1_21_R1.Missing"))
                .isInstanceOf(ClassNotFoundException.class)
                .hasMessage("org.bukkit.craftbukkit.Missing");
    }

    // ---- class files with a StackMapTable ----------------------------------------------------

    /**
     * Version 21 classes with branches and handlers, so that each has a StackMapTable: a forName
     * behind a ternary, in a try/catch, in a static initialiser, in a lambda body reached through
     * an invokedynamic, and in a static method of an interface.
     */
    private static byte[] framed() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(V21, ACC_PUBLIC, "com/x/Framed", null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_STATIC, "C", "Ljava/lang/Class;", null, null).visitEnd();
        String forName = "(Ljava/lang/String;)Ljava/lang/Class;";
        method(
                cw,
                "ternary",
                "(Ljava/lang/String;Z)Ljava/lang/Class;",
                m -> {
                    org.objectweb.asm.Label other = new org.objectweb.asm.Label();
                    org.objectweb.asm.Label join = new org.objectweb.asm.Label();
                    m.visitVarInsn(ILOAD, 1);
                    m.visitJumpInsn(IFEQ, other);
                    m.visitVarInsn(ALOAD, 0);
                    m.visitJumpInsn(GOTO, join);
                    m.visitLabel(other);
                    m.visitLdcInsn("java.lang.String");
                    m.visitLabel(join);
                    m.visitMethodInsn(INVOKESTATIC, "java/lang/Class", "forName", forName, false);
                    m.visitInsn(ARETURN);
                });
        method(
                cw,
                "guarded",
                "(Ljava/lang/String;)Ljava/lang/Class;",
                m -> {
                    org.objectweb.asm.Label start = new org.objectweb.asm.Label();
                    org.objectweb.asm.Label end = new org.objectweb.asm.Label();
                    org.objectweb.asm.Label handler = new org.objectweb.asm.Label();
                    m.visitTryCatchBlock(start, end, handler, "java/lang/ClassNotFoundException");
                    m.visitLabel(start);
                    m.visitVarInsn(ALOAD, 0);
                    m.visitMethodInsn(INVOKESTATIC, "java/lang/Class", "forName", forName, false);
                    m.visitLabel(end);
                    m.visitInsn(ARETURN);
                    m.visitLabel(handler);
                    m.visitInsn(POP);
                    m.visitInsn(ACONST_NULL);
                    m.visitInsn(ARETURN);
                });
        method(
                cw,
                "lambda$0",
                forName,
                m -> {
                    m.visitVarInsn(ALOAD, 0);
                    m.visitMethodInsn(INVOKESTATIC, "java/lang/Class", "forName", forName, false);
                    m.visitInsn(ARETURN);
                });
        method(
                cw,
                "viaLambda",
                "(Ljava/lang/String;)Ljava/lang/Object;",
                m -> {
                    m.visitVarInsn(ALOAD, 0);
                    m.visitInvokeDynamicInsn(
                            "apply",
                            "()Ljava/util/function/Function;",
                            new org.objectweb.asm.Handle(
                                    H_INVOKESTATIC,
                                    "java/lang/invoke/LambdaMetafactory",
                                    "metafactory",
                                    "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;"
                                            + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
                                            + "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                                            + "Ljava/lang/invoke/CallSite;",
                                    false),
                            org.objectweb.asm.Type.getMethodType(
                                    "(Ljava/lang/Object;)Ljava/lang/Object;"),
                            new org.objectweb.asm.Handle(
                                    H_INVOKESTATIC, "com/x/Framed", "lambda$0", forName, false),
                            org.objectweb.asm.Type.getMethodType(forName));
                    m.visitInsn(SWAP);
                    m.visitMethodInsn(
                            INVOKEINTERFACE,
                            "java/util/function/Function",
                            "apply",
                            "(Ljava/lang/Object;)Ljava/lang/Object;",
                            true);
                    m.visitInsn(ARETURN);
                });
        MethodVisitor init = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        init.visitCode();
        org.objectweb.asm.Label start = new org.objectweb.asm.Label();
        org.objectweb.asm.Label end = new org.objectweb.asm.Label();
        org.objectweb.asm.Label handler = new org.objectweb.asm.Label();
        org.objectweb.asm.Label done = new org.objectweb.asm.Label();
        init.visitTryCatchBlock(start, end, handler, "java/lang/ClassNotFoundException");
        init.visitLabel(start);
        init.visitLdcInsn("java.lang.Object");
        init.visitMethodInsn(INVOKESTATIC, "java/lang/Class", "forName", forName, false);
        init.visitFieldInsn(PUTSTATIC, "com/x/Framed", "C", "Ljava/lang/Class;");
        init.visitLabel(end);
        init.visitJumpInsn(GOTO, done);
        init.visitLabel(handler);
        init.visitInsn(POP);
        init.visitLabel(done);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] framedInterface() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                V21,
                ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT,
                "com/x/Itf",
                null,
                "java/lang/Object",
                null);
        MethodVisitor m =
                cw.visitMethod(
                        ACC_PUBLIC | ACC_STATIC,
                        "of",
                        "(Ljava/lang/String;)Ljava/lang/Class;",
                        null,
                        null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitMethodInsn(
                INVOKESTATIC,
                "java/lang/Class",
                "forName",
                "(Ljava/lang/String;)Ljava/lang/Class;",
                false);
        m.visitInsn(ARETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    void framedClassesVerifyAndRunAfterTheRewrite() throws Throwable {
        ReflectionIndexTesting.publish(SpigotReflectionTest.index());
        byte[] framed = framed();
        byte[] itf = framedInterface();
        ReflectionRedirects redirects = redirects();
        byte[] outFramed = redirects.transform("com.x.Framed", framed);
        byte[] outItf = redirects.transform("com.x.Itf", itf);
        assertThat(outFramed).isNotSameAs(framed);
        assertThat(outItf).isNotSameAs(itf);
        assertThat(calls(outFramed).stream().filter(c -> c.contains(PROXY + ".forName(")).count())
                .isEqualTo(4);
        Defining loader = new Defining();
        Class<?> type = loader.define("com.x.Framed", outFramed); // verified when linked
        Class<?> itfType = loader.define("com.x.Itf", outItf);
        String spigot = "net.minecraft.spigot.Base";
        assertThat(
                        (Class<?>)
                                handle(type, "ternary", Class.class, String.class, boolean.class)
                                        .invoke(spigot, true))
                .isSameAs(SpigotReflectionTest.Base.class);
        assertThat(
                        (Class<?>)
                                handle(type, "ternary", Class.class, String.class, boolean.class)
                                        .invoke(spigot, false))
                .isSameAs(String.class);
        assertThat((Class<?>) handle(type, "guarded", Class.class, String.class).invoke(spigot))
                .isSameAs(SpigotReflectionTest.Base.class);
        assertThat((Class<?>) handle(type, "guarded", Class.class, String.class).invoke("no.Such"))
                .isNull();
        assertThat(handle(type, "viaLambda", Object.class, String.class).invoke(spigot))
                .isSameAs(SpigotReflectionTest.Base.class);
        assertThat(type.getField("C").get(null)).isSameAs(Object.class);
        assertThat((Class<?>) handle(itfType, "of", Class.class, String.class).invoke(spigot))
                .isSameAs(SpigotReflectionTest.Base.class);
    }

    // ---- what is left alone ----------------------------------------------------------------

    @Test
    void invokespecialAndSubclassOwnersOfLoadClassAreNotRedirected() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC, "com/x/MyLoader", null, "java/lang/ClassLoader", null);
        method(
                cw,
                "viaSuper",
                "(Lcom/x/MyLoader;Ljava/lang/String;)Ljava/lang/Class;",
                m -> {
                    m.visitVarInsn(ALOAD, 0);
                    m.visitVarInsn(ALOAD, 1);
                    m.visitMethodInsn(
                            INVOKESPECIAL,
                            "java/lang/ClassLoader",
                            "loadClass",
                            "(Ljava/lang/String;)Ljava/lang/Class;",
                            false);
                    m.visitInsn(ARETURN);
                });
        method(
                cw,
                "viaSubtype",
                "(Ljava/net/URLClassLoader;Ljava/lang/String;)Ljava/lang/Class;",
                m -> {
                    m.visitVarInsn(ALOAD, 0);
                    m.visitVarInsn(ALOAD, 1);
                    m.visitMethodInsn(
                            INVOKEVIRTUAL,
                            "java/net/URLClassLoader",
                            "loadClass",
                            "(Ljava/lang/String;)Ljava/lang/Class;",
                            false);
                    m.visitInsn(ARETURN);
                });
        // Descriptors that are not Paper's shapes: getMethod on a non-Class owner, loadClass with
        // the resolve flag, forName with a Module.
        method(
                cw,
                "other",
                "(Ljava/lang/ClassLoader;Ljava/lang/String;)Ljava/lang/Class;",
                m -> {
                    m.visitVarInsn(ALOAD, 0);
                    m.visitVarInsn(ALOAD, 1);
                    m.visitInsn(ICONST_0);
                    m.visitMethodInsn(
                            INVOKEVIRTUAL,
                            "java/lang/ClassLoader",
                            "loadClass",
                            "(Ljava/lang/String;Z)Ljava/lang/Class;",
                            false);
                    m.visitInsn(ARETURN);
                });
        cw.visitEnd();
        byte[] in = cw.toByteArray();
        ReflectionRedirects redirects = redirects();
        assertThat(redirects.transform("com.x.MyLoader", in)).isSameAs(in);
        assertThat(redirects.rewrittenClasses()).isZero();
    }

    @Test
    void aClassFileOlderThanVersion49IsSkippedAndCounted() {
        byte[] old = fixture(V1_4);
        ReflectionRedirects redirects = redirects();
        assertThat(redirects.transform("com.x.Fixture", old)).isSameAs(old);
        assertThat(redirects.skippedOldClassFiles()).isEqualTo(1);
        // Version 49 itself is rewritten.
        byte[] v49 = fixture(V1_5);
        assertThat(redirects.transform("com.x.Fixture", v49)).isNotSameAs(v49);
        assertThat(redirects.skippedOldClassFiles()).isEqualTo(1);
    }

    @Test
    void aClassAsmCannotReadIsDefinedWithItsOriginalBytes() {
        byte[] garbage = new byte[64];
        garbage[0] = (byte) 0xCA;
        garbage[1] = (byte) 0xFE;
        garbage[2] = (byte) 0xBA;
        garbage[3] = (byte) 0xBE;
        garbage[7] = 65;
        byte[] withHint = java.util.Arrays.copyOf(garbage, 80);
        byte[] name = "forName".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        System.arraycopy(name, 0, withHint, 70, name.length);
        List<String> logged = new ArrayList<>();
        ReflectionRedirects redirects =
                ReflectionRedirects.forPlugin("Plug", new RecordingLogger(logged));
        assertThat(redirects.transform("com.x.Bad", withHint)).isSameAs(withHint);
        assertThat(redirects.transform("com.x.Bad", withHint)).isSameAs(withHint);
        assertThat(logged)
                .hasSize(1)
                .first()
                .asString()
                .startsWith("WARNING")
                .contains("com.x.Bad", "Plug");
    }

    // ---- cost ------------------------------------------------------------------------------

    @Test
    void aClassWithNoReflectiveNameIsTheSameArrayWithoutAParse() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V21, ACC_PUBLIC, "com/x/Plain", null, "java/lang/Object", null);
        method(cw, "run", "()V", m -> m.visitInsn(RETURN));
        cw.visitEnd();
        byte[] plain = cw.toByteArray();
        assertThat(ReflectionRedirects.mayReflect(plain)).isFalse();
        assertThat(redirects().transform("com.x.Plain", plain)).isSameAs(plain);
    }

    @Test
    void aClassThatOnlyMentionsAReflectiveNameIsReturnedUnchanged() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC, "com/x/Mentions", null, "java/lang/Object", null);
        method(cw, "getMethod", "()V", m -> m.visitInsn(RETURN)); // its own method of that name
        method(
                cw,
                "calls",
                "()V",
                m -> {
                    m.visitMethodInsn(INVOKESTATIC, "com/x/Mentions", "getMethod", "()V", false);
                    m.visitInsn(RETURN);
                });
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        assertThat(ReflectionRedirects.mayReflect(bytes)).isTrue();
        assertThat(redirects().transform("com.x.Mentions", bytes)).isSameAs(bytes);
    }

    // ---- composition and switches ----------------------------------------------------------

    @Test
    void legacyRewriteRunsFirstThenTheRedirects() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V21, ACC_PUBLIC, "com/x/Both", null, "java/lang/Object", null);
        method(
                cw,
                "run",
                "(Lorg/bukkit/inventory/InventoryView;)V",
                m -> {
                    m.visitVarInsn(ALOAD, 0);
                    m.visitMethodInsn(
                            INVOKEVIRTUAL,
                            "org/bukkit/inventory/InventoryView",
                            "getTopInventory",
                            "()Lorg/bukkit/inventory/Inventory;",
                            false);
                    m.visitInsn(POP);
                    m.visitLdcInsn("a");
                    m.visitMethodInsn(
                            INVOKESTATIC,
                            "java/lang/Class",
                            "forName",
                            "(Ljava/lang/String;)Ljava/lang/Class;",
                            false);
                    m.visitInsn(POP);
                    m.visitInsn(RETURN);
                });
        cw.visitEnd();
        PluginClassTransformer both =
                PluginTransformers.forPlugin("Plug", true, true, new QuietLogger());
        List<String> calls = calls(both.transform("com.x.Both", cw.toByteArray()));
        assertThat(calls)
                .contains(
                        INVOKEINTERFACE
                                + " org/bukkit/inventory/InventoryView.getTopInventory()Lorg/bukkit/inventory/Inventory;")
                .anyMatch(c -> c.contains(PROXY + ".forName("));
    }

    @Test
    void processClassHonoursTheSameSwitchesAsTheLoaders() {
        ErisUnsafeValues unsafe = new ErisUnsafeValues();
        org.bukkit.plugin.PluginDescriptionFile pdf =
                new org.bukkit.plugin.PluginDescriptionFile("Plug", "1", "com.x.Main");
        byte[] bytes = fixture(V21);
        unsafe.switches(false, false);
        assertThat(unsafe.processClass(pdf, "com/x/Fixture", bytes)).isSameAs(bytes);
        unsafe.switches(true, false); // toml reflection-remap = false
        assertThat(unsafe.processClass(pdf, "com/x/Fixture", bytes)).isEqualTo(bytes);
        unsafe.switches(true, true);
        byte[] out = unsafe.processClass(pdf, "com/x/Fixture", bytes);
        assertThat(calls(out)).anyMatch(c -> c.contains(PROXY + ".forName("));
    }

    @Test
    void theSwitchesInstallNoTransformer() throws IOException {
        assertThat(PluginTransformers.forPlugin("P", false, false, new QuietLogger()))
                .isSameAs(PluginClassTransformer.IDENTITY);
        Path plugins = Files.createDirectories(dir.resolve("plugins"));
        assertThat(ReflectionRedirects.enabled(plugins)).isTrue(); // default
        Files.writeString(dir.resolve("eris.toml"), "[plugins]\nreflection-remap = false\n");
        assertThat(ReflectionRedirects.enabled(plugins)).isFalse();
        Files.writeString(dir.resolve("eris.toml"), "[plugins]\nreflection-remap = true\n");
        assertThat(ReflectionRedirects.enabled(plugins)).isTrue();
        // The stage switch does not turn it off: Mojang-mapped plugins build versioned names too.
        Files.writeString(dir.resolve("eris.toml"), "[plugins]\nremap-spigot = false\n");
        assertThat(ReflectionRedirects.enabled(plugins)).isTrue();
        System.setProperty("paper.disablePluginRemapping", "true");
        assertThat(ReflectionRedirects.enabled(plugins)).isFalse();
        assertThat(ReflectionRedirects.systemEnabled()).isFalse();
    }

    // ---- loggers ---------------------------------------------------------------------------

    private static class QuietLogger implements System.Logger {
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

    private static final class RecordingLogger extends QuietLogger {
        private final List<String> lines;

        RecordingLogger(List<String> lines) {
            this.lines = lines;
        }

        @Override
        public boolean isLoggable(Level level) {
            return true;
        }

        @Override
        public void log(Level l, java.util.ResourceBundle b, String m, Throwable t) {
            lines.add(l + " " + m);
        }
    }
}
