// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Saved mod items once {@code Material} has a constant for them. The constant does not exist in
 * this build yet, so the test loads everything again in a loader of its own whose {@code Material}
 * has two more: {@code MOD_WIDGET} ({@code mod:widget}) and {@code MINECRAFT_OLD_THING} ({@code
 * minecraft:old_thing}, a mod entry under {@code minecraft:}).
 */
class SavedModItemsWithConstantTest {

    @Test
    void savedItemsKeepTheirIdentity(@TempDir Path tmp) throws Throwable {
        Thread thread = Thread.currentThread();
        ClassLoader context = thread.getContextClassLoader();
        try (URLClassLoader loader = new WithModConstant(classPath())) {
            thread.setContextClassLoader(loader);
            loader.loadClass(SavedItemsScenario.class.getName())
                    .getMethod("run", boolean.class, Path.class)
                    .invoke(null, true, tmp.resolve("plugins"));
        } catch (InvocationTargetException e) {
            throw e.getCause();
        } finally {
            thread.setContextClassLoader(context);
        }
    }

    private static URL[] classPath() throws MalformedURLException {
        List<URL> urls = new ArrayList<>();
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            urls.add(Path.of(entry).toUri().toURL());
        }
        return urls.toArray(URL[]::new);
    }

    private static final class WithModConstant extends URLClassLoader {
        private static final String MATERIAL = "org.bukkit.Material";

        WithModConstant(URL[] urls) {
            super(urls, ClassLoader.getPlatformClassLoader());
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (!MATERIAL.equals(name)) {
                return super.findClass(name);
            }
            try (InputStream in = findResource("org/bukkit/Material.class").openStream()) {
                byte[] bytes = withModConstant(in.readAllBytes());
                return defineClass(name, bytes, 0, bytes.length);
            } catch (IOException e) {
                throw new ClassNotFoundException(name, e);
            }
        }
    }

    private static final String OWNER = "org/bukkit/Material";
    private static final String KEY = "org/bukkit/NamespacedKey";
    private static final String KEY_OF = "(Ljava/lang/String;)L" + KEY + ";";
    private static final String CONSTRUCTOR = "(Ljava/lang/String;IIIILjava/lang/Class;)V";

    /** Name, namespace and path of the added constants. */
    private static final String[][] ADDED = {
        {"MOD_WIDGET", "mod", "widget"},
        {"MINECRAFT_OLD_THING", "minecraft", "old_thing"},
        {"MINECRAFT_OLD_SIGN", "minecraft", "old_sign"},
        {"MINECRAFT_OLD_SHULKER_BOX", "minecraft", "old_shulker_box"},
        {"MINECRAFT_OLD_BANNER", "minecraft", "old_banner"}
    };

    /**
     * Appends the constants to {@code $values()} and lets the constructor give them their keys, so
     * the field behind {@code getKey}, {@code asItemType} and {@code asBlockType} is the real one.
     */
    private static byte[] withModConstant(byte[] original) {
        ClassNode type = new ClassNode();
        new ClassReader(original).accept(type, 0);
        int keys = 0;
        int lengths = 0;
        for (MethodNode method : type.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (method.name.equals("<init>")
                        && insn instanceof MethodInsnNode call
                        && call.owner.equals(KEY)
                        && call.name.equals("minecraft")) {
                    call.owner = OWNER;
                    call.name = "erisTestKey";
                    keys++;
                }
                if (method.name.equals("$values")
                        && insn instanceof IntInsnNode push
                        && insn.getNext() instanceof TypeInsnNode array
                        && array.getOpcode() == Opcodes.ANEWARRAY) {
                    for (String[] added : ADDED) {
                        method.instructions.insertBefore(
                                lastReturn(method), append(added[0], push.operand++));
                    }
                    lengths++;
                }
            }
        }
        if (keys != 1 || lengths != 1) {
            throw new IllegalStateException("Material changed shape: " + keys + ", " + lengths);
        }
        type.methods.add(keyMethod());
        ClassWriter out = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        type.accept(out);
        return out.toByteArray();
    }

    private static AbstractInsnNode lastReturn(MethodNode method) {
        AbstractInsnNode insn = method.instructions.getLast();
        while (insn.getOpcode() != Opcodes.ARETURN) {
            insn = insn.getPrevious();
        }
        return insn;
    }

    /** {@code array[index] = new Material(name, index, -1, 64, 0, MaterialData.class)}. */
    private static InsnList append(String name, int index) {
        InsnList code = new InsnList();
        code.add(new InsnNode(Opcodes.DUP));
        code.add(new IntInsnNode(Opcodes.SIPUSH, index));
        code.add(new TypeInsnNode(Opcodes.NEW, OWNER));
        code.add(new InsnNode(Opcodes.DUP));
        code.add(new LdcInsnNode(name));
        code.add(new IntInsnNode(Opcodes.SIPUSH, index));
        code.add(new InsnNode(Opcodes.ICONST_M1));
        code.add(new IntInsnNode(Opcodes.BIPUSH, 64));
        code.add(new InsnNode(Opcodes.ICONST_0));
        code.add(new LdcInsnNode(Type.getObjectType("org/bukkit/material/MaterialData")));
        code.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, OWNER, "<init>", CONSTRUCTOR));
        code.add(new InsnNode(Opcodes.AASTORE));
        return code;
    }

    private static MethodNode keyMethod() {
        MethodNode method =
                new MethodNode(
                        Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                        "erisTestKey",
                        KEY_OF,
                        null,
                        null);
        InsnList code = method.instructions;
        for (String[] added : ADDED) {
            LabelNode next = new LabelNode();
            code.add(new LdcInsnNode(added[0].toLowerCase(Locale.ROOT)));
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(
                    new MethodInsnNode(
                            Opcodes.INVOKEVIRTUAL,
                            "java/lang/String",
                            "equals",
                            "(Ljava/lang/Object;)Z"));
            code.add(new JumpInsnNode(Opcodes.IFEQ, next));
            code.add(new TypeInsnNode(Opcodes.NEW, KEY));
            code.add(new InsnNode(Opcodes.DUP));
            code.add(new LdcInsnNode(added[1]));
            code.add(new LdcInsnNode(added[2]));
            code.add(
                    new MethodInsnNode(
                            Opcodes.INVOKESPECIAL,
                            KEY,
                            "<init>",
                            "(Ljava/lang/String;Ljava/lang/String;)V"));
            code.add(new InsnNode(Opcodes.ARETURN));
            code.add(next);
            code.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        }
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, KEY, "minecraft", KEY_OF));
        code.add(new InsnNode(Opcodes.ARETURN));
        return method;
    }
}
