// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.WorldBorderBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedWorldBorder;
import java.util.concurrent.TimeUnit;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * A {@code WorldBorder} backed by the bridge (ADR-022). Validation follows Paper's {@code
 * CraftWorldBorder} (build 133): a size is clamped to {@code [1, max]} and a lerp time to a finite
 * number of seconds.
 */
@SuppressWarnings({"unchecked", "this-escape"})
public class ErisWorldBorder extends UnsupportedWorldBorder {

    private static final double MAX_SIZE = 5.9999968E7;
    private static final double MAX_CENTER = 2.9999984E7;

    private final ErisServer server;
    private final ErisWorld world;
    private final WorldBorderBridge border;

    protected ErisWorldBorder(ErisServer server, ErisWorld world, WorldBorderBridge border) {
        this.server = server;
        this.world = world;
        this.border = border;
    }

    @Override
    public World getWorld() {
        return world;
    }

    @Override
    public void reset() {
        AsyncGuard.run(
                server,
                "WorldBorder#reset",
                () -> {
                    // Paper's reset applies the default settings: the center first.
                    border.setCenter(0, 0);
                    border.setSize(MAX_SIZE);
                    border.setDamageBuffer(5);
                    border.setDamageAmount(0.2);
                    border.setWarningTime(15);
                    border.setWarningDistance(5);
                });
    }

    @Override
    public double getSize() {
        return border.size();
    }

    @Override
    public void setSize(double newSize) {
        setSize(newSize, 0L);
    }

    @Override
    public void setSize(double newSize, long seconds) {
        double size = Math.min(MAX_SIZE, Math.max(1.0D, newSize));
        long clamped = Math.min(seconds, Long.MAX_VALUE / 1000L);
        AsyncGuard.run(server, "WorldBorder#setSize", () -> border.setSize(size, clamped));
    }

    @Override
    public void setSize(double newSize, TimeUnit unit, long time) {
        setSize(newSize, unit.toSeconds(time));
    }

    @Override
    public Location getCenter() {
        return new Location(world, border.centerX(), 0, border.centerZ());
    }

    @Override
    public void setCenter(double x, double z) {
        if (Math.abs(x) > MAX_CENTER || Math.abs(z) > MAX_CENTER) {
            throw new IllegalArgumentException(
                    "Out of range: the center must be within +-" + MAX_CENTER);
        }
        AsyncGuard.run(server, "WorldBorder#setCenter", () -> border.setCenter(x, z));
    }

    @Override
    public void setCenter(Location location) {
        setCenter(location.getX(), location.getZ());
    }

    @Override
    public double getDamageBuffer() {
        return border.damageBuffer();
    }

    @Override
    public void setDamageBuffer(double blocks) {
        AsyncGuard.run(server, "WorldBorder#setDamageBuffer", () -> border.setDamageBuffer(blocks));
    }

    @Override
    public double getDamageAmount() {
        return border.damageAmount();
    }

    @Override
    public void setDamageAmount(double damage) {
        AsyncGuard.run(server, "WorldBorder#setDamageAmount", () -> border.setDamageAmount(damage));
    }

    @Override
    public int getWarningTime() {
        return border.warningTime();
    }

    @Override
    public void setWarningTime(int seconds) {
        AsyncGuard.run(server, "WorldBorder#setWarningTime", () -> border.setWarningTime(seconds));
    }

    @Override
    public int getWarningDistance() {
        return border.warningDistance();
    }

    @Override
    public void setWarningDistance(int blocks) {
        AsyncGuard.run(
                server, "WorldBorder#setWarningDistance", () -> border.setWarningDistance(blocks));
    }

    @Override
    public boolean isInside(Location location) {
        if (location == null) {
            throw new IllegalArgumentException("location");
        }
        double half = border.size() / 2;
        return location.getWorld() == null
                ? false
                : location.getWorld().equals(world)
                        && Math.abs(location.getX() - border.centerX()) <= half
                        && Math.abs(location.getZ() - border.centerZ()) <= half;
    }

    @Override
    public double getMaxSize() {
        return MAX_SIZE;
    }

    @Override
    public double getMaxCenterCoordinate() {
        return MAX_CENTER;
    }
}
