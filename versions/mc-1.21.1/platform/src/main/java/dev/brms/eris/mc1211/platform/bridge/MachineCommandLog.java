// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.brigadier.ParseResults;
import dev.brms.eris.bridge.MachineIdentity;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.CommandEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes the commands that mod blocks run to the server log, with repeats counted (ADR-040 section
 * 6, items 6 to 9). It listens to {@code CommandEvent} and changes nothing; it exists only while
 * the bridge does, so a server without plugins has no listener and no output.
 *
 * <p>Every command of a mod block is either written or counted: within a window of {@value
 * #WINDOW_TICKS} ticks the same command of the same block is written once, one actor gets at most
 * {@value #PER_ACTOR} different lines and all actors together {@value #ENTRIES}; what is pending is
 * written when the window ends and when the bridge closes. Server thread only.
 */
final class MachineCommandLog {

    static final int WINDOW_TICKS = 1200;
    static final int PER_ACTOR = 60;
    static final int ENTRIES = 512;
    private static final int COMMAND_LENGTH = 256;

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    private record Key(Object actor, String world, long position, String command) {}

    private static final class Entry {
        final String where;
        int repeats;

        Entry(String where) {
            this.where = where;
        }
    }

    private static final class Actor {
        final String who;
        int shown;
        int hidden;
        String last;

        Actor(String who) {
            this.who = who;
        }
    }

    private final ErisGameBridge bridge;
    private final Consumer<String> out;
    private final IntSupplier tick;
    private final Map<Key, Entry> entries = new LinkedHashMap<>();
    private final Map<Object, Actor> actors = new LinkedHashMap<>();
    // Commands of actors that found the table full.
    private int otherHidden;
    private String otherLast;
    private int windowStart;
    private boolean failed;

    MachineCommandLog(ErisGameBridge bridge, IntSupplier tick) {
        this(bridge, tick, LOGGER::info);
    }

    MachineCommandLog(ErisGameBridge bridge, IntSupplier tick, Consumer<String> out) {
        this.bridge = bridge;
        this.tick = tick;
        this.out = out;
    }

    /** A command that is about to run. Never throws: it runs inside {@code performCommand}. */
    void command(CommandEvent event) {
        try {
            record(event.getParseResults());
        } catch (RuntimeException | LinkageError e) {
            if (!failed) {
                failed = true;
                LOGGER.warn("Eris could not log a command of a mod block (reported once)", e);
            }
        }
    }

    /** Writes the counts of a window that has ended. Called every server tick. */
    void tick() {
        if (!actors.isEmpty() || otherHidden > 0) {
            if (tick.getAsInt() - windowStart >= WINDOW_TICKS) {
                flush();
            }
        }
    }

    /** Writes everything pending and starts over. */
    void flush() {
        int seconds = Math.max(0, tick.getAsInt() - windowStart) / 20;
        for (Map.Entry<Key, Entry> entry : entries.entrySet()) {
            int repeats = entry.getValue().repeats;
            if (repeats > 0) {
                out.accept(
                        "Mod block repeated a command "
                                + repeats
                                + (repeats == 1 ? " time in " : " times in ")
                                + seconds
                                + " s: "
                                + entry.getKey().command()
                                + " | "
                                + entry.getValue().where);
            }
        }
        for (Actor actor : actors.values()) {
            if (actor.hidden > 0) {
                hidden(actor.hidden, seconds, actor.who, actor.last);
            }
        }
        if (otherHidden > 0) {
            hidden(otherHidden, seconds, "other machines", otherLast);
        }
        entries.clear();
        actors.clear();
        otherHidden = 0;
        otherLast = null;
    }

    private void hidden(int count, int seconds, String who, String last) {
        out.accept(
                "Mod block commands not shown: "
                        + count
                        + " in "
                        + seconds
                        + " s from "
                        + who
                        + ", last: "
                        + last);
    }

    private void record(ParseResults<CommandSourceStack> parse) {
        CommandSourceStack source = parse.getContext().getSource();
        Entity entity = source.getEntity();
        boolean machine = entity instanceof FakePlayer;
        if (!machine && (entity != null || !isModSource(source.source))) {
            return;
        }
        // A command that does not parse, or that the source may not use, is not run.
        if (Commands.getParseException(parse) != null) {
            return;
        }
        tick();
        Object actorKey;
        String who;
        if (machine) {
            MachineIdentity identity = bridge.machine((FakePlayer) entity).machine().orElseThrow();
            actorKey = identity.uuid();
            who = clean(identity.name()) + " (" + identity.uuid() + ")";
        } else {
            actorKey = source.source.getClass();
            who = clean(source.getTextName()) + " (" + source.source.getClass().getName() + ")";
        }
        ServerLevel level = source.getLevel();
        String world = level == null ? "?" : level.dimension().location().toString();
        BlockPos pos = BlockPos.containing(source.getPosition());
        String line = parse.getReader().getString();
        String command = "/" + clean(line.startsWith("/") ? line.substring(1) : line);
        Key key = new Key(actorKey, world, pos.asLong(), command);
        Entry known = entries.get(key);
        if (known != null) {
            known.repeats++;
            return;
        }
        if (actors.isEmpty() && otherHidden == 0) {
            windowStart = tick.getAsInt();
        }
        Actor actor = actors.get(actorKey);
        if (actor != null && actor.shown >= PER_ACTOR) {
            actor.hidden++;
            actor.last = command;
            return;
        }
        if (entries.size() >= ENTRIES) {
            otherHidden++;
            otherLast = command;
            return;
        }
        if (actor == null) {
            actor = new Actor(who);
            actors.put(actorKey, actor);
        }
        actor.shown++;
        String where = who + " | " + world + " " + pos.getX() + " " + pos.getY() + " " + pos.getZ();
        entries.put(key, new Entry(where));
        out.accept(
                "Mod block ran a command: "
                        + command
                        + " | "
                        + who
                        + " | level "
                        + level(source)
                        + " | "
                        + world
                        + " "
                        + pos.getX()
                        + " "
                        + pos.getY()
                        + " "
                        + pos.getZ());
    }

    /**
     * Whether a source without an entity is a mod's: not the game's, not NeoForge's, not Eris's.
     */
    private static boolean isModSource(CommandSource source) {
        if (source == CommandSource.NULL) {
            return true;
        }
        String type = source.getClass().getName();
        return !(type.startsWith("net.minecraft.")
                || type.startsWith("net.neoforged.")
                || type.startsWith("com.mojang.")
                || type.startsWith("dev.brms.eris."));
    }

    private static int level(CommandSourceStack source) {
        int level = 4;
        while (level > 0 && !source.hasPermission(level)) {
            level--;
        }
        return level;
    }

    // Players choose these texts: no line breaks, no colour codes, no unbounded length.
    private static String clean(String text) {
        int length = Math.min(text.length(), COMMAND_LENGTH);
        StringBuilder result = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            boolean unsafe =
                    Character.isISOControl(c) || c == '\u00a7' || c == '\u2028' || c == '\u2029';
            result.append(unsafe ? '?' : c);
        }
        return result.toString();
    }
}
