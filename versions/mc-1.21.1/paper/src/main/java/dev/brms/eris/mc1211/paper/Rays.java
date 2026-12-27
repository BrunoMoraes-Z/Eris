// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import io.papermc.paper.math.Position;
import java.util.Collection;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/** The argument rules and the entity half of Paper's {@code CraftWorld#rayTrace*} (ADR-066). */
final class Rays {

    /** No world is wider; keeps an endless ray's end finite. */
    private static final double MAX_DISTANCE = 1 << 25;

    private Rays() {}

    static void check(World world, Position start, Vector direction) {
        Preconditions.checkArgument(start != null, "Location start cannot be null");
        Preconditions.checkArgument(
                !(start instanceof Location location) || world.equals(location.getWorld()),
                "Location start cannot be in a different world");
        Preconditions.checkArgument(start.isFinite(), "Location start is not finite");
        Preconditions.checkArgument(direction != null, "Vector direction cannot be null");
        direction.checkFinite();
        Preconditions.checkArgument(
                direction.lengthSquared() > 0,
                "Direction's magnitude (%s) need to be greater than 0",
                direction.lengthSquared());
    }

    /** Whether there is a ray at all: Paper answers null for a negative distance. */
    static boolean hasLength(double maxDistance) {
        return maxDistance >= 0;
    }

    /** The way from the start to the end of the ray. */
    static Vector span(Vector direction, double maxDistance) {
        return direction.clone().normalize().multiply(Math.min(maxDistance, MAX_DISTANCE));
    }

    /** The entity whose box, grown by {@code raySize}, the ray enters first. */
    static RayTraceResult nearest(
            Collection<Entity> entities,
            Vector start,
            Vector direction,
            double maxDistance,
            double raySize) {
        Entity nearest = null;
        RayTraceResult nearestHit = null;
        double nearestDistance = Double.MAX_VALUE;
        for (Entity entity : entities) {
            RayTraceResult hit =
                    entity.getBoundingBox().expand(raySize).rayTrace(start, direction, maxDistance);
            if (hit != null) {
                double distance = start.distanceSquared(hit.getHitPosition());
                if (distance < nearestDistance) {
                    nearest = entity;
                    nearestHit = hit;
                    nearestDistance = distance;
                }
            }
        }
        return nearest == null
                ? null
                : new RayTraceResult(
                        nearestHit.getHitPosition(), nearest, nearestHit.getHitBlockFace());
    }
}
