// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.MinecartBridge;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.platform.MinecartSettings;
import dev.brms.eris.mc1211.platform.MinecartSettingsCarrier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** The minecart members of an entity (ADR-057 section 8), resolved on every call. */
final class McMinecart implements MinecartBridge {

    private static final Vec3d DEFAULT_FLYING = new Vec3d(0.95, 0.95, 0.95);
    private static final Vec3d DEFAULT_DERAILED = new Vec3d(0.5, 0.5, 0.5);
    private static final int DEFAULT_OFFSET = 6;

    private final McEntity entity;

    McMinecart(McEntity entity) {
        this.entity = entity;
    }

    private AbstractMinecart cart() {
        Entity live = entity.live();
        return live instanceof AbstractMinecart cart ? cart : null;
    }

    private AbstractMinecart written(String operation) {
        entity.bridge.requireMainThread(operation);
        return cart();
    }

    private MinecartSettings settings() {
        AbstractMinecart cart = cart();
        return cart == null ? null : ((MinecartSettingsCarrier) cart).eris$minecartSettings();
    }

    private static MinecartSettings create(AbstractMinecart cart) {
        return ((MinecartSettingsCarrier) cart).eris$createMinecartSettings();
    }

    @Override
    public double damage() {
        AbstractMinecart cart = cart();
        return cart == null ? 0 : cart.getDamage();
    }

    @Override
    public void setDamage(double damage) {
        AbstractMinecart cart = written("minecart damage");
        if (cart != null) {
            cart.setDamage((float) damage);
        }
    }

    @Override
    public double maxSpeed() {
        MinecartSettings settings = settings();
        return settings == null ? MinecartSettings.DEFAULT_MAX_SPEED : settings.maxSpeed();
    }

    @Override
    public void setMaxSpeed(double speed) {
        AbstractMinecart cart = written("minecart max speed");
        // The comparison also refuses NaN.
        if (cart != null && speed >= 0 && speed < Double.POSITIVE_INFINITY) {
            create(cart).maxSpeed(speed);
        }
    }

    @Override
    public boolean slowWhenEmpty() {
        MinecartSettings settings = settings();
        return settings == null || settings.slowWhenEmpty();
    }

    @Override
    public void setSlowWhenEmpty(boolean slow) {
        AbstractMinecart cart = written("minecart slow when empty");
        if (cart != null) {
            create(cart).slowWhenEmpty(slow);
        }
    }

    @Override
    public Vec3d flyingVelocityMod() {
        MinecartSettings settings = settings();
        return read(settings == null ? null : settings.flying(), DEFAULT_FLYING);
    }

    @Override
    public void setFlyingVelocityMod(Vec3d factor) {
        AbstractMinecart cart = written("minecart flying velocity");
        if (cart != null) {
            create(cart).flying(new Vec3(factor.x(), factor.y(), factor.z()));
        }
    }

    @Override
    public Vec3d derailedVelocityMod() {
        MinecartSettings settings = settings();
        return read(settings == null ? null : settings.derailed(), DEFAULT_DERAILED);
    }

    @Override
    public void setDerailedVelocityMod(Vec3d factor) {
        AbstractMinecart cart = written("minecart derailed velocity");
        if (cart != null) {
            create(cart).derailed(new Vec3(factor.x(), factor.y(), factor.z()));
        }
    }

    private static Vec3d read(Vec3 set, Vec3d unset) {
        return set == null ? unset : new Vec3d(set.x, set.y, set.z);
    }

    @Override
    public String displayBlock() {
        AbstractMinecart cart = cart();
        return McBlocks.format(
                cart == null ? Blocks.AIR.defaultBlockState() : cart.getDisplayBlockState());
    }

    @Override
    public void setDisplayBlock(String state) {
        entity.bridge.requireMainThread("minecart display block");
        BlockState shown =
                state == null
                        ? null
                        : McBlocks.parse(state)
                                .orElseThrow(() ->
                                        new IllegalArgumentException(
                                                "Invalid block state: " + state));
        AbstractMinecart cart = cart();
        if (cart == null) {
            return;
        }
        if (shown != null) {
            cart.setDisplayBlockState(shown);
        } else {
            cart.setDisplayBlockState(Blocks.AIR.defaultBlockState());
            cart.setCustomDisplay(false);
        }
    }

    @Override
    public int displayOffset() {
        AbstractMinecart cart = cart();
        return cart == null ? DEFAULT_OFFSET : cart.getDisplayOffset();
    }

    @Override
    public void setDisplayOffset(int offset) {
        AbstractMinecart cart = written("minecart display offset");
        if (cart != null) {
            cart.setDisplayOffset(offset);
        }
    }

    @Override
    public String itemKey() {
        AbstractMinecart cart = cart();
        AbstractMinecart.Type type = cart == null ? null : cart.getMinecartType();
        // Paper's CraftMinecart#getMinecartMaterial: the spawner cart has no item of its own.
        return switch (type) {
            case CHEST -> "minecraft:chest_minecart";
            case FURNACE -> "minecraft:furnace_minecart";
            case TNT -> "minecraft:tnt_minecart";
            case HOPPER -> "minecraft:hopper_minecart";
            case COMMAND_BLOCK -> "minecraft:command_block_minecart";
            case null, default -> "minecraft:minecart";
        };
    }
}
