// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.generator;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * ADR-057: writes changed copies of {@code org.bukkit.entity.EntityType} and {@code
 * org.bukkit.block.Biome} of the pinned paper-api jar, at build time. The changed enums ask {@code
 * ModdedEnums} for extra constants while they initialise, so a mod's entity types and biomes are
 * ordinary constants from the start. Both get a private constructor that takes the real key and a
 * {@code $values()} that appends the added constants; {@code Biome#translationKey()} also uses the
 * key's namespace, and {@code EntityType#getEntityClass()} asks {@code ModdedEnums} (section 7).
 * Nothing else changes.
 *
 * <p>{@code io.papermc.paper.tag.EntityTags} is changed too (section 6): the sets it fills by
 * constant name take the vanilla constants only, so a mod's entity cannot fail their size checks.
 * Those two sets are then locked by {@code ModdedEnums}, which adds the mods' horses and minecarts
 * by their game class (section 7).
 *
 * <p>{@code org.bukkit.Material} and {@code com.destroystokyo.paper.MaterialSetTag} are changed in
 * the same way for mods' items and blocks (ADR-029 Amendment A, A2): {@code Material} asks {@code
 * ModdedMaterials} for the added constants, and {@code MaterialSetTag#getAllPossibleValues()}
 * answers Paper's own constants only, so every name pattern of {@code MaterialTags} sees the list
 * Paper has.
 *
 * <p>A class that does not have the expected shape (another Paper pin) fails the build.
 */
public final class EnumRewriter {

    public static final String ENTITY_TYPE = "org/bukkit/entity/EntityType";
    public static final String BIOME = "org/bukkit/block/Biome";
    public static final String ENTITY_TAGS = "io/papermc/paper/tag/EntityTags";
    public static final String MATERIAL = "org/bukkit/Material";
    public static final String MATERIAL_SET_TAG = "com/destroystokyo/paper/MaterialSetTag";

    private static final String ENTITY_SET_TAG = "io/papermc/paper/tag/EntitySetTag";
    private static final String BASE_TAG = "io/papermc/paper/tag/BaseTag";
    private static final String CONTAINS = "(Ljava/lang/String;)L" + BASE_TAG + ";";
    private static final Set<String> NAME_PATTERNS =
            Set.of(
                    "contains",
                    "startsWith",
                    "endsWith",
                    "notContains",
                    "notStartsWith",
                    "notEndsWith");

    private static final String HOOK = "dev/brms/eris/mc1211/paper/ModdedEnums";
    private static final String ENTRY = HOOK + "$Entry";
    private static final String MATERIAL_HOOK = "dev/brms/eris/mc1211/paper/ModdedMaterials";
    private static final String MATERIAL_ENTRY = MATERIAL_HOOK + "$Entry";
    private static final String MATERIAL_DATA = "org/bukkit/material/MaterialData";
    private static final String KEY = "org/bukkit/NamespacedKey";
    private static final String KEY_DESCRIPTOR = "L" + KEY + ";";

    /** The added constructor of {@code Biome}: name, ordinal, key. */
    private static final String BIOME_CONSTRUCTOR = "(Ljava/lang/String;I" + KEY_DESCRIPTOR + ")V";

    /** That of {@code EntityType} also takes living and summonable. */
    private static final String ENTITY_CONSTRUCTOR =
            "(Ljava/lang/String;I" + KEY_DESCRIPTOR + "ZZ)V";

    /** The added constructor of {@code Material}: name, ordinal, key, stack size, damage. */
    private static final String MATERIAL_CONSTRUCTOR =
            "(Ljava/lang/String;I" + KEY_DESCRIPTOR + "II)V";

    /** Paper's widest one: name, ordinal, id, stack size, durability, data class. */
    private static final String MATERIAL_MASTER = "(Ljava/lang/String;IIIILjava/lang/Class;)V";

    private static final String BUKKIT_ENTITY = "org/bukkit/entity/Entity";
    private static final String VANILLA_VALUES = "$vanillaValues";

    private EnumRewriter() {}

    /** {@code args}: the output directory. The input is read from the class path. */
    public static void main(String[] args) throws IOException {
        Path out = Path.of(args[0]);
        // The directory goes into the binding jar whole: nothing from an earlier run may stay.
        if (Files.exists(out)) {
            try (var files = Files.walk(out)) {
                for (Path file : files.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.delete(file);
                }
            }
        }
        for (String name : List.of(ENTITY_TYPE, BIOME, ENTITY_TAGS, MATERIAL, MATERIAL_SET_TAG)) {
            byte[] original;
            try (InputStream in =
                    EnumRewriter.class.getClassLoader().getResourceAsStream(name + ".class")) {
                if (in == null) {
                    throw new IllegalStateException(name + " is not on the class path");
                }
                original = in.readAllBytes();
            }
            Path target = out.resolve(name + ".class");
            Files.createDirectories(target.getParent());
            Files.write(target, rewrite(name, original));
        }
    }

    /**
     * The changed class of {@link #ENTITY_TYPE}, {@link #BIOME}, {@link #ENTITY_TAGS}, {@link
     * #MATERIAL} or {@link #MATERIAL_SET_TAG}.
     *
     * @throws IllegalStateException when the class does not have the expected shape
     */
    public static byte[] rewrite(String name, byte[] original) {
        ClassReader reader = new ClassReader(original);
        ClassNode node = new ClassNode();
        reader.accept(node, 0);
        require(name.equals(node.name), name, "is " + node.name);
        if (name.equals(ENTITY_TAGS)) {
            entityTags(node);
        } else if (name.equals(MATERIAL_SET_TAG)) {
            materialSetTag(node);
        } else if (name.equals(ENTITY_TYPE) || name.equals(BIOME) || name.equals(MATERIAL)) {
            require("java/lang/Enum".equals(node.superName), name, "is not an enum");
            if (name.equals(ENTITY_TYPE)) {
                entityType(node);
            } else if (name.equals(BIOME)) {
                biome(node);
            } else {
                material(node);
            }
            values(node);
        } else {
            throw new IllegalStateException("No rewrite for " + name);
        }
        // Only maximums are computed: the existing frames stay, and the new loop writes its own, so
        // ASM never loads a Bukkit type to merge two.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    /**
     * Sends the two {@code contains(name)} calls of the static initialiser to {@code
     * ModdedEnums.entityTagContains}, which takes the same operands. Any other set built by name or
     * predicate is unexpected. The {@code lock()} of those two sets goes to {@code
     * ModdedEnums.lockHorses} and {@code lockMinecarts}.
     */
    private static void entityTags(ClassNode node) {
        List<String> patterns = new ArrayList<>();
        List<MethodInsnNode> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method(node, "<clinit>", "()V").instructions) {
            require(!(insn instanceof InvokeDynamicInsnNode), node.name, "builds a set by lambda");
            if (!(insn instanceof MethodInsnNode call)) {
                continue;
            }
            require(
                    !call.desc.contains("java/util/function/Predicate"),
                    node.name,
                    "builds a set by predicate");
            if (NAME_PATTERNS.contains(call.name)) {
                // The line numbers and labels between two instructions are not instructions.
                AbstractInsnNode operand = call.getPrevious();
                while (operand != null && operand.getOpcode() < 0) {
                    operand = operand.getPrevious();
                }
                require(
                        call.name.equals("contains")
                                && call.desc.equals(CONTAINS)
                                && call.owner.equals(ENTITY_SET_TAG)
                                && operand instanceof LdcInsnNode,
                        node.name,
                        "builds a set by " + call.name + call.desc);
                patterns.add(String.valueOf(((LdcInsnNode) operand).cst));
                calls.add(call);
            }
        }
        require(
                patterns.equals(List.of("HORSE", "MINECART")),
                node.name,
                "builds sets by the names " + patterns);
        locks(node);
        for (MethodInsnNode call : calls) {
            call.setOpcode(Opcodes.INVOKESTATIC);
            call.owner = HOOK;
            call.name = "entityTagContains";
            call.desc = "(L" + ENTITY_SET_TAG + ";Ljava/lang/String;)L" + BASE_TAG + ";";
        }
    }

    /**
     * A set ends {@code ensureSize(NAME, size)}, checkcast, {@code lock()}: the name says which
     * lock is which.
     */
    private static void locks(ClassNode node) {
        List<String> found = new ArrayList<>();
        List<MethodInsnNode> calls = new ArrayList<>();
        List<String> hooks = new ArrayList<>();
        String lastName = null;
        for (AbstractInsnNode insn : method(node, "<clinit>", "()V").instructions) {
            if (insn instanceof LdcInsnNode ldc) {
                lastName = String.valueOf(ldc.cst);
            } else if (insn instanceof MethodInsnNode call
                    && call.owner.equals(ENTITY_SET_TAG)
                    && call.name.equals("lock")
                    && call.desc.equals("()L" + BASE_TAG + ";")) {
                if ("HORSES".equals(lastName) || "MINECARTS".equals(lastName)) {
                    found.add(lastName);
                    calls.add(call);
                    hooks.add("HORSES".equals(lastName) ? "lockHorses" : "lockMinecarts");
                }
                lastName = null;
            }
        }
        require(found.equals(List.of("HORSES", "MINECARTS")), node.name, "locks " + found);
        for (int i = 0; i < calls.size(); i++) {
            MethodInsnNode call = calls.get(i);
            call.setOpcode(Opcodes.INVOKESTATIC);
            call.owner = HOOK;
            call.name = hooks.get(i);
            call.desc = "(L" + ENTITY_SET_TAG + ";)L" + BASE_TAG + ";";
        }
    }

    /** {@code return ModdedEnums.entityClass(this, clazz)} in place of the plain field read. */
    private static void entityClass(ClassNode node) {
        MethodNode method = method(node, "getEntityClass", "()Ljava/lang/Class;");
        List<AbstractInsnNode> body = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn.getOpcode() >= 0) {
                body.add(insn);
            }
        }
        require(
                body.size() == 3
                        && body.get(0) instanceof VarInsnNode load
                        && load.getOpcode() == Opcodes.ALOAD
                        && load.var == 0
                        && body.get(1) instanceof FieldInsnNode field
                        && field.getOpcode() == Opcodes.GETFIELD
                        && field.name.equals("clazz")
                        && body.get(2).getOpcode() == Opcodes.ARETURN,
                node.name,
                "has another getEntityClass()");
        method.instructions.insertBefore(body.get(1), new VarInsnNode(Opcodes.ALOAD, 0));
        method.instructions.insert(
                body.get(1),
                new MethodInsnNode(
                        Opcodes.INVOKESTATIC,
                        HOOK,
                        "entityClass",
                        "(L" + node.name + ";Ljava/lang/Class;)Ljava/lang/Class;"));
    }

    private static void entityType(ClassNode node) {
        requireFields(
                node,
                Set.of(
                        "name:Ljava/lang/String;",
                        "clazz:Ljava/lang/Class;",
                        "typeId:S",
                        "independent:Z",
                        "living:Z",
                        "key:" + KEY_DESCRIPTOR));
        requireConstructors(
                node,
                Set.of(
                        "(Ljava/lang/String;ILjava/lang/String;Ljava/lang/Class;I)V",
                        "(Ljava/lang/String;ILjava/lang/String;Ljava/lang/Class;IZ)V"));
        MethodNode constructor = constructor(ENTITY_CONSTRUCTOR);
        InsnList code = constructor.instructions;
        superCall(code);
        put(
                code,
                node,
                "name",
                "Ljava/lang/String;",
                new VarInsnNode(Opcodes.ALOAD, 3),
                new MethodInsnNode(Opcodes.INVOKEVIRTUAL, KEY, "toString", "()Ljava/lang/String;"));
        put(
                code,
                node,
                "clazz",
                "Ljava/lang/Class;",
                new LdcInsnNode(Type.getObjectType(BUKKIT_ENTITY)));
        put(code, node, "typeId", "S", new InsnNode(Opcodes.ICONST_M1));
        // isAlive() and isSpawnable(), the game's facts.
        put(code, node, "living", "Z", new VarInsnNode(Opcodes.ILOAD, 4));
        put(code, node, "independent", "Z", new VarInsnNode(Opcodes.ILOAD, 5));
        put(code, node, "key", KEY_DESCRIPTOR, new VarInsnNode(Opcodes.ALOAD, 3));
        code.add(new InsnNode(Opcodes.RETURN));
        node.methods.add(constructor);
        entityClass(node);
    }

    private static void biome(ClassNode node) {
        requireFields(node, Set.of("key:" + KEY_DESCRIPTOR));
        requireConstructors(node, Set.of("(Ljava/lang/String;I)V"));
        MethodNode constructor = constructor(BIOME_CONSTRUCTOR);
        InsnList code = constructor.instructions;
        superCall(code);
        put(code, node, "key", KEY_DESCRIPTOR, new VarInsnNode(Opcodes.ALOAD, 3));
        code.add(new InsnNode(Opcodes.RETURN));
        node.methods.add(constructor);
        translationKey(node);
    }

    /** The added constructor is Paper's widest one followed by the real key. */
    private static void material(ClassNode node) {
        requireFields(
                node,
                Set.of(
                        "id:I",
                        "ctor:Ljava/lang/reflect/Constructor;",
                        "maxStack:I",
                        "durability:S",
                        "data:Ljava/lang/Class;",
                        "legacy:Z",
                        "key:" + KEY_DESCRIPTOR,
                        "itemType:Ljava/util/function/Supplier;",
                        "blockType:Ljava/util/function/Supplier;"));
        requireConstructors(
                node,
                Set.of(
                        "(Ljava/lang/String;II)V",
                        "(Ljava/lang/String;III)V",
                        "(Ljava/lang/String;IIII)V",
                        "(Ljava/lang/String;IILjava/lang/Class;)V",
                        "(Ljava/lang/String;IIILjava/lang/Class;)V",
                        MATERIAL_MASTER));
        MethodNode constructor = constructor(MATERIAL_CONSTRUCTOR);
        InsnList code = constructor.instructions;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(new VarInsnNode(Opcodes.ILOAD, 2));
        code.add(new InsnNode(Opcodes.ICONST_M1));
        code.add(new VarInsnNode(Opcodes.ILOAD, 4));
        code.add(new VarInsnNode(Opcodes.ILOAD, 5));
        code.add(new LdcInsnNode(Type.getObjectType(MATERIAL_DATA)));
        code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.name, "<init>", MATERIAL_MASTER));
        // Paper derives the key from the name; asItemType and asBlockType read the field later.
        put(code, node, "key", KEY_DESCRIPTOR, new VarInsnNode(Opcodes.ALOAD, 3));
        code.add(new InsnNode(Opcodes.RETURN));
        node.methods.add(constructor);
    }

    /** {@code getAllPossibleValues()} becomes {@code return ModdedMaterials.vanillaValues()}. */
    private static void materialSetTag(ClassNode node) {
        MethodNode method = method(node, "getAllPossibleValues", "()Ljava/util/Set;");
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) {
                calls.add(call.name);
            }
        }
        require(
                calls.equals(List.of("values", "of", "toSet", "collect")),
                node.name,
                "has another getAllPossibleValues(), which calls " + calls);
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        method.localVariables = null;
        method.instructions.add(
                new MethodInsnNode(
                        Opcodes.INVOKESTATIC, MATERIAL_HOOK, "vanillaValues", "()Ljava/util/Set;"));
        method.instructions.add(new InsnNode(Opcodes.ARETURN));
    }

    /** {@code "biome." + namespace + "." + path.replace('/', '.')}. */
    private static void translationKey(ClassNode node) {
        MethodNode method = method(node, "translationKey", "()Ljava/lang/String;");
        boolean expected = false;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof InvokeDynamicInsnNode dynamic
                    && dynamic.bsmArgs.length > 0
                    && "biome.minecraft.\u0001".equals(dynamic.bsmArgs[0])) {
                expected = true;
            }
        }
        require(expected, node.name, "has another translationKey()");
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        method.localVariables = null;
        InsnList code = method.instructions;
        String builder = "java/lang/StringBuilder";
        code.add(new TypeInsnNode(Opcodes.NEW, builder));
        code.add(new InsnNode(Opcodes.DUP));
        code.add(new LdcInsnNode("biome."));
        code.add(
                new MethodInsnNode(
                        Opcodes.INVOKESPECIAL, builder, "<init>", "(Ljava/lang/String;)V"));
        ownKey(code, node, "getNamespace");
        append(code, "(Ljava/lang/String;)Ljava/lang/StringBuilder;");
        code.add(character('.'));
        append(code, "(C)Ljava/lang/StringBuilder;");
        ownKey(code, node, "getKey");
        code.add(character('/'));
        code.add(character('.'));
        code.add(
                new MethodInsnNode(
                        Opcodes.INVOKEVIRTUAL,
                        "java/lang/String",
                        "replace",
                        "(CC)Ljava/lang/String;"));
        append(code, "(Ljava/lang/String;)Ljava/lang/StringBuilder;");
        code.add(
                new MethodInsnNode(
                        Opcodes.INVOKEVIRTUAL, builder, "toString", "()Ljava/lang/String;"));
        code.add(new InsnNode(Opcodes.ARETURN));
    }

    private static AbstractInsnNode character(char value) {
        return new IntInsnNode(Opcodes.BIPUSH, value);
    }

    private static void ownKey(InsnList code, ClassNode node, String accessor) {
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new FieldInsnNode(Opcodes.GETFIELD, node.name, "key", KEY_DESCRIPTOR));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, KEY, accessor, "()Ljava/lang/String;"));
    }

    private static void append(InsnList code, String descriptor) {
        code.add(
                new MethodInsnNode(
                        Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append", descriptor));
    }

    /**
     * Renames the compiler's {@code $values()} and puts one in its place that appends a constant
     * per entry of {@code ModdedEnums} or {@code ModdedMaterials}, after the vanilla ones: no
     * vanilla ordinal changes.
     */
    private static void values(ClassNode node) {
        String array = "[L" + node.name + ";";
        String descriptor = "()" + array;
        MethodNode vanilla = method(node, "$values", descriptor);
        require(
                (vanilla.access & Opcodes.ACC_STATIC) != 0
                        && (vanilla.access & Opcodes.ACC_SYNTHETIC) != 0,
                node.name,
                "has another $values()");
        int calls = 0;
        for (AbstractInsnNode insn : method(node, "<clinit>", "()V").instructions) {
            if (insn instanceof MethodInsnNode call && call.name.equals("$values")) {
                calls++;
            }
        }
        require(calls == 1, node.name, "does not call $values() once");
        vanilla.name = VANILLA_VALUES;

        MethodNode replacement = new MethodNode(vanilla.access, "$values", descriptor, null, null);
        InsnList code = replacement.instructions;
        boolean material = node.name.equals(MATERIAL);
        String owner = material ? MATERIAL_HOOK : HOOK;
        String entryType = material ? MATERIAL_ENTRY : ENTRY;
        String hook =
                material ? "materials" : node.name.equals(ENTITY_TYPE) ? "entityTypes" : "biomes";
        // locals: 0 vanilla, 1 entries, 2 all, 3 index
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, node.name, VANILLA_VALUES, descriptor));
        code.add(new VarInsnNode(Opcodes.ASTORE, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(
                new MethodInsnNode(
                        Opcodes.INVOKESTATIC,
                        owner,
                        hook,
                        "([Ljava/lang/Enum;)[L" + entryType + ";"));
        code.add(new VarInsnNode(Opcodes.ASTORE, 1));
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        length(code, 0);
        length(code, 1);
        code.add(new InsnNode(Opcodes.IADD));
        code.add(
                new MethodInsnNode(
                        Opcodes.INVOKESTATIC,
                        "java/util/Arrays",
                        "copyOf",
                        "([Ljava/lang/Object;I)[Ljava/lang/Object;"));
        code.add(new TypeInsnNode(Opcodes.CHECKCAST, array));
        code.add(new VarInsnNode(Opcodes.ASTORE, 2));
        code.add(new InsnNode(Opcodes.ICONST_0));
        code.add(new VarInsnNode(Opcodes.ISTORE, 3));
        Object[] locals = {array, "[L" + entryType + ";", array, Opcodes.INTEGER};
        LabelNode loop = new LabelNode();
        LabelNode end = new LabelNode();
        code.add(loop);
        code.add(new FrameNode(Opcodes.F_FULL, locals.length, locals, 0, new Object[0]));
        code.add(new VarInsnNode(Opcodes.ILOAD, 3));
        length(code, 1);
        code.add(new JumpInsnNode(Opcodes.IF_ICMPGE, end));
        code.add(new VarInsnNode(Opcodes.ALOAD, 2));
        ordinal(code);
        code.add(new TypeInsnNode(Opcodes.NEW, node.name));
        code.add(new InsnNode(Opcodes.DUP));
        entry(code, entryType, "name", "()Ljava/lang/String;");
        ordinal(code);
        entry(code, entryType, "key", "()" + KEY_DESCRIPTOR);
        String constructor = BIOME_CONSTRUCTOR;
        if (node.name.equals(ENTITY_TYPE)) {
            entry(code, entryType, "living", "()Z");
            entry(code, entryType, "summonable", "()Z");
            constructor = ENTITY_CONSTRUCTOR;
        } else if (material) {
            entry(code, entryType, "maxStack", "()I");
            entry(code, entryType, "maxDamage", "()I");
            constructor = MATERIAL_CONSTRUCTOR;
        }
        code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, node.name, "<init>", constructor));
        code.add(new InsnNode(Opcodes.AASTORE));
        code.add(new IincInsnNode(3, 1));
        code.add(new JumpInsnNode(Opcodes.GOTO, loop));
        code.add(end);
        code.add(new FrameNode(Opcodes.F_FULL, locals.length, locals, 0, new Object[0]));
        code.add(new VarInsnNode(Opcodes.ALOAD, 2));
        code.add(new InsnNode(Opcodes.ARETURN));
        node.methods.add(replacement);
    }

    private static void length(InsnList code, int local) {
        code.add(new VarInsnNode(Opcodes.ALOAD, local));
        code.add(new InsnNode(Opcodes.ARRAYLENGTH));
    }

    /** {@code vanilla.length + index}. */
    private static void ordinal(InsnList code) {
        length(code, 0);
        code.add(new VarInsnNode(Opcodes.ILOAD, 3));
        code.add(new InsnNode(Opcodes.IADD));
    }

    private static void entry(InsnList code, String type, String accessor, String descriptor) {
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(new VarInsnNode(Opcodes.ILOAD, 3));
        code.add(new InsnNode(Opcodes.AALOAD));
        code.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, type, accessor, descriptor));
    }

    private static MethodNode constructor(String descriptor) {
        return new MethodNode(Opcodes.ACC_PRIVATE, "<init>", descriptor, null, null);
    }

    private static void superCall(InsnList code) {
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new VarInsnNode(Opcodes.ALOAD, 1));
        code.add(new VarInsnNode(Opcodes.ILOAD, 2));
        code.add(
                new MethodInsnNode(
                        Opcodes.INVOKESPECIAL,
                        "java/lang/Enum",
                        "<init>",
                        "(Ljava/lang/String;I)V"));
    }

    private static void put(
            InsnList code,
            ClassNode node,
            String field,
            String descriptor,
            AbstractInsnNode... value) {
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        for (AbstractInsnNode insn : value) {
            code.add(insn);
        }
        code.add(new FieldInsnNode(Opcodes.PUTFIELD, node.name, field, descriptor));
    }

    private static MethodNode method(ClassNode node, String name, String descriptor) {
        return node.methods.stream()
                .filter(m -> m.name.equals(name) && m.desc.equals(descriptor))
                .findFirst()
                .orElseThrow(() -> shape(node.name, "has no method " + name + descriptor));
    }

    private static void requireFields(ClassNode node, Set<String> expected) {
        Set<String> found =
                node.fields.stream()
                        .filter(f -> (f.access & Opcodes.ACC_STATIC) == 0)
                        .map(f -> f.name + ":" + f.desc)
                        .collect(Collectors.toSet());
        require(found.equals(expected), node.name, "has the instance fields " + found);
    }

    private static void requireConstructors(ClassNode node, Set<String> expected) {
        Set<String> found =
                node.methods.stream()
                        .filter(m -> m.name.equals("<init>"))
                        .map(m -> m.desc)
                        .collect(Collectors.toSet());
        require(found.equals(expected), node.name, "has the constructors " + found);
    }

    private static void require(boolean condition, String name, String problem) {
        if (!condition) {
            throw shape(name, problem);
        }
    }

    private static IllegalStateException shape(String name, String problem) {
        return new IllegalStateException(
                "ADR-057: the pinned paper-api changed the shape of "
                        + name
                        + ", which "
                        + problem
                        + ". Re-derive EnumRewriter.");
    }
}
