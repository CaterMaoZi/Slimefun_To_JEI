package io.github.slimefuntojei.encode;

import io.github.slimefuntojei.model.LockView;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Encoded recipes for one (format, client protocol, detail level). Every recipe body is held once open and, where
 * lockable, once locked; {@link #assemble} concatenates the right variant per player, so a refresh never re-encodes.
 * Immutable and safe to share between threads.
 */
public final class CompiledPayload {

    /** One encoded recipe: id + bodies (without id) and the lock key that selects the locked body. */
    public record Entry(String id, String serializer, byte[] open, byte[] locked, String lockKey) {
        public boolean lockable() {
            return locked != null && lockKey != null;
        }
    }

    private final PayloadFormat format;
    private final int protocol;
    private final List<Entry> entries;
    private final int skipped;
    private final List<String> problems;
    private final Detail detail;
    private final int markedResults;
    private final int markedIngredients;
    private final int worstCase;

    CompiledPayload(PayloadFormat format, int protocol, List<Entry> entries, int skipped, List<String> problems,
                    Detail detail, int markedResults, int markedIngredients) {
        this.format = format;
        this.protocol = protocol;
        this.entries = List.copyOf(entries);
        this.skipped = skipped;
        this.problems = List.copyOf(problems);
        this.detail = detail;
        this.markedResults = markedResults;
        this.markedIngredients = markedIngredients;
        this.worstCase = format.worstCaseSize(protocol, this.entries);
    }

    /** Payload bytes with every recipe whose lock key is locked in {@code locked} replaced by its locked variant. */
    public byte[] assemble(LockView locked) {
        return format.frame(protocol, entries, locked == null ? LockView.NONE : locked);
    }

    /** Upper bound of {@link #assemble} for any lock view (each lockable recipe at its larger variant). */
    public int worstCaseSize() {
        return worstCase;
    }

    public PayloadFormat format() {
        return format;
    }

    public int protocol() {
        return protocol;
    }

    public List<Entry> entries() {
        return entries;
    }

    public int recipes() {
        return entries.size();
    }

    public int skipped() {
        return skipped;
    }

    public List<String> problems() {
        return problems;
    }

    public Detail detail() {
        return detail;
    }

    /** Recipes per serializer. */
    public Map<String, Integer> counts() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Entry e : entries) m.merge(e.serializer(), 1, Integer::sum);
        return m;
    }

    /** Recipes whose result is shown as a search-index marker book. */
    public int markedResults() {
        return markedResults;
    }

    /** Ingredients that also offer a search-index marker book. */
    public int markedIngredients() {
        return markedIngredients;
    }
}
