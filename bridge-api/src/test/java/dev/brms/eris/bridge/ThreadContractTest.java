// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Every method of every bridge interface must declare its thread contract. */
class ThreadContractTest {

    private static final List<Class<?>> TYPES =
            List.of(
                    GameBridge.class,
                    PlayerBridge.class,
                    CommandSenderBridge.class,
                    CommandBridge.class,
                    CommandHandler.class,
                    TickSource.class,
                    HookPoint.class,
                    PlayerHooks.class,
                    Subscription.class,
                    PermissionsBridge.class,
                    PermissionProvider.class,
                    OfflinePlayerBridge.class,
                    OfflinePlayerDirectory.class,
                    ProfileBridge.class,
                    ServerInfoBridge.class);

    @Test
    void everyMethodDeclaresAThreadContract() {
        for (Class<?> type : TYPES) {
            boolean typeLevel =
                    type.isAnnotationPresent(MainThread.class)
                            || type.isAnnotationPresent(AnyThread.class);
            for (Method method : type.getDeclaredMethods()) {
                boolean declared =
                        typeLevel
                                || method.isAnnotationPresent(MainThread.class)
                                || method.isAnnotationPresent(AnyThread.class);
                assertThat(declared).as(type.getSimpleName() + "." + method.getName()).isTrue();
            }
        }
    }
}
