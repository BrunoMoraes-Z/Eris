// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * What every {@link CommandBridge} must do with a name that is already registered: the first
 * registration keeps it, per name (ADR-023). A bridge test extends this class and says how to reach
 * the handler a name currently dispatches to.
 */
abstract class CommandBridgeContract {

    /** A fresh bridge. */
    abstract CommandBridge create();

    /** The handler {@code name} dispatches to on {@code bridge}, or {@code null}. */
    abstract CommandHandler dispatchedTo(CommandBridge bridge, String name);

    private static CommandHandler handler() {
        return (sender, label, args) -> true;
    }

    @Test
    void theFirstRegistrationKeepsAName() {
        CommandBridge bridge = create();
        CommandHandler first = handler();
        CommandHandler second = handler();
        bridge.register("home", List.of(), first);
        bridge.register("home", List.of(), second);
        assertThat(dispatchedTo(bridge, "home")).isSameAs(first);
    }

    @Test
    void aRefusedNameIsJudgedAloneAndThePrefixedNamesStay() {
        CommandBridge bridge = create();
        CommandHandler first = handler();
        CommandHandler second = handler();
        bridge.register("home", List.of("h", "a:home"), first);
        bridge.register("home", List.of("h", "go", "b:home"), second);
        assertThat(dispatchedTo(bridge, "home")).isSameAs(first);
        assertThat(dispatchedTo(bridge, "h")).isSameAs(first);
        assertThat(dispatchedTo(bridge, "go")).isSameAs(second);
        assertThat(dispatchedTo(bridge, "a:home")).isSameAs(first);
        assertThat(dispatchedTo(bridge, "b:home")).isSameAs(second);
    }

    @Test
    void closingTheLaterHandleLeavesTheEarlierNamesAlone() {
        CommandBridge bridge = create();
        CommandHandler first = handler();
        bridge.register("home", List.of(), first);
        bridge.register("home", List.of("b:home"), handler()).close();
        assertThat(dispatchedTo(bridge, "home")).isSameAs(first);
        assertThat(dispatchedTo(bridge, "b:home")).isNull();
    }

    @Test
    void aNameFreedByTheFirstIsNotHandedToTheRefusedOne() {
        CommandBridge bridge = create();
        Subscription first = bridge.register("home", List.of(), handler());
        bridge.register("home", List.of("b:home"), handler());
        first.close();
        assertThat(dispatchedTo(bridge, "home")).isNull();
        assertThat(dispatchedTo(bridge, "b:home")).isNotNull();
    }
}
