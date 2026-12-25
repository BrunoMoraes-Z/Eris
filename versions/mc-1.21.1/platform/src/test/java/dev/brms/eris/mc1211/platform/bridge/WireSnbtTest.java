// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

class WireSnbtTest {

    @Test
    void nonFiniteNumbersSurviveTheWireForm() throws Exception {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("nan", Double.NaN);
        tag.putDouble("up", Double.POSITIVE_INFINITY);
        tag.putDouble("down", Double.NEGATIVE_INFINITY);
        tag.putFloat("fnan", Float.NaN);
        tag.putFloat("fup", Float.POSITIVE_INFINITY);
        tag.putFloat("fdown", Float.NEGATIVE_INFINITY);
        ListTag list = new ListTag();
        list.add(DoubleTag.valueOf(Double.NaN));
        list.add(DoubleTag.valueOf(1.5));
        tag.put("list", list);
        tag.putString("word", "NaNd, Infinityd");
        tag.putString("NaNd", "a \"quoted\" ' NaNf");
        tag.put("NaNf", FloatTag.valueOf(2f));

        CompoundTag back = (CompoundTag) WireSnbt.parse(tag.toString());

        // DoubleTag never equals a NaN, so the printed forms are compared.
        assertThat(back.toString()).isEqualTo(tag.toString());
        assertThat(back.getTagType("nan")).isEqualTo(Tag.TAG_DOUBLE);
        assertThat(back.getTagType("fnan")).isEqualTo(Tag.TAG_FLOAT);
        assertThat(back.getDouble("nan")).isNaN();
        assertThat(back.getFloat("fnan")).isNaN();
        assertThat(back.getList("list", Tag.TAG_DOUBLE).getDouble(0)).isNaN();
        assertThat(back.getTagType("word")).isEqualTo(Tag.TAG_STRING);
    }
}
