// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.RaidBridge;
import dev.brms.eris.bridge.RaiderBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedRaider;
import org.bukkit.NamespacedKey;
import org.bukkit.Raid;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.block.Block;

/**
 * A {@code Raider} (a pillager, a ravager, a mod's subclass of the game's raider). The members
 * follow {@code CraftRaider} of Paper 1.21.1 (read with {@code javap} on build 133): its argument
 * checks here, then one game setter or getter over the bridge (ADR-070 Amendment A).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisRaider extends UnsupportedRaider {

    private final ErisServer server;

    public ErisRaider(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    /** Null when the platform gives no view: reads are then neutral and writes ignored. */
    private RaiderBridge raider() {
        return entityBridge().raider().orElse(null);
    }

    private void write(String method, java.util.function.Consumer<RaiderBridge> change) {
        RaiderBridge raider = raider();
        if (raider == null) {
            server.objects().ignoreWrite(method);
            return;
        }
        AsyncGuard.run(server, method, () -> change.accept(raider));
    }

    @Override
    public void setRaid(Raid raid) {
        RaidBridge bridge = raid == null ? null : ((ErisRaid) raid).bridge();
        write("Raider#setRaid", raider -> raider.setRaid(bridge));
    }

    @Override
    public Raid getRaid() {
        RaiderBridge raider = raider();
        if (raider == null) {
            return null;
        }
        return server.readOnMainThread("raider raid", raider::raid)
                .map(raid -> new ErisRaid(server, raid))
                .orElse(null);
    }

    @Override
    public int getWave() {
        return raider() == null ? 0 : raider().wave();
    }

    @Override
    public void setWave(int wave) {
        Preconditions.checkArgument(wave >= 0, "wave must be >= 0");
        write("Raider#setWave", raider -> raider.setWave(wave));
    }

    @Override
    public Block getPatrolTarget() {
        if (raider() == null) {
            return null;
        }
        return raider().patrolTarget()
                .map(target -> getWorld().getBlockAt(target.x(), target.y(), target.z()))
                .orElse(null);
    }

    @Override
    public void setPatrolTarget(Block block) {
        BlockCoord target = null;
        if (block != null) {
            Preconditions.checkArgument(
                    block.getWorld().equals(getWorld()), "Block must be in same world");
            target = new BlockCoord(block.getX(), block.getY(), block.getZ());
        }
        BlockCoord written = target;
        write("Raider#setPatrolTarget", raider -> raider.setPatrolTarget(written));
    }

    @Override
    public boolean isPatrolLeader() {
        return raider() != null && raider().isPatrolLeader();
    }

    @Override
    public void setPatrolLeader(boolean leader) {
        write("Raider#setPatrolLeader", raider -> raider.setPatrolLeader(leader));
    }

    @Override
    public boolean isCanJoinRaid() {
        return raider() != null && raider().canJoinRaid();
    }

    @Override
    public void setCanJoinRaid(boolean join) {
        write("Raider#setCanJoinRaid", raider -> raider.setCanJoinRaid(join));
    }

    @Override
    public int getTicksOutsideRaid() {
        return raider() == null ? 0 : raider().ticksOutsideRaid();
    }

    @Override
    public void setTicksOutsideRaid(int ticks) {
        Preconditions.checkArgument(ticks >= 0, "ticks must be >= 0");
        write("Raider#setTicksOutsideRaid", raider -> raider.setTicksOutsideRaid(ticks));
    }

    @Override
    public boolean isCelebrating() {
        return raider() != null && raider().isCelebrating();
    }

    @Override
    public void setCelebrating(boolean celebrating) {
        write("Raider#setCelebrating", raider -> raider.setCelebrating(celebrating));
    }

    /**
     * Never null: {@code Sound} has no constant for a mod's sound, so a mod's raider answers the
     * pillager's, while the game still plays its own.
     */
    @Override
    public Sound getCelebrationSound() {
        if (raider() == null) {
            return Sound.ENTITY_PILLAGER_CELEBRATE;
        }
        Sound sound =
                raider().celebrationSoundKey()
                        .map(NamespacedKey::fromString)
                        .map(Registry.SOUNDS::get)
                        .orElse(null);
        return sound != null ? sound : Sound.ENTITY_PILLAGER_CELEBRATE;
    }
}
