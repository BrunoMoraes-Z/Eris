// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * Who a mod machine is to plugins (ADR-040). Taken when the machine acts, because a mod may reuse
 * one game object for many owners; immutable afterwards.
 *
 * <p>For {@link Kind#OWNED} and {@link Kind#SHARED} rights come from {@link #uuid()} alone; the
 * kind only decides the name and how the identity is listed, so taking one for the other can never
 * give a machine a right. {@link Kind#ACTING} does give rights, so the platform needs proof for it.
 *
 * @param kind whether a player acts himself, or his machine, or a machine of nobody known
 * @param modId the mod that made the machine, or {@link #UNKNOWN_MOD}
 * @param uuid the identity plugins see and claims store
 * @param name the name plugins see
 */
public record MachineIdentity(Kind kind, String modId, UUID uuid, String name) {

    /** Where the identity comes from. */
    public enum Kind {
        /**
         * The player is online and is doing this at this moment, through a mod that uses a fake
         * player as its tool (a spell). Plugins see the player himself, with all his rights. Only
         * for an action the platform traced to him; a matching UUID is not enough, because a
         * machine of his carries the same one.
         */
        ACTING,
        /** The UUID of a player who has joined this server. */
        OWNED,
        /** Any other UUID: normally one constant that every machine of the mod uses. */
        SHARED
    }

    /** The mod id when no mod could be named. */
    public static final String UNKNOWN_MOD = "unknown";

    /** The UUID of NeoForge's own {@code [Minecraft]} fake player, which many mods share. */
    public static final UUID NEOFORGE_UUID =
            UUID.fromString("41c82c87-7afb-4024-ba57-13d2c99cae77");

    /**
     * What plugins see instead of {@link #NEOFORGE_UUID}. WorldGuard lets that UUID build anywhere
     * by default, which would defeat the default refusal (ADR-040).
     */
    public static final UUID NEOFORGE_PLUGIN_UUID =
            UUID.nameUUIDFromBytes("eris:minecraft-fake-player".getBytes(StandardCharsets.UTF_8));

    /** The longest name of a shared identity, the limit of a real player name. */
    public static final int MAX_SHARED_NAME = 16;

    public MachineIdentity {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(modId, "modId");
        Objects.requireNonNull(uuid, "uuid");
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A machine identity needs a name");
        }
    }

    /**
     * A machine that carries a player's UUID. {@code playerName} is the player's last known name,
     * never the name the mod gave the machine: some mods pair the owner's UUID with a name such as
     * {@code [AE2]}.
     */
    public static MachineIdentity owned(String modId, UUID owner, String playerName) {
        return new MachineIdentity(Kind.OWNED, modId, owner, playerName);
    }

    /** An online player's own action, see {@link Kind#ACTING}. */
    public static MachineIdentity acting(String modId, UUID player, String playerName) {
        return new MachineIdentity(Kind.ACTING, modId, player, playerName);
    }

    /**
     * A machine whose UUID is no known player's. The name becomes {@code #} plus the mod's name
     * without enclosing brackets, other characters than letters, digits and {@code _} replaced by
     * {@code _}, cut to {@link #MAX_SHARED_NAME}: {@code [IF]} is {@code #IF}. No real player can
     * have such a name, and GriefPrevention and WorldGuard give brackets a meaning of their own.
     */
    public static MachineIdentity shared(String modId, UUID uuid, String modName) {
        UUID shown = NEOFORGE_UUID.equals(uuid) ? NEOFORGE_PLUGIN_UUID : uuid;
        return new MachineIdentity(Kind.SHARED, modId, shown, sharedName(modName));
    }

    private static String sharedName(String modName) {
        String raw = modName == null ? "" : modName.strip();
        if (raw.length() > 2 && raw.startsWith("[") && raw.endsWith("]")) {
            raw = raw.substring(1, raw.length() - 1);
        }
        StringBuilder name = new StringBuilder(MAX_SHARED_NAME).append('#');
        for (int i = 0; i < raw.length() && name.length() < MAX_SHARED_NAME; i++) {
            char c = raw.charAt(i);
            boolean plain =
                    (c >= 'a' && c <= 'z')
                            || (c >= 'A' && c <= 'Z')
                            || (c >= '0' && c <= '9')
                            || c == '_';
            name.append(plain ? c : '_');
        }
        return name.length() == 1 ? "#machine" : name.toString();
    }
}
