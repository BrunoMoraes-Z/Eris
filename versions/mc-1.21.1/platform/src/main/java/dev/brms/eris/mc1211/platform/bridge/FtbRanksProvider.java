// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.Tri;
import dev.ftb.mods.ftbranks.api.FTBRanksAPI;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.server.level.ServerPlayer;

/**
 * MOD adapter over FTB Ranks (ADR-014): answers any node string through {@code
 * FTBRanksAPI.getPermissionValue}. FTB Ranks does not use NeoForge's {@code PermissionAPI}, so this
 * is how its ranks manage plugin nodes. It is compiled against the FTB Ranks API ({@code
 * compileOnly}, never bundled) and this class is only instantiated behind {@code
 * ModList.isLoaded("ftbranks")}; nothing else names an FTB class. The API takes a {@code
 * ServerPlayer}, so an offline subject has no answer.
 */
final class FtbRanksProvider implements PermissionProvider {

    /** The FTB Ranks mod id. */
    static final String MOD_ID = "ftbranks";

    private final Function<UUID, ServerPlayer> players;

    FtbRanksProvider(Function<UUID, ServerPlayer> players) {
        this.players = players;
    }

    @Override
    public Tri check(UUID subject, String node) {
        ServerPlayer player = players.apply(subject);
        if (player == null) {
            return Tri.UNDEFINED;
        }
        Optional<Boolean> value = FTBRanksAPI.getPermissionValue(player, node).asBoolean();
        return value.map(Tri::of).orElse(Tri.UNDEFINED);
    }
}
