// SPDX-License-Identifier: Apache-2.0
package io.github.slimefuntojei.api;

/** Optional server-wide Slimefun catalogue policy, registered with Bukkit ServicesManager. */
@FunctionalInterface
public interface RecipeVisibility {
    boolean visible(String slimefunId);
}
