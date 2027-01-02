// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedProjectile;
import java.util.UUID;
import org.bukkit.entity.Entity;
import org.bukkit.projectiles.ProjectileSource;

/**
 * A {@code Projectile} (an arrow, a snowball, a fireball, a modded projectile): the shooter and the
 * shooter's UUID (ADR-025). {@code getShooter} resolves the shooter UUID to the live entity and
 * answers it when it is a living entity, otherwise {@code null}, which is what Paper's {@code
 * refreshProjectileSource} leaves for an unknown or non-living shooter (checked with {@code javap}
 * on build 133). A projectile fired by a dispenser answers an {@link ErisBlockProjectileSource}
 * (ADR-027).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisProjectile extends UnsupportedProjectile {

    private final ErisServer server;
    private final EntityBridge bridge;

    public ErisProjectile(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    /**
     * The source a plugin set or the live shooter once resolved, as Paper's {@code
     * Entity#projectileSource} field: {@code setShooter} stores exactly the object it was given (a
     * block source, a proxy, anything), so {@code getShooter} answers that same object.
     */
    private volatile ProjectileSource source;

    @Override
    public ProjectileSource getShooter() {
        ProjectileSource known = source;
        if (known != null) {
            return known;
        }
        UUID shooter = bridge.shooterUuid().orElse(null);
        if (shooter == null) {
            // A projectile a dispenser fired has no owner, only the dispenser block (ADR-027).
            ProjectileSource block =
                    bridge.shooterBlock()
                            .<ProjectileSource>map(
                                    ref -> new ErisBlockProjectileSource(server, ref))
                            .orElse(null);
            source = block;
            return block;
        }
        Entity resolved = server.objects().entityByUuid(shooter);
        if (resolved instanceof ProjectileSource living) {
            source = living;
            return living;
        }
        return null;
    }

    @Override
    public void setShooter(ProjectileSource shooter) {
        // Paper (AbstractProjectile#setShooter): an entity of the server sets the owner, anything
        // else clears it, and the field keeps the object that was given either way. A machine is no
        // entity of the server: its UUID is its owner's (ADR-040).
        UUID id =
                shooter instanceof ErisEntity entity && !(entity instanceof ErisMachinePlayer)
                        ? entity.getUniqueId()
                        : null;
        source = shooter;
        AsyncGuard.run(server, "Projectile#setShooter", () -> bridge.setShooter(id));
    }

    @Override
    public UUID getOwnerUniqueId() {
        return bridge.shooterUuid().orElse(null);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public boolean hasBeenShot() {
        return true;
    }

    @Override
    public boolean hasLeftShooter() {
        return true;
    }

    @Override
    public boolean doesBounce() {
        return false;
    }

    @Override
    public boolean canHitEntity(org.bukkit.entity.Entity entity) {
        return false;
    }
}
