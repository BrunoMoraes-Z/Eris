// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** ADR-041: how a typed line becomes Bukkit arguments and which part a completion replaces. */
class CommandCompletionTest {

    private static final LocationRecord SPAWN =
            new LocationRecord("minecraft:overworld", 0, 64, 0, 0, 0);

    private static CommandCompletionRequest request(String arguments, String buffer) {
        return new CommandCompletionRequest("home", arguments, buffer, SPAWN);
    }

    @Test
    void anEmptyArgumentIsOneEmptyWord() {
        CommandCompletionRequest request = request("", "/home ");
        assertThat(request.args()).containsExactly("");
        assertThat(request.replaceFrom()).isEqualTo(6);
    }

    @Test
    void onlyTheLastWordIsReplacedAndEmptyWordsAreKept() {
        CommandCompletionRequest request = request("set  ba", "/home set  ba");
        assertThat(request.args()).containsExactly("set", "", "ba");
        assertThat(request.buffer().substring(request.replaceFrom())).isEqualTo("ba");
        assertThat(request("set ", "/home set ").args()).containsExactly("set", "");
    }

    @Test
    void everyCallGivesTheHandlerItsOwnArray() {
        CommandCompletionRequest request = request("a b", "/home a b");
        request.args()[0] = "changed";
        assertThat(request.args()).containsExactly("a", "b");
    }

    @Test
    void theBufferMustEndWithTheArguments() {
        assertThatThrownBy(() -> request("a", "/home b"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aHandlerWithoutCompletionAnswersNone() {
        CommandHandler handler = (sender, label, args) -> true;
        assertThat(handler.complete(null, request("", "/home "))).isEmpty();
    }
}
