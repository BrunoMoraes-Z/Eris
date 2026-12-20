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
 * on build 133). Known difference: a projectile fired by a dispenser has no {@code
 * BlockProjectileSource} (deferred, ADR-025 decision 6); its shooter is {@code null}, as Paper
 * answers for an unknown one.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
final class ErisProjectile extends UnsupportedProjectile {

    private final ErisServer server;
    private final EntityBridge bridge;

    ErisProjectile(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public ProjectileSource getShooter() {
        UUID shooter = bridge.shooterUuid().orElse(null);
        if (shooter == null) {
            return null;
        }
        Entity resolved = server.objects().entityByUuid(shooter);
        return resolved instanceof ProjectileSource source ? source : null;
    }

    @Override
    public void setShooter(ProjectileSource source) {
        // Paper: a CraftEntity shooter sets the owner, anything else (a block source, null) clears.
        UUID shooter = source instanceof Entity entity ? entity.getUniqueId() : null;
        AsyncGuard.run(server, "Projectile#setShooter", () -> bridge.setShooter(shooter));
    }

    @Override
    public UUID getOwnerUniqueId() {
        return bridge.shooterUuid().orElse(null);
    }
}
