// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ItemSnapshot;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.serialization.DelegateDeserialization;
import org.bukkit.inventory.meta.BlockStateMeta;

/**
 * Meta of items that carry block entity data. Plugins can test and clear it; reading or writing a
 * detached {@code BlockState} is not implemented (ADR-048), so the data passes through untouched.
 */
@DelegateDeserialization(ErisItemMeta.class)
@SuppressWarnings({"deprecation", "removal", "unchecked"})
final class ErisBlockStateMeta extends ErisItemMeta implements BlockStateMeta {

    ErisBlockStateMeta(ErisServer server, ItemSnapshot data) {
        super(server, data);
    }

    @Override
    public boolean hasBlockState() {
        return MetaKind.BLOCK_STATE.components().stream().anyMatch(data().set()::containsKey);
    }

    @Override
    public void clearBlockState() {
        MetaKind.BLOCK_STATE.components().forEach(this::clear);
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
    public ErisBlockStateMeta clone() {
        return (ErisBlockStateMeta) super.clone();
    }
}
