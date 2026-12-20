// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.loader.PluginClassLoader;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * The legacy API rewriter (ADR-024) on synthetic class files built the way javac built them against
 * Minecraft 1.20.6 and older: {@code invokevirtual} on {@code InventoryView}, a method reference to
 * it, and a subclass of it. Each case first proves that the unrewritten class fails the way a real
 * plugin does, so a green rewrite is not a green no-op.
 */
class LegacyApiRewriterTest {

    private static final String VIEW = "org/bukkit/inventory/InventoryView";
    private static final String INVENTORY = "org/bukkit/inventory/Inventory";
    private static final String CALLER = "legacy/Caller";
    private static final String SUBCLASS = "legacy/MyView";

    /** A plain loader that defines the given classes and delegates everything else. */
    private static final class Defining extends ClassLoader {
        Defining() {
            super(LegacyApiRewriterTest.class.getClassLoader());
        }

        Class<?> define(String name, byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }

    /** {@code static Inventory top(InventoryView v) { return v.getTopInventory(); }} and a ref. */
    private static byte[] caller() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, CALLER, null, "java/lang/Object", null);
        MethodVisitor top =
                cw.visitMethod(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                        "top",
                        "(L" + VIEW + ";)L" + INVENTORY + ";",
                        null,
                        null);
        top.visitCode();
        top.visitVarInsn(Opcodes.ALOAD, 0);
        top.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, VIEW, "getTopInventory", "()L" + INVENTORY + ";", false);
        top.visitInsn(Opcodes.ARETURN);
        top.visitMaxs(0, 0);
        top.visitEnd();

        MethodVisitor ref =
                cw.visitMethod(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                        "ref",
                        "(L" + VIEW + ";)Ljava/util/function/Supplier;",
                        null,
                        null);
        ref.visitCode();
        ref.visitVarInsn(Opcodes.ALOAD, 0);
        ref.visitInvokeDynamicInsn(
                "get",
                "(L" + VIEW + ";)Ljava/util/function/Supplier;",
                new Handle(
                        Opcodes.H_INVOKESTATIC,
                        "java/lang/invoke/LambdaMetafactory",
                        "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;"
                                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                                + "Ljava/lang/invoke/CallSite;",
                        false),
                Type.getMethodType("()Ljava/lang/Object;"),
                new Handle(
                        Opcodes.H_INVOKEVIRTUAL,
                        VIEW,
                        "getTopInventory",
                        "()L" + INVENTORY + ";",
                        false),
                Type.getMethodType("()L" + INVENTORY + ";"));
        ref.visitInsn(Opcodes.ARETURN);
        ref.visitMaxs(0, 0);
        ref.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code class MyView extends InventoryView}, as a pre-1.21 plugin wrote it. */
    private static byte[] subclass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        // The superclass is the class InventoryView was: the access flags are the ones of a class.
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, SUBCLASS, null, VIEW, null);
        cw.visitField(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                        "TOP",
                        "L" + INVENTORY + ";",
                        null,
                        null)
                .visitEnd();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, VIEW, "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        for (String getter : List.of("getTopInventory", "getBottomInventory")) {
            MethodVisitor m =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, getter, "()L" + INVENTORY + ";", null, null);
            m.visitCode();
            m.visitFieldInsn(Opcodes.GETSTATIC, SUBCLASS, "TOP", "L" + INVENTORY + ";");
            m.visitInsn(Opcodes.ARETURN);
            m.visitMaxs(0, 0);
            m.visitEnd();
        }
        // A super call, as in {@code super.countSlots()}.
        MethodVisitor count = cw.visitMethod(Opcodes.ACC_PUBLIC, "twice", "()I", null, null);
        count.visitCode();
        count.visitVarInsn(Opcodes.ALOAD, 0);
        count.visitMethodInsn(Opcodes.INVOKESPECIAL, VIEW, "countSlots", "()I", false);
        count.visitInsn(Opcodes.ICONST_2);
        count.visitInsn(Opcodes.IMUL);
        count.visitInsn(Opcodes.IRETURN);
        count.visitMaxs(0, 0);
        count.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static InventoryView view(Inventory top) {
        return (InventoryView)
                Proxy.newProxyInstance(
                        LegacyApiRewriterTest.class.getClassLoader(),
                        new Class<?>[] {InventoryView.class},
                        (proxy, method, args) ->
                                method.getName().equals("getTopInventory") ? top : null);
    }

    private static Inventory inventory(int size) {
        return (Inventory)
                Proxy.newProxyInstance(
                        LegacyApiRewriterTest.class.getClassLoader(),
                        new Class<?>[] {Inventory.class},
                        (proxy, method, args) -> method.getName().equals("getSize") ? size : null);
    }

    @Test
    void anInvokevirtualOnTheNowInterfaceFailsUnrewrittenAndWorksRewritten() throws Exception {
        byte[] original = caller();
        Inventory top = inventory(9);
        InventoryView view = view(top);

        Class<?> unrewritten = new Defining().define("legacy.Caller", original);
        assertThatThrownBy(
                        () -> unrewritten.getMethod("top", InventoryView.class).invoke(null, view))
                .hasRootCauseInstanceOf(IncompatibleClassChangeError.class);

        byte[] rewritten = LegacyApiRewriter.INSTANCE.transform("legacy.Caller", original);
        assertThat(rewritten).isNotSameAs(original);
        Class<?> fixed = new Defining().define("legacy.Caller", rewritten);
        assertThat(fixed.getMethod("top", InventoryView.class).invoke(null, view)).isSameAs(top);
    }

    @Test
    void aMethodReferenceToTheNowInterfaceIsRewrittenToo() throws Exception {
        byte[] original = caller();
        Inventory top = inventory(9);
        InventoryView view = view(top);

        Class<?> unrewritten = new Defining().define("legacy.Caller", original);
        // The call site links on first use of the reference.
        assertThatThrownBy(
                        () -> {
                            Supplier<?> supplier =
                                    (Supplier<?>)
                                            unrewritten
                                                    .getMethod("ref", InventoryView.class)
                                                    .invoke(null, view);
                            supplier.get();
                        })
                .satisfiesAnyOf(
                        e ->
                                assertThat(e)
                                        .hasRootCauseInstanceOf(IncompatibleClassChangeError.class),
                        e -> assertThat(e).hasRootCauseInstanceOf(LinkageError.class));

        Class<?> fixed =
                new Defining()
                        .define(
                                "legacy.Caller",
                                LegacyApiRewriter.INSTANCE.transform("legacy.Caller", original));
        Supplier<?> supplier =
                (Supplier<?>) fixed.getMethod("ref", InventoryView.class).invoke(null, view);
        assertThat(supplier.get()).isSameAs(top);
    }

    @Test
    void aSubclassOfTheOldClassGetsTheErisBaseAndItsSuperCallsFollow() throws Exception {
        byte[] original = subclass();

        // The old class is gone: loading the subclass against the interface is the failure.
        assertThatThrownBy(() -> new Defining().define("legacy.MyView", original))
                .isInstanceOf(IncompatibleClassChangeError.class);

        byte[] rewritten = LegacyApiRewriter.INSTANCE.transform("legacy.MyView", original);
        Class<?> type = new Defining().define("legacy.MyView", rewritten);
        assertThat(type.getSuperclass()).isEqualTo(ErisAbstractInventoryView.class);
        type.getField("TOP").set(null, inventory(27));
        Object instance = type.getDeclaredConstructor().newInstance();
        // countSlots of the base class: top (27) + bottom (27, the same fake) slots.
        assertThat(type.getMethod("twice").invoke(instance)).isEqualTo(108);
    }

    @Test
    void aClassWithoutAnOwnerIsReturnedAsTheSameArray() throws IOException {
        byte[] plain =
                LegacyApiRewriterTest.class
                        .getResourceAsStream("LegacyApiRewriterTest.class")
                        .readAllBytes();
        // This test class itself mentions InventoryView (the name is in its constant pool), so use
        // a class that does not.
        byte[] unrelated =
                Object.class.getResourceAsStream("/java/lang/Object.class").readAllBytes();
        assertThat(LegacyApiRewriter.INSTANCE.transform("java.lang.Object", unrelated))
                .isSameAs(unrelated);
        assertThat(LegacyApiRewriter.mentionsAnOwner(plain)).isTrue();
        assertThat(LegacyApiRewriter.mentionsAnOwner(unrelated)).isFalse();
    }

    @Test
    void aMentionWithoutACallSiteIsAlsoReturnedAsTheSameArray() {
        // A class that only names InventoryView in a descriptor: ASM reads it, nothing changes.
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "legacy/Mention", null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "view", "L" + VIEW + ";", null, null).visitEnd();
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();

        assertThat(LegacyApiRewriter.mentionsAnOwner(bytes)).isTrue();
        assertThat(LegacyApiRewriter.INSTANCE.transform("legacy.Mention", bytes)).isSameAs(bytes);
    }

    @Test
    void everyRewrittenOwnerIsAnInterfaceInTheShippedApi() throws Exception {
        for (String owner :
                List.of(
                        "org.bukkit.inventory.InventoryView",
                        "org.bukkit.entity.Villager$Type",
                        "org.bukkit.entity.Villager$Profession",
                        "org.bukkit.entity.Frog$Variant",
                        "org.bukkit.entity.Cat$Type",
                        "org.bukkit.map.MapCursor$Type",
                        "org.bukkit.block.banner.PatternType")) {
            assertThat(Class.forName(owner, false, getClass().getClassLoader()).isInterface())
                    .as(owner)
                    .isTrue();
        }
    }

    @Test
    void theOtherSixOwnersGetTheInstanceCallHalfOnly() throws Exception {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "legacy/Prof", null, "java/lang/Object", null);
        MethodVisitor m =
                cw.visitMethod(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                        "key",
                        "(Lorg/bukkit/entity/Villager$Profession;)Lnet/kyori/adventure/key/Key;",
                        null,
                        null);
        m.visitCode();
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/bukkit/entity/Villager$Profession",
                "key",
                "()Lnet/kyori/adventure/key/Key;",
                false);
        m.visitInsn(Opcodes.ARETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        cw.visitEnd();

        List<String> calls =
                calls(LegacyApiRewriter.INSTANCE.transform("legacy.Prof", cw.toByteArray()));

        assertThat(calls)
                .containsExactly(
                        "INVOKEINTERFACE org/bukkit/entity/Villager$Profession.key itf=true");
    }

    @Test
    void aBrokenClassFileFailsStrictlyAndIsDefinedUnchangedForAPlugin() {
        byte[] garbage = "org/bukkit/inventory/InventoryView garbage".getBytes();
        List<String> logged = new ArrayList<>();
        System.Logger log =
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
                            String message,
                            Throwable thrown) {
                        logged.add(level + " " + message);
                    }

                    @Override
                    public void log(
                            Level level,
                            java.util.ResourceBundle bundle,
                            String format,
                            Object... params) {
                        logged.add(level + " " + format);
                    }
                };

        assertThatThrownBy(() -> LegacyApiRewriter.INSTANCE.transform("legacy.Garbage", garbage))
                .isInstanceOf(RuntimeException.class);
        var forPlugin = LegacyApiRewriter.forPlugin("Legacy", log);
        assertThat(forPlugin.transform("legacy.Garbage", garbage)).isSameAs(garbage);
        assertThat(forPlugin.transform("legacy.Garbage", garbage)).isSameAs(garbage);
        // Once per plugin and class, at SEVERE (ERROR), naming both.
        assertThat(logged).hasSize(1);
        assertThat(logged.get(0)).startsWith("ERROR").contains("legacy.Garbage").contains("Legacy");
    }

    @Test
    void theRewriteSwitchReadsErisTomlAndPapersProperty(@TempDir Path tmp) throws Exception {
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        assertThat(LegacyApiRewriter.enabled(plugins)).isTrue();
        Files.writeString(tmp.resolve("eris.toml"), "[spark]\nenabled = false\n");
        assertThat(LegacyApiRewriter.enabled(plugins)).isTrue();
        Files.writeString(
                tmp.resolve("eris.toml"), "[plugins]\nlegacy-api-rewrite = false # off\n");
        assertThat(LegacyApiRewriter.enabled(plugins)).isFalse();
        Files.writeString(tmp.resolve("eris.toml"), "[plugins]\nlegacy-api-rewrite = true\n");
        assertThat(LegacyApiRewriter.enabled(plugins)).isTrue();
        System.setProperty("paper.disableOldApiSupport", "true");
        try {
            assertThat(LegacyApiRewriter.enabled(plugins)).isFalse();
        } finally {
            System.clearProperty("paper.disableOldApiSupport");
        }
    }

    @Test
    void aPluginClassLoaderAppliesItToEveryClassOfTheJarAndKeepsTheJarIdentity(@TempDir Path tmp)
            throws Exception {
        Path jar = tmp.resolve("legacy.jar");
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.IMPLEMENTATION_VERSION, "9.8.7");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            out.putNextEntry(new JarEntry("legacy/Caller.class"));
            out.write(caller());
            out.closeEntry();
        }

        try (PluginClassLoader loader =
                new PluginClassLoader(
                        "Legacy",
                        jar,
                        getClass().getClassLoader(),
                        List.of(),
                        name -> null,
                        LegacyApiRewriter.INSTANCE)) {
            Class<?> type = loader.loadClass("legacy.Caller");
            Inventory top = inventory(9);

            assertThat(type.getMethod("top", InventoryView.class).invoke(null, view(top)))
                    .isSameAs(top);
            assertThat(type.getProtectionDomain().getCodeSource().getLocation())
                    .isEqualTo(jar.toUri().toURL());
            assertThat(type.getPackage().getImplementationVersion()).isEqualTo("9.8.7");
        }
    }

    @Test
    void chestShopsTeleportListenerNoLongerCallsTheClass() throws Exception {
        Path jar = Path.of("../../../local/cache/service-plugins/ChestShop-3.12.2.jar");
        Assumptions.assumeTrue(
                Files.isRegularFile(jar), "ChestShop is fetched by the system tests");
        String entry = "com/Acrobot/ChestShop/Listeners/Player/PlayerTeleport.class";
        byte[] original;
        try (var zip = new java.util.zip.ZipFile(jar.toFile());
                var in = zip.getInputStream(zip.getEntry(entry))) {
            original = in.readAllBytes();
        }
        assertThat(calls(original))
                .contains(
                        "INVOKEVIRTUAL org/bukkit/inventory/InventoryView.getTopInventory itf=false");

        byte[] rewritten =
                LegacyApiRewriter.INSTANCE.transform(
                        "com.Acrobot.ChestShop.Listeners.Player.PlayerTeleport", original);

        List<String> after = calls(rewritten);
        assertThat(after)
                .contains(
                        "INVOKEINTERFACE org/bukkit/inventory/InventoryView.getTopInventory itf=true")
                .doesNotContain(
                        "INVOKEVIRTUAL org/bukkit/inventory/InventoryView.getTopInventory itf=false");
        // The result is a valid class file: it round-trips through a reader and a verifier-less
        // check of the constant pool.
        new ClassReader(rewritten).accept(new ClassVisitor(Opcodes.ASM9) {}, 0);
    }

    /** The method call instructions of a class file, as {@code OPCODE owner.name itf=...}. */
    private static List<String> calls(byte[] classBytes) {
        List<String> calls = new ArrayList<>();
        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int access,
                                    String name,
                                    String descriptor,
                                    String signature,
                                    String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            int opcode,
                                            String owner,
                                            String method,
                                            String desc,
                                            boolean itf) {
                                        String op =
                                                switch (opcode) {
                                                    case Opcodes.INVOKEVIRTUAL -> "INVOKEVIRTUAL";
                                                    case Opcodes.INVOKEINTERFACE ->
                                                            "INVOKEINTERFACE";
                                                    case Opcodes.INVOKESPECIAL -> "INVOKESPECIAL";
                                                    default -> "INVOKESTATIC";
                                                };
                                        calls.add(op + " " + owner + "." + method + " itf=" + itf);
                                    }
                                };
                            }
                        },
                        0);
        return calls;
    }
}
