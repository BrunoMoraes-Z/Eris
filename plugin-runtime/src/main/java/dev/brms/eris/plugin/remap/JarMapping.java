// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The mapping as one jar sees it: {@link SpigotMappings} plus the class hierarchy that resolves
 * inherited members (ADR-017). A method called on {@code WorldServer} but declared on its super
 * class is found by walking up: first the jar's own classes (a plugin class may extend a game
 * class), then the game's classes through the {@link ClassHierarchy} port.
 *
 * <p>The walk happens in Spigot names. The port speaks Mojang names, so each step translates the
 * class forward and its supertypes back. Results are memoised per jar. Instances are not
 * thread-safe: one per jar and thread.
 */
public final class JarMapping {

    private final SpigotMappings mappings;
    private final ClassHierarchy game;
    private final LocalClasses local;
    private final Map<String, List<String>> supers = new HashMap<>();
    private final Map<String, String> fieldCache = new HashMap<>();
    private final Map<String, String> methodCache = new HashMap<>();

    public JarMapping(SpigotMappings mappings, ClassHierarchy game, LocalClasses local) {
        this.mappings = mappings;
        this.game = game;
        this.local = local;
    }

    public SpigotMappings mappings() {
        return mappings;
    }

    /** The Mojang name of the class, or the same name. */
    public String mapClass(String internalName) {
        return mappings.mojangClass(internalName);
    }

    /** Maps the class names in a descriptor. */
    public String mapDescriptor(String descriptor) {
        return mappings.mojangDescriptor(descriptor);
    }

    /**
     * The new name of field {@code name} of {@code descriptor} as seen through {@code owner}, or
     * {@code name} when nothing maps it. {@code descriptor} is in Spigot names, as in the jar.
     */
    public String mapField(String owner, String name, String descriptor) {
        if (skip(owner)) {
            return name;
        }
        String key = owner + '\0' + name + ':' + descriptor;
        String hit = fieldCache.get(key);
        if (hit != null) {
            return hit;
        }
        String result = resolve(owner, name, name + ':' + descriptor, true, false);
        fieldCache.put(key, result);
        return result;
    }

    /** Like {@link #mapField} for a method; constructors and initialisers keep their names. */
    public String mapMethod(String owner, String name, String descriptor) {
        if (skip(owner) || name.charAt(0) == '<') {
            return name;
        }
        String key = owner + '\0' + name + descriptor;
        String hit = methodCache.get(key);
        if (hit != null) {
            return hit;
        }
        String result = resolve(owner, name, name + descriptor, false, false);
        methodCache.put(key, result);
        return result;
    }

    /**
     * A reflective field lookup by name only ({@code Class#getDeclaredField}): the descriptor is
     * not known, so a name that maps to different names by type is left alone.
     *
     * @param declared true for the {@code getDeclared*} form, which does not look at super classes
     */
    public String mapFieldByName(String owner, String name, boolean declared) {
        if (skip(owner)) {
            return name;
        }
        return resolveByName(owner, name, true, declared);
    }

    /**
     * A reflective method lookup ({@code Class#getDeclaredMethod}): the parameter types are known,
     * the return type is not.
     *
     * @param parameterDescriptor the parameters in Spigot names, such as {@code
     *     (Ljava/lang/String;I)}
     */
    public String mapMethodByParameters(
            String owner, String name, String parameterDescriptor, boolean declared) {
        if (skip(owner)) {
            return name;
        }
        return resolveByName(owner, name + parameterDescriptor, false, declared);
    }

    // ---- resolution ------------------------------------------------------------------------

    private String resolve(String owner, String name, String key, boolean field, boolean declared) {
        Set<String> seen = new HashSet<>();
        ArrayDeque<String> queue = new ArrayDeque<>();
        queue.add(owner);
        while (!queue.isEmpty()) {
            String c = queue.poll();
            if (!seen.add(c)) {
                continue;
            }
            LocalClasses.Shape shape = local.lookup(c);
            if (shape != null && field && shape.fields().contains(key)) {
                return name; // the plugin's own field shadows whatever is above it
            }
            SpigotMappings.Members m = mappings.members(c);
            if (m != null) {
                String mapped = (field ? m.fieldsExact : m.methodsExact).get(key);
                if (mapped != null) {
                    return mapped;
                }
            }
            if (!declared) {
                queue.addAll(supertypes(c));
            }
        }
        return name;
    }

    private String resolveByName(String owner, String key, boolean field, boolean declared) {
        String name = field ? key : key.substring(0, key.indexOf('('));
        Set<String> seen = new HashSet<>();
        ArrayDeque<String> queue = new ArrayDeque<>();
        queue.add(owner);
        while (!queue.isEmpty()) {
            String c = queue.poll();
            if (!seen.add(c)) {
                continue;
            }
            SpigotMappings.Members m = mappings.members(c);
            if (m != null) {
                String mapped = (field ? m.fieldsByName : m.methodsByParams).get(key);
                if (mapped != null) {
                    return SpigotMappings.isAmbiguous(mapped) ? name : mapped;
                }
            }
            if (!declared) {
                queue.addAll(supertypes(c));
            }
        }
        return name;
    }

    private List<String> supertypes(String spigotName) {
        List<String> cached = supers.get(spigotName);
        if (cached != null) {
            return cached;
        }
        List<String> result;
        LocalClasses.Shape shape = local.lookup(spigotName);
        if (shape != null) {
            result = shape.supertypes();
        } else if (skip(spigotName)) {
            result = List.of();
        } else {
            List<String> up = game.supertypes(mappings.mojangClass(spigotName));
            if (up == null || up.isEmpty()) {
                result = List.of();
            } else {
                result = new ArrayList<>(up.size());
                for (String s : up) {
                    result.add(mappings.spigotClass(s));
                }
            }
        }
        supers.put(spigotName, result);
        return result;
    }

    /** Arrays and the JDK never hold a mapped member and are never in the game hierarchy. */
    private static boolean skip(String owner) {
        return owner.isEmpty()
                || owner.charAt(0) == '['
                || owner.startsWith("java/")
                || owner.startsWith("javax/")
                || owner.startsWith("jdk/")
                || owner.startsWith("sun/");
    }
}
