// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.generator;

import java.io.IOException;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarFile;

/**
 * The coverage metric of the Paper binding (roadmap M0/G9): a full-API measure instead of a measure
 * over the few interfaces that have a generated stub.
 *
 * <p>What is counted. The universe is every public interface and abstract class with at least one
 * public abstract method in the Paper API jar ({@code org.bukkit}, {@code io.papermc}, {@code
 * com.destroystokyo.paper}), except events, exceptions, enums, annotations, records and sealed
 * types. The unit is the abstract method, counted once where it is declared: an inherited method is
 * not counted again for every subtype, so the totals are not inflated by {@code Player} repeating
 * {@code Entity}.
 *
 * <ul>
 *   <li><b>implemented</b>: the abstract method is implemented by an Eris class (the hand-written
 *       subclass of a generated {@code Unsupported*} base overrides it);
 *   <li><b>reachable</b>: a plugin can in principle obtain an instance of the type, by following
 *       return types (generic arguments, arrays, wildcard bounds, public fields) from {@code
 *       Bukkit}, {@code Server} and every event class, including the subtypes of every reached
 *       type. Types plugins only implement (listeners, executors) are not reachable;
 *   <li><b>reachableToday</b>: the same walk restricted to what Eris really offers: from {@code
 *       Server} and the fired events, and across an interface only through methods Eris implements
 *       (default methods do not count: they delegate to abstract ones). It answers "which of these
 *       types can a plugin touch today without an {@code UnsupportedOperationException} on the
 *       way".
 * </ul>
 *
 * <p>Events are a separate table: every class that extends {@code org.bukkit.event.Event}, with
 * "fired" taken from {@code FiredEvents} of the binding (the single authoritative list).
 *
 * <p>The Spigot layer has its own table because its members are invisible to the definition above:
 * the nested {@code *.Spigot} classes are concrete classes whose methods throw until a server
 * overrides them. Its methods are (a) every public instance method a nested {@code Spigot} class
 * declares and (b) every abstract {@code spigot()} accessor. The accessors are abstract methods of
 * {@code org.bukkit} interfaces, so they are also part of the headline total and of the Bukkit
 * layer: the layers overlap by exactly those. A member is implemented when a class of the binding
 * overrides it, found by scanning the compiled binding. The static {@code Bukkit.spigot()} and the
 * default methods of the interfaces are not counted, as in the other layers. Events of the layer
 * are the {@code org.spigotmc} ones; the {@code org.spigotmc} classes the API jar implements by
 * itself are listed but not counted.
 *
 * <p>Outputs in the output directory: {@code api-coverage.json}, {@code api-coverage-types.tsv},
 * {@code api-coverage-events.tsv}, {@code api-coverage-spigot.tsv}, {@code api-coverage.txt} (human
 * report) and {@code unsupported.txt} (the per-stub list of methods that still throw).
 *
 * <p>Usage: {@code CoverageReport <output dir> <GeneratedSimpleName>=<ImplSimpleName or empty>...}.
 * Both names are in the binding's packages ({@code ...paper.generated} and {@code ...paper}).
 * Classes are loaded without initialisation: {@code Registry}'s static initialiser needs a server.
 */
public final class CoverageReport {

    private static final String GENERATED = "dev.brms.eris.mc1211.paper.generated.";
    private static final String BINDING = "dev.brms.eris.mc1211.paper.";
    private static final List<String> ROOT_PACKAGES =
            List.of("org/bukkit/", "io/papermc/", "com/destroystokyo/paper/", "org/spigotmc/");

    /**
     * Events that lived under {@code org.spigotmc}: the {@code RENAMES} table of Paper's {@code
     * Commodore} (build 133) maps the old names to these.
     */
    private static final List<String> SPIGOT_ORIGIN_EVENTS =
            List.of(
                    "org.bukkit.event.entity.EntityDismountEvent",
                    "org.bukkit.event.entity.EntityMountEvent");

    private final ClassLoader loader = CoverageReport.class.getClassLoader();
    private final Map<String, Class<?>> api = new TreeMap<>();
    private final List<String> unresolvable = new ArrayList<>();
    private final List<String> skipped = new ArrayList<>();

    /** Implemented signatures per API interface that has a stub. */
    private final Map<Class<?>, Set<String>> implemented = new HashMap<>();

    /** Per stub: the methods that still throw. */
    private final Map<String, List<String>> remainingByStub = new LinkedHashMap<>();

    private final Map<Class<?>, List<Class<?>>> subtypes = new HashMap<>();
    private Class<?> eventBase;
    private List<EventRow> cachedEvents;
    private final Map<Class<?>, Class<?>> todayVia = new HashMap<>();

    private CoverageReport() {}

    public static void main(String[] args) throws Exception {
        new CoverageReport().run(Path.of(args[0]), List.of(args).subList(1, args.length));
    }

    private void run(Path outDir, List<String> mappings) throws Exception {
        Files.createDirectories(outDir);
        loadApi();
        eventBase = Class.forName("org.bukkit.event.Event", false, loader);
        readStubs(mappings);
        buildSubtypes();

        List<TypeRow> types = typeRows();
        List<EventRow> events = events();
        Set<Class<?>> reachable = walk(false);
        Set<Class<?>> reachableToday = walk(true);
        for (TypeRow row : types) {
            row.reachable = reachable.contains(row.type);
            row.reachableToday = reachableToday.contains(row.type);
        }

        Set<String> allKeys = new HashSet<>();
        Set<String> doneKeys = new HashSet<>();
        for (TypeRow row : types) {
            allKeys.addAll(row.declaredKeys);
            doneKeys.addAll(row.implementedKeys);
        }
        Totals totals = new Totals();
        totals.types = types.size();
        totals.methods = allKeys.size();
        // Only declarations that are part of the universe count as done.
        doneKeys.retainAll(allKeys);
        totals.implementedMethods = doneKeys.size();
        for (TypeRow row : types) {
            totals.stubbed += row.hasStub ? 1 : 0;
            totals.typesWithImplementation += row.effectiveImplemented > 0 ? 1 : 0;
            totals.reachable += row.reachable ? 1 : 0;
            totals.reachableToday += row.reachableToday ? 1 : 0;
        }
        totals.events = events.size();
        for (EventRow event : events) {
            totals.concreteEvents += event.isAbstract ? 0 : 1;
            totals.firedEvents += event.fired ? 1 : 0;
        }

        SpigotLayer spigot = spigotLayer(events);
        List<LayerRow> layers = layers(types, events, spigot);

        write(outDir.resolve("api-coverage-types.tsv"), typesTsv(types));
        write(outDir.resolve("api-coverage-spigot.tsv"), spigotTsv(spigot));
        write(outDir.resolve("api-coverage-events.tsv"), eventsTsv(events));
        write(outDir.resolve("api-coverage.json"), json(totals, types, events, spigot, layers));
        String human = human(totals, types, spigot, layers);
        write(outDir.resolve("api-coverage.txt"), human);
        write(outDir.resolve("unsupported.txt"), unsupported());
        if (System.getProperty("coverage.explain") != null) {
            Class<?> at = api.get(System.getProperty("coverage.explain"));
            StringBuilder path = new StringBuilder();
            while (at != null) {
                path.append(at.getName()).append(" <- ");
                at = todayVia.get(at);
            }
            System.out.println(path);
        }
        System.out.print(human.substring(0, human.indexOf("\nBy area")));
    }

    // ---- model ------------------------------------------------------------------------------

    private static final class TypeRow {
        Class<?> type;
        String kind;
        String area;
        int declared;
        int effective;
        int declaredImplemented;
        int effectiveImplemented;
        boolean hasStub;
        boolean reachable;
        boolean reachableToday;
        final Set<String> declaredKeys = new HashSet<>();
        final Set<String> implementedKeys = new HashSet<>();
    }

    private static final class EventRow {
        String name;
        String area;
        boolean isAbstract;
        boolean cancellable;
        boolean fired;
    }

    private static final class Totals {
        int types;
        int stubbed;
        int typesWithImplementation;
        int reachable;
        int reachableToday;
        int methods;
        int implementedMethods;
        int events;
        int concreteEvents;
        int firedEvents;
    }

    // ---- loading ----------------------------------------------------------------------------

    private void loadApi() throws IOException {
        Class<?> anchor;
        try {
            anchor = Class.forName("org.bukkit.Server", false, loader);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("paper-api is not on the class path", e);
        }
        try {
            Path jarPath =
                    Path.of(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
            try (JarFile jar = new JarFile(jarPath.toFile())) {
                var entries = jar.entries();
                while (entries.hasMoreElements()) {
                    String entry = entries.nextElement().getName();
                    if (!entry.endsWith(".class")
                            || entry.endsWith("package-info.class")
                            || entry.endsWith("module-info.class")
                            || ROOT_PACKAGES.stream().noneMatch(entry::startsWith)) {
                        continue;
                    }
                    String name = entry.substring(0, entry.length() - 6).replace('/', '.');
                    try {
                        Class<?> type = Class.forName(name, false, loader);
                        if (Modifier.isPublic(type.getModifiers())) {
                            api.put(name, type);
                        }
                    } catch (Throwable t) {
                        unresolvable.add(name + " (" + t.getClass().getSimpleName() + ")");
                    }
                }
            }
        } catch (URISyntaxException e) {
            throw new IOException(e);
        }
    }

    private void readStubs(List<String> mappings) throws Exception {
        for (String mapping : mappings) {
            int eq = mapping.indexOf('=');
            Class<?> generated = Class.forName(GENERATED + mapping.substring(0, eq), false, loader);
            String implName = mapping.substring(eq + 1);
            Class<?> impl =
                    implName.isEmpty() ? null : Class.forName(BINDING + implName, false, loader);
            Class<?> apiType = generated.getInterfaces()[0];
            Set<String> sigs = new HashSet<>();
            List<String> remaining = new ArrayList<>();
            for (Method stub : generated.getDeclaredMethods()) {
                if (stub.isSynthetic() || !Modifier.isPublic(stub.getModifiers())) {
                    continue;
                }
                boolean done =
                        impl != null
                                && impl.getMethod(stub.getName(), stub.getParameterTypes())
                                                .getDeclaringClass()
                                        != generated;
                if (done) {
                    sigs.add(signature(stub));
                } else {
                    remaining.add(stub.getName() + "(" + simpleParameters(stub) + ")");
                }
            }
            implemented.put(apiType, sigs);
            remainingByStub.put(
                    generated.getSimpleName() + (impl == null ? " (no implementation yet)" : ""),
                    remaining);
        }
    }

    private void buildSubtypes() {
        for (Class<?> type : api.values()) {
            Set<Class<?>> ancestors = new HashSet<>();
            collectAncestors(type, ancestors);
            for (Class<?> ancestor : ancestors) {
                if (ancestor != type) {
                    subtypes.computeIfAbsent(ancestor, k -> new ArrayList<>()).add(type);
                }
            }
        }
    }

    private static void collectAncestors(Class<?> type, Set<Class<?>> out) {
        if (type == null || !out.add(type)) {
            return;
        }
        collectAncestors(type.getSuperclass(), out);
        for (Class<?> iface : type.getInterfaces()) {
            collectAncestors(iface, out);
        }
    }

    // ---- rows -------------------------------------------------------------------------------

    private boolean isEvent(Class<?> type) {
        return eventBase.isAssignableFrom(type);
    }

    private List<TypeRow> typeRows() {
        List<TypeRow> rows = new ArrayList<>();
        for (Class<?> type : api.values()) {
            boolean candidate =
                    (type.isInterface() && !type.isAnnotation())
                            || Modifier.isAbstract(type.getModifiers());
            if (!candidate
                    || type.isEnum()
                    || type.isRecord()
                    || Throwable.class.isAssignableFrom(type)
                    || isEvent(type)) {
                continue;
            }
            if (type.isSealed()) {
                skipped.add(type.getName() + " (sealed)");
                continue;
            }
            List<Method> declared;
            List<Method> effective;
            try {
                declared = declaredAbstract(type);
                effective = StubGenerator.abstractMethods(type);
            } catch (Throwable t) {
                unresolvable.add(type.getName() + " (" + t.getClass().getSimpleName() + ")");
                continue;
            }
            if (declared.isEmpty() && effective.isEmpty()) {
                continue; // marker interface or fully concrete abstract class
            }
            TypeRow row = new TypeRow();
            row.type = type;
            row.kind = type.isInterface() ? "interface" : "abstract-class";
            row.area = type.getPackageName();
            row.declared = declared.size();
            row.effective = effective.size();
            row.hasStub = implemented.containsKey(type);
            Set<String> sigs = implemented.getOrDefault(type, Set.of());
            for (Method method : effective) {
                if (sigs.contains(signature(method))) {
                    row.effectiveImplemented++;
                }
            }
            for (Method method : declared) {
                row.declaredKeys.add(key(method));
            }
            if (row.hasStub) {
                markImplemented(row, type, sigs);
            }
            for (Method method : declared) {
                if (row.implementedKeys.contains(key(method))) {
                    row.declaredImplemented++;
                }
            }
            rows.add(row);
        }
        return rows;
    }

    /** Marks every declaration, in the type or a supertype, that the stub implements. */
    private void markImplemented(TypeRow row, Class<?> type, Set<String> sigs) {
        Set<Class<?>> supers = new HashSet<>();
        collectAncestors(type, supers);
        for (Class<?> supertype : supers) {
            if (api.get(supertype.getName()) != supertype) {
                continue;
            }
            try {
                for (Method method : declaredAbstract(supertype)) {
                    if (sigs.contains(signature(method))) {
                        row.implementedKeys.add(key(method));
                    }
                }
            } catch (LinkageError e) {
                unresolvable.add(supertype.getName() + " (" + e.getClass().getSimpleName() + ")");
            }
        }
    }

    private List<EventRow> events() {
        if (cachedEvents != null) {
            return cachedEvents;
        }
        Set<String> fired = new HashSet<>();
        try {
            Class<?> firedEvents = Class.forName(BINDING + "FiredEvents", false, loader);
            for (Object type : (List<?>) firedEvents.getMethod("types").invoke(null)) {
                fired.add(((Class<?>) type).getName());
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot read FiredEvents", e);
        }
        Class<?> cancellable;
        try {
            cancellable = Class.forName("org.bukkit.event.Cancellable", false, loader);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
        List<EventRow> rows = new ArrayList<>();
        for (Class<?> type : api.values()) {
            if (!isEvent(type)) {
                continue;
            }
            EventRow row = new EventRow();
            row.name = type.getName();
            row.area = type.getPackageName();
            row.isAbstract = Modifier.isAbstract(type.getModifiers());
            row.cancellable = cancellable.isAssignableFrom(type);
            row.fired = fired.contains(type.getName());
            rows.add(row);
        }
        cachedEvents = rows;
        return rows;
    }

    private static List<Method> declaredAbstract(Class<?> type) {
        List<Method> result = new ArrayList<>();
        for (Method method : type.getDeclaredMethods()) {
            int modifiers = method.getModifiers();
            if (Modifier.isAbstract(modifiers)
                    && Modifier.isPublic(modifiers)
                    && !Modifier.isStatic(modifiers)
                    && !method.isSynthetic()
                    && !method.isBridge()) {
                result.add(method);
            }
        }
        return result;
    }

    private static String signature(Method method) {
        StringJoiner joiner = new StringJoiner(",", method.getName() + "(", ")");
        for (Class<?> parameter : method.getParameterTypes()) {
            joiner.add(parameter.getName());
        }
        return joiner.toString();
    }

    private static String key(Method method) {
        return method.getDeclaringClass().getName() + "#" + signature(method);
    }

    private static String simpleParameters(Method method) {
        List<String> names = new ArrayList<>();
        for (Class<?> type : method.getParameterTypes()) {
            names.add(type.getSimpleName());
        }
        return String.join(", ", names);
    }

    // ---- the Spigot layer -------------------------------------------------------------------

    private record SpigotMember(String type, String signature, String kind, boolean implemented) {}

    private record SpigotLayer(
            List<SpigotMember> members, List<String> providedByApi, List<String> originEvents) {
        int done() {
            return (int) members.stream().filter(SpigotMember::implemented).count();
        }
    }

    private record LayerRow(String name, int methods, int done, int events, int fired) {}

    private SpigotLayer spigotLayer(List<EventRow> events) throws Exception {
        List<Class<?>> binding = bindingClasses();
        List<SpigotMember> members = new ArrayList<>();
        List<String> providedByApi = new ArrayList<>();
        for (Class<?> type : api.values()) {
            if (type.getName().endsWith("$Spigot")) {
                for (Method method : type.getDeclaredMethods()) {
                    int modifiers = method.getModifiers();
                    if (!Modifier.isPublic(modifiers)
                            || Modifier.isStatic(modifiers)
                            || method.isSynthetic()
                            || method.isBridge()) {
                        continue;
                    }
                    members.add(
                            new SpigotMember(
                                    type.getName(),
                                    signature(method),
                                    "member",
                                    overridden(binding, type, method)));
                }
            } else if (type.isInterface()) {
                for (Method method : declaredAbstract(type)) {
                    if (method.getName().equals("spigot") && method.getParameterCount() == 0) {
                        members.add(
                                new SpigotMember(
                                        type.getName(),
                                        signature(method),
                                        "accessor",
                                        overridden(binding, type, method)));
                    }
                }
            }
            if (type.getName().startsWith("org.spigotmc.") && !isEvent(type)) {
                providedByApi.add(type.getName());
            }
        }
        members.sort(
                Comparator.comparing(SpigotMember::type).thenComparing(SpigotMember::signature));
        List<String> origin = new ArrayList<>();
        for (EventRow event : events) {
            if (SPIGOT_ORIGIN_EVENTS.contains(event.name)) {
                origin.add(event.name + (event.fired ? " (fired)" : " (not fired)"));
            }
        }
        return new SpigotLayer(members, providedByApi, origin);
    }

    /** Whether some concrete binding class answers {@code method} with code of its own. */
    private static boolean overridden(List<Class<?>> binding, Class<?> type, Method method) {
        for (Class<?> candidate : binding) {
            if (!type.isAssignableFrom(candidate)
                    || candidate.isInterface()
                    || Modifier.isAbstract(candidate.getModifiers())) {
                continue;
            }
            try {
                Class<?> declaring =
                        candidate
                                .getMethod(method.getName(), method.getParameterTypes())
                                .getDeclaringClass();
                String name = declaring.getName();
                if (name.startsWith(BINDING) && !name.startsWith(GENERATED)) {
                    return true;
                }
            } catch (NoSuchMethodException e) {
                throw new IllegalStateException(candidate + " lacks " + method, e);
            }
        }
        return false;
    }

    /** Every compiled class of the binding, without the generated stubs. */
    private List<Class<?>> bindingClasses() throws Exception {
        Class<?> anchor = Class.forName(BINDING + "FiredEvents", false, loader);
        Path root = Path.of(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (!Files.isDirectory(root)) {
            throw new IllegalStateException("binding classes are not in a directory: " + root);
        }
        List<Class<?>> result = new ArrayList<>();
        try (var files = Files.walk(root.resolve(BINDING.replace('.', '/')))) {
            for (Path file : files.sorted().toList()) {
                String name = root.relativize(file).toString().replace('\\', '.').replace('/', '.');
                if (!name.endsWith(".class") || name.startsWith(GENERATED)) {
                    continue;
                }
                String binary = name.substring(0, name.length() - 6);
                try {
                    result.add(Class.forName(binary, false, loader));
                } catch (LinkageError e) {
                    unresolvable.add(binary + " (" + e.getClass().getSimpleName() + ")");
                }
            }
        }
        return result;
    }

    private static final List<String> LAYER_PREFIXES =
            List.of("org.bukkit.", "io.papermc.", "com.destroystokyo.");

    /** The headline universe split by the declaring package, plus the Spigot layer. */
    private List<LayerRow> layers(List<TypeRow> types, List<EventRow> events, SpigotLayer spigot) {
        Set<String> all = new HashSet<>();
        Set<String> done = new HashSet<>();
        for (TypeRow row : types) {
            all.addAll(row.declaredKeys);
            done.addAll(row.implementedKeys);
        }
        done.retainAll(all);
        List<String> names = List.of("Bukkit", "Paper", "Destroystokyo");
        List<LayerRow> rows = new ArrayList<>();
        for (int i = 0; i < LAYER_PREFIXES.size(); i++) {
            String prefix = LAYER_PREFIXES.get(i);
            rows.add(
                    new LayerRow(
                            names.get(i),
                            (int) all.stream().filter(k -> k.startsWith(prefix)).count(),
                            (int) done.stream().filter(k -> k.startsWith(prefix)).count(),
                            eventCount(events, prefix, false),
                            eventCount(events, prefix, true)));
        }
        rows.add(
                new LayerRow(
                        "Spigot",
                        spigot.members().size(),
                        spigot.done(),
                        eventCount(events, "org.spigotmc.", false),
                        eventCount(events, "org.spigotmc.", true)));
        return rows;
    }

    private static int eventCount(List<EventRow> events, String prefix, boolean firedOnly) {
        return (int)
                events.stream()
                        .filter(e -> e.name.startsWith(prefix) && !e.isAbstract)
                        .filter(e -> !firedOnly || e.fired)
                        .count();
    }

    private static String spigotTsv(SpigotLayer spigot) {
        StringBuilder sb = new StringBuilder("type\tmember\tkind\timplemented\n");
        for (SpigotMember m : spigot.members()) {
            sb.append(m.type()).append('\t').append(m.signature()).append('\t').append(m.kind());
            sb.append('\t').append(m.implemented()).append('\n');
        }
        return sb.toString();
    }

    // ---- reachability -----------------------------------------------------------------------

    /**
     * @param today restrict to what Eris implements: roots are {@code Server} and the fired events,
     *     and abstract methods are followed only when implemented
     */
    private Set<Class<?>> walk(boolean today) {
        Set<Class<?>> seen = new HashSet<>();
        Map<Class<?>, Class<?>> via = today ? todayVia : new HashMap<>();
        Deque<Class<?>> queue = new ArrayDeque<>();
        List<String> roots =
                today
                        ? List.of("org.bukkit.Server")
                        : List.of("org.bukkit.Server", "org.bukkit.Bukkit");
        for (String root : roots) {
            Class<?> type = api.get(root);
            if (type != null && seen.add(type)) {
                queue.add(type);
            }
        }
        Set<String> fired = new HashSet<>();
        for (EventRow event : events()) {
            if (event.fired) {
                fired.add(event.name);
            }
        }
        for (Class<?> type : api.values()) {
            if (isEvent(type) && (!today || fired.contains(type.getName())) && seen.add(type)) {
                queue.add(type);
            }
        }
        while (!queue.isEmpty()) {
            Class<?> node = queue.poll();
            Set<Class<?>> outgoing = new HashSet<>();
            try {
                Set<String> sigs = implemented.getOrDefault(node, Set.of());
                for (Method method : node.getMethods()) {
                    // Today, an interface method counts only when Eris implements it: a default
                    // method usually delegates to an abstract one that may still throw.
                    if (today
                            && method.getDeclaringClass().isInterface()
                            && !sigs.contains(signature(method))) {
                        continue;
                    }
                    collect(method.getGenericReturnType(), outgoing);
                }
                for (var field : node.getFields()) {
                    collect(field.getGenericType(), outgoing);
                }
            } catch (Throwable t) {
                unresolvable.add(node.getName() + " (walk: " + t.getClass().getSimpleName() + ")");
            }
            for (Class<?> next : outgoing) {
                if (seen.add(next)) {
                    via.put(next, node);
                    queue.add(next);
                }
                if (!today) {
                    for (Class<?> sub : subtypes.getOrDefault(next, List.of())) {
                        if (seen.add(sub)) {
                            queue.add(sub);
                        }
                    }
                }
            }
        }
        return seen;
    }

    private void collect(Type type, Set<Class<?>> out) {
        collect(type, out, new HashSet<>());
    }

    private void collect(Type type, Set<Class<?>> out, Set<Type> visiting) {
        if (!visiting.add(type)) {
            return; // a recursive bound such as E extends Enum<E>
        }
        if (type instanceof Class<?> c) {
            Class<?> element = c;
            while (element.isArray()) {
                element = element.getComponentType();
            }
            if (api.get(element.getName()) == element) {
                out.add(element);
            }
        } else if (type instanceof ParameterizedType p) {
            collect(p.getRawType(), out, visiting);
            for (Type argument : p.getActualTypeArguments()) {
                collect(argument, out, visiting);
            }
        } else if (type instanceof GenericArrayType g) {
            collect(g.getGenericComponentType(), out, visiting);
        } else if (type instanceof WildcardType w) {
            for (Type bound : w.getUpperBounds()) {
                collect(bound, out, visiting);
            }
        } else if (type instanceof TypeVariable<?> v) {
            for (Type bound : v.getBounds()) {
                if (bound != Object.class) {
                    collect(bound, out, visiting);
                }
            }
        }
    }

    // ---- output -----------------------------------------------------------------------------

    private static void write(Path file, String content) throws IOException {
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static String typesTsv(List<TypeRow> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append(
                "type\tkind\tarea\tdeclared\tdeclaredImplemented\teffective\teffectiveImplemented"
                        + "\thasStub\treachable\treachableToday\n");
        for (TypeRow r : rows) {
            sb.append(r.type.getName()).append('\t').append(r.kind).append('\t').append(r.area);
            sb.append('\t').append(r.declared).append('\t').append(r.declaredImplemented);
            sb.append('\t').append(r.effective).append('\t').append(r.effectiveImplemented);
            sb.append('\t').append(r.hasStub).append('\t').append(r.reachable);
            sb.append('\t').append(r.reachableToday).append('\n');
        }
        return sb.toString();
    }

    private static String eventsTsv(List<EventRow> rows) {
        StringBuilder sb = new StringBuilder("event\tarea\tabstract\tcancellable\tfired\n");
        for (EventRow r : rows) {
            sb.append(r.name).append('\t').append(r.area).append('\t').append(r.isAbstract);
            sb.append('\t').append(r.cancellable).append('\t').append(r.fired).append('\n');
        }
        return sb.toString();
    }

    private String json(
            Totals t,
            List<TypeRow> types,
            List<EventRow> events,
            SpigotLayer spigot,
            List<LayerRow> layers) {
        StringBuilder sb = new StringBuilder("{\n");
        sb.append("  \"schema\": 1,\n");
        sb.append(
                "  \"definition\": \"types = public interfaces and abstract classes with at least"
                        + " one public abstract method in org.bukkit, io.papermc and"
                        + " com.destroystokyo.paper, excluding events, exceptions, enums,"
                        + " annotations, records and sealed types; methods = abstract methods"
                        + " counted once where declared; implemented = overridden by an Eris"
                        + " class; reachable = obtainable by following return types from Bukkit,"
                        + " Server and every event; reachableToday = the same restricted to"
                        + " implemented methods from Server and the fired events\",\n");
        sb.append("  \"totals\": {");
        sb.append("\"types\": ").append(t.types);
        sb.append(", \"typesWithStub\": ").append(t.stubbed);
        sb.append(", \"typesWithImplementation\": ").append(t.typesWithImplementation);
        sb.append(", \"typesReachable\": ").append(t.reachable);
        sb.append(", \"typesReachableToday\": ").append(t.reachableToday);
        sb.append(", \"abstractMethods\": ").append(t.methods);
        sb.append(", \"implementedMethods\": ").append(t.implementedMethods);
        sb.append(", \"events\": ").append(t.events);
        sb.append(", \"concreteEvents\": ").append(t.concreteEvents);
        sb.append(", \"firedEvents\": ").append(t.firedEvents).append("},\n");
        sb.append("  \"layers\": [");
        for (int i = 0; i < layers.size(); i++) {
            LayerRow r = layers.get(i);
            sb.append(i == 0 ? "" : ", ").append("{\"name\": ").append(q(r.name()));
            sb.append(", \"abstractMethods\": ").append(r.methods());
            sb.append(", \"implementedMethods\": ").append(r.done());
            sb.append(", \"concreteEvents\": ").append(r.events());
            sb.append(", \"firedEvents\": ").append(r.fired()).append('}');
        }
        sb.append("],\n  \"spigotMembers\": [\n");
        for (int i = 0; i < spigot.members().size(); i++) {
            SpigotMember m = spigot.members().get(i);
            sb.append("    {\"type\": ").append(q(m.type()));
            sb.append(", \"member\": ").append(q(m.signature()));
            sb.append(", \"kind\": ").append(q(m.kind()));
            sb.append(", \"implemented\": ").append(m.implemented()).append('}');
            sb.append(i + 1 < spigot.members().size() ? ",\n" : "\n");
        }
        sb.append("  ],\n");
        sb.append("  \"types\": [\n");
        for (int i = 0; i < types.size(); i++) {
            TypeRow r = types.get(i);
            sb.append("    {\"name\": ").append(q(r.type.getName()));
            sb.append(", \"kind\": ").append(q(r.kind));
            sb.append(", \"area\": ").append(q(r.area));
            sb.append(", \"declared\": ").append(r.declared);
            sb.append(", \"declaredImplemented\": ").append(r.declaredImplemented);
            sb.append(", \"effective\": ").append(r.effective);
            sb.append(", \"effectiveImplemented\": ").append(r.effectiveImplemented);
            sb.append(", \"hasStub\": ").append(r.hasStub);
            sb.append(", \"reachable\": ").append(r.reachable);
            sb.append(", \"reachableToday\": ").append(r.reachableToday).append('}');
            sb.append(i + 1 < types.size() ? ",\n" : "\n");
        }
        sb.append("  ],\n  \"events\": [\n");
        for (int i = 0; i < events.size(); i++) {
            EventRow r = events.get(i);
            sb.append("    {\"name\": ").append(q(r.name));
            sb.append(", \"abstract\": ").append(r.isAbstract);
            sb.append(", \"cancellable\": ").append(r.cancellable);
            sb.append(", \"fired\": ").append(r.fired).append('}');
            sb.append(i + 1 < events.size() ? ",\n" : "\n");
        }
        sb.append("  ],\n  \"unresolvable\": [");
        sb.append(
                String.join(
                        ", ",
                        new TreeSet<>(unresolvable).stream().map(CoverageReport::q).toList()));
        sb.append("],\n  \"skipped\": [");
        sb.append(
                String.join(", ", new TreeSet<>(skipped).stream().map(CoverageReport::q).toList()));
        sb.append("]\n}\n");
        return sb.toString();
    }

    private static String q(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String pct(int part, int whole) {
        return String.format(Locale.ROOT, "%.1f%%", whole == 0 ? 100.0 : 100.0 * part / whole);
    }

    private String human(Totals t, List<TypeRow> types, SpigotLayer spigot, List<LayerRow> layers) {
        StringBuilder sb = new StringBuilder();
        sb.append("Paper API coverage (full API, schema 1)\n\n");
        sb.append(
                String.format(
                        Locale.ROOT,
                        "Abstract methods implemented : %d / %d (%s)%n",
                        t.implementedMethods,
                        t.methods,
                        pct(t.implementedMethods, t.methods)));
        sb.append(
                String.format(
                        Locale.ROOT,
                        "Types with any implementation: %d / %d (%s)%n",
                        t.typesWithImplementation,
                        t.types,
                        pct(t.typesWithImplementation, t.types)));
        sb.append(
                String.format(
                        Locale.ROOT,
                        "Types with a generated stub   : %d / %d%n",
                        t.stubbed,
                        t.types));
        sb.append(
                String.format(
                        Locale.ROOT,
                        "Types reachable (static)     : %d / %d%n",
                        t.reachable,
                        t.types));
        sb.append(
                String.format(
                        Locale.ROOT,
                        "Types reachable today        : %d / %d%n",
                        t.reachableToday,
                        t.types));
        sb.append(
                String.format(
                        Locale.ROOT,
                        "Events fired                 : %d / %d concrete (%d event classes)%n",
                        t.firedEvents,
                        t.concreteEvents,
                        t.events));
        sb.append(
                "\nDefinitions: types = public interfaces and abstract classes with a public abstract"
                        + " method (events, exceptions, enums, annotations, records and sealed types"
                        + " excluded);\nmethods are counted once where declared; reachable = obtainable"
                        + " by following return types from Bukkit, Server and the events;\nreachable"
                        + " today = the same over implemented methods only, from Server and the fired"
                        + " events.\n");
        sb.append(
                String.format(
                        Locale.ROOT,
                        "Unresolvable: %d, skipped: %d (listed in api-coverage.json)%n",
                        new HashSet<>(unresolvable).size(),
                        skipped.size()));

        sb.append("\nBy layer (methods done / total, concrete events fired / total)\n");
        for (LayerRow r : layers) {
            sb.append(
                    String.format(
                            Locale.ROOT,
                            "%-14s methods %4d / %-4d (%s)  events %3d / %-3d%n",
                            r.name(),
                            r.done(),
                            r.methods(),
                            pct(r.done(), r.methods()),
                            r.fired(),
                            r.events()));
        }
        sb.append(
                "Spigot = *.Spigot class members and spigot() accessors; the "
                        + spigot.members().stream().filter(m -> m.kind().equals("accessor")).count()
                        + " accessors are also in the Bukkit row.\n");
        sb.append(
                "org.spigotmc classes implemented by the API jar itself (not counted): "
                        + String.join(", ", spigot.providedByApi())
                        + "\n");
        sb.append(
                "org.bukkit events of Spigot origin (counted under Bukkit): "
                        + String.join(", ", spigot.originEvents())
                        + "\n");
        sb.append("\nSpigot members still missing\n");
        for (SpigotMember m : spigot.members()) {
            if (!m.implemented()) {
                sb.append("  ").append(m.type()).append('#').append(m.signature()).append('\n');
            }
        }

        sb.append("\nBy area (package)\n");
        Map<String, int[]> areas = new TreeMap<>();
        for (TypeRow r : types) {
            int[] a = areas.computeIfAbsent(r.area, k -> new int[5]);
            a[0]++;
            a[1] += r.declared;
            a[2] += r.declaredImplemented;
            a[3] += r.reachable ? 1 : 0;
            a[4] += r.reachableToday ? 1 : 0;
        }
        sb.append(
                String.format(
                        Locale.ROOT,
                        "%-46s %6s %8s %8s %9s %6s%n",
                        "package",
                        "types",
                        "methods",
                        "done",
                        "reachable",
                        "today"));
        areas.forEach((area, a) ->
                sb.append(
                        String.format(
                                Locale.ROOT,
                                "%-46s %6d %8d %8d %9d %6d%n",
                                area,
                                a[0],
                                a[1],
                                a[2],
                                a[3],
                                a[4])));

        sb.append("\nLargest types by declared abstract methods (done / declared)\n");
        types.stream()
                .sorted(Comparator.comparingInt((TypeRow r) -> r.declared).reversed())
                .limit(40)
                .forEach(r ->
                        sb.append(
                                String.format(
                                        Locale.ROOT,
                                        "%-60s %4d / %-4d %s%n",
                                        r.type.getName(),
                                        r.declaredImplemented,
                                        r.declared,
                                        r.reachableToday ? "today" : "")));
        return sb.toString();
    }

    private String unsupported() {
        StringBuilder sb =
                new StringBuilder(
                        "Methods left to the generated stubs: they throw UnsupportedOperationException, but"
                                + " for the reads NeutralReads answers\n");
        remainingByStub.forEach((stub, remaining) -> {
            sb.append("\n== ")
                    .append(stub)
                    .append(": ")
                    .append(remaining.size())
                    .append(" still Unsupported\n");
            new TreeSet<>(remaining).forEach(m -> sb.append("  ").append(m).append('\n'));
        });
        return sb.toString();
    }
}
