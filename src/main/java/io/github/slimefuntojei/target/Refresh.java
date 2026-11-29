// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target;

/** Outcome of {@link ClientTarget#refresh}. */
public enum Refresh {
    /** New data sent to the client. */
    SENT,
    /**
     * New data stored; the client gets it with its next recipe update or login (no viewer to restart now, and waiting
     * does not help: e.g. a client version that is only served at login).
     */
    STORED,
    /**
     * New data stored, but the client's viewer has not announced itself yet (its play channels arrive a moment after
     * login). The sync service retries for a while and again when the client registers its channels.
     */
    PENDING,
    /** The client already has exactly this data. */
    UNCHANGED,
    /** The target does not apply to this client or has no data for it. */
    SKIPPED,
    /** Sending failed (logged). */
    FAILED
}
