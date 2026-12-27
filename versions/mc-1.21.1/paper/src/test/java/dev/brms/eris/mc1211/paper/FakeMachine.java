// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.MachineIdentity;
import dev.brms.eris.bridge.PlayerBridge;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A machine's bridge object as the platform builds it (ADR-040): the name and UUID of the identity,
 * the state of a game object of its own, never in the player list. Records what the binding calls.
 */
final class FakeMachine {

    final PlayerBridge bridge;
    final FakeBridge.FakePlayer state;
    final List<String> calls = new CopyOnWriteArrayList<>();
    // What the object of a command answers: whether its source has the level of an operator.
    volatile boolean operatorLevel = true;
    volatile boolean levelFails;

    FakeMachine(FakeBridge game, MachineIdentity identity) {
        state = new FakeBridge.FakePlayer(identity.name());
        state.game = game;
        bridge =
                (PlayerBridge)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {PlayerBridge.class},
                                (proxy, method, args) -> {
                                    switch (method.getName()) {
                                        case "machine":
                                            return Optional.of(identity);
                                        case "uuid":
                                            return identity.uuid();
                                        case "name":
                                            return identity.name();
                                        case "hasPermission":
                                            if (levelFails) {
                                                throw new IllegalStateException("no level");
                                            }
                                            return operatorLevel;
                                        case "equals":
                                            return proxy == args[0];
                                        case "hashCode":
                                            return System.identityHashCode(proxy);
                                        default:
                                            calls.add(method.getName());
                                    }
                                    try {
                                        return method.invoke(state, args);
                                    } catch (InvocationTargetException failure) {
                                        throw failure.getCause();
                                    }
                                });
    }
}
