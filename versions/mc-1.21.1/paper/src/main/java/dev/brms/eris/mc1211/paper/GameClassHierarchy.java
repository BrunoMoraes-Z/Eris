// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.remap.ClassHierarchy;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.ClassReader;

/**
 * The game's class hierarchy for the Spigot remap (ADR-017), read from class bytes through the
 * public {@link ClassLoader#getResourceAsStream}. No game class is loaded or initialised and no
 * Minecraft type is named here: only the super class and interface names of the header are read.
 */
final class GameClassHierarchy implements ClassHierarchy {

    private static final List<String> ABSENT = List.of("\0absent");

    private final ClassLoader loader;
    private final Map<String, List<String>> cache = new ConcurrentHashMap<>();

    /**
     * @param loader the loader of the game classes (the one that defines the Minecraft server)
     */
    GameClassHierarchy(ClassLoader loader) {
        this.loader = loader;
    }

    @Override
    public List<String> supertypes(String internalName) {
        List<String> hit = cache.get(internalName);
        if (hit == null) {
            hit = read(internalName);
            cache.put(internalName, hit);
        }
        return hit == ABSENT ? null : hit;
    }

    private List<String> read(String internalName) {
        try (InputStream in = loader.getResourceAsStream(internalName + ".class")) {
            if (in == null) {
                return ABSENT;
            }
            ClassReader reader = new ClassReader(in);
            List<String> out = new ArrayList<>(4);
            if (reader.getSuperName() != null) {
                out.add(reader.getSuperName());
            }
            out.addAll(List.of(reader.getInterfaces()));
            return List.copyOf(out);
        } catch (IOException | RuntimeException unreadable) {
            return ABSENT;
        }
    }
}
