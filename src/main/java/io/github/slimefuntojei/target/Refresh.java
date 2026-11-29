package io.github.slimefuntojei.target;

/** Outcome of {@link ClientTarget#refresh}. */
public enum Refresh {
    /** New data sent to the client. */
    SENT,
    /** New data stored; the client gets it with its next recipe update (no viewer to restart now). */
    STORED,
    /** The client already has exactly this data. */
    UNCHANGED,
    /** The target does not apply to this client or has no data for it. */
    SKIPPED,
    /** Sending failed (logged). */
    FAILED
}
