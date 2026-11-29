// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.platform;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.TimeUnit;

/**
 * Folia-safe scheduling through Paper's global region, async and entity schedulers (present on plain Paper 1.20.6+,
 * where the global region thread is the main thread). The legacy {@code BukkitScheduler} is never used.
 */
public final class Scheduler {

    /** Cancellable handle. */
    public interface Task {
        void cancel();
    }

    private final Plugin plugin;

    public Scheduler(Plugin plugin) {
        this.plugin = plugin;
    }

    private static Task wrap(ScheduledTask t) {
        return t == null ? () -> { } : t::cancel;
    }

    public void global(Runnable r) {
        Bukkit.getGlobalRegionScheduler().execute(plugin, r);
    }

    public Task globalLater(Runnable r, long ticks) {
        return wrap(Bukkit.getGlobalRegionScheduler().runDelayed(plugin, t -> r.run(), Math.max(1, ticks)));
    }

    public Task globalTimer(Runnable r, long delayTicks, long periodTicks) {
        return wrap(Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> r.run(), Math.max(1, delayTicks),
                Math.max(1, periodTicks)));
    }

    public void async(Runnable r) {
        Bukkit.getAsyncScheduler().runNow(plugin, t -> r.run());
    }

    public Task asyncLater(Runnable r, long millis) {
        return wrap(Bukkit.getAsyncScheduler().runDelayed(plugin, t -> r.run(), Math.max(1, millis), TimeUnit.MILLISECONDS));
    }

    /** Runs {@code r} on the entity's region thread; false when the entity is gone. */
    public boolean entity(Entity e, Runnable r) {
        return entity(e, r, null);
    }

    /**
     * Runs {@code r} on the entity's region thread. {@code retired} runs instead when the entity's scheduler retires the
     * task (the entity was removed, e.g. a player who died before the task ran); without it a caller that waits for
     * {@code r} would wait forever. False when the entity is gone already (neither runs then).
     */
    public boolean entity(Entity e, Runnable r, Runnable retired) {
        return e.getScheduler().run(plugin, t -> r.run(), retired) != null;
    }

    /** {@link #entity(Entity, Runnable, Runnable)} after {@code ticks}. */
    public boolean entityLater(Entity e, Runnable r, Runnable retired, long ticks) {
        return e.getScheduler().runDelayed(plugin, t -> r.run(), retired, Math.max(1, ticks)) != null;
    }

    private static final java.lang.reflect.Method GLOBAL_TICK = globalTick();

    private static java.lang.reflect.Method globalTick() {
        try {
            return Bukkit.class.getMethod("isGlobalTickThread");
        } catch (NoSuchMethodException ex) {
            return null;
        }
    }

    /** True on the global region / main thread. */
    public static boolean onGlobalThread() {
        if (GLOBAL_TICK != null) {
            try {
                return Boolean.TRUE.equals(GLOBAL_TICK.invoke(null));
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // primary thread below
            }
        }
        return Bukkit.isPrimaryThread();
    }

    private static final boolean FOLIA = folia();

    private static boolean folia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException ex) {
            return false;
        }
    }

    /** True on Folia (regionised threading). */
    public static boolean isFolia() {
        return FOLIA;
    }
}
