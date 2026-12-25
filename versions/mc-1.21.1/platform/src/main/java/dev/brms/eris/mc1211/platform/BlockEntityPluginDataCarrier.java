// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.nbt.CompoundTag;

/** Duck interface added to {@code BlockEntity} by {@code BlockEntityPluginDataMixin} (ADR-019). */
public interface BlockEntityPluginDataCarrier {

    /** The data, {@code null} when there is none. The compound is never changed. */
    CompoundTag eris$blockPluginData();

    void eris$blockPluginData(CompoundTag values);
}
