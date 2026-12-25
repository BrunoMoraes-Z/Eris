// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ScoreNumberFormat;
import io.papermc.paper.scoreboard.numbers.FixedFormat;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import io.papermc.paper.scoreboard.numbers.StyledFormat;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/** Text, number formats, entries and threads of the scoreboard classes (ADR-058). */
final class ScoreboardSupport {

    static final String UNREGISTERED = "Unregistered scoreboard component";

    private ScoreboardSupport() {}

    static String json(Component component) {
        return GsonComponentSerializer.gson()
                .serialize(component == null ? Component.empty() : component);
    }

    static Component component(String json) {
        return GsonComponentSerializer.gson().deserialize(json);
    }

    static String legacy(String json) {
        return ErisText.legacy(component(json));
    }

    static String fromLegacy(String text) {
        return json(ErisText.fromLegacy(text));
    }

    /** The bridge form of a format; null means the default, as in Paper's setters. */
    static Optional<ScoreNumberFormat> toBridge(NumberFormat format) {
        if (format == null) {
            return Optional.empty();
        }
        if (format instanceof StyledFormat styled) {
            return Optional.of(
                    new ScoreNumberFormat.Styled(json(Component.text("").style(styled.style()))));
        }
        if (format instanceof FixedFormat fixed) {
            return Optional.of(new ScoreNumberFormat.Fixed(json(fixed.component())));
        }
        if (format.equals(NumberFormat.blank())) {
            return Optional.of(new ScoreNumberFormat.Blank());
        }
        // Paper's PaperScoreboardFormat#asVanilla.
        throw new IllegalArgumentException("Unknown format type " + format.getClass());
    }

    static NumberFormat fromBridge(Optional<ScoreNumberFormat> format) {
        if (format.isEmpty()) {
            return null;
        }
        return switch (format.get()) {
            case ScoreNumberFormat.Blank blank -> NumberFormat.blank();
            case ScoreNumberFormat.Styled styled ->
                    NumberFormat.styled(component(styled.styleJson()).style());
            case ScoreNumberFormat.Fixed fixed ->
                    NumberFormat.fixed(component(fixed.componentJson()));
        };
    }

    /** The live entity behind a wrapper a plugin passed in; empty for an offline player. */
    static Optional<EntityBridge> entity(ErisServer server, Object wrapper) {
        if (wrapper instanceof Player player) {
            return Optional.ofNullable(server.objects().bridgeOf(player));
        }
        if (wrapper instanceof ErisEntity own) {
            return Optional.of(own.entityBridge());
        }
        return Optional.empty();
    }

    /** The game's scoreboard name of an entity: a player's name, otherwise the UUID. */
    static String entry(Entity entity) {
        return entity instanceof Player player ? player.getName() : entity.getUniqueId().toString();
    }

    static String entry(OfflinePlayer player) {
        return player.getName();
    }

    /**
     * A void write (ADR-009): now on the server thread, otherwise on the next tick. A component
     * that is gone by then is left alone.
     */
    static void write(ErisServer server, String method, BooleanSupplier alive, Runnable action) {
        AsyncGuard.run(
                server,
                method,
                () -> {
                    if (alive.getAsBoolean()) {
                        action.run();
                    }
                });
    }

    private record Outcome<T>(T value, RuntimeException failure) {}

    /**
     * A write that answers (ADR-058): an async caller waits for the server thread. The exception of
     * the write reaches the caller as it is, as on the server thread.
     */
    static <T> T answering(ErisServer server, String reason, Supplier<T> write) {
        if (server.isPrimaryThread()) {
            return write.get();
        }
        Outcome<T> outcome =
                server.writeOnMainThread(
                        reason,
                        () -> {
                            try {
                                return new Outcome<>(write.get(), null);
                            } catch (RuntimeException failure) {
                                return new Outcome<T>(null, failure);
                            }
                        });
        if (outcome.failure() != null) {
            throw outcome.failure();
        }
        return outcome.value();
    }
}
