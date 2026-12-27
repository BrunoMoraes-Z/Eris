// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import static org.assertj.core.api.Assertions.assertThat;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestion;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;

/** Which root labels a request without a space is answered with. */
class PluginSuggestionTest {

    private static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private static List<String> suggestions(ErisCommandDispatcher dispatcher, String input) {
        return dispatcher
                .getCompletionSuggestions(dispatcher.parse(input, null))
                .join()
                .getList()
                .stream()
                .map(Suggestion::getText)
                .toList();
    }

    @Test
    void aPluginCommandTheSourceMayNotUseIsNotSuggested() {
        ErisCommandDispatcher dispatcher = new ErisCommandDispatcher();
        dispatcher.register(literal("csgive").requires(new PluginRequirement(source -> false)));
        dispatcher.register(literal("csversion").requires(new PluginRequirement(source -> true)));
        // A command of the game or a mod keeps Brigadier's answer, as on NeoForge.
        dispatcher.register(literal("csmod").requires(source -> false));

        assertThat(suggestions(dispatcher, "cs")).containsExactlyInAnyOrder("csversion", "csmod");
    }
}
