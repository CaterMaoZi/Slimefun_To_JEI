// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.encode;

/**
 * Recipe stream-codec layout of a client version.
 * <ul>
 *   <li>{@link #L1_21}: 1.21.4 – 1.21.11 (769–774): group and category first, results are {@code ItemStack}
 *   ({@code count, item, patch}), shaped recipes end with {@code showNotification}, smithing results are
 *   {@code TransmuteResult} ({@code item, count, patch}; 1.21.5+).</li>
 *   <li>{@link #V26}: 26.1+ (775+): {@code Recipe.CommonInfo(showNotification)} first, then
 *   {@code CraftingBookInfo(category, group)}; results are {@code ItemStackTemplate} ({@code item, count, patch}).</li>
 * </ul>
 */
public enum Wire {
    L1_21, V26;

    public static Wire forProtocol(int protocol) {
        return protocol >= 775 ? V26 : L1_21;
    }
}
