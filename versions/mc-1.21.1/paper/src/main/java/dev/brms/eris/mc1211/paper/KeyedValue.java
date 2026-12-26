// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import org.bukkit.NamespacedKey;

/**
 * A value of an API interface that is known only by its key (see {@link ErisRegistryAccess}).
 * {@code getKey}, {@code key}, {@code equals}, {@code hashCode} and {@code toString} work; every
 * other abstract member throws an error naming the member.
 */
final class KeyedValue implements InvocationHandler {

    /** The codes of {@code CraftPatternType#getIdentifier} of Paper 1.21.1. */
    private static final java.util.Map<String, String> PATTERN_CODES = patternCodes();

    private static java.util.Map<String, String> patternCodes() {
        String[] names =
                ("base square_bottom_left square_bottom_right square_top_left square_top_right"
                                + " stripe_bottom stripe_top stripe_left stripe_right stripe_center"
                                + " stripe_middle stripe_downright stripe_downleft small_stripes"
                                + " cross straight_cross triangle_bottom triangle_top"
                                + " triangles_bottom triangles_top diagonal_left diagonal_up_right"
                                + " diagonal_up_left diagonal_right circle rhombus half_vertical"
                                + " half_horizontal half_vertical_right half_horizontal_bottom"
                                + " border curly_border creeper gradient gradient_up bricks skull"
                                + " flower mojang globe piglin flow guster")
                        .split(" ");
        String[] codes =
                ("b bl br tl tr bs ts ls rs cs ms drs dls ss cr sc bt tt bts tts ld rd lud rud mc"
                                + " mr vh hh vhr hhb bo cbo cre gra gru bri sku flo moj glb pig"
                                + " flw gus")
                        .split(" ");
        java.util.Map<String, String> result = new java.util.HashMap<>();
        for (int i = 0; i < names.length; i++) {
            result.put(names[i], codes[i]);
        }
        return result;
    }

    private final Class<?> type;
    private final NamespacedKey key;

    private KeyedValue(Class<?> type, NamespacedKey key) {
        this.type = type;
        this.key = key;
    }

    static Object of(Class<?> type, String key) {
        return Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[] {type},
                new KeyedValue(type, NamespacedKey.fromString(key)));
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        return switch (method.getName()) {
            case "getKey", "key" -> key;
            case "equals" ->
                    args[0] != null
                            && Proxy.isProxyClass(args[0].getClass())
                            && Proxy.getInvocationHandler(args[0]) instanceof KeyedValue other
                            && other.type == type
                            && other.key.equals(key);
            case "hashCode" -> key.hashCode();
            case "toString" -> type.getSimpleName() + "{" + key + "}";
            // Saved banner patterns are looked up by the old short code first (Pattern(Map)).
            case "getIdentifier" -> {
                String code = PATTERN_CODES.get(key.getKey());
                if (type != org.bukkit.block.banner.PatternType.class || code == null) {
                    throw Unsupported.method(type.getSimpleName() + "#getIdentifier()");
                }
                yield code;
            }
            default -> {
                if (method.isDefault()) {
                    yield InvocationHandler.invokeDefault(proxy, method, args);
                }
                throw Unsupported.method(type.getSimpleName() + "#" + method.getName() + "(...)");
            }
        };
    }
}
