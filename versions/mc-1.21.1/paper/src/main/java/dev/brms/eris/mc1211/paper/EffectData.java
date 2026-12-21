// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.Axis;
import org.bukkit.Color;
import org.bukkit.Effect;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;

/**
 * Paper's {@code CraftEffect#getDataValue} and the argument checks of {@code CraftPlayer} and
 * {@code CraftWorld#playEffect}, read from the bytecode of build 133 (ADR-022 Amendment C): which
 * effect takes which data, the smoke direction table and the exact messages. Item and block state
 * ids are the game's raw ids, asked through the bridge.
 */
final class EffectData {

    private EffectData() {}

    /** {@code playEffect(loc, effect, data)} with a data object: the checks, then the value. */
    static int checked(ErisServer server, Effect effect, Object data) {
        if (data != null) {
            requireArg(
                    effect.getData() != null, "Effect." + effect + " does not have a valid Data");
            requireArg(
                    effect.isApplicable(data),
                    data.getClass().getName()
                            + " data cannot be used for the "
                            + effect
                            + " effect");
        } else {
            requireArg(
                    effect.getData() == null || effect == Effect.ELECTRIC_SPARK,
                    "Wrong kind of data for the " + effect + " effect");
        }
        return value(server, effect, data);
    }

    static int value(ErisServer server, Effect effect, Object data) {
        switch (effect) {
            case PARTICLES_SCULK_CHARGE:
            case TRIAL_SPAWNER_DETECT_PLAYER:
            case BEE_GROWTH:
            case TURTLE_EGG_PLACEMENT:
            case SMASH_ATTACK:
            case TRIAL_SPAWNER_DETECT_PLAYER_OMINOUS:
            case VILLAGER_PLANT_GROW:
            case BONE_MEAL_USE:
                return (Integer) data;
            case POTION_BREAK:
            case INSTANT_POTION_BREAK:
                return ((Color) data).asRGB();
            case RECORD_PLAY:
                {
                    Material material = (Material) data;
                    requireArg(
                            material == Material.AIR || material.isRecord(),
                            "Invalid record type for Material " + material + "!");
                    if (material == Material.AIR) {
                        return 0;
                    }
                    return server.bridge().items().itemRawId(material.getKey().toString());
                }
            case SHOOT_WHITE_SMOKE:
                {
                    BlockFace face = (BlockFace) data;
                    requireArg(face.isCartesian(), String.valueOf(face));
                    return face3d(face);
                }
            case SMOKE:
                return smoke((BlockFace) data);
            case STEP_SOUND:
                if (data instanceof Material material) {
                    requireArg(material.isBlock(), "Material " + material + " is not a block!");
                    return server.bridge().blocks().stateRawId(material.getKey().toString());
                }
                return server.bridge().blocks().stateRawId(((BlockData) data).getAsString());
            case PARTICLES_AND_SOUND_BRUSH_BLOCK_COMPLETE:
                return server.bridge().blocks().stateRawId(((BlockData) data).getAsString());
            case COMPOSTER_FILL_ATTEMPT:
            case TRIAL_SPAWNER_SPAWN:
            case TRIAL_SPAWNER_SPAWN_MOB_AT:
            case VAULT_ACTIVATE:
            case VAULT_DEACTIVATE:
            case TRIAL_SPAWNER_BECOME_OMINOUS:
            case TRIAL_SPAWNER_SPAWN_ITEM:
                return ((Boolean) data) ? 1 : 0;
            case ELECTRIC_SPARK:
                if (data == null) {
                    return -1;
                }
                return switch ((Axis) data) {
                    case X -> 0;
                    case Y -> 1;
                    case Z -> 2;
                };
            default:
                return 0;
        }
    }

    /** {@code Direction#get3DDataValue}: DOWN 0, UP 1, NORTH 2, SOUTH 3, WEST 4, EAST 5. */
    private static int face3d(BlockFace face) {
        return switch (face) {
            case DOWN -> 0;
            case UP -> 1;
            case NORTH -> 2;
            case SOUTH -> 3;
            case WEST -> 4;
            case EAST -> 5;
            default -> throw new IllegalArgumentException(String.valueOf(face));
        };
    }

    /** CraftEffect's smoke table; diagonals and SELF and DOWN are 0. */
    private static int smoke(BlockFace face) {
        return switch (face) {
            case DOWN, NORTH_EAST, NORTH_WEST, SOUTH_EAST, SOUTH_WEST, SELF -> 0;
            case UP -> 1;
            case NORTH -> 2;
            case SOUTH -> 3;
            case WEST -> 4;
            case EAST -> 5;
            default -> throw new IllegalArgumentException("Bad smoke direction!");
        };
    }

    static void requireArg(boolean ok, String message) {
        if (!ok) {
            throw new IllegalArgumentException(message);
        }
    }
}
