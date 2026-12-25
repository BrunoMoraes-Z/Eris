// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.inventory.meta.BlockStateMeta;

/**
 * Meta of a shield, a banner and a block state meta as on Paper. {@code ShieldMeta} itself and the
 * detached block state are not implemented (ADR-048).
 */
@DelegateDeserialization(ErisItemMeta.class)
@SuppressWarnings({"deprecation", "removal", "unchecked"})
final class ErisShieldMeta extends ErisBannerMeta implements BlockStateMeta {

    ErisShieldMeta(ErisServer server, ItemSnapshot data) {
        super(server, data);
    }

    @Override
    public boolean hasBlockState() {
        return MetaKind.SHIELD.components().stream().anyMatch(data().set()::containsKey);
    }

    @Override
    public void clearBlockState() {
        // As Paper, this takes the colour and the patterns with it.
        MetaKind.SHIELD.components().forEach(this::clear);
    }

    @Override
    public BlockState getBlockState() {
        throw Unsupported.method("BlockStateMeta#getBlockState()");
    }

    @Override
    public void setBlockState(BlockState blockState) {
        throw Unsupported.method("BlockStateMeta#setBlockState(BlockState)");
    }

    @Override
    public ErisShieldMeta clone() {
        return (ErisShieldMeta) super.clone();
    }
}
