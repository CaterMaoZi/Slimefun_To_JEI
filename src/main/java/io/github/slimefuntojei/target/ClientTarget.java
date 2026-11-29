// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target;

import io.github.slimefuntojei.config.Msg;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.net.ClientInfo;
import io.github.slimefuntojei.sync.Generation;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;

/**
 * One delivery path (docs/DESIGN.md §4.8): {@code fabric-jei}, {@code recipe-book}; the NeoForge JEI and REI targets
 * plug in through the same interface. The sync service calls the build hooks once per {@link Generation}, the Netty
 * hooks for every connection and {@link #refresh} per player when research, permissions or the build change.
 *
 * <p>Threads: {@code prepareMain}, {@code activate}, {@code refresh}, {@code onRecipesResent}, {@code detach}, {@code quit} on the
 * main / global region thread (refresh: the player's entity thread on Folia); {@code prepareAsync} on the async
 * scheduler; {@code skipReason}, {@code configEnd}, {@code beforeRecipes}, {@code afterRecipes}, {@code onBookReset} (also
 * called on the player's thread when a target resent the full recipe book itself)
 * and {@code placeRecipe} on the connection's Netty event loop (read immutable data only, never block, never throw).
 */
public interface ClientTarget {

    /** Stable id, also the {@code feature.<id>} language key: {@code fabric-jei}, {@code recipe-book}, …. */
    String id();

    /**
     * Null when this target applies to the client, else a short reason (shown by {@code /slimefuntojei player} in the
     * reader's language, see {@link Msg}).
     */
    Msg skipReason(ClientInfo c);

    /**
     * Detail of the status line ({@code /slimefuntojei status}): what is on when {@link #enabled}, else why it is off.
     * The line itself already says on / off.
     */
    Msg status();

    /**
     * What this client holds from this target (it applies: {@link #skipReason} is null), for
     * {@code /slimefuntojei player}: only this player's protocol, payload and entries, never the build totals of
     * {@link #status}. Default: {@link #status}.
     */
    default Msg playerStatus(ClientInfo c) {
        return status();
    }

    /** True when the target is switched on and its probes passed. */
    boolean enabled();

    /** Main thread, during a build: prepare data that needs server objects (NMS item stacks, …). */
    default void prepareMain(Generation g) throws Exception {
    }

    /** Async, during a build: encode payloads. */
    default void prepareAsync(Generation g) throws Exception {
    }

    /** Main thread: the generation becomes current (swap in what was prepared for it). */
    default void activate(Generation g) {
    }

    /** Netty: packets to write before {@code ClientboundFinishConfigurationPacket} (configuration phase). */
    default List<Object> configEnd(ClientInfo c) {
        return List.of();
    }

    /** Netty: packets to write immediately before a {@code ClientboundUpdateRecipesPacket}. */
    default List<Object> beforeRecipes(ClientInfo c, boolean first) {
        return List.of();
    }

    /** Netty: packets to write immediately after it. */
    default List<Object> afterRecipes(ClientInfo c, boolean first) {
        return List.of();
    }

    /** Netty: the server sent the player's full recipe book; recipe-book entries are gone on the client. */
    default void onBookReset(ClientInfo c) {
    }

    /** Netty: click on recipe-book display id {@code displayId} (≥ 1 000 000): ghost packet or null. */
    default Object placeRecipe(ClientInfo c, int containerId, int displayId) {
        return null;
    }

    /**
     * Brings the client to the player's current lock view ({@code force}: resend even when unchanged). Called once the
     * player's Slimefun profile is known (before that the login data shows every researchable recipe locked), after
     * every build, research / permission change and recipe-book reset.
     */
    default Refresh refresh(Player p, ClientInfo c, LockView locks, boolean force) {
        return Refresh.SKIPPED;
    }

    /**
     * After another target restarted the client's recipe viewer by resending the recipe update, before the remaining
     * targets refresh. True when this target sent the player's full recipe book again (every recipe-book entry is gone
     * on the client then); the sync service tells every target so in the same refresh ({@link #onBookReset}), and the
     * tap does not report that reset a second time.
     */
    default boolean onRecipesResent(Player p, ClientInfo c) {
        return false;
    }

    /**
     * The sync service stops (reload / plugin disable) while {@code p} stays online: remove what this target added to
     * the client that would otherwise outlive this service (recipe-book entries). Main / global thread.
     */
    default void detach(Player p, ClientInfo c) {
    }

    /** The player left. */
    default void quit(ClientInfo c) {
    }

    /** The sync service stops (plugin disable or reload): release listeners and tasks the target registered itself. */
    default void stop() {
    }

    /** Payload a client of {@code protocol} would get for {@code locks}, for {@code /slimefuntojei dump}; null = none. */
    default Dump dump(int protocol, LockView locks) {
        return null;
    }

    /** Exact bytes of a payload plus sidecar metadata for the offline decoder. */
    record Dump(String channel, byte[] bytes, Map<String, Object> meta) {
    }
}
