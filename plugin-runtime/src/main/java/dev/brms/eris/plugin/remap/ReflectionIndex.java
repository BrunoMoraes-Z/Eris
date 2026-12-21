// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The look-up tables of the run-time reflection proxy (ADR-017 Amendment C), built once from the
 * parsed mapping file. It answers the questions a reflective call asks at run time: "what is the
 * Mojang name of this Spigot class name", and "this Spigot member name, asked of this class, is
 * which Mojang member".
 *
 * <p>Keys follow Paper's observable behaviour (build 133, read with {@code javap}; no Paper code is
 * used): classes by the dotted Spigot name; members by the dotted Mojang name of the declaring
 * class (the run-time receiver is Mojang-mapped), then by the Spigot member name; a method key adds
 * the parameter descriptors in Mojang names and never the return type. The file's own descriptors
 * are already in the Mojang namespace, so they are used as they are. Members whose two names are
 * equal are kept in the per-class tables: in a walk over the supertypes, a hit that does not rename
 * still stops the walk, as it does in Paper. Two entries with the same key: the later one in file
 * order wins.
 *
 * <p>Per-receiver work is cached in a {@link ClassValue}: the first lookup on a class walks its
 * supertypes once and builds a {@link MemberView}; later lookups are one {@code ClassValue#get} and
 * one hash read. A view holds names only, never a {@code Class}, so a class that is unloaded (a
 * plugin that is disabled) is not kept alive. The index is immutable and safe to share between
 * threads. No bytecode library and no game type is used; a receiver is a {@code Class<?>} and a
 * name is a {@code String}.
 */
public final class ReflectionIndex {

    /** One overload of a method name: the parameter descriptors and the Mojang name. */
    record Overload(String params, String mojang) {}

    /** The members one class declares that have a Spigot name. */
    private record Table(Map<String, String> fields, Map<String, Overload[]> methods) {}

    private final Map<String, String> classes; // dotted Spigot name to dotted Mojang name
    private final Map<String, Table> tables; // dotted Mojang class name
    private final int fieldEntries;
    private final int methodEntries;
    private final ClassValue<MemberView> views =
            new ClassValue<>() {
                @Override
                protected MemberView computeValue(Class<?> type) {
                    return buildView(type);
                }
            };

    private ReflectionIndex(
            Map<String, String> classes,
            Map<String, Table> tables,
            int fieldEntries,
            int methodEntries) {
        this.classes = classes;
        this.tables = tables;
        this.fieldEntries = fieldEntries;
        this.methodEntries = methodEntries;
    }

    /** Builds the index of a parsed file. The strings are interned through one pool. */
    public static ReflectionIndex of(TinyMappings tiny) {
        Map<String, String> pool = new HashMap<>(1 << 16);
        int size = tiny.classes().size();
        Map<String, String> classes = new HashMap<>(size * 2);
        Map<String, Table> tables = new HashMap<>(size * 2);
        int fieldCount = 0;
        int methodCount = 0;
        for (TinyMappings.ClassEntry c : tiny.classes()) {
            String mojang = dotted(c.mojangName(), pool);
            String spigot = dotted(c.spigotName(), pool);
            if (!mojang.equals(spigot)) {
                classes.put(spigot, mojang);
            }
            if (c.fields().isEmpty() && c.methods().isEmpty()) {
                continue;
            }
            Map<String, String> fields = new HashMap<>();
            for (TinyMappings.Member f : c.fields()) {
                fields.put(intern(f.spigotName(), pool), intern(f.mojangName(), pool));
            }
            Map<String, Map<String, String>> byName = new LinkedHashMap<>();
            for (TinyMappings.Member m : c.methods()) {
                byName.computeIfAbsent(intern(m.spigotName(), pool), k -> new HashMap<>())
                        .put(
                                intern(params(m.mojangDescriptor()), pool),
                                intern(m.mojangName(), pool));
            }
            Map<String, Overload[]> methods = new HashMap<>(byName.size() * 2);
            for (Map.Entry<String, Map<String, String>> e : byName.entrySet()) {
                Overload[] overloads = new Overload[e.getValue().size()];
                int i = 0;
                for (Map.Entry<String, String> o : e.getValue().entrySet()) {
                    overloads[i++] = new Overload(o.getKey(), o.getValue());
                    methodCount++;
                }
                methods.put(e.getKey(), overloads);
            }
            fieldCount += fields.size();
            tables.put(
                    mojang,
                    new Table(
                            fields.isEmpty() ? Map.of() : Map.copyOf(fields),
                            methods.isEmpty() ? Map.of() : Map.copyOf(methods)));
        }
        return new ReflectionIndex(
                Map.copyOf(classes), Map.copyOf(tables), fieldCount, methodCount);
    }

    /**
     * The Mojang name of a class given by its dotted Spigot name (for example {@code
     * org.bukkit.craftbukkit.v1_21_R1.CraftWorld}), or null when the file has no entry that changes
     * the name. Only exact entries count: a nested class the file leaves out is not derived from
     * its outer class here.
     */
    public String mojangClassName(String spigotName) {
        return classes.get(spigotName);
    }

    /** Number of classes whose name changes. */
    public int renamedClassCount() {
        return classes.size();
    }

    /** Number of classes that have a member table. */
    public int tableCount() {
        return tables.size();
    }

    /** Number of field entries over all tables, identity entries included. */
    public int fieldEntryCount() {
        return fieldEntries;
    }

    /** Number of method entries over all tables, identity entries included. */
    public int methodEntryCount() {
        return methodEntries;
    }

    /**
     * The view of a run-time class: the tables of the class and of its supertypes merged in the
     * order Paper searches them. Never null; a class with no game supertype gets the shared empty
     * view.
     */
    public MemberView view(Class<?> receiver) {
        return views.get(receiver);
    }

    private MemberView buildView(Class<?> type) {
        Table own = tables.get(type.getName());
        Map<String, String> walkedFields = new LinkedHashMap<>();
        Map<String, Map<String, String>> walkedMethods = new LinkedHashMap<>();
        collect(type, walkedFields, walkedMethods);
        MemberView view =
                new MemberView(
                        own == null ? Map.of() : renamedFields(own.fields),
                        own == null ? Map.of() : renamedMethods(own.methods),
                        renamedFields(walkedFields),
                        renamedMethodMap(walkedMethods));
        return view.isEmpty() ? MemberView.NONE : view;
    }

    /** Own table, then the superclass chain recursively, then the interfaces in order. */
    private void collect(
            Class<?> type, Map<String, String> fields, Map<String, Map<String, String>> methods) {
        Table table = tables.get(type.getName());
        if (table != null) {
            table.fields.forEach(fields::putIfAbsent);
            table.methods.forEach((name, overloads) -> {
                Map<String, String> byParams =
                        methods.computeIfAbsent(name, k -> new LinkedHashMap<>());
                for (Overload o : overloads) {
                    byParams.putIfAbsent(o.params, o.mojang);
                }
            });
        }
        Class<?> parent = type.getSuperclass();
        if (parent != null) {
            collect(parent, fields, methods);
        }
        for (Class<?> itf : type.getInterfaces()) {
            collect(itf, fields, methods);
        }
    }

    /** Drops the identity entries: they have done their job of shadowing when the merge ran. */
    private static Map<String, String> renamedFields(Map<String, String> fields) {
        Map<String, String> out = new HashMap<>();
        fields.forEach((spigot, mojang) -> {
            if (!spigot.equals(mojang)) {
                out.put(spigot, mojang);
            }
        });
        return out.isEmpty() ? Map.of() : Map.copyOf(out);
    }

    private static Map<String, Overload[]> renamedMethods(Map<String, Overload[]> methods) {
        Map<String, Map<String, String>> asMaps = new LinkedHashMap<>();
        methods.forEach((name, overloads) -> {
            Map<String, String> byParams = new LinkedHashMap<>();
            for (Overload o : overloads) {
                byParams.put(o.params, o.mojang);
            }
            asMaps.put(name, byParams);
        });
        return renamedMethodMap(asMaps);
    }

    private static Map<String, Overload[]> renamedMethodMap(
            Map<String, Map<String, String>> methods) {
        Map<String, Overload[]> out = new HashMap<>();
        methods.forEach((name, byParams) -> {
            List<Overload> kept = new ArrayList<>(byParams.size());
            byParams.forEach((params, mojang) -> {
                if (!name.equals(mojang)) {
                    kept.add(new Overload(params, mojang));
                }
            });
            if (!kept.isEmpty()) {
                out.put(name, kept.toArray(new Overload[0]));
            }
        });
        return out.isEmpty() ? Map.of() : Map.copyOf(out);
    }

    private static String dotted(String internalName, Map<String, String> pool) {
        return intern(internalName.replace('/', '.'), pool);
    }

    private static String intern(String value, Map<String, String> pool) {
        String known = pool.putIfAbsent(value, value);
        return known == null ? value : known;
    }

    /** The parameter descriptors of a method descriptor, without the parentheses and the return. */
    private static String params(String descriptor) {
        return descriptor.substring(1, descriptor.indexOf(')'));
    }

    /**
     * What one run-time class resolves to: for each of the two lookup styles (declared on exactly
     * this class, and walking the supertypes) the Spigot names that change. A name the view does
     * not know is returned unchanged and nothing is allocated; a method key (a string of the
     * parameter descriptors) is built only for a name that is known.
     */
    public static final class MemberView {

        /** The view of a class with nothing to rename. */
        static final MemberView NONE = new MemberView(Map.of(), Map.of(), Map.of(), Map.of());

        private final Map<String, String> declaredFields;
        private final Map<String, Overload[]> declaredMethods;
        private final Map<String, String> walkedFields;
        private final Map<String, Overload[]> walkedMethods;

        private MemberView(
                Map<String, String> declaredFields,
                Map<String, Overload[]> declaredMethods,
                Map<String, String> walkedFields,
                Map<String, Overload[]> walkedMethods) {
            this.declaredFields = declaredFields;
            this.declaredMethods = declaredMethods;
            this.walkedFields = walkedFields;
            this.walkedMethods = walkedMethods;
        }

        private boolean isEmpty() {
            return declaredFields.isEmpty()
                    && declaredMethods.isEmpty()
                    && walkedFields.isEmpty()
                    && walkedMethods.isEmpty();
        }

        /** The name {@code getDeclaredField} should ask for. */
        public String declaredField(String name) {
            String mapped = declaredFields.get(name);
            return mapped == null ? name : mapped;
        }

        /** The name {@code getField} should ask for (the class, its superclasses, interfaces). */
        public String field(String name) {
            String mapped = walkedFields.get(name);
            return mapped == null ? name : mapped;
        }

        /** The name {@code getDeclaredMethod} should ask for. */
        public String declaredMethod(String name, Class<?>[] parameters) {
            return pick(declaredMethods.get(name), name, parameters);
        }

        /** The name {@code getMethod} should ask for (the class, its superclasses, interfaces). */
        public String method(String name, Class<?>[] parameters) {
            return pick(walkedMethods.get(name), name, parameters);
        }

        /**
         * Like {@link #method(String, Class[])}, for the parameters of a method type ({@code
         * Lookup#findVirtual} and the others): reads them one by one, so a name that no table knows
         * costs no copy of {@code MethodType#parameterArray}.
         */
        public String methodByType(String name, java.lang.invoke.MethodType type) {
            return pick(walkedMethods.get(name), name, type);
        }

        private static String pick(
                Overload[] overloads, String name, java.lang.invoke.MethodType type) {
            if (overloads == null || type == null) {
                return name;
            }
            int count = type.parameterCount();
            String key;
            if (count == 0) {
                key = "";
            } else {
                StringBuilder builder = new StringBuilder(count * 24);
                for (int i = 0; i < count; i++) {
                    builder.append(type.parameterType(i).descriptorString());
                }
                key = builder.toString();
            }
            for (Overload o : overloads) {
                if (o.params.equals(key)) {
                    return o.mojang;
                }
            }
            return name;
        }

        private static String pick(Overload[] overloads, String name, Class<?>[] parameters) {
            if (overloads == null) {
                return name;
            }
            String key = key(parameters);
            if (key == null) {
                return name;
            }
            for (Overload o : overloads) {
                if (o.params.equals(key)) {
                    return o.mojang;
                }
            }
            return name;
        }

        /** The descriptors of the parameter classes, or null when one of them is null. */
        private static String key(Class<?>[] parameters) {
            if (parameters == null || parameters.length == 0) {
                return "";
            }
            StringBuilder key = new StringBuilder(parameters.length * 24);
            for (Class<?> p : parameters) {
                if (p == null) {
                    return null; // the JDK call will throw; do not map
                }
                key.append(p.descriptorString());
            }
            return key.toString();
        }
    }
}
