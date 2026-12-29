// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * One game event of the frozen registry, mod events included (ADR-069).
 *
 * @param range the notification radius in blocks
 * @param vibrationLevel the frequency a sculk sensor reads, 0 for none
 */
public record GameEventInfo(String key, int range, int vibrationLevel) {}
