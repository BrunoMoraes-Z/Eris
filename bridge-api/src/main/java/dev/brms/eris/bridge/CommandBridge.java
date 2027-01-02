// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** Registers plugin commands with the game's command dispatcher. */
public interface CommandBridge {

    /**
     * Registers a root command named {@code name} and an alias for each entry of {@code aliases}.
     * Names are lower case. The platform runs the handler on the main thread.
     *
     * <p>First wins, per name, as on Paper: a name (the command's or any alias, each judged on its
     * own) that is already registered keeps its first registration, and this registration simply
     * does not get that name. A refused name is not an error and is not reported to the caller; the
     * names that were free are registered. The returned handle removes only the names this
     * registration got, never a name that belongs to an earlier registration, and a name freed by
     * it is not handed to a later registration that was refused it. A plugin that registers its
     * commands also registers {@code plugin:label} for each; those are separate names, so the later
     * plugin keeps its {@code plugin:label} when its bare label is refused.
     *
     * @return a handle that unregisters the names this registration got
     */
    @MainThread
    Subscription register(String name, java.util.List<String> aliases, CommandHandler handler);

    /**
     * Runs {@code commandLine} (first word = root label) as {@code sender} through the game's own
     * dispatcher, vanilla and mod commands included (ADR-034).
     *
     * @return {@code true} if a root command with that label exists, whether the command succeeded,
     *     failed or the sender lacked the permission; {@code false} for an unknown label
     * @throws IllegalArgumentException if the sender cannot be mapped to a command source
     * @throws IllegalStateException off the main thread
     */
    @MainThread
    default boolean dispatch(CommandSenderBridge sender, String commandLine) {
        // ADR-034 track 2
        throw new UnsupportedOperationException("ADR-034 track 2");
    }

    /**
     * The console, RCON or a command block is about to run a command (ADR-067). Main thread.
     * Commands that go through {@link #dispatch} do not fire it.
     */
    @AnyThread
    default HookPoint<ServerCommand> serverCommand() {
        return HookPoint.none();
    }

    /** A command line named no command (ADR-070). Main thread. */
    @AnyThread
    default HookPoint<UnknownCommand> unknownCommand() {
        return HookPoint.none();
    }

    /** Who owns the root label, overlay (ADR-023) and namespaced labels included. */
    @MainThread
    default CommandOwner ownerOf(String label) {
        // ADR-034 track 2
        return CommandOwner.NONE;
    }

    /** Every root label, as an unmodifiable copy. */
    @MainThread
    default java.util.Set<String> rootLabels() {
        // ADR-034 track 2
        return java.util.Set.of();
    }

    /** A sender that runs as {@code callee} and sends feedback to {@code caller}. */
    @MainThread
    default CommandSenderBridge proxied(CommandSenderBridge caller, CommandSenderBridge callee) {
        // ADR-034 track 2
        throw new UnsupportedOperationException("ADR-034 track 2");
    }

    /**
     * The root label whose node gives Paper's permission name for {@code label}: follows the
     * redirect chain of the root node to its end and drops a leading {@code minecraft:}, as Paper's
     * {@code VanillaCommandWrapper#getPermission} does (so {@code tell} gives {@code msg}). Returns
     * the label itself (namespace dropped) when it has no redirect or is unknown. The binding
     * builds {@code minecraft.command.<result>} from it (ADR-034 Amendment A).
     */
    @MainThread
    default String permissionTarget(String label) {
        // ADR-034 Amendment A, platform track
        return label.startsWith("minecraft:") ? label.substring("minecraft:".length()) : label;
    }

    /**
     * Builds a fresh sender for {@code entity}, as the game's {@code createCommandSourceStack()}
     * does at the moment of the call: the entity's current position, level, rotation and permission
     * level, with feedback going to the entity (ADR-034 Amendment B). For a player it returns that
     * player's sender. Every call builds a new sender; the result is never cached, so it never
     * carries a stale position or permission level.
     *
     * <p>A removed, dead or unloaded entity still gives a sender, at its last position and level,
     * as on Paper; the call never returns null.
     *
     * @throws IllegalArgumentException if {@code entity} is not backed by a game entity
     * @throws IllegalStateException off the main thread
     */
    @MainThread
    default CommandSenderBridge senderOf(EntityBridge entity) {
        // ADR-034 Amendment B, platform track
        throw new UnsupportedOperationException("ADR-034 Amendment B");
    }

    /**
     * The entities a target selector picks, seen from {@code sender}: its world and position, as
     * Paper's {@code Server#selectEntities}. The sender's permission to use selectors is <b>not</b>
     * checked, as on Paper: the caller is a plugin, which decides that itself. A name or a UUID is
     * a selector too. The text after the selector is refused.
     *
     * @return a new list in the order the game gives them
     * @throws IllegalArgumentException if the selector does not parse, has trailing text, or the
     *     sender cannot be mapped to a command source
     * @throws IllegalStateException off the main thread
     */
    @MainThread
    default java.util.List<EntityBridge> selectEntities(
            CommandSenderBridge sender, String selector) {
        throw new UnsupportedOperationException("selectEntities");
    }

    // --- ADR-072: silent defaults, so that a call without an implementation does no harm ---------

    /**
     * A sender with the rights of an operator whose feedback goes to the receiver alone, as JSON
     * components (Paper {@code Bukkit#createCommandSender}). It has no place and no entity.
     */
    @MainThread
    default java.util.Optional<CommandSenderBridge> feedbackSender(
            java.util.function.Consumer<String> receiver) {
        return java.util.Optional.empty();
    }
}
