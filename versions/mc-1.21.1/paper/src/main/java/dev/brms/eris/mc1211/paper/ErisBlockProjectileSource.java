// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockRef;
import java.util.function.Consumer;
import org.bukkit.block.Block;
import org.bukkit.entity.Projectile;
import org.bukkit.projectiles.BlockProjectileSource;
import org.bukkit.util.Vector;

/**
 * The dispenser that fired a projectile (ADR-027 section 5; Paper's {@code
 * CraftBlockProjectileSource}). {@code getBlock} is the block at the dispenser position even when
 * the dispenser was broken since, as Paper answers. Known difference: {@code launchProjectile} is
 * unsupported in this slice (GriefPrevention calls only {@code getBlock}), and the object identity
 * is not promised across wrapper lifetimes.
 */
final class ErisBlockProjectileSource implements BlockProjectileSource {

    private final ErisServer server;
    private final BlockRef ref;

    ErisBlockProjectileSource(ErisServer server, BlockRef ref) {
        this.server = server;
        this.ref = ref;
    }

    @Override
    public Block getBlock() {
        ErisWorld world = server.objects().worldByKey(ref.worldKey());
        if (world == null) {
            throw new IllegalStateException("World " + ref.worldKey() + " is not loaded");
        }
        return world.getBlockAt(ref.pos().x(), ref.pos().y(), ref.pos().z());
    }

    private static UnsupportedOperationException unsupported() {
        return new UnsupportedOperationException(
                "BlockProjectileSource#launchProjectile is not supported by Eris yet (ADR-027)");
    }

    @Override
    public <T extends Projectile> T launchProjectile(Class<? extends T> projectile) {
        throw unsupported();
    }

    @Override
    public <T extends Projectile> T launchProjectile(
            Class<? extends T> projectile, Vector velocity) {
        throw unsupported();
    }

    @Override
    public <T extends Projectile> T launchProjectile(
            Class<? extends T> projectile, Vector velocity, Consumer<? super T> function) {
        throw unsupported();
    }
}
