// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.sync;

import io.github.slimefuntojei.target.Refresh;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The per-player bookkeeping of {@link SyncService} without a server. */
class RefreshPolicyTest {

    /** A fake entity scheduler: remembers queued tasks; {@code retire} drops them the way Paper does for a dead player. */
    static final class FakeEntity implements SyncService.EntityRunner {
        final List<Runnable[]> queued = new ArrayList<>();
        boolean gone;

        @Override
        public boolean run(Runnable task, Runnable retired) {
            if (gone) return false;
            queued.add(new Runnable[]{task, retired});
            return true;
        }

        void runAll() {
            List<Runnable[]> q = new ArrayList<>(queued);
            queued.clear();
            for (Runnable[] r : q) r[0].run();
        }

        void retireAll() {
            List<Runnable[]> q = new ArrayList<>(queued);
            queued.clear();
            for (Runnable[] r : q) r[1].run();
        }
    }

    @Test
    void deathAndRespawnDoNotStopTheChecks() {
        PlayerState st = new PlayerState();
        FakeEntity e = new FakeEntity();
        int[] checks = {0};
        long t = 1_000_000L;
        assertTrue(SyncService.queueCheck(st, t, false, e, () -> checks[0]++));
        e.runAll();
        assertEquals(1, checks[0]);
        // poll while alive, the player dies before the task runs: Paper retires it
        assertTrue(SyncService.queueCheck(st, t + 2000, false, e, () -> checks[0]++));
        assertFalse(SyncService.queueCheck(st, t + 2500, false, e, () -> checks[0]++), "one check at a time");
        e.retireAll();
        assertFalse(st.scheduled, "retired task clears the flag");
        // polls while dead queue nothing
        assertFalse(SyncService.queueCheck(st, t + 4000, true, e, () -> checks[0]++));
        assertTrue(e.queued.isEmpty());
        // respawned: checked again (research unlocks reach the player again)
        assertTrue(SyncService.queueCheck(st, t + 6000, false, e, () -> checks[0]++));
        e.runAll();
        assertEquals(2, checks[0]);
    }

    @Test
    void aLostTaskIsQueuedAgainAfterAWhile() {
        PlayerState st = new PlayerState();
        FakeEntity e = new FakeEntity();
        long t = 5_000_000L;
        assertTrue(SyncService.queueCheck(st, t, false, e, () -> { }));
        e.queued.clear();                                 // neither run nor retired (should not happen, but must not stick)
        assertFalse(SyncService.queueCheck(st, t + SyncService.STALE_SCHEDULE_MS - 1, false, e, () -> { }));
        assertTrue(SyncService.queueCheck(st, t + SyncService.STALE_SCHEDULE_MS, false, e, () -> { }));
        e.gone = true;                                    // entity gone: nothing queued, flag not left set
        st.scheduled = false;
        assertFalse(SyncService.queueCheck(st, t + 3 * SyncService.STALE_SCHEDULE_MS, false, e, () -> { }));
        assertFalse(st.scheduled);
    }

    /**
     * A-F1 order: the first refresh after login finds the Slimefun profile before the client registered its jei:*
     * channels (Fabric registers after it handled the login packet). The Fabric target answers PENDING; the next polls
     * retry for a while; the channel registration retries at once, without waiting for the cooldown.
     */
    @Test
    void refreshBeforeChannelsThenChannelRegistration() {
        long login = 10_000L;
        long since = SyncService.nextPendingSince(0, true, login + 2000);   // first refresh: PENDING
        assertEquals(login + 2000, since);
        assertTrue(SyncService.retryPending(since, login + 4000, false), "the next poll retries");
        assertEquals(since, SyncService.nextPendingSince(since, true, login + 4000), "still waiting: same start");
        assertFalse(SyncService.retryPending(since, since + SyncService.PENDING_RETRY_MS, false), "polls give up after a while");
        assertTrue(SyncService.retryPending(since, since + 10 * SyncService.PENDING_RETRY_MS, true), "channels: retry at any time");
        assertTrue(SyncService.bypassCooldown(since, true), "no cooldown wait for the pending view");
        assertFalse(SyncService.bypassCooldown(since, false));
        assertFalse(SyncService.bypassCooldown(0, true), "a channel registration without pending data waits as usual");
        assertEquals(0, SyncService.nextPendingSince(since, false, login + 5000), "sent: nothing pending");
        assertFalse(SyncService.retryPending(0, login + 6000, true));
    }

    @Test
    void mergeKeepsTheMostImportantOutcome() {
        assertEquals(Refresh.SENT, SyncService.merge(Refresh.PENDING, Refresh.SENT));
        assertEquals(Refresh.SENT, SyncService.merge(Refresh.SENT, Refresh.FAILED));
        assertEquals(Refresh.FAILED, SyncService.merge(Refresh.PENDING, Refresh.FAILED));
        assertEquals(Refresh.PENDING, SyncService.merge(Refresh.UNCHANGED, Refresh.PENDING));
        assertEquals(Refresh.STORED, SyncService.merge(Refresh.STORED, Refresh.UNCHANGED));
        assertEquals(Refresh.UNCHANGED, SyncService.merge(Refresh.UNCHANGED, Refresh.SKIPPED));
    }

    @Test
    void permissionRechecksAreSpreadOverPolls() {
        int[] perBucket = new int[SyncService.RECHECK_BUCKETS];
        Random r = new Random(7);
        int n = 3000;
        for (int i = 0; i < n; i++) perBucket[SyncService.recheckBucket(new UUID(r.nextLong(), r.nextLong()))]++;
        int max = 0;
        for (int b : perBucket) {
            assertTrue(b > 0);
            max = Math.max(max, b);
        }
        assertTrue(max < n / SyncService.RECHECK_BUCKETS * 2, "no poll re-checks much more than its share: " + max);
    }
}
