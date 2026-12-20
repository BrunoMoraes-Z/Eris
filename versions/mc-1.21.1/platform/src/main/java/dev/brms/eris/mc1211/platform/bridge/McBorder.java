// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.WorldBorderBridge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.border.WorldBorder;

/** The border of one world, resolved from the live level on each call. */
final class McBorder implements WorldBorderBridge {

    private final ErisGameBridge bridge;
    private final McWorld world;

    McBorder(ErisGameBridge bridge, McWorld world) {
        this.bridge = bridge;
        this.world = world;
    }

    private WorldBorder border() {
        ServerLevel level = world.levelOrNull();
        return level == null ? null : level.getWorldBorder();
    }

    @Override
    public double size() {
        WorldBorder border = border();
        return border == null ? WorldBorder.MAX_SIZE : border.getSize();
    }

    @Override
    public void setSize(double size) {
        bridge.requireMainThread("world border");
        WorldBorder border = border();
        if (border != null) {
            border.setSize(size);
        }
    }

    @Override
    public void setSize(double size, long seconds) {
        bridge.requireMainThread("world border");
        WorldBorder border = border();
        if (border == null) {
            return;
        }
        if (seconds <= 0) {
            border.setSize(size);
        } else {
            border.lerpSizeBetween(border.getSize(), size, seconds * 1000L);
        }
    }

    @Override
    public double centerX() {
        WorldBorder border = border();
        return border == null ? 0 : border.getCenterX();
    }

    @Override
    public double centerZ() {
        WorldBorder border = border();
        return border == null ? 0 : border.getCenterZ();
    }

    @Override
    public void setCenter(double x, double z) {
        bridge.requireMainThread("world border");
        WorldBorder border = border();
        if (border != null) {
            border.setCenter(x, z);
        }
    }

    @Override
    public double damageBuffer() {
        WorldBorder border = border();
        return border == null ? 0 : border.getDamageSafeZone();
    }

    @Override
    public void setDamageBuffer(double blocks) {
        bridge.requireMainThread("world border");
        WorldBorder border = border();
        if (border != null) {
            border.setDamageSafeZone(blocks);
        }
    }

    @Override
    public double damageAmount() {
        WorldBorder border = border();
        return border == null ? 0 : border.getDamagePerBlock();
    }

    @Override
    public void setDamageAmount(double perSecond) {
        bridge.requireMainThread("world border");
        WorldBorder border = border();
        if (border != null) {
            border.setDamagePerBlock(perSecond);
        }
    }

    @Override
    public int warningDistance() {
        WorldBorder border = border();
        return border == null ? 0 : border.getWarningBlocks();
    }

    @Override
    public void setWarningDistance(int blocks) {
        bridge.requireMainThread("world border");
        WorldBorder border = border();
        if (border != null) {
            border.setWarningBlocks(blocks);
        }
    }

    @Override
    public int warningTime() {
        WorldBorder border = border();
        return border == null ? 0 : border.getWarningTime();
    }

    @Override
    public void setWarningTime(int seconds) {
        bridge.requireMainThread("world border");
        WorldBorder border = border();
        if (border != null) {
            border.setWarningTime(seconds);
        }
    }
}
