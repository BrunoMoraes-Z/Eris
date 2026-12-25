// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.primitives.Bytes;
import com.google.common.primitives.Ints;
import com.google.common.primitives.Longs;
import com.google.common.primitives.Primitives;
import io.papermc.paper.persistence.PersistentDataContainerView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.ListPersistentDataType;
import org.bukkit.persistence.PersistentDataAdapterContext;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/**
 * Read access to a persistent data container (ADR-048). The data is an NBT compound of {@code
 * "namespace:key"} to tag, held as the {@link Snbt} tree. A subclass says where the tree lives;
 * each call reads it again, so a view follows its owner.
 */
class ErisDataContainerView implements PersistentDataContainerView {

    /** The compound that holds the container; a fresh copy the caller may change. */
    interface Store {
        Map<String, Object> load();

        void save(Map<String, Object> tags);

        /**
         * Reads, changes and writes the compound as one step; {@code change} says whether it
         * changed anything. A store that cannot write right away runs the whole step later.
         */
        default void update(Predicate<Map<String, Object>> change) {
            Map<String, Object> tags = load();
            if (change.test(tags)) {
                save(tags);
            }
        }

        /** Throws on the calling thread for a tag the store could not save. */
        default void check(String name, Object tag) {}
    }

    protected final Store store;

    ErisDataContainerView(Store store) {
        this.store = store;
    }

    /** A store of its own, for nested containers and {@code newPersistentDataContainer}. */
    static Store detached(Map<String, Object> initial) {
        return new Store() {
            private Map<String, Object> tags = deepCopy(initial);

            @Override
            public Map<String, Object> load() {
                return deepCopy(tags);
            }

            @Override
            public void save(Map<String, Object> value) {
                tags = deepCopy(value);
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static Object copy(Object value) {
        if (value instanceof Map<?, ?> map) {
            return deepCopy((Map<String, Object>) map);
        }
        if (value instanceof List<?> list) {
            List<Object> result = new ArrayList<>(list.size());
            list.forEach(v -> result.add(copy(v)));
            return result;
        }
        if (value instanceof byte[] a) {
            return a.clone();
        }
        if (value instanceof int[] a) {
            return a.clone();
        }
        if (value instanceof long[] a) {
            return a.clone();
        }
        return value;
    }

    static Map<String, Object> deepCopy(Map<String, Object> map) {
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((k, v) -> result.put(k, copy(v)));
        return result;
    }

    final Map<String, Object> tags() {
        return store.load();
    }

    @Override
    public <P, C> boolean has(NamespacedKey key, PersistentDataType<P, C> type) {
        require(key, "key");
        require(type, "type");
        Object tag = tags().get(key.toString());
        return tag != null && matches(type, tag);
    }

    @Override
    public boolean has(NamespacedKey key) {
        require(key, "key");
        return tags().containsKey(key.toString());
    }

    @Override
    public <P, C> C get(NamespacedKey key, PersistentDataType<P, C> type) {
        require(key, "key");
        require(type, "type");
        Object tag = tags().get(key.toString());
        if (tag == null) {
            return null;
        }
        return type.fromPrimitive(
                type.getPrimitiveType().cast(extract(type, tag)), getAdapterContext());
    }

    @Override
    public <P, C> C getOrDefault(NamespacedKey key, PersistentDataType<P, C> type, C defaultValue) {
        C value = get(key, type);
        return value == null ? defaultValue : value;
    }

    @Override
    public Set<NamespacedKey> getKeys() {
        Set<NamespacedKey> keys = new LinkedHashSet<>();
        for (String name : tags().keySet()) {
            String[] parts = name.split(":");
            if (parts.length == 2) {
                NamespacedKey key = NamespacedKey.fromString(name);
                if (key != null) {
                    keys.add(key);
                }
            }
        }
        return keys;
    }

    @Override
    public boolean isEmpty() {
        return tags().isEmpty();
    }

    @Override
    public void copyTo(PersistentDataContainer other, boolean replace) {
        require(other, "other");
        if (!(other instanceof ErisPersistentDataContainer target)) {
            throw new IllegalArgumentException("Not an Eris persistent data container");
        }
        Map<String, Object> source = tags();
        source.forEach((name, tag) -> {
            // Data stored before the limit existed may be deeper; it is not copied further.
            if (ErisPersistentDataContainer.nestsTooDeep(
                    tag, ErisPersistentDataContainer.MAX_DEPTH - 1)) {
                throw new IllegalArgumentException(ErisPersistentDataContainer.tooDeep(name));
            }
            target.store.check(name, tag);
        });
        target.store.update(result -> {
            source.forEach((name, tag) -> {
                if (replace || !result.containsKey(name)) {
                    result.put(name, tag);
                }
            });
            return true;
        });
    }

    @Override
    public PersistentDataAdapterContext getAdapterContext() {
        return () -> new ErisPersistentDataContainer(detached(Map.of()));
    }

    @Override
    public byte[] serializeToBytes() throws IOException {
        return NbtBytes.write(tags());
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ErisDataContainerView other
                && Snbt.write(tags()).equals(Snbt.write(other.tags()));
    }

    @Override
    public int hashCode() {
        return Snbt.write(tags()).hashCode();
    }

    static void require(Object value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " cannot be null");
        }
    }

    // --- tags and Java values ---------------------------------------------------------------

    /** The class of the tree value that holds a primitive type. */
    private static Class<?> tagClass(Class<?> primitive) {
        if (primitive == PersistentDataContainer.class) {
            return Map.class;
        }
        if (primitive == PersistentDataContainer[].class || primitive == List.class) {
            return List.class;
        }
        return Primitives.wrap(primitive);
    }

    /**
     * A typed array read as the list it was: saving an item turns a list of bytes, integers or
     * longs into an array. Anything else is returned unchanged.
     */
    private static Object listForm(PersistentDataType<?, ?> type, Object tag) {
        if (!(type instanceof ListPersistentDataType<?, ?> list)) {
            return tag;
        }
        Class<?> element = Primitives.wrap(list.elementType().getPrimitiveType());
        if (tag instanceof byte[] a && element == Byte.class) {
            return Bytes.asList(a);
        }
        if (tag instanceof int[] a && element == Integer.class) {
            return Ints.asList(a);
        }
        if (tag instanceof long[] a && element == Long.class) {
            return Longs.asList(a);
        }
        return tag;
    }

    private static boolean matches(PersistentDataType<?, ?> type, Object value) {
        Object tag = listForm(type, value);
        Class<?> primitive = type.getPrimitiveType();
        if (!tagClass(primitive).isInstance(tag)) {
            return false;
        }
        if (type instanceof ListPersistentDataType<?, ?> list) {
            for (Object element : (List<?>) tag) {
                if (!matches(list.elementType(), element)) {
                    return false;
                }
            }
        } else if (primitive == PersistentDataContainer[].class) {
            for (Object element : (List<?>) tag) {
                if (!(element instanceof Map<?, ?>)) {
                    return false;
                }
            }
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static Object extract(PersistentDataType<?, ?> type, Object value) {
        Object tag = listForm(type, value);
        Class<?> primitive = type.getPrimitiveType();
        if (!matches(type, tag)) {
            throw new IllegalArgumentException(
                    "The found tag instance ("
                            + tag.getClass().getSimpleName()
                            + ") cannot store "
                            + primitive.getSimpleName());
        }
        if (primitive == PersistentDataContainer.class) {
            return new ErisPersistentDataContainer(detached((Map<String, Object>) tag));
        }
        if (primitive == PersistentDataContainer[].class) {
            return ((List<Object>) tag)
                    .stream()
                            .map(v ->
                                    new ErisPersistentDataContainer(
                                            detached((Map<String, Object>) v)))
                            .toArray(PersistentDataContainer[]::new);
        }
        if (type instanceof ListPersistentDataType<?, ?> list) {
            List<Object> values = new ArrayList<>();
            for (Object element : (List<?>) tag) {
                values.add(extract(list.elementType(), element));
            }
            return values;
        }
        return copy(tag);
    }

    /** The tree value of a primitive value of a type. */
    static Object wrap(PersistentDataType<?, ?> type, Object value) {
        Class<?> primitive = type.getPrimitiveType();
        require(value, "value");
        if (primitive == PersistentDataContainer.class) {
            return containerTags(value);
        }
        if (primitive == PersistentDataContainer[].class) {
            List<Object> list = new ArrayList<>();
            for (Object container : (PersistentDataContainer[]) value) {
                list.add(containerTags(container));
            }
            return list;
        }
        if (type instanceof ListPersistentDataType<?, ?> listType) {
            List<Object> list = new ArrayList<>();
            for (Object element : (List<?>) value) {
                list.add(wrap(listType.elementType(), element));
            }
            return list;
        }
        if (!Primitives.wrap(primitive).isInstance(value)
                || !(value instanceof Byte
                        || value instanceof Short
                        || value instanceof Integer
                        || value instanceof Long
                        || value instanceof Float
                        || value instanceof Double
                        || value instanceof String
                        || value instanceof byte[]
                        || value instanceof int[]
                        || value instanceof long[])) {
            throw new IllegalArgumentException(
                    "Could not find a valid TagAdapter implementation for the requested type "
                            + primitive.getSimpleName());
        }
        return copy(value);
    }

    private static Map<String, Object> containerTags(Object container) {
        if (container instanceof ErisDataContainerView view) {
            return view.tags();
        }
        throw new IllegalArgumentException("Not an Eris persistent data container");
    }
}
