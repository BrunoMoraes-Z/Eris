// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.MinecartBridge;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.paper.generated.UnsupportedMinecart;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.material.MaterialData;
import org.bukkit.util.Vector;

/**
 * A minecart, a mod's included (ADR-057 sections 7 and 8): the members of Bukkit's {@code Minecart}
 * over {@link MinecartBridge}, as Paper's {@code CraftMinecart} answers them. The chest, hopper and
 * TNT carts extend it. A plain cart is not a {@code RideableMinecart}, and the furnace, spawner and
 * command block carts are not their exact subtypes. Writes off the server thread are queued to the
 * next tick.
 *
 * <p>Known differences from Paper: {@link #getDisplayBlock} names the modern material, not the
 * legacy one; {@link #setDisplayBlock} ignores the legacy data byte, and a {@code LEGACY_} material
 * whose modern name differs shows air, where Paper converts it; a vector with a non-finite
 * component is ignored.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public class ErisMinecart extends UnsupportedMinecart {

    private final ErisServer server;
    private final EntityBridge bridge;

    public ErisMinecart(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    /** Present for every cart, a gone one included: it is fixed by the game class. */
    private MinecartBridge cart() {
        return bridge.minecart().orElseThrow();
    }

    private void write(String method, java.util.function.Consumer<MinecartBridge> change) {
        MinecartBridge cart = cart();
        AsyncGuard.run(server, "Minecart#" + method, () -> change.accept(cart));
    }

    @Override
    public double getDamage() {
        return cart().damage();
    }

    @Override
    public void setDamage(double damage) {
        write("setDamage", cart -> cart.setDamage(damage));
    }

    @Override
    public double getMaxSpeed() {
        return cart().maxSpeed();
    }

    @Override
    public void setMaxSpeed(double speed) {
        write("setMaxSpeed", cart -> cart.setMaxSpeed(speed));
    }

    @Override
    public boolean isSlowWhenEmpty() {
        return cart().slowWhenEmpty();
    }

    @Override
    public void setSlowWhenEmpty(boolean slow) {
        write("setSlowWhenEmpty", cart -> cart.setSlowWhenEmpty(slow));
    }

    @Override
    public Vector getFlyingVelocityMod() {
        return vector(cart().flyingVelocityMod());
    }

    @Override
    public void setFlyingVelocityMod(Vector flying) {
        Vec3d factor = factor(flying);
        if (factor != null) {
            write("setFlyingVelocityMod", cart -> cart.setFlyingVelocityMod(factor));
        }
    }

    @Override
    public Vector getDerailedVelocityMod() {
        return vector(cart().derailedVelocityMod());
    }

    @Override
    public void setDerailedVelocityMod(Vector derailed) {
        Vec3d factor = factor(derailed);
        if (factor != null) {
            write("setDerailedVelocityMod", cart -> cart.setDerailedVelocityMod(factor));
        }
    }

    private static Vector vector(Vec3d value) {
        return new Vector(value.x(), value.y(), value.z());
    }

    /** Null for a non-finite vector, which must never reach the cart; Paper does not throw. */
    private static Vec3d factor(Vector vector) {
        double x = vector.getX();
        double y = vector.getY();
        double z = vector.getZ();
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                ? new Vec3d(x, y, z)
                : null;
    }

    @Override
    public MaterialData getDisplayBlock() {
        return new MaterialData(Blocks.materialOfState(cart().displayBlock()));
    }

    @Override
    public void setDisplayBlock(MaterialData material) {
        if (material == null) {
            write("setDisplayBlock", cart -> cart.setDisplayBlock(null));
            return;
        }
        Material type = server.getUnsafe().fromLegacy(material.getItemType());
        // A material that is no block shows air, the custom display staying on.
        String state =
                type.asBlockType() == null
                        ? "minecraft:air"
                        : ErisBlockData.asErisData(server.createBlockData(type)).state();
        write("setDisplayBlock", cart -> cart.setDisplayBlock(state));
    }

    @Override
    public BlockData getDisplayBlockData() {
        return server.blocks().data(cart().displayBlock());
    }

    @Override
    public void setDisplayBlockData(BlockData data) {
        String state = data == null ? null : ErisBlockData.asErisData(data).state();
        write("setDisplayBlockData", cart -> cart.setDisplayBlock(state));
    }

    @Override
    public int getDisplayBlockOffset() {
        return cart().displayOffset();
    }

    @Override
    public void setDisplayBlockOffset(int offset) {
        write("setDisplayBlockOffset", cart -> cart.setDisplayOffset(offset));
    }

    @Override
    public Material getMinecartMaterial() {
        return MaterialMapping.materialOf(cart().itemKey());
    }
}
