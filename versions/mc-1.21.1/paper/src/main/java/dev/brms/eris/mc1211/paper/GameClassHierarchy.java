// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.remap.ClassHierarchy;
import dev.brms.eris.plugin.remap.GameClassBytes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.ClassReader;

/**
 * The game's class hierarchy for the Spigot remap (ADR-017), read from class bytes that come
 * through the ASM-free {@link GameClassBytes} port (the plugin layer does not delegate resources,
 * so the bytes are read where the game layer is visible). No game class is loaded or initialised
 * and no Minecraft type is named here: only the super class and interface names of the header are
 * read, and the bytes are dropped at once. The result cache is dropped by {@link #release()}.
 */
final class GameClassHierarchy implements ClassHierarchy {

    private static final List<String> ABSENT = List.of("\0absent");

    private final GameClassBytes source;
    private final Map<String, List<String>> cache = new ConcurrentHashMap<>();

    GameClassHierarchy(GameClassBytes source) {
        this.source = source;
    }

    @Override
    public void release() {
        cache.clear();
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
        byte[] bytes = source.read(internalName);
        if (bytes == null) {
            return ABSENT;
        }
        try {
            ClassReader reader = new ClassReader(bytes);
            List<String> out = new ArrayList<>(4);
            if (reader.getSuperName() != null) {
                out.add(reader.getSuperName());
            }
            out.addAll(List.of(reader.getInterfaces()));
            return List.copyOf(out);
        } catch (RuntimeException unreadable) {
            return ABSENT;
        }
    }
}
