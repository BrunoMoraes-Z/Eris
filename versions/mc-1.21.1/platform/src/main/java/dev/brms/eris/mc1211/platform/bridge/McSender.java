// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.SenderKind;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BaseCommandBlock;

/**
 * Any command source that is not a player: the console, a command block, RCON, a test harness. It
 * lives as long as one command invocation and replies through the source itself, so a reply goes
 * back to whoever ran the command.
 */
final class McSender implements CommandSenderBridge, StackSender {

    private final ErisGameBridge bridge;
    private final CommandSourceStack source;

    McSender(ErisGameBridge bridge, CommandSourceStack source) {
        this.bridge = bridge;
        this.source = source;
    }

    @Override
    public String name() {
        return source.getTextName();
    }

    @Override
    public void sendMessage(String legacyText) {
        source.sendSuccess(() -> Texts.legacy(legacyText), false);
    }

    @Override
    public void sendComponent(String componentJson) {
        source.sendSuccess(
                () -> Texts.json(componentJson, source.getServer().registryAccess()), false);
    }

    @Override
    public boolean hasPermission(String permission) {
        return source.hasPermission(McPlayer.OP_LEVEL);
    }

    @Override
    public SenderKind kind() {
        return SenderSources.kindOf(source);
    }

    @Override
    public EntityBridge entity() {
        SenderKind kind = kind();
        if (kind != SenderKind.ENTITY && kind != SenderKind.COMMAND_BLOCK_MINECART) {
            return null;
        }
        Entity entity = source.getEntity();
        return entity == null ? null : bridge.entity(entity);
    }

    @Override
    public LocationRecord blockOrigin() {
        if (kind() != SenderKind.COMMAND_BLOCK) {
            return null;
        }
        // The command block's own position: the source position is its centre, and `execute
        // positioned` may have moved it, so the block is read from the BaseCommandBlock.
        BlockPos pos = BlockPos.containing(source.getPosition());
        if (source.source instanceof BaseCommandBlock block) {
            pos = BlockPos.containing(block.getPosition());
        }
        return new LocationRecord(
                source.getLevel().dimension().location().toString(),
                pos.getX(),
                pos.getY(),
                pos.getZ(),
                0f,
                0f);
    }

    @Override
    public CommandSourceStack commandSource() {
        // Only the kinds the platform knows run commands; a stack from a test harness or another
        // mod's source is OTHER and stays unmapped (Paper's behaviour for an unknown sender).
        if (kind() == SenderKind.OTHER) {
            throw new IllegalArgumentException("Unsupported sender: " + name());
        }
        return source;
    }
}
