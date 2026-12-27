// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static dev.brms.eris.mc1211.paper.WorldEditLazyStates.method;
import static dev.brms.eris.mc1211.paper.WorldEditLazyStates.require;

import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Makes {@code //regen} of WorldEdit 7.3.9 work (ADR-059 decision 6). WorldEdit generates the
 * selected chunks in a second level; on NeoForge that level needs the changes of {@code
 * RegenLevel}, so this edit of {@code PaperweightAdapter} (and of no other class, so no other
 * plugin gets one) does the following:
 *
 * <ul>
 *   <li>{@code doRegen} refuses a selection above the chunk limit before it builds anything, builds
 *       a {@code RegenLevel} in place of a {@code ServerLevel}, and opens and closes its temporary
 *       storage through {@code RegenShims}.
 *   <li>the wait for the chunks ends when one failed, so WorldEdit's own check reports it instead
 *       of waiting for ever, and every poll of it feeds the watchdog for a limited time.
 *   <li>{@code regenForWorld} takes the WorldEdit state of a block from the adapter, which builds
 *       it on first use (ADR-029 A6), not from the table alone.
 * </ul>
 *
 * <p>The class must have the expected shape; the edit is applied as a whole or not at all, and
 * without it only {@code //regen} stays unsupported.
 */
final class WorldEditRegen {

    static final String ADAPTER =
            "com/sk89q/worldedit/bukkit/adapter/impl/v1_21/PaperweightAdapter";

    static final String LEVEL = "dev/brms/eris/craftbukkit/regen/RegenLevel";
    static final String SHIMS = "dev/brms/eris/craftbukkit/regen/RegenShims";

    private static final String SERVER_LEVEL = "net/minecraft/server/level/ServerLevel";
    private static final String CHUNK_CACHE = "net/minecraft/server/level/ServerChunkCache";
    private static final String STORAGE = "net/minecraft/world/level/storage/LevelStorageSource";
    private static final String BLOCK = "net/minecraft/world/level/block/Block";
    private static final String GAME_STATE = "net/minecraft/world/level/block/state/BlockState";
    private static final String STATE = "com/sk89q/worldedit/world/block/BlockState";
    private static final String ID_ACCESS = "com/sk89q/worldedit/internal/block/BlockStateIdAccess";
    private static final String REGION = "com/sk89q/worldedit/regions/Region";
    private static final String VECTOR = "com/sk89q/worldedit/math/BlockVector3";

    private static final String CREATE_ACCESS =
            "(Ljava/lang/String;Lnet/minecraft/resources/ResourceKey;)L"
                    + STORAGE
                    + "$LevelStorageAccess;";

    private WorldEditRegen() {}

    /**
     * The transformer of one WorldEdit loader.
     *
     * @param jar the jar the loader defines classes from
     * @param before what runs on the classes before this edit
     */
    static PluginClassTransformer forPlugin(
            Path jar, PluginClassTransformer before, System.Logger log) {
        String problem = check(jar, before);
        if (problem != null) {
            log.log(
                    System.Logger.Level.WARNING,
                    "This WorldEdit version has a //regen Eris does not know ("
                            + problem
                            + "), so //regen does not work; everything else is unaffected. Use"
                            + " WorldEdit 7.3.9");
            return PluginClassTransformer.IDENTITY;
        }
        return (className, bytes) -> {
            if (!className.replace('.', '/').equals(ADAPTER)) {
                return bytes;
            }
            try {
                return apply(bytes);
            } catch (RuntimeException e) {
                log.log(System.Logger.Level.WARNING, "//regen stays unsupported: " + e);
                return bytes;
            }
        };
    }

    /** Null when the edit applies to the jar, otherwise what is wrong. */
    private static String check(Path jar, PluginClassTransformer before) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(ADAPTER + ".class");
            if (entry == null) {
                return ADAPTER + " is missing";
            }
            try (InputStream in = zip.getInputStream(entry)) {
                apply(before.transform(ADAPTER.replace('/', '.'), in.readAllBytes()));
                return null;
            } catch (RuntimeException e) {
                return e.getMessage();
            }
        } catch (IOException e) {
            return "the jar cannot be read: " + e.getMessage();
        }
    }

    static byte[] apply(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        regenLevel(node);
        failedChunkEndsTheWait(node);
        stateOnFirstUse(node);
        // No frames change: nothing adds or removes a branch.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static void regenLevel(ClassNode node) {
        MethodNode regen =
                method(
                        node,
                        "doRegen",
                        "(Lorg/bukkit/World;L"
                                + REGION
                                + ";Lcom/sk89q/worldedit/extent/Extent;"
                                + "Lcom/sk89q/worldedit/world/RegenOptions;)V");
        TypeInsnNode created = null;
        MethodInsnNode constructor = null;
        MethodInsnNode access = null;
        List<MethodInsnNode> closes = new ArrayList<>();
        for (AbstractInsnNode insn : regen.instructions) {
            if (insn instanceof TypeInsnNode type
                    && type.getOpcode() == Opcodes.NEW
                    && type.desc.equals(SERVER_LEVEL)) {
                require(created == null, "doRegen builds two levels");
                created = type;
            } else if (insn instanceof MethodInsnNode call) {
                if (call.owner.equals(SERVER_LEVEL) && call.name.equals("<init>")) {
                    require(constructor == null, "doRegen builds two levels");
                    constructor = call;
                } else if (call.owner.equals(STORAGE) && call.name.equals("createAccess")) {
                    require(access == null, "doRegen opens two storages");
                    access = call;
                } else if (call.owner.equals(CHUNK_CACHE) && call.name.equals("close")) {
                    require(call.desc.equals("(Z)V"), "doRegen closes the chunks otherwise");
                    closes.add(call);
                }
            }
        }
        require(created != null && constructor != null, "doRegen builds no level");
        require(
                constructor.desc.equals(constructorDescriptor()),
                "doRegen builds the level otherwise");
        require(access != null && access.desc.equals(CREATE_ACCESS), "no createAccess");
        require(closes.size() == 2, "doRegen does not close the chunks twice");

        created.desc = LEVEL;
        constructor.owner = LEVEL;
        regen.instructions.set(
                access,
                invokeStatic(
                        SHIMS, "createAccess", "(L" + STORAGE + ";" + CREATE_ACCESS.substring(1)));
        for (MethodInsnNode close : closes) {
            regen.instructions.set(
                    close, invokeStatic(SHIMS, "close", "(L" + CHUNK_CACHE + ";Z)V"));
        }

        InsnList size = new InsnList();
        for (String[] corner :
                new String[][] {
                    {"getMinimumPoint", "x"}, {"getMaximumPoint", "x"},
                    {"getMinimumPoint", "z"}, {"getMaximumPoint", "z"}
                }) {
            size.add(new VarInsnNode(Opcodes.ALOAD, 2));
            size.add(
                    new MethodInsnNode(
                            Opcodes.INVOKEINTERFACE,
                            REGION,
                            corner[0],
                            "()L" + VECTOR + ";",
                            true));
            size.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, VECTOR, corner[1], "()I", false));
        }
        size.add(invokeStatic(SHIMS, "checkSize", "(IIII)V"));
        regen.instructions.insert(size);
    }

    /** The one WorldEdit passes on Paper: the level's eleven arguments, sequences and Bukkit's. */
    static String constructorDescriptor() {
        return "(Lnet/minecraft/server/MinecraftServer;Ljava/util/concurrent/Executor;L"
                + STORAGE
                + "$LevelStorageAccess;Lnet/minecraft/world/level/storage/PrimaryLevelData;"
                + "Lnet/minecraft/resources/ResourceKey;"
                + "Lnet/minecraft/world/level/dimension/LevelStem;"
                + "Lnet/minecraft/server/level/progress/ChunkProgressListener;ZJLjava/util/List;Z"
                + "Lnet/minecraft/world/RandomSequences;Lorg/bukkit/World$Environment;"
                + "Lorg/bukkit/generator/ChunkGenerator;Lorg/bukkit/generator/BiomeProvider;)V";
    }

    /**
     * {@code lambda$regenForWorld$10} answers "not done" when a chunk came back null. The first
     * {@code return false} of it is that answer. The poll also feeds the watchdog, since the server
     * stands still for as long as the generation takes.
     */
    private static void failedChunkEndsTheWait(ClassNode node) {
        MethodNode wait = method(node, "lambda$regenForWorld$10", "(Ljava/util/List;)Z");
        List<String> calls = new ArrayList<>();
        AbstractInsnNode notDone = null;
        for (AbstractInsnNode insn : wait.instructions) {
            if (insn instanceof MethodInsnNode call) {
                calls.add(call.name);
            } else if (insn.getOpcode() == Opcodes.ICONST_0) {
                require(notDone == null, "the wait for the chunks has another shape");
                notDone = insn;
            }
        }
        require(
                calls.equals(List.of("stream", "anyMatch", "stream", "allMatch")),
                "the wait for the chunks has another shape");
        require(
                notDone != null && notDone.getNext().getOpcode() == Opcodes.IRETURN,
                "the wait for the chunks has another shape");
        wait.instructions.set(notDone, new InsnNode(Opcodes.ICONST_1));
        wait.instructions.insert(invokeStatic(SHIMS, "feedWatchdog", "()V"));
    }

    /**
     * {@code getBlockStateById(Block.getId(state))} becomes {@code adapt(state)}, the adapter's own
     * lookup, which builds the states of a block that was not used before.
     */
    private static void stateOnFirstUse(ClassNode node) {
        MethodNode regen =
                method(
                        node,
                        "regenForWorld",
                        "(L"
                                + REGION
                                + ";Lcom/sk89q/worldedit/extent/Extent;L"
                                + SERVER_LEVEL
                                + ";Lcom/sk89q/worldedit/world/RegenOptions;)V");
        method(node, "adapt", "(L" + GAME_STATE + ";)L" + STATE + ";");
        MethodInsnNode lookup =
                WorldEditLazyStates.invocation(regen, ID_ACCESS, "getBlockStateById");
        require(
                previous(lookup) instanceof VarInsnNode load
                        && load.getOpcode() == Opcodes.ILOAD
                        && previous(load) instanceof VarInsnNode store
                        && store.getOpcode() == Opcodes.ISTORE
                        && store.var == load.var
                        && previous(store) instanceof MethodInsnNode id
                        && id.owner.equals(BLOCK)
                        && id.name.equals("getId")
                        && previous(id) instanceof VarInsnNode state
                        && state.getOpcode() == Opcodes.ALOAD,
                "regenForWorld reads states otherwise");
        AbstractInsnNode load = previous(lookup);
        int state = ((VarInsnNode) previous(previous(previous(load)))).var;
        InsnList own = new InsnList();
        own.add(new VarInsnNode(Opcodes.ALOAD, 0));
        own.add(new VarInsnNode(Opcodes.ALOAD, state));
        own.add(
                new MethodInsnNode(
                        Opcodes.INVOKEVIRTUAL,
                        ADAPTER,
                        "adapt",
                        "(L" + GAME_STATE + ";)L" + STATE + ";",
                        false));
        // The id stays stored: later frames of the loop list its local.
        regen.instructions.insert(lookup, own);
        regen.instructions.remove(load);
        regen.instructions.remove(lookup);
    }

    /** The instruction before, past labels, line numbers and frames. */
    private static AbstractInsnNode previous(AbstractInsnNode insn) {
        AbstractInsnNode found = insn.getPrevious();
        while (found != null && found.getOpcode() < 0) {
            found = found.getPrevious();
        }
        return found;
    }

    private static MethodInsnNode invokeStatic(String owner, String name, String descriptor) {
        return new MethodInsnNode(Opcodes.INVOKESTATIC, owner, name, descriptor, false);
    }
}
