// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.kyori.adventure.audience.Audience;
import org.junit.jupiter.api.Test;

/**
 * The {@code void} defaults of {@link Audience} do nothing until a class overrides them, so a call
 * on a player is lost without a word (ADR-056 section 5). Each must be overridden by {@link
 * ErisPlayer}, end in one that is, or be named here.
 */
class AudienceDefaultsTest {

    /** Calls that still have no effect on a player. */
    private static final Set<String> OPEN =
            Set.of(
                    "deleteMessage",
                    "sendResourcePacks",
                    "removeResourcePacks",
                    "clearResourcePacks");

    /** A default that does something by itself. */
    private static final Set<String> WORKS = Set.of("forEachAudience");

    /** Convenience overloads and the method each one ends in. */
    private static final Map<String, String> ENDS_IN =
            Map.ofEntries(
                    Map.entry("sendMessage(ComponentLike)", "sendMessage(Component)"),
                    Map.entry(
                            "sendMessage(ComponentLike,MessageType)",
                            "sendMessage(Identity,Component,MessageType)"),
                    Map.entry(
                            "sendMessage(Component,MessageType)",
                            "sendMessage(Identity,Component,MessageType)"),
                    Map.entry("sendMessage(Identified,ComponentLike)", "sendMessage(Component)"),
                    Map.entry("sendMessage(Identity,ComponentLike)", "sendMessage(Component)"),
                    Map.entry("sendMessage(Identified,Component)", "sendMessage(Component)"),
                    Map.entry("sendMessage(Identity,Component)", "sendMessage(Component)"),
                    Map.entry(
                            "sendMessage(Identified,ComponentLike,MessageType)",
                            "sendMessage(Identity,Component,MessageType)"),
                    Map.entry(
                            "sendMessage(Identity,ComponentLike,MessageType)",
                            "sendMessage(Identity,Component,MessageType)"),
                    Map.entry(
                            "sendMessage(Identified,Component,MessageType)",
                            "sendMessage(Identity,Component,MessageType)"),
                    Map.entry("sendMessage(Component,Bound)", "sendMessage(Component)"),
                    Map.entry("sendMessage(ComponentLike,Bound)", "sendMessage(Component)"),
                    Map.entry("sendMessage(SignedMessage,Bound)", "sendMessage(Component)"),
                    Map.entry("sendActionBar(ComponentLike)", "sendActionBar(Component)"),
                    Map.entry(
                            "sendPlayerListHeader(ComponentLike)",
                            "sendPlayerListHeader(Component)"),
                    Map.entry(
                            "sendPlayerListFooter(ComponentLike)",
                            "sendPlayerListFooter(Component)"),
                    Map.entry(
                            "sendPlayerListHeaderAndFooter(ComponentLike,ComponentLike)",
                            "sendPlayerListHeaderAndFooter(Component,Component)"),
                    Map.entry("stopSound(Sound)", "stopSound(SoundStop)"),
                    Map.entry("openBook(Builder)", "openBook(Book)"));

    private static String signature(Method method) {
        return method.getName()
                + Arrays.stream(method.getParameterTypes())
                        .map(Class::getSimpleName)
                        .collect(Collectors.joining(",", "(", ")"));
    }

    private static boolean overridden(Method method) {
        for (Class<?> type = ErisPlayer.class; type != Object.class; type = type.getSuperclass()) {
            // The generated stubs are not overrides that answer anything.
            if (type.getPackageName().endsWith(".generated")) {
                continue;
            }
            try {
                type.getDeclaredMethod(method.getName(), method.getParameterTypes());
                return true;
            } catch (NoSuchMethodException higher) {
                // look in the superclass
            }
        }
        return false;
    }

    @Test
    void noAudienceDefaultIsLostWithoutBeingNamed() {
        Map<String, Method> defaults =
                Arrays.stream(Audience.class.getDeclaredMethods())
                        .filter(m -> m.isDefault() && m.getReturnType() == void.class)
                        .collect(Collectors.toMap(AudienceDefaultsTest::signature, m -> m));
        List<String> lost = new ArrayList<>();
        defaults.forEach((signature, method) -> {
            if (overridden(method)
                    || OPEN.contains(method.getName())
                    || WORKS.contains(method.getName())) {
                return;
            }
            String target = ENDS_IN.get(signature);
            if (target == null
                    || !defaults.containsKey(target)
                    || !overridden(defaults.get(target))) {
                lost.add(signature);
            }
        });
        assertThat(lost).isEmpty();
        assertThat(defaults.keySet()).containsAll(ENDS_IN.keySet());
    }
}
