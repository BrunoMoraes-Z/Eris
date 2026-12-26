// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.configuration.serialization.ConfigurationSerializable;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.configuration.serialization.SerializableAs;

/**
 * The component objects Paper 1.21.1 writes inside an {@code ItemMeta} ({@code CraftFoodComponent},
 * {@code CraftToolComponent}, {@code CraftJukeboxComponent}). Without a class for their names,
 * Bukkit would refuse the whole configuration file. They only carry the saved map, which {@link
 * PaperMetaFormat} turns into the component.
 */
public final class PaperSavedComponents {

    private PaperSavedComponents() {}

    /** A saved object as its map. */
    public abstract static class Saved implements ConfigurationSerializable {
        private final Map<String, Object> values;

        Saved(Map<String, Object> values) {
            this.values = new LinkedHashMap<>(values);
            this.values.remove(ConfigurationSerialization.SERIALIZED_TYPE_KEY);
        }

        final Map<String, Object> values() {
            return values;
        }

        @Override
        public Map<String, Object> serialize() {
            return new LinkedHashMap<>(values);
        }
    }

    @SerializableAs("Food")
    public static final class Food extends Saved {
        private Food(Map<String, Object> values) {
            super(values);
        }

        public static Food deserialize(Map<String, Object> values) {
            return new Food(values);
        }
    }

    @SerializableAs("FoodEffect")
    public static final class FoodEffect extends Saved {
        private FoodEffect(Map<String, Object> values) {
            super(values);
        }

        public static FoodEffect deserialize(Map<String, Object> values) {
            return new FoodEffect(values);
        }
    }

    @SerializableAs("Tool")
    public static final class Tool extends Saved {
        private Tool(Map<String, Object> values) {
            super(values);
        }

        public static Tool deserialize(Map<String, Object> values) {
            return new Tool(values);
        }
    }

    @SerializableAs("ToolRule")
    public static final class ToolRule extends Saved {
        private ToolRule(Map<String, Object> values) {
            super(values);
        }

        public static ToolRule deserialize(Map<String, Object> values) {
            return new ToolRule(values);
        }
    }

    @SerializableAs("JukeboxPlayable")
    public static final class JukeboxPlayable extends Saved {
        private JukeboxPlayable(Map<String, Object> values) {
            super(values);
        }

        public static JukeboxPlayable deserialize(Map<String, Object> values) {
            return new JukeboxPlayable(values);
        }
    }

    static void register() {
        ConfigurationSerialization.registerClass(Food.class, "Food");
        ConfigurationSerialization.registerClass(FoodEffect.class, "FoodEffect");
        ConfigurationSerialization.registerClass(Tool.class, "Tool");
        ConfigurationSerialization.registerClass(ToolRule.class, "ToolRule");
        ConfigurationSerialization.registerClass(JukeboxPlayable.class, "JukeboxPlayable");
    }
}
