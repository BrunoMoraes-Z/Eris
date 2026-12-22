// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.remap.ClassHierarchy;
import dev.brms.eris.plugin.remap.ClassSetRemapper;
import dev.brms.eris.plugin.remap.JarMapping;
import dev.brms.eris.plugin.remap.LocalClasses;
import dev.brms.eris.plugin.remap.SpigotMappings;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

/**
 * The ASM engine of the Spigot remap stage (ADR-017): renames class, field and method references of
 * every class of a jar from Spigot to Mojang names, resolving inherited members through {@link
 * JarMapping}. Strings are left alone: names that plugins pass to reflection are mapped at run time
 * by the call-site redirects ({@link ReflectionRedirects}, {@link SpigotReflection}), which covers
 * names built at run time too, and mapping a constant here as well would map it twice (ADR-017
 * Amendment C). At run time ASM is NeoForge's boot-layer copy (ADR-024); this class is why the
 * engine is split between {@code plugin-runtime} (no ASM) and this module.
 *
 * <p>No frame computation: names change but stack shapes do not, and {@code getCommonSuperClass}
 * would load classes. Stateless and thread-safe.
 */
public final class SpigotRemapper implements ClassSetRemapper {

    @Override
    public Map<String, byte[]> remap(
            SpigotMappings mappings, ClassHierarchy game, Map<String, byte[]> classes) {
        Map<String, LocalClasses.Shape> shapes = new HashMap<>(classes.size() * 2);
        for (byte[] bytes : classes.values()) {
            ClassReader reader = new ClassReader(bytes);
            shapes.putIfAbsent(reader.getClassName(), shape(reader));
        }
        JarMapping jar = new JarMapping(mappings, game, shapes::get);
        Remapper remapper =
                new Remapper(Opcodes.ASM9) {
                    @Override
                    public String map(String internalName) {
                        return jar.mapClass(internalName);
                    }

                    @Override
                    public String mapFieldName(String owner, String name, String descriptor) {
                        return jar.mapField(owner, name, descriptor);
                    }

                    @Override
                    public String mapMethodName(String owner, String name, String descriptor) {
                        return jar.mapMethod(owner, name, descriptor);
                    }
                };
        Map<String, byte[]> out = new LinkedHashMap<>(classes.size() * 2);
        for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
            byte[] bytes = entry.getValue();
            ClassReader reader = new ClassReader(bytes);
            String oldName = reader.getClassName();
            ClassWriter writer = new ClassWriter(0);
            reader.accept(new ClassRemapper(writer, remapper), 0);
            String newName = jar.mapClass(oldName);
            out.put(path(entry.getKey(), oldName, newName), writer.toByteArray());
        }
        return out;
    }

    /** The entry path of a class that was renamed: the same prefix (for example a version root). */
    private static String path(String entry, String oldName, String newName) {
        String tail = oldName + ".class";
        if (oldName.equals(newName) || !entry.endsWith(tail)) {
            return entry;
        }
        return entry.substring(0, entry.length() - tail.length()) + newName + ".class";
    }

    private static LocalClasses.Shape shape(ClassReader reader) {
        List<String> supers = new ArrayList<>(4);
        if (reader.getSuperName() != null) {
            supers.add(reader.getSuperName());
        }
        supers.addAll(List.of(reader.getInterfaces()));
        Set<String> fields = new HashSet<>();
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public FieldVisitor visitField(
                            int access,
                            String name,
                            String descriptor,
                            String signature,
                            Object value) {
                        fields.add(name + ':' + descriptor);
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return new LocalClasses.Shape(List.copyOf(supers), fields);
    }
}
