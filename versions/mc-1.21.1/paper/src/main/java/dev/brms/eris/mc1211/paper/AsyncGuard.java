// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * The threading rules of ADR-009 decision 2, applied per Bukkit method, with the reason texts of
 * Paper in one table.
 *
 * <ul>
 *   <li>{@link #catchOp}: an operation Paper guards. Off the server thread it throws {@code
 *       IllegalStateException("Asynchronous <reason>!")}, the exact text of Paper's {@code
 *       AsyncCatcher.catchOp} (verified with {@code javap} on the 1.21.1 build 133 server jar:
 *       {@code "Asynchronous " + reason + "!"}). Paper also logs an error with a stack trace; Eris
 *       only throws;
 *   <li>{@link #run}: a void setter Paper does not guard. Off the server thread it is queued to the
 *       next tick, with one warning per method;
 *   <li>{@link #racy}: a read Paper does not guard. It proceeds, and the first off-thread call of
 *       each method logs one warning naming the calling class.
 * </ul>
 *
 * <p>Known difference from ADR-009: the warning is once per method, not once per plugin and method,
 * because the binding cannot attribute a call to a plugin without a stack walk on every call.
 */
final class AsyncGuard {

    /** Reason texts, as Paper's {@code AsyncCatcher.catchOp} callers use them. */
    static final String CHUNK_LOAD = "chunk load";

    static final String PLAYER_KICK = "player kick";

    // Eris-specific: Paper does not guard these (it races), the bridge cannot run them elsewhere.
    static final String ENTITY_TELEPORT = "entity teleport";
    static final String ENTITY_REMOVE = "entity remove";
    static final String WORLD_SPAWN = "world spawn";
    static final String PLAYER_RESPAWN_POINT = "player respawn point";

    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private AsyncGuard() {}

    /** Throws Paper's exception when not on the server thread. */
    static void catchOp(ErisServer server, String reason) {
        if (!server.isPrimaryThread()) {
            throw new IllegalStateException("Asynchronous " + reason + "!");
        }
    }

    /** Runs a void setter now on the server thread, otherwise on the next tick. */
    static void run(ErisServer server, String method, Runnable action) {
        if (server.isPrimaryThread()) {
            action.run();
            return;
        }
        warnOnce(server, method, "queued to the next tick");
        server.mainQueue().execute(action);
    }

    /** Notes an off-thread call of an unguarded read. */
    static void racy(ErisServer server, String method) {
        if (!server.isPrimaryThread()) {
            warnOnce(server, method, "racy best-effort snapshot");
        }
    }

    private static void warnOnce(ErisServer server, String method, String consequence) {
        if (!WARNED.add(method)) {
            return;
        }
        String caller =
                StackWalker.getInstance()
                        .walk(
                                frames ->
                                        frames.map(StackWalker.StackFrame::getClassName)
                                                .filter(
                                                        name ->
                                                                !name.startsWith(
                                                                                "dev.brms.eris.")
                                                                        && !name.startsWith("java.")
                                                                        && !name.startsWith(
                                                                                "org.bukkit.")
                                                                        && !name.startsWith(
                                                                                "jdk."))
                                                .findFirst()
                                                .orElse("unknown"));
        server.getLogger()
                .log(
                        Level.WARNING,
                        method
                                + " was called off the server thread by "
                                + caller
                                + " (ADR-009): "
                                + consequence
                                + ". Paper does not guard this call either.");
    }
}
