// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.craftbukkit.regen.RegenLevel;
import dev.brms.eris.craftbukkit.regen.RegenShims;
import dev.brms.eris.plugin.loader.PluginClassTransformer;
import dev.brms.eris.plugin.remap.LoaderGameClassBytes;
import dev.brms.eris.plugin.remap.SpigotMappings;
import dev.brms.eris.plugin.remap.TinyMappings;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * {@link WorldEditRegen} against the adapter of the pinned WorldEdit jar, remapped as the server
 * remaps it (ADR-059 track F). It needs the jar in {@code local/cache/service-plugins} and Paper's
 * {@code reobf.tiny}, which is not committed: {@code -Deris.remap.reobfTiny=<file>} or {@code
 * local/cache/reobf.tiny}, which {@code :versions:mc-1.21.1:craftbukkit:fetchPaperMappings}
 * fetches. It is skipped without them, unless {@code ERIS_REQUIRE_SERVICE_PLUGINS=1}.
 */
class WorldEditRegenTest {

    private static final String ENTRY = WorldEditRegen.ADAPTER + ".class";

    private final List<String> warnings = new ArrayList<>();

    @Test
    void theEditAppliesToTheRealAdapter() throws Exception {
        ClassNode node = node(WorldEditRegen.apply(adapter()));

        List<String> calls = new ArrayList<>();
        for (MethodNode method : node.methods) {
            if (method.name.equals("doRegen") || method.name.equals("regenForWorld")) {
                for (var insn : method.instructions) {
                    if (insn instanceof MethodInsnNode call) {
                        calls.add(call.owner + "." + call.name + call.desc);
                    } else if (insn instanceof TypeInsnNode type
                            && type.getOpcode() == Opcodes.NEW) {
                        calls.add("new " + type.desc);
                    }
                }
            }
        }
        assertThat(calls)
                .contains(
                        "new " + WorldEditRegen.LEVEL,
                        WorldEditRegen.LEVEL + ".<init>" + WorldEditRegen.constructorDescriptor(),
                        WorldEditRegen.SHIMS + ".checkSize(IIII)V")
                .noneMatch(call -> call.contains("BlockStateIdAccess.getBlockStateById"))
                .noneMatch(call -> call.contains("new net/minecraft/server/level/ServerLevel"))
                .noneMatch(call -> call.contains("ServerChunkCache.close("));
        // The size check comes before anything is built.
        assertThat(calls.indexOf(WorldEditRegen.SHIMS + ".checkSize(IIII)V"))
                .isLessThan(calls.indexOf("new " + WorldEditRegen.LEVEL));
    }

    /** Every call the edit emits exists on the facade with that descriptor. */
    @Test
    void theEmittedCallsMatchTheFacade() throws Exception {
        for (var insn :
                node(WorldEditRegen.apply(adapter())).methods.stream()
                        .flatMap(method -> java.util.Arrays.stream(method.instructions.toArray()))
                        .toList()) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(WorldEditRegen.SHIMS)) {
                assertThat(RegenShims.class.getMethods())
                        .anyMatch(method ->
                                Modifier.isStatic(method.getModifiers())
                                        && method.getName().equals(call.name)
                                        && Type.getMethodDescriptor(method).equals(call.desc));
            }
        }
        assertThat(RegenLevel.class.getConstructors())
                .singleElement()
                .extracting(Type::getConstructorDescriptor)
                .isEqualTo(WorldEditRegen.constructorDescriptor());
    }

    @Test
    void everyPollOfTheWaitFeedsTheWatchdog() throws Exception {
        MethodNode wait =
                node(WorldEditRegen.apply(adapter())).methods.stream()
                        .filter(method -> method.name.equals("lambda$regenForWorld$10"))
                        .findFirst()
                        .orElseThrow();
        AbstractInsnNode first = wait.instructions.getFirst();
        while (first.getOpcode() < 0) {
            first = first.getNext();
        }
        assertThat(first)
                .isInstanceOfSatisfying(
                        MethodInsnNode.class,
                        call ->
                                assertThat(call.owner + "." + call.name + call.desc)
                                        .isEqualTo(WorldEditRegen.SHIMS + ".feedWatchdog()V"));
    }

    @Test
    void aFailedChunkEndsTheWait() throws Exception {
        assertThat(waitAnswers(adapter(), CompletableFuture.completedFuture(null))).isFalse();
        byte[] edited = WorldEditRegen.apply(adapter());
        assertThat(waitAnswers(edited, CompletableFuture.completedFuture(null))).isTrue();
        assertThat(waitAnswers(edited, CompletableFuture.completedFuture("chunk"))).isTrue();
        assertThat(waitAnswers(edited, new CompletableFuture<>())).isFalse();
    }

    @Test
    void aSelectionAboveTheLimitIsRefused() {
        int width = 16 * RegenShims.MAX_CHUNKS;
        RegenShims.checkSize(0, width - 1, 0, 15);
        RegenShims.checkSize(-width, -1, -16, -1);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> RegenShims.checkSize(0, width, 0, 15))
                .hasMessageContaining((RegenShims.MAX_CHUNKS + 1) + " chunks");
        // No overflow: the whole world.
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        RegenShims.checkSize(-30_000_000, 30_000_000, -30_000_000, 30_000_000))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anUnknownShapeLeavesTheClassAsItWas(@TempDir Path root) throws Exception {
        ClassNode node = node(adapter());
        node.methods.stream()
                .filter(method -> method.name.equals("lambda$regenForWorld$10"))
                .forEach(method -> method.name = "lambda$regenForWorld$99");
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        byte[] changed = writer.toByteArray();
        Path jar = jar(root.resolve("changed.jar"), changed);

        PluginClassTransformer transformer =
                WorldEditRegen.forPlugin(jar, PluginClassTransformer.IDENTITY, recording());

        assertThat(transformer).isSameAs(PluginClassTransformer.IDENTITY);
        assertThat(warnings).singleElement().asString().contains("//regen does not work");
    }

    @Test
    void theRealAdapterGetsTheEditAndNoOtherClassDoes(@TempDir Path root) throws Exception {
        byte[] adapter = adapter();
        PluginClassTransformer transformer =
                WorldEditRegen.forPlugin(
                        jar(root.resolve("we.jar"), adapter),
                        PluginClassTransformer.IDENTITY,
                        recording());

        assertThat(warnings).isEmpty();
        assertThat(transformer.transform(WorldEditRegen.ADAPTER.replace('/', '.'), adapter))
                .isNotEqualTo(adapter);
        assertThat(transformer.transform("com.sk89q.worldedit.Other", adapter)).isSameAs(adapter);
        // The empty class that replaces an adapter Eris gives to nobody is left alone.
        byte[] hollow = hollow();
        assertThat(transformer.transform(WorldEditRegen.ADAPTER.replace('/', '.'), hollow))
                .isSameAs(hollow);
    }

    private static byte[] hollow() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(
                Opcodes.V17,
                Opcodes.ACC_FINAL,
                WorldEditRegen.ADAPTER,
                null,
                "java/lang/Object",
                null);
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** The wait lambdas alone, in a class of the adapter's name, asked about one future. */
    private static boolean waitAnswers(byte[] adapter, CompletableFuture<?> future)
            throws Exception {
        ClassNode all = node(adapter);
        all.methods.removeIf(method ->
                !method.name.equals("lambda$regenForWorld$10")
                        && !method.name.equals("lambda$regenForWorld$9"));
        all.fields.clear();
        all.interfaces.clear();
        all.innerClasses.clear();
        all.nestHostClass = null;
        all.nestMembers = null;
        ClassWriter writer = new ClassWriter(0);
        all.accept(writer);
        byte[] bytes = writer.toByteArray();
        ClassLoader loader =
                new ClassLoader(WorldEditRegenTest.class.getClassLoader()) {
                    Class<?> define() {
                        return defineClass(null, bytes, 0, bytes.length);
                    }

                    @Override
                    protected Class<?> findClass(String name) {
                        return define();
                    }
                };
        Method wait =
                loader.loadClass(WorldEditRegen.ADAPTER.replace('/', '.'))
                        .getDeclaredMethod("lambda$regenForWorld$10", List.class);
        wait.setAccessible(true);
        return (boolean) wait.invoke(null, List.of(future));
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static Path jar(Path jar, byte[] adapter) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new ZipEntry(ENTRY));
            out.write(adapter);
            out.closeEntry();
        }
        return jar;
    }

    private static byte[] adapter() throws Exception {
        Path jar =
                Path.of(System.getProperty("eris.servicePluginCache"))
                        .resolve("WorldEdit-7.3.9.jar");
        Path tiny = Path.of(System.getProperty("eris.remap.reobfTiny"));
        boolean present = Files.isRegularFile(jar) && Files.isRegularFile(tiny);
        String needed = "needs WorldEdit-7.3.9.jar and reobf.tiny: see the class Javadoc";
        if ("1".equals(System.getProperty("eris.requireServicePlugins"))) {
            assertThat(present).as(needed).isTrue();
        }
        Assumptions.assumeTrue(present, needed);
        SpigotMappings mappings;
        try (InputStream in = Files.newInputStream(tiny)) {
            mappings = SpigotMappings.of(TinyMappings.read(in));
        }
        try (ZipFile zip = new ZipFile(jar.toFile());
                InputStream in = zip.getInputStream(zip.getEntry(ENTRY))) {
            return new SpigotRemapper()
                    .remap(
                            mappings,
                            new GameClassHierarchy(
                                    new LoaderGameClassBytes(
                                            WorldEditRegenTest.class.getClassLoader())),
                            Map.of(ENTRY, in.readAllBytes()))
                    .get(ENTRY);
        }
    }

    private System.Logger recording() {
        return new System.Logger() {
            @Override
            public String getName() {
                return "test";
            }

            @Override
            public boolean isLoggable(Level level) {
                return true;
            }

            @Override
            public void log(Level level, java.util.ResourceBundle b, String message, Throwable t) {
                warnings.add(message);
            }

            @Override
            public void log(Level level, java.util.ResourceBundle b, String format, Object... p) {
                warnings.add(format);
            }
        };
    }
}
