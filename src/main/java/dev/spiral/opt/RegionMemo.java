package dev.spiral.opt;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/** One render reader under the region monitor. Writers can overlap each other. */
public final class RegionMemo {
    public interface Owner { RegionMemo opt$memo(); }
    // High word advances on completion. Low word counts outstanding writes.
    private final AtomicLong stamp = new AtomicLong();
    private long observed, saved = -1;
    private int bits;
    private volatile boolean foreign;
    static long regionsSkipped, regionsScanned, regionsInvalidated;

    // Render thread owns totals. Writers only compete for the first label after publication.
    static final Map<String, Long> invalidators = new LinkedHashMap<>();
    private final AtomicReference<String> first;

    public RegionMemo() { this(HotCaches.COUNT); }
    RegionMemo(boolean diagnostics) { first = diagnostics ? new AtomicReference<>() : null; }

    public void begin(String site) {
        stamp.incrementAndGet();
        if (first != null) first.compareAndSet(null, site);
    }
    public void end() { stamp.addAndGet((1L << 32) - 1); }
    public void reject() { foreign = true; }

    long sample() { return stamp.get(); }
    boolean stable(long before) { return !foreign && (int)before == 0 && sample() == before; }

    int lookup(long before, boolean cleanupPossible) {
        observed = before;
        if (saved != -1 && saved != observed) {
            regionsInvalidated++;
            if (first != null) {
                String site = first.get();
                invalidators.merge(site == null ? "concurrent" : site, 1L, Long::sum);
            }
            saved = -1;
        }
        if (!foreign && stamp.get() == observed && saved == observed && (int)observed == 0 &&
                (!cleanupPossible || (bits & 8) == 0 || (bits & 1) != 0)) {
            // No uploadable tiles, or all tiles already at load state 3,
            // also makes postUpload a no-op even on an expired visit.
            regionsSkipped++;
            return bits;
        }
        regionsScanned++;
        return -1;
    }

    void remember(int reductions) {
        // Leaf.isUploaded includes both !toUpload and !toUpdateBuffers.
        // Reset before validating the generation so no subsequent writer is erased.
        if (first != null) first.set(null);
        saved = !foreign && (reductions & 4) != 0 && (int)observed == 0 &&
                stamp.get() == observed ? observed : -1;
        bits = reductions;
    }
}
