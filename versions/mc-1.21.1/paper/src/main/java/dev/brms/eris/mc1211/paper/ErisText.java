// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/**
 * Text components stored in item components. In Minecraft 1.21.1 the NBT form of a component is a
 * string holding its JSON (verified by the platform GameTest that round-trips a custom name); a
 * compound form is also accepted on read.
 */
final class ErisText {

    private static final LegacyComponentSerializer LEGACY =
            LegacyComponentSerializer.legacySection();

    private ErisText() {}

    /** The component held by one SNBT component value. */
    static Component read(String snbt) {
        return fromTree(Snbt.parse(snbt));
    }

    @SuppressWarnings("unchecked")
    static Component fromTree(Object tree) {
        if (tree instanceof String s) {
            String t = s.strip();
            if (t.startsWith("{") || t.startsWith("[") || t.startsWith("\"")) {
                try {
                    return GsonComponentSerializer.gson().deserialize(t);
                } catch (RuntimeException notJson) {
                    return Component.text(s);
                }
            }
            return Component.text(s);
        }
        return GsonComponentSerializer.gson().deserializeFromTree(toJson(tree));
    }

    @SuppressWarnings("unchecked")
    private static JsonElement toJson(Object tree) {
        if (tree instanceof Map<?, ?> map) {
            JsonObject object = new JsonObject();
            for (Map.Entry<String, Object> e : ((Map<String, Object>) map).entrySet()) {
                object.add(e.getKey(), toJson(e.getValue()));
            }
            return object;
        }
        if (tree instanceof List<?> list) {
            JsonArray array = new JsonArray();
            list.forEach(v -> array.add(toJson(v)));
            return array;
        }
        if (tree instanceof Byte b) {
            return new JsonPrimitive(b != 0);
        }
        if (tree instanceof Number n) {
            return new JsonPrimitive(n);
        }
        if (tree instanceof String s) {
            return new JsonPrimitive(s);
        }
        return JsonNull.INSTANCE;
    }

    /** The SNBT component value for a component: a quoted JSON string. */
    static String write(Component component) {
        return Snbt.write(GsonComponentSerializer.gson().serialize(component));
    }

    static String legacy(Component component) {
        return LEGACY.serialize(component);
    }

    static Component fromLegacy(String text) {
        return LEGACY.deserialize(text);
    }
}
