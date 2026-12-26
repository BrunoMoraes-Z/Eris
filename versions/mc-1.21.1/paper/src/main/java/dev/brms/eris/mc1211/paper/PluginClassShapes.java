// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * The superclass and declared methods of the classes of one plugin jar, read from the class files:
 * no class is loaded. The jar is opened for each class read and closed again, and every answer is
 * cached. A class that is not in the jar, or cannot be read, has no shape.
 */
final class PluginClassShapes implements Function<String, PluginClassShapes.Shape> {

    /**
     * @param superName internal name of the superclass, or null
     * @param methods name followed by descriptor of each declared method
     */
    record Shape(String superName, Set<String> methods) {}

    private final Path jar;
    private final Map<String, Optional<Shape>> shapes = new ConcurrentHashMap<>();

    PluginClassShapes(Path jar) {
        this.jar = jar;
    }

    /**
     * @param name internal name of a class
     */
    @Override
    public Shape apply(String name) {
        return shapes.computeIfAbsent(name, this::read).orElse(null);
    }

    private Optional<Shape> read(String name) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(name + ".class");
            if (entry == null) {
                return Optional.empty();
            }
            try (InputStream in = zip.getInputStream(entry)) {
                return Optional.of(shapeOf(in.readAllBytes()));
            }
        } catch (IOException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    private static Shape shapeOf(byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        Set<String> methods = new HashSet<>();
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
        return new Shape(reader.getSuperName(), Set.copyOf(methods));
    }
}
