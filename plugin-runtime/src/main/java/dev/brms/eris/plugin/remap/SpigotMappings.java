// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import java.util.HashMap;
import java.util.Map;

/**
 * The Spigot to Mojang direction of the merged mapping file, indexed for lookup (ADR-017).
 *
 * <p>Member descriptors in the file are in Mojang names; the plugin's bytecode uses Spigot names,
 * so every member is keyed here by its descriptor translated to the Spigot namespace. Only members
 * whose name changes are kept: a member that is not found keeps its name. The result is immutable
 * and shared by every jar remapped in one run; it is not retained after the last plugin (the stage
 * drops it).
 *
 * <p>The CraftBukkit relocation (the {@code v1_21_R1} package) is data in the file, so it needs no
 * code: {@link #versionToken()} only reports the token the file carries.
 */
public final class SpigotMappings {

    private static final String CB = "org/bukkit/craftbukkit/";
    private static final String AMBIGUOUS = "\0ambiguous";

    /** The members of one class, keyed in Spigot terms. */
    static final class Members {
        final Map<String, String> fieldsExact = new HashMap<>(); // name:desc
        final Map<String, String> fieldsByName = new HashMap<>();
        final Map<String, String> methodsExact = new HashMap<>(); // nameDesc
        final Map<String, String> methodsByParams = new HashMap<>(); // name(params)
    }

    private final Map<String, String> toMojang;
    private final Map<String, String> toSpigot;
    private final Map<String, Members> members;
    private final String versionToken;

    private SpigotMappings(
            Map<String, String> toMojang,
            Map<String, String> toSpigot,
            Map<String, Members> members,
            String versionToken) {
        this.toMojang = toMojang;
        this.toSpigot = toSpigot;
        this.members = members;
        this.versionToken = versionToken;
    }

    /** Indexes a parsed file. */
    public static SpigotMappings of(TinyMappings tiny) {
        int size = tiny.classes().size();
        Map<String, String> toMojang = new HashMap<>(size * 2);
        Map<String, String> toSpigot = new HashMap<>(size * 2);
        String token = "";
        for (TinyMappings.ClassEntry c : tiny.classes()) {
            toMojang.put(c.spigotName(), c.mojangName());
            toSpigot.put(c.mojangName(), c.spigotName());
            if (token.isEmpty()
                    && c.spigotName().startsWith(CB)
                    && c.mojangName().startsWith(CB)
                    && c.spigotName().length() > c.mojangName().length()) {
                String rest = c.mojangName().substring(CB.length());
                String spigot = c.spigotName();
                if (spigot.endsWith("/" + rest)) {
                    String candidate =
                            spigot.substring(CB.length(), spigot.length() - rest.length() - 1);
                    if (!candidate.isEmpty() && candidate.indexOf('/') < 0) {
                        token = candidate;
                    }
                }
            }
        }
        Map<String, Members> members = new HashMap<>(size * 2);
        for (TinyMappings.ClassEntry c : tiny.classes()) {
            if (c.fields().isEmpty() && c.methods().isEmpty()) {
                continue;
            }
            Members m = new Members();
            for (TinyMappings.Member f : c.fields()) {
                if (f.spigotName().equals(f.mojangName())) {
                    continue;
                }
                String desc = mapDescriptor(f.mojangDescriptor(), toSpigot);
                m.fieldsExact.put(f.spigotName() + ':' + desc, f.mojangName());
                m.fieldsByName.merge(
                        f.spigotName(), f.mojangName(), (a, b) -> a.equals(b) ? a : AMBIGUOUS);
            }
            for (TinyMappings.Member f : c.methods()) {
                if (f.spigotName().equals(f.mojangName())) {
                    continue;
                }
                String desc = mapDescriptor(f.mojangDescriptor(), toSpigot);
                m.methodsExact.put(f.spigotName() + desc, f.mojangName());
                m.methodsByParams.merge(
                        f.spigotName() + desc.substring(0, desc.indexOf(')') + 1),
                        f.mojangName(),
                        (a, b) -> a.equals(b) ? a : AMBIGUOUS);
            }
            if (!m.fieldsExact.isEmpty() || !m.methodsExact.isEmpty()) {
                members.put(c.spigotName(), m);
            }
        }
        return new SpigotMappings(toMojang, toSpigot, members, token);
    }

    /** The CraftBukkit version package the file relocates (for example {@code v1_21_R1}), or "". */
    public String versionToken() {
        return versionToken;
    }

    /** Number of classes in the file. */
    public int classCount() {
        return toMojang.size();
    }

    /** The Mojang name of a Spigot class, or {@code internalName} itself when it has no entry. */
    public String mojangClass(String internalName) {
        return lookup(toMojang, internalName);
    }

    /** The Spigot name of a Mojang class, or {@code internalName} itself when it has no entry. */
    public String spigotClass(String internalName) {
        return lookup(toSpigot, internalName);
    }

    /**
     * The mapped name, or the same name. A nested class with no entry of its own follows its outer
     * class ({@code Outer$Inner} becomes the mapped {@code Outer} plus {@code $Inner}), as Paper's
     * remapper does for the inner classes the file leaves out (WorldEdit's {@code
     * EnumInteractionResult$d} is one).
     */
    private static String lookup(Map<String, String> classes, String name) {
        String mapped = classes.get(name);
        if (mapped != null) {
            return mapped;
        }
        int dollar = name.lastIndexOf('$');
        if (dollar <= 0) {
            return name;
        }
        String mappedOuter = lookup(classes, name.substring(0, dollar));
        return mappedOuter.equals(name.substring(0, dollar))
                ? name
                : mappedOuter + name.substring(dollar);
    }

    boolean knowsClass(String spigotInternalName) {
        return toMojang.containsKey(spigotInternalName);
    }

    Members members(String spigotInternalName) {
        return members.get(spigotInternalName);
    }

    static boolean isAmbiguous(String value) {
        return AMBIGUOUS.equals(value);
    }

    /** Maps the class names inside a method or field descriptor (or a bare array/class type). */
    public String mojangDescriptor(String descriptor) {
        return mapDescriptor(descriptor, toMojang);
    }

    private static String mapDescriptor(String desc, Map<String, String> classes) {
        if (desc.indexOf('L') < 0) {
            return desc;
        }
        StringBuilder out = null;
        int i = 0;
        int n = desc.length();
        while (i < n) {
            char c = desc.charAt(i);
            if (c == 'L') {
                int end = desc.indexOf(';', i);
                if (end < 0) {
                    break;
                }
                String name = desc.substring(i + 1, end);
                String mapped = lookup(classes, name);
                if (!mapped.equals(name)) {
                    if (out == null) {
                        out = new StringBuilder(n + 16).append(desc, 0, i);
                    }
                    out.append('L').append(mapped).append(';');
                } else if (out != null) {
                    out.append(desc, i, end + 1);
                }
                i = end + 1;
            } else {
                if (out != null) {
                    out.append(c);
                }
                i++;
            }
        }
        return out == null ? desc : out.toString();
    }
}
