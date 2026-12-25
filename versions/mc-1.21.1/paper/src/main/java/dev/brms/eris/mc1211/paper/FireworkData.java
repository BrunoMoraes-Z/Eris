// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;

/** The explosion compound of the firework components. */
final class FireworkData {

    private FireworkData() {}

    private static String shape(FireworkEffect.Type type) {
        return switch (type) {
            case BALL -> "small_ball";
            case BALL_LARGE -> "large_ball";
            case STAR -> "star";
            case CREEPER -> "creeper";
            case BURST -> "burst";
        };
    }

    private static FireworkEffect.Type type(Object shape) {
        for (FireworkEffect.Type type : FireworkEffect.Type.values()) {
            if (shape(type).equals(shape)) {
                return type;
            }
        }
        return FireworkEffect.Type.BALL;
    }

    private static int[] colors(List<Color> colors) {
        return colors.stream().mapToInt(Color::asRGB).toArray();
    }

    static Map<String, Object> write(FireworkEffect effect) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("shape", shape(effect.getType()));
        if (!effect.getColors().isEmpty()) {
            map.put("colors", colors(effect.getColors()));
        }
        if (!effect.getFadeColors().isEmpty()) {
            map.put("fade_colors", colors(effect.getFadeColors()));
        }
        if (effect.hasTrail()) {
            map.put("has_trail", (byte) 1);
        }
        if (effect.hasFlicker()) {
            map.put("has_twinkle", (byte) 1);
        }
        return map;
    }

    private static int[] ints(Object value) {
        if (value instanceof int[] a) {
            return a;
        }
        if (value instanceof List<?> l) {
            return l.stream().mapToInt(v -> ((Number) v).intValue()).toArray();
        }
        return new int[0];
    }

    private static boolean flag(Object value) {
        return value instanceof Number n && n.intValue() != 0;
    }

    /**
     * The effect of a compound, or null when the value is not one. A compound may have no colour.
     */
    static FireworkEffect read(Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            return null;
        }
        int[] colors = ints(map.get("colors"));
        FireworkEffect.Builder builder =
                FireworkEffect.builder()
                        .with(type(map.get("shape")))
                        .trail(flag(map.get("has_trail")))
                        .flicker(flag(map.get("has_twinkle")));
        for (int color : colors) {
            builder.withColor(Color.fromRGB(color & 0xFFFFFF));
        }
        for (int color : ints(map.get("fade_colors"))) {
            builder.withFade(Color.fromRGB(color & 0xFFFFFF));
        }
        return builder.build();
    }
}
