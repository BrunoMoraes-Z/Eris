// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.LiteralCommandNode;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Stand-in for a mod that registers a command through {@code RegisterCommandsEvent} with a vanilla
 * permission-level requirement, the shape that permission mods cannot manage without Eris. Part of
 * the GameTest source set only; it never ships.
 */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
public final class TestModCommands {

    /** The node that {@code register} returned, per dispatcher (a reload builds a new one). */
    private static final Map<
                    CommandDispatcher<CommandSourceStack>, LiteralCommandNode<CommandSourceStack>>
            RETURNED = Collections.synchronizedMap(new WeakHashMap<>());

    /** How many times {@code /eristestmod} ran (ADR-034 dispatch tests). */
    public static final java.util.concurrent.atomic.AtomicInteger RUNS =
            new java.util.concurrent.atomic.AtomicInteger();

    /** How many times {@code //eristestmod}, a label with its own slash, ran. */
    public static final java.util.concurrent.atomic.AtomicInteger SLASH_RUNS =
            new java.util.concurrent.atomic.AtomicInteger();

    private TestModCommands() {}

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        LiteralCommandNode<CommandSourceStack> node =
                dispatcher.register(
                        Commands.literal("eristestmod")
                                .requires(source -> source.hasPermission(2))
                                .executes(context -> {
                                    RUNS.incrementAndGet();
                                    return 7;
                                }));
        RETURNED.put(dispatcher, node);
        // The label "/eristestmod", which a client types as //eristestmod.
        dispatcher.register(
                Commands.literal("/eristestmod")
                        .executes(context -> {
                            SLASH_RUNS.incrementAndGet();
                            return 1;
                        }));
    }

    /** The node a test mod got back from {@code register} on {@code dispatcher}. */
    static LiteralCommandNode<CommandSourceStack> returnedBy(
            CommandDispatcher<CommandSourceStack> dispatcher) {
        return RETURNED.get(dispatcher);
    }
}
