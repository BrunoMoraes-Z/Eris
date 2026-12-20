// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.remap.JarMapping;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * The reflection-string pass of the Spigot remap (ADR-017): rewrites the constant arguments of
 * reflective lookups so that a plugin that asks for a Spigot name finds the Mojang one. It runs on
 * the class before the rename, so owners and names are still the plugin's.
 *
 * <p>Handled call shapes, all with constant arguments only:
 *
 * <ul>
 *   <li>{@code Class.forName(String)}, {@code Class.forName(String, boolean, ClassLoader)} and
 *       {@code ClassLoader.loadClass(String)} with a literal class name;
 *   <li>{@code getDeclaredField(String)} and {@code getField(String)} on a class literal;
 *   <li>{@code getDeclaredMethod(String, Class...)} and {@code getMethod(String, Class...)} on a
 *       class literal with class literals (or primitive {@code TYPE} constants) as parameters.
 * </ul>
 *
 * <p>Paper's own pass (build 133, {@code io.papermc.paper.pluginremap.reflect.PaperReflection})
 * redirects the calls to a runtime proxy that maps names at run time, so it also handles names
 * built dynamically and receivers known only at run time. A static pass cannot; that is a known
 * difference (docs/adr/017). Like Paper's, class names that start with {@code
 * org.bukkit.craftbukkit.<version>.} lose the version when the class has no entry in the mapping
 * file, the version being the one the file carries.
 */
final class ReflectionStrings {

    private static final String CLASS = "java/lang/Class";
    private static final String LOADER = "java/lang/ClassLoader";
    private static final String CB = "org.bukkit.craftbukkit.";

    private static final byte[][] HINTS = {
        "forName".getBytes(StandardCharsets.US_ASCII),
        "loadClass".getBytes(StandardCharsets.US_ASCII),
        "getDeclaredField".getBytes(StandardCharsets.US_ASCII),
        "getField".getBytes(StandardCharsets.US_ASCII),
        "getDeclaredMethod".getBytes(StandardCharsets.US_ASCII),
        "getMethod".getBytes(StandardCharsets.US_ASCII)
    };

    private final JarMapping jar;
    private final String versionPrefix;

    ReflectionStrings(JarMapping jar) {
        this.jar = jar;
        String token = jar.mappings().versionToken();
        this.versionPrefix = token.isEmpty() ? null : CB + token + ".";
    }

    /** Cheap byte test: does the class mention any reflective method name at all. */
    static boolean mayReflect(byte[] bytes) {
        for (byte[] hint : HINTS) {
            if (indexOf(bytes, hint) >= 0) {
                return true;
            }
        }
        return false;
    }

    void rewrite(ClassNode node) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn = method.instructions.getFirst();
                    insn != null;
                    insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call) {
                    rewrite(call);
                }
            }
        }
    }

    private void rewrite(MethodInsnNode call) {
        if (call.owner.equals(CLASS)) {
            switch (call.name) {
                case "forName" -> {
                    if (call.desc.equals("(Ljava/lang/String;)Ljava/lang/Class;")) {
                        className(real(call, 1));
                    } else if (call.desc.equals(
                            "(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;")) {
                        AbstractInsnNode flag = real(call, 2);
                        AbstractInsnNode loader = real(call, 1);
                        if (flag != null
                                && (flag.getOpcode() == Opcodes.ICONST_0
                                        || flag.getOpcode() == Opcodes.ICONST_1)
                                && loader != null
                                && (loader.getOpcode() == Opcodes.ALOAD
                                        || loader.getOpcode() == Opcodes.ACONST_NULL)) {
                            className(real(call, 3));
                        }
                    }
                }
                case "getDeclaredField", "getField" -> {
                    if (call.desc.equals("(Ljava/lang/String;)Ljava/lang/reflect/Field;")) {
                        field(call, call.name.equals("getDeclaredField"));
                    }
                }
                case "getDeclaredMethod", "getMethod" -> {
                    if (call.desc.equals(
                            "(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;")) {
                        method(call, call.name.equals("getDeclaredMethod"));
                    }
                }
                default -> {
                    // not a lookup this pass knows
                }
            }
        } else if (call.owner.equals(LOADER)
                && call.name.equals("loadClass")
                && call.desc.equals("(Ljava/lang/String;)Ljava/lang/Class;")) {
            className(real(call, 1));
        }
    }

    private void className(AbstractInsnNode constant) {
        if (constant instanceof LdcInsnNode ldc && ldc.cst instanceof String name) {
            ldc.cst = mapClassName(name);
        }
    }

    private void field(MethodInsnNode call, boolean declared) {
        AbstractInsnNode name = real(call, 1);
        AbstractInsnNode owner = real(call, 2);
        if (name instanceof LdcInsnNode n && n.cst instanceof String field) {
            String cls = classLiteral(owner);
            if (cls != null) {
                n.cst = jar.mapFieldByName(cls, field, declared);
            }
        }
    }

    private void method(MethodInsnNode call, boolean declared) {
        // The varargs array: either "ICONST_0 ANEWARRAY Class" or "ICONST_n ANEWARRAY Class" then
        // "DUP ICONST_i <class> AASTORE" repeated. Walk back to the name constant collecting the
        // parameter loads.
        List<String> parameters = new ArrayList<>();
        AbstractInsnNode cursor = real(call, 1);
        boolean sawArray = false;
        int guard = 0;
        while (cursor != null && guard++ < 64) {
            int op = cursor.getOpcode();
            if (cursor instanceof LdcInsnNode ldc && ldc.cst instanceof String) {
                break;
            }
            if (op == Opcodes.AASTORE || op == Opcodes.DUP || isSmallInt(cursor)) {
                // structure
            } else if (cursor instanceof TypeInsnNode array
                    && op == Opcodes.ANEWARRAY
                    && array.desc.equals(CLASS)) {
                sawArray = true;
            } else if (cursor instanceof LdcInsnNode ldc && ldc.cst instanceof Type t) {
                parameters.add(0, t.getDescriptor());
            } else if (cursor instanceof FieldInsnNode field
                    && op == Opcodes.GETSTATIC
                    && field.name.equals("TYPE")
                    && primitive(field.owner) != null) {
                parameters.add(0, primitive(field.owner));
            } else {
                return; // not a constant parameter list
            }
            cursor = previousReal(cursor);
        }
        if (!sawArray || !(cursor instanceof LdcInsnNode nameNode) || nameNode.cst == null) {
            return;
        }
        String cls = classLiteral(previousReal(cursor));
        if (cls == null) {
            return;
        }
        nameNode.cst =
                jar.mapMethodByParameters(
                        cls,
                        (String) nameNode.cst,
                        "(" + String.join("", parameters) + ")",
                        declared);
    }

    // ---- names -----------------------------------------------------------------------------

    /** A dotted binary class name in Spigot terms to the Mojang one. */
    String mapClassName(String dotted) {
        String internal = dotted.replace('.', '/');
        String mapped = jar.mapClass(internal);
        if (!mapped.equals(internal)) {
            return mapped.replace('/', '.');
        }
        if (versionPrefix != null && dotted.startsWith(versionPrefix)) {
            return CB + dotted.substring(versionPrefix.length());
        }
        return dotted;
    }

    private static String classLiteral(AbstractInsnNode insn) {
        if (insn instanceof LdcInsnNode ldc
                && ldc.cst instanceof Type type
                && type.getSort() == Type.OBJECT) {
            return type.getInternalName();
        }
        return null;
    }

    private static String primitive(String wrapper) {
        return switch (wrapper) {
            case "java/lang/Integer" -> "I";
            case "java/lang/Long" -> "J";
            case "java/lang/Boolean" -> "Z";
            case "java/lang/Byte" -> "B";
            case "java/lang/Short" -> "S";
            case "java/lang/Character" -> "C";
            case "java/lang/Float" -> "F";
            case "java/lang/Double" -> "D";
            default -> null;
        };
    }

    private static boolean isSmallInt(AbstractInsnNode insn) {
        int op = insn.getOpcode();
        return (op >= Opcodes.ICONST_M1 && op <= Opcodes.ICONST_5)
                || op == Opcodes.BIPUSH
                || op == Opcodes.SIPUSH;
    }

    /** The {@code n}th real (non-label, non-line, non-frame) instruction before {@code from}. */
    private static AbstractInsnNode real(AbstractInsnNode from, int n) {
        AbstractInsnNode cursor = from;
        for (int i = 0; i < n && cursor != null; i++) {
            cursor = previousReal(cursor);
        }
        return cursor;
    }

    private static AbstractInsnNode previousReal(AbstractInsnNode insn) {
        AbstractInsnNode p = insn.getPrevious();
        while (p != null && p.getOpcode() < 0) {
            p = p.getPrevious();
        }
        return p;
    }

    private static int indexOf(byte[] hay, byte[] needle) {
        int last = hay.length - needle.length;
        outer:
        for (int i = 0; i <= last; i++) {
            if (hay[i] != needle[0]) {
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
}
