// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerMove;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.mc1211.platform.MoveSupport;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.portal.DimensionTransition;

/**
 * The bridge side of the ADR-030 movement gates: builds the payloads, fires the hooks and tells the
 * Mixins what to do. Everything runs on the server thread, and nothing is built unless a plugin
 * subscribed (the Mixins read {@code PlatformHooks.MOVE} and {@code TELEPORT} first). A failure in
 * here never reaches the mod or vanilla code that called the gate: it is logged and the game's move
 * is allowed.
 */
final class MoveGate implements MoveSupport.Handler {

    private static final String[] GAME_PREFIXES = {
        "net.minecraft.",
        "net.neoforged.",
        "dev.brms.eris.",
        "org.spongepowered.",
        "com.llamalad7.",
        "com.mojang.",
        "io.netty.",
        "java.",
        "jdk.",
        "sun.",
    };

    private final ErisGameBridge bridge;
    private final ErisHooks hooks;
    private final ErisEntityHooks entityHooks;
    private final System.Logger logger;
    private final Set<String> reported = ConcurrentHashMap.newKeySet();
    // Main thread only: the key of the last level asked for, so the hot path builds no string.
    private ServerLevel cachedLevel;
    private String cachedKey = "";

    MoveGate(
            ErisGameBridge bridge,
            ErisHooks hooks,
            ErisEntityHooks entityHooks,
            System.Logger logger) {
        this.bridge = bridge;
        this.hooks = hooks;
        this.entityHooks = entityHooks;
        this.logger = logger;
    }

    @Override
    public MoveSupport.Verdict move(
            ServerPlayer player,
            double fromX,
            double fromY,
            double fromZ,
            float fromYaw,
            float fromPitch,
            double toX,
            double toY,
            double toZ,
            float toYaw,
            float toPitch) {
        try {
            SimpleHookPoint<PlayerMove> hook = hooks.moveHook();
            if (!hook.hasSubscribers()) {
                return MoveSupport.Verdict.ALLOW;
            }
            String key = worldKey(player.serverLevel());
            LocationRecord from = new LocationRecord(key, fromX, fromY, fromZ, fromYaw, fromPitch);
            LocationRecord to = new LocationRecord(key, toX, toY, toZ, toYaw, toPitch);
            PlayerMove payload = new PlayerMove(bridge.wrap(player), from, to);
            hook.fire(payload);
            if (payload.cancelled()) {
                return MoveSupport.Verdict.VETO;
            }
            LocationRecord result = payload.to();
            if (result.equals(to)) {
                return MoveSupport.Verdict.ALLOW;
            }
            ServerLevel level = bridge.levelOf(result.worldKey()).orElse(null);
            if (level == null) {
                warnOnce("move-unknown-world", "A plugin moved a player to an unknown world");
                return MoveSupport.Verdict.ALLOW;
            }
            // Paper: CraftPlayer#teleport(to, PLUGIN). The teleport gates fire the Bukkit event
            // once, with the cause recorded here; the gates are not exempt for this call.
            entityHooks.recordCause(
                    player, TeleportReason.PLUGIN, result.x(), result.y(), result.z());
            player.teleportTo(
                    level,
                    result.x(),
                    result.y(),
                    result.z(),
                    Set.of(),
                    result.yaw(),
                    Mth.clamp(result.pitch(), -90.0F, 90.0F));
            return MoveSupport.Verdict.HANDLED;
        } catch (Throwable failure) {
            bridge.logFailure("player move", failure);
            return MoveSupport.Verdict.ALLOW;
        }
    }

    @Override
    public MoveSupport.Verdict teleport(
            ServerPlayer player, double x, double y, double z, float yaw, float pitch) {
        return decide(player, player.serverLevel(), x, y, z, yaw, pitch);
    }

    @Override
    public MoveSupport.Verdict dimension(ServerPlayer player, DimensionTransition transition) {
        return decide(
                player,
                transition.newLevel(),
                transition.pos().x,
                transition.pos().y,
                transition.pos().z,
                transition.yRot(),
                transition.xRot());
    }

    private MoveSupport.Verdict decide(
            ServerPlayer player,
            ServerLevel destination,
            double x,
            double y,
            double z,
            float yaw,
            float pitch) {
        try {
            SimpleHookPoint<EntityTeleport> hook = entityHooks.teleportHook();
            if (!hook.hasSubscribers()) {
                return MoveSupport.Verdict.ALLOW;
            }
            if (entityHooks.isChorusRevert(player, x, y, z)) {
                return MoveSupport.Verdict.ALLOW;
            }
            TeleportReason reason = entityHooks.consumeCause(player, x, y, z);
            LocationRecord from =
                    new LocationRecord(
                            worldKey(player.serverLevel()),
                            player.getX(),
                            player.getY(),
                            player.getZ(),
                            player.getYRot(),
                            player.getXRot());
            LocationRecord to = new LocationRecord(worldKey(destination), x, y, z, yaw, pitch);
            EntityTeleport payload =
                    new EntityTeleport(
                            bridge.entity(player),
                            from,
                            to,
                            reason,
                            false,
                            entityHooks.consumedGateway());
            PromotionGuard.fire(hook, payload);
            if (payload.cancelled()) {
                return MoveSupport.Verdict.VETO;
            }
            LocationRecord result = payload.to();
            if (result.equals(to)) {
                return MoveSupport.Verdict.ALLOW;
            }
            ServerLevel level = bridge.levelOf(result.worldKey()).orElse(null);
            if (level == null) {
                warnOnce("teleport-unknown-world", "A plugin moved a player to an unknown world");
                return MoveSupport.Verdict.ALLOW;
            }
            return new MoveSupport.Verdict(
                    MoveSupport.Kind.CHANGED,
                    level,
                    result.x(),
                    result.y(),
                    result.z(),
                    result.yaw(),
                    Mth.clamp(result.pitch(), -90.0F, 90.0F));
        } catch (Throwable failure) {
            bridge.logFailure("player teleport", failure);
            return MoveSupport.Verdict.ALLOW;
        }
    }

    @Override
    public void vetoed(ServerPlayer player, String kind) {
        String caller = callerOutsideTheGame();
        if (reported.add("veto:" + caller)) {
            logger.log(
                    System.Logger.Level.INFO,
                    "A plugin refused a {0} of {1} requested by {2}; the player stays where they are"
                            + " (movement, ADR-030)",
                    kind,
                    player.getGameProfile().getName(),
                    caller);
        } else {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "Plugin refused a {0} requested by {1}",
                    kind,
                    caller);
        }
    }

    @Override
    public void offThread(String where) {
        warnOnce(
                "off-thread-" + where,
                "A player "
                        + where
                        + " ran off the server thread; plugins do not see it (ADR-009)");
    }

    /** Whether a once-only message with this key was already issued (for the tests). */
    boolean hasReported(String key) {
        return reported.contains(key);
    }

    private void warnOnce(String key, String message) {
        if (reported.add(key)) {
            logger.log(System.Logger.Level.WARNING, message);
        }
    }

    private String worldKey(ServerLevel level) {
        if (level != cachedLevel) {
            cachedKey = level.dimension().location().toString();
            cachedLevel = level;
        }
        return cachedKey;
    }

    /** The first stack frame outside the game, the mod and the platform: who asked for the move. */
    private static String callerOutsideTheGame() {
        return StackWalker.getInstance()
                .walk(frames ->
                        frames.map(StackWalker.StackFrame::getClassName)
                                .filter(MoveGate::outsideTheGame)
                                .findFirst()
                                .orElse("the game"));
    }

    private static boolean outsideTheGame(String className) {
        for (String prefix : GAME_PREFIXES) {
            if (className.startsWith(prefix)) {
                return false;
            }
        }
        return true;
    }
}
