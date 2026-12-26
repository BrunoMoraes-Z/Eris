// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.loader.PluginClassTransformer;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Makes WorldEdit build block states only for the blocks that are used (ADR-029 Amendment A, A6).
 * WorldEdit as shipped builds every state of every registered block when the first world starts,
 * which on a modded server is hundreds of megabytes.
 *
 * <p>Five classes are edited as they are loaded; the jar is not changed. Every class is checked for
 * the expected shape before the plugin loads, and the edits are applied all or not at all:
 *
 * <ol>
 *   <li>{@code Capability$4}: {@code ready} and {@code unready} do nothing. Without the second the
 *       table would be emptied and never refilled.
 *   <li>{@code BlockState.generateStateMap}: every new state gets its game id before it is
 *       returned.
 *   <li>{@code BlockStateIdAccess}: the table is now filled while it is in use, so its methods are
 *       synchronized. The ids WorldEdit invents when the game has none start far above any game id,
 *       so they cannot collide with a block that is built later.
 *   <li>{@code LegacyMapper}: the numeric id file is read on the first lookup, not at start.
 *   <li>{@code BlockCategoryPatternParser}: a {@code ##tag} pattern of more than {@value
 *       #MAX_PATTERN_STATES} states is refused before any of them is built.
 * </ol>
 *
 * <p>With an unknown shape the plugin gets no adapter and runs on its generic path, unless the
 * admin granted it through {@code nms-plugins}: then it keeps the adapter and the full table.
 */
final class WorldEditLazyStates {

    static final String PLUGIN = "WorldEdit";

    static final int MAX_PATTERN_STATES = 50_000;

    /** The first id WorldEdit hands out itself; game state ids are far below. */
    static final int FIRST_INVENTED_ID = 1 << 23;

    private static final String ROOT = "com/sk89q/worldedit/";
    private static final String CAPABILITY = ROOT + "extension/platform/Capability";
    private static final String WORLD_EDITING = CAPABILITY + "$4";
    private static final String PLATFORM = ROOT + "extension/platform/Platform";
    private static final String PLATFORM_MANAGER = ROOT + "extension/platform/PlatformManager";
    private static final String WORLD_EDIT = ROOT + "WorldEdit";
    private static final String BLOCK_STATE = ROOT + "world/block/BlockState";
    private static final String BLOCK_TYPE = ROOT + "world/block/BlockType";
    private static final String BLOCK_CATEGORY = ROOT + "world/block/BlockCategory";
    private static final String ID_ACCESS = ROOT + "internal/block/BlockStateIdAccess";
    private static final String REGISTRIES = ROOT + "world/registry/Registries";
    private static final String BLOCK_REGISTRY = ROOT + "world/registry/BlockRegistry";
    private static final String LEGACY_MAPPER = ROOT + "world/registry/LegacyMapper";
    private static final String PATTERN_PARSER =
            ROOT + "extension/factory/parser/pattern/BlockCategoryPatternParser";
    private static final String PARSE_EXCEPTION = ROOT + "extension/input/InputParseException";
    private static final String TEXT = ROOT + "util/formatting/text/";
    private static final String PROPERTY = ROOT + "registry/state/Property";
    private static final String ADAPTERS = "com.sk89q.worldedit.bukkit.adapter.impl.";

    private static final String OF_STATE = "(L" + BLOCK_STATE + ";)V";

    private WorldEditLazyStates() {}

    /**
     * The transformer of one WorldEdit loader.
     *
     * @param jar the jar the loader defines classes from
     * @param adminGrant whether {@code nms-plugins} granted the plugin
     */
    static PluginClassTransformer forPlugin(Path jar, boolean adminGrant, System.Logger log) {
        Map<String, UnaryOperator<ClassNode>> edits = edits();
        String problem = check(jar, edits);
        if (problem == null) {
            return (className, bytes) -> {
                UnaryOperator<ClassNode> edit = edits.get(className.replace('.', '/'));
                return edit == null ? bytes : apply(bytes, edit);
            };
        }
        if (adminGrant) {
            log.log(
                    System.Logger.Level.WARNING,
                    "This WorldEdit version has classes Eris does not know ("
                            + problem
                            + "). nms-plugins lists it, so it keeps its adapter and builds every"
                            + " state of every block at start, which needs much memory on a modded"
                            + " server");
            return PluginClassTransformer.IDENTITY;
        }
        log.log(
                System.Logger.Level.WARNING,
                "This WorldEdit version has classes Eris does not know ("
                        + problem
                        + "), so it does not get its Minecraft adapter: it cannot keep block"
                        + " properties or block entity data. Use WorldEdit 7.3.9, or list WorldEdit"
                        + " in nms-plugins to keep the adapter at the cost of memory");
        return WorldEditLazyStates::withoutAdapter;
    }

    /**
     * Replaces each adapter class with an empty synthetic class of the same name, which WorldEdit's
     * adapter loader passes over without a message.
     */
    private static byte[] withoutAdapter(String className, byte[] bytes) {
        if (!className.startsWith(ADAPTERS) || !className.endsWith(".PaperweightAdapter")) {
            return bytes;
        }
        ClassWriter writer = new ClassWriter(0);
        writer.visit(
                Opcodes.V17,
                Opcodes.ACC_FINAL | Opcodes.ACC_SUPER | Opcodes.ACC_SYNTHETIC,
                className.replace('.', '/'),
                null,
                "java/lang/Object",
                null);
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** Null when every edit applies to the jar, otherwise the class and what is wrong with it. */
    private static String check(Path jar, Map<String, UnaryOperator<ClassNode>> edits) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (var edit : edits.entrySet()) {
                ZipEntry entry = zip.getEntry(edit.getKey() + ".class");
                if (entry == null) {
                    return edit.getKey() + " is missing";
                }
                try (InputStream in = zip.getInputStream(entry)) {
                    apply(in.readAllBytes(), edit.getValue());
                } catch (RuntimeException e) {
                    return edit.getKey() + ": " + e.getMessage();
                }
            }
            return null;
        } catch (IOException e) {
            return "the jar cannot be read: " + e.getMessage();
        }
    }

    private static byte[] apply(byte[] bytes, UnaryOperator<ClassNode> edit) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        // No COMPUTE_FRAMES: it would have to load plugin classes. Added branches carry their own.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        edit.apply(node).accept(writer);
        return writer.toByteArray();
    }

    private static Map<String, UnaryOperator<ClassNode>> edits() {
        Map<String, UnaryOperator<ClassNode>> edits = new HashMap<>();
        edits.put(WORLD_EDITING, WorldEditLazyStates::noFullTable);
        edits.put(BLOCK_STATE, WorldEditLazyStates::idsOnCreation);
        edits.put(ID_ACCESS, WorldEditLazyStates::synchronizedTable);
        edits.put(LEGACY_MAPPER, WorldEditLazyStates::legacyOnFirstLookup);
        edits.put(PATTERN_PARSER, WorldEditLazyStates::limitedTagPattern);
        return Map.copyOf(edits);
    }

    // Edit 1.

    private static ClassNode noFullTable(ClassNode node) {
        String platform = "(L" + PLATFORM_MANAGER + ";L" + PLATFORM + ";)V";
        MethodNode ready = method(node, "ready", platform);
        MethodNode unready = method(node, "unready", platform);
        // Exactly the loop of 7.3.9: anything else it did would be lost.
        calls(
                ready,
                List.of(
                        PLATFORM + ".getRegistries",
                        REGISTRIES + ".getBlockRegistry",
                        ROOT + "registry/NamespacedRegistry.iterator",
                        "java/util/Iterator.hasNext",
                        "java/util/Iterator.next",
                        BLOCK_TYPE + ".getAllStates",
                        "java/util/List.iterator",
                        "java/util/Iterator.hasNext",
                        "java/util/Iterator.next",
                        BLOCK_REGISTRY + ".getInternalBlockStateId",
                        ID_ACCESS + ".invalidId",
                        "java/util/OptionalInt.orElse",
                        ID_ACCESS + ".register"));
        calls(unready, List.of(ID_ACCESS + ".clear"));
        empty(ready);
        empty(unready);
        return node;
    }

    private static void empty(MethodNode method) {
        method.instructions.clear();
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.tryCatchBlocks.clear();
        method.localVariables = null;
    }

    // Edit 2.

    private static ClassNode idsOnCreation(ClassNode node) {
        MethodNode generate =
                method(node, "generateStateMap", "(L" + BLOCK_TYPE + ";)Ljava/util/Map;");
        require((generate.access & Opcodes.ACC_STATIC) != 0, "generateStateMap is not static");
        AbstractInsnNode end = only(generate, Opcodes.ARETURN);
        InsnList assign = new InsnList();
        assign.add(new InsnNode(Opcodes.DUP));
        assign.add(invokeInterface("java/util/Map", "values", "()Ljava/util/Collection;"));
        assign.add(
                new InvokeDynamicInsnNode(
                        "accept",
                        "()Ljava/util/function/Consumer;",
                        new Handle(
                                Opcodes.H_INVOKESTATIC,
                                "java/lang/invoke/LambdaMetafactory",
                                "metafactory",
                                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;"
                                        + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
                                        + "Ljava/lang/invoke/MethodHandle;"
                                        + "Ljava/lang/invoke/MethodType;)"
                                        + "Ljava/lang/invoke/CallSite;",
                                false),
                        Type.getType("(Ljava/lang/Object;)V"),
                        new Handle(
                                Opcodes.H_INVOKESTATIC,
                                BLOCK_STATE,
                                "eris$assignId",
                                OF_STATE,
                                false),
                        Type.getType(OF_STATE)));
        assign.add(
                invokeInterface(
                        "java/util/Collection", "forEach", "(Ljava/util/function/Consumer;)V"));
        generate.instructions.insertBefore(end, assign);
        node.methods.add(assignId());
        return node;
    }

    /** What {@code ready} did for each state, for one state. */
    private static MethodNode assignId() {
        MethodNode method =
                new MethodNode(
                        Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                        "eris$assignId",
                        OF_STATE,
                        null,
                        null);
        InsnList code = method.instructions;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(invokeStatic(WORLD_EDIT, "getInstance", "()L" + WORLD_EDIT + ";"));
        code.add(invokeVirtual(WORLD_EDIT, "getPlatformManager", "()L" + PLATFORM_MANAGER + ";"));
        code.add(
                new FieldInsnNode(
                        Opcodes.GETSTATIC, CAPABILITY, "WORLD_EDITING", "L" + CAPABILITY + ";"));
        code.add(
                invokeVirtual(
                        PLATFORM_MANAGER,
                        "queryCapability",
                        "(L" + CAPABILITY + ";)L" + PLATFORM + ";"));
        code.add(invokeInterface(PLATFORM, "getRegistries", "()L" + REGISTRIES + ";"));
        code.add(invokeInterface(REGISTRIES, "getBlockRegistry", "()L" + BLOCK_REGISTRY + ";"));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(
                invokeInterface(
                        BLOCK_REGISTRY,
                        "getInternalBlockStateId",
                        "(L" + BLOCK_STATE + ";)Ljava/util/OptionalInt;"));
        code.add(invokeStatic(ID_ACCESS, "invalidId", "()I"));
        code.add(invokeVirtual("java/util/OptionalInt", "orElse", "(I)I"));
        code.add(invokeStatic(ID_ACCESS, "register", "(L" + BLOCK_STATE + ";I)V"));
        code.add(new InsnNode(Opcodes.RETURN));
        return method;
    }

    // Edit 3.

    private static ClassNode synchronizedTable(ClassNode node) {
        for (MethodNode method :
                List.of(
                        method(node, "register", "(L" + BLOCK_STATE + ";I)V"),
                        method(node, "getBlockStateById", "(I)L" + BLOCK_STATE + ";"),
                        method(node, "clear", "()V"))) {
            require((method.access & Opcodes.ACC_STATIC) != 0, method.name + " is not static");
            method.access |= Opcodes.ACC_SYNCHRONIZED;
        }
        MethodNode unused = method(node, "provideUnusedWorldEditId", "()I");
        AbstractInsnNode from = only(unused, Opcodes.ICONST_0);
        require(
                from.getNext() instanceof MethodInsnNode next && next.name.equals("nextClearBit"),
                "provideUnusedWorldEditId has another shape");
        unused.instructions.set(from, new LdcInsnNode(FIRST_INVENTED_ID));
        return node;
    }

    // Edit 4.

    private static ClassNode legacyOnFirstLookup(ClassNode node) {
        MethodNode constructor = method(node, "<init>", "()V");
        MethodInsnNode load = invocation(constructor, LEGACY_MAPPER, "loadFromResource");
        constructor.instructions.set(load, new InsnNode(Opcodes.POP));
        MethodNode loader = method(node, "loadFromResource", "()V");

        String items = "L" + ROOT + "world/item/ItemType;";
        String state = "L" + BLOCK_STATE + ";";
        List<MethodNode> lookups =
                List.of(
                        method(node, "getItemFromLegacy", "(II)" + items),
                        method(node, "getLegacyFromItem", "(" + items + ")[I"),
                        method(node, "getBlockFromLegacy", "(II)" + state),
                        method(node, "getLegacyFromBlock", "(" + state + ")[I"));
        Set<String> maps =
                Set.of(
                        "stringToBlockMap",
                        "blockToStringMap",
                        "stringToItemMap",
                        "itemToStringMap");
        for (MethodNode method : node.methods) {
            if (method == constructor || method == loader || lookups.contains(method)) {
                continue;
            }
            for (AbstractInsnNode insn : method.instructions) {
                require(
                        !(insn instanceof FieldInsnNode field && maps.contains(field.name)),
                        "another method reads the id maps: " + method.name);
            }
        }
        for (MethodNode lookup : lookups) {
            InsnList ensure = new InsnList();
            ensure.add(new VarInsnNode(Opcodes.ALOAD, 0));
            ensure.add(
                    new MethodInsnNode(
                            Opcodes.INVOKESPECIAL,
                            LEGACY_MAPPER,
                            "eris$ensureLoaded",
                            "()V",
                            false));
            lookup.instructions.insert(ensure);
        }
        node.fields.add(
                new FieldNode(
                        Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC,
                        "eris$loaded",
                        "Z",
                        null,
                        null));
        node.methods.add(ensureLoaded(constructor));
        return node;
    }

    /**
     * {@code synchronized void eris$ensureLoaded()}: the load and the warning of the constructor,
     * on the first lookup. The flag is set first, so a lookup made while loading does not recurse.
     */
    private static MethodNode ensureLoaded(MethodNode constructor) {
        AbstractInsnNode logger = null;
        AbstractInsnNode message = null;
        MethodInsnNode warn = null;
        for (AbstractInsnNode insn : constructor.instructions) {
            if (insn instanceof FieldInsnNode field && field.name.equals("LOGGER")) {
                logger = field;
            } else if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof String) {
                message = ldc;
            } else if (insn instanceof MethodInsnNode call && call.name.equals("warn")) {
                warn = call;
            }
        }
        require(logger != null && message != null && warn != null, "no load warning");
        MethodNode method =
                new MethodNode(
                        Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNCHRONIZED | Opcodes.ACC_SYNTHETIC,
                        "eris$ensureLoaded",
                        "()V",
                        null,
                        null);
        LabelNode load = new LabelNode();
        LabelNode from = new LabelNode();
        LabelNode to = new LabelNode();
        LabelNode failed = new LabelNode();
        InsnList code = method.instructions;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new FieldInsnNode(Opcodes.GETFIELD, LEGACY_MAPPER, "eris$loaded", "Z"));
        code.add(new JumpInsnNode(Opcodes.IFEQ, load));
        code.add(new InsnNode(Opcodes.RETURN));
        code.add(load);
        code.add(frame(new Object[] {LEGACY_MAPPER}, new Object[0]));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new InsnNode(Opcodes.ICONST_1));
        code.add(new FieldInsnNode(Opcodes.PUTFIELD, LEGACY_MAPPER, "eris$loaded", "Z"));
        code.add(from);
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(
                new MethodInsnNode(
                        Opcodes.INVOKESPECIAL, LEGACY_MAPPER, "loadFromResource", "()V", false));
        code.add(to);
        code.add(new InsnNode(Opcodes.RETURN));
        code.add(failed);
        code.add(frame(new Object[] {LEGACY_MAPPER}, new Object[] {"java/lang/Throwable"}));
        code.add(new VarInsnNode(Opcodes.ASTORE, 1));
        code.add(logger.clone(Map.of()));
        code.add(message.clone(Map.of()));
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(warn.clone(Map.of()));
        code.add(new InsnNode(Opcodes.RETURN));
        method.tryCatchBlocks.add(new TryCatchBlockNode(from, to, failed, "java/lang/Throwable"));
        return method;
    }

    // Edit 5.

    private static ClassNode limitedTagPattern(ClassNode node) {
        MethodNode parse =
                method(
                        node,
                        "parseFromInput",
                        "(Ljava/lang/String;L"
                                + ROOT
                                + "extension/input/ParserContext;)L"
                                + ROOT
                                + "function/pattern/Pattern;");
        MethodInsnNode all = invocation(parse, BLOCK_CATEGORY, "getAll");
        require(
                all.getPrevious() instanceof VarInsnNode category
                        && category.getOpcode() == Opcodes.ALOAD
                        && all.getNext() instanceof VarInsnNode set
                        && set.getOpcode() == Opcodes.ASTORE,
                "parseFromInput has another shape");
        InsnList check = new InsnList();
        check.add(new VarInsnNode(Opcodes.ALOAD, ((VarInsnNode) all.getPrevious()).var));
        check.add(invokeStatic(PATTERN_PARSER, "eris$checkSize", "(L" + BLOCK_CATEGORY + ";)V"));
        parse.instructions.insert(all.getNext(), check);
        node.methods.add(checkSize());
        return node;
    }

    /**
     * Counts the states of a tag from the property sizes, which builds none, and throws above the
     * limit. Locals: the category (0), the total (1), the blocks (3), one block's states (4), its
     * properties (6).
     */
    private static MethodNode checkSize() {
        MethodNode method =
                new MethodNode(
                        Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                        "eris$checkSize",
                        "(L" + BLOCK_CATEGORY + ";)V",
                        null,
                        new String[] {PARSE_EXCEPTION});
        Object[] outer = {BLOCK_CATEGORY, Opcodes.LONG, "java/util/Iterator"};
        Object[] inner = {
            BLOCK_CATEGORY, Opcodes.LONG, "java/util/Iterator", Opcodes.LONG, "java/util/Iterator"
        };
        LabelNode blocks = new LabelNode();
        LabelNode properties = new LabelNode();
        LabelNode counted = new LabelNode();
        LabelNode done = new LabelNode();
        LabelNode fine = new LabelNode();
        InsnList code = method.instructions;
        code.add(new InsnNode(Opcodes.LCONST_0));
        code.add(new VarInsnNode(Opcodes.LSTORE, 1));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(invokeVirtual(BLOCK_CATEGORY, "getAll", "()Ljava/util/Set;"));
        code.add(invokeInterface("java/util/Set", "iterator", "()Ljava/util/Iterator;"));
        code.add(new VarInsnNode(Opcodes.ASTORE, 3));
        code.add(blocks);
        code.add(frame(outer, new Object[0]));
        code.add(new VarInsnNode(Opcodes.ALOAD, 3));
        code.add(invokeInterface("java/util/Iterator", "hasNext", "()Z"));
        code.add(new JumpInsnNode(Opcodes.IFEQ, done));
        code.add(new InsnNode(Opcodes.LCONST_1));
        code.add(new VarInsnNode(Opcodes.LSTORE, 4));
        code.add(new VarInsnNode(Opcodes.ALOAD, 3));
        code.add(invokeInterface("java/util/Iterator", "next", "()Ljava/lang/Object;"));
        code.add(new TypeInsnNode(Opcodes.CHECKCAST, BLOCK_TYPE));
        code.add(invokeVirtual(BLOCK_TYPE, "getPropertyMap", "()Ljava/util/Map;"));
        code.add(invokeInterface("java/util/Map", "values", "()Ljava/util/Collection;"));
        code.add(invokeInterface("java/util/Collection", "iterator", "()Ljava/util/Iterator;"));
        code.add(new VarInsnNode(Opcodes.ASTORE, 6));
        code.add(properties);
        code.add(frame(inner, new Object[0]));
        code.add(new VarInsnNode(Opcodes.ALOAD, 6));
        code.add(invokeInterface("java/util/Iterator", "hasNext", "()Z"));
        code.add(new JumpInsnNode(Opcodes.IFEQ, counted));
        code.add(new VarInsnNode(Opcodes.LLOAD, 4));
        code.add(new VarInsnNode(Opcodes.ALOAD, 6));
        code.add(invokeInterface("java/util/Iterator", "next", "()Ljava/lang/Object;"));
        code.add(new TypeInsnNode(Opcodes.CHECKCAST, PROPERTY));
        code.add(invokeInterface(PROPERTY, "getValues", "()Ljava/util/List;"));
        code.add(invokeInterface("java/util/List", "size", "()I"));
        code.add(new InsnNode(Opcodes.I2L));
        code.add(new InsnNode(Opcodes.LMUL));
        code.add(new VarInsnNode(Opcodes.LSTORE, 4));
        code.add(new JumpInsnNode(Opcodes.GOTO, properties));
        code.add(counted);
        code.add(frame(inner, new Object[0]));
        code.add(new VarInsnNode(Opcodes.LLOAD, 1));
        code.add(new VarInsnNode(Opcodes.LLOAD, 4));
        code.add(new InsnNode(Opcodes.LADD));
        code.add(new VarInsnNode(Opcodes.LSTORE, 1));
        code.add(new JumpInsnNode(Opcodes.GOTO, blocks));
        code.add(done);
        code.add(frame(outer, new Object[0]));
        code.add(new VarInsnNode(Opcodes.LLOAD, 1));
        code.add(new LdcInsnNode((long) MAX_PATTERN_STATES));
        code.add(new InsnNode(Opcodes.LCMP));
        code.add(new JumpInsnNode(Opcodes.IFLE, fine));
        code.add(new TypeInsnNode(Opcodes.NEW, PARSE_EXCEPTION));
        code.add(new InsnNode(Opcodes.DUP));
        String builder = "java/lang/StringBuilder";
        String append = "(Ljava/lang/String;)L" + builder + ";";
        code.add(new TypeInsnNode(Opcodes.NEW, builder));
        code.add(new InsnNode(Opcodes.DUP));
        code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, builder, "<init>", "()V", false));
        code.add(new LdcInsnNode("This tag has "));
        code.add(invokeVirtual(builder, "append", append));
        code.add(new VarInsnNode(Opcodes.LLOAD, 1));
        code.add(invokeVirtual(builder, "append", "(J)L" + builder + ";"));
        code.add(
                new LdcInsnNode(
                        " block states and a pattern builds all of them; the limit on this server"
                                + " is "
                                + MAX_PATTERN_STATES
                                + ". Use a smaller tag or a list of blocks (the tag still works as"
                                + " a mask)."));
        code.add(invokeVirtual(builder, "append", append));
        code.add(invokeVirtual(builder, "toString", "()Ljava/lang/String;"));
        code.add(
                new MethodInsnNode(
                        Opcodes.INVOKESTATIC,
                        TEXT + "TextComponent",
                        "of",
                        "(Ljava/lang/String;)L" + TEXT + "TextComponent;",
                        true));
        code.add(
                new MethodInsnNode(
                        Opcodes.INVOKESPECIAL,
                        PARSE_EXCEPTION,
                        "<init>",
                        "(L" + TEXT + "Component;)V",
                        false));
        code.add(new InsnNode(Opcodes.ATHROW));
        code.add(fine);
        code.add(frame(outer, new Object[0]));
        code.add(new InsnNode(Opcodes.RETURN));
        return method;
    }

    // Helpers.

    private static FrameNode frame(Object[] locals, Object[] stack) {
        return new FrameNode(Opcodes.F_FULL, locals.length, locals, stack.length, stack);
    }

    private static MethodNode method(ClassNode node, String name, String descriptor) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(descriptor)) {
                return method;
            }
        }
        throw new IllegalStateException("no method " + name + descriptor);
    }

    private static void require(boolean condition, String problem) {
        if (!condition) {
            throw new IllegalStateException(problem);
        }
    }

    private static AbstractInsnNode only(MethodNode method, int opcode) {
        AbstractInsnNode found = null;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn.getOpcode() == opcode) {
                require(found == null, method.name + " has another shape");
                found = insn;
            }
        }
        require(found != null, method.name + " has another shape");
        return found;
    }

    private static MethodInsnNode invocation(MethodNode method, String owner, String name) {
        MethodInsnNode found = null;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call
                    && call.owner.equals(owner)
                    && call.name.equals(name)) {
                require(found == null, method.name + " calls " + name + " twice");
                found = call;
            }
        }
        require(found != null, method.name + " does not call " + name);
        return found;
    }

    private static void calls(MethodNode method, List<String> expected) {
        List<String> found = new java.util.ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) {
                found.add(call.owner + "." + call.name);
            } else {
                require(
                        !(insn instanceof InvokeDynamicInsnNode || insn instanceof IntInsnNode),
                        method.name + " has another shape");
            }
        }
        require(found.equals(expected), method.name + " has another shape");
    }

    private static MethodInsnNode invokeStatic(String owner, String name, String descriptor) {
        return new MethodInsnNode(Opcodes.INVOKESTATIC, owner, name, descriptor, false);
    }

    private static MethodInsnNode invokeVirtual(String owner, String name, String descriptor) {
        return new MethodInsnNode(Opcodes.INVOKEVIRTUAL, owner, name, descriptor, false);
    }

    private static MethodInsnNode invokeInterface(String owner, String name, String descriptor) {
        return new MethodInsnNode(Opcodes.INVOKEINTERFACE, owner, name, descriptor, true);
    }
}
