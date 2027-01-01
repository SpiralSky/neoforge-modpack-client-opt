package dev.spiral.opt.kitd;

import java.util.Map;

/**
 * Opt-in, epoch- and map-identity-scoped last-hit cache for Veil {@code getShader}
 * style {@code HashMap.get/getNode} lookups inside {@code drawChunkLayer}.
 *
 * <p>Safety invariants:
 * <ul>
 *   <li>Single-thread (render thread) ownership enforced via owner check.</li>
 *   <li>Scoped to the exact backing {@link Map} instance identity and a monotonic
 *       {@code reloadEpoch} incremented on resource reload, shader reload, or world unload.</li>
 *   <li><strong>Never caches {@code null} results</strong> so lazy shader creation,
 *       missing-shader fallbacks, and error recovery always delegate to the stock map.</li>
 *   <li>Returns {@code null} on miss without mutating the backing map.</li>
 * </ul>
 *
 * <p>Note: Exact Veil 4.6.0 bytecode pinning requires the installed Veil JAR hash,
 * which is NOT present in Kit D. Keep disabled until pinned against the live roster.
 */
public final class VeilShaderLookupCache<K, V> {
    private final Thread owner;
    private Map<K, V> lastMap;
    private long lastEpoch;
    private K lastKey;
    private V lastValue;
    private boolean valid;

    private long identityHits;
    private long misses;
    private long invalidations;
    private long nullBypassed;

    public VeilShaderLookupCache() {
        this.owner = Thread.currentThread();
    }

    /** Call on shader reload, resource reload, or world unload. */
    public void invalidate() {
        if (valid) {
            invalidations++;
        }
        valid = false;
        lastMap = null;
        lastKey = null;
        lastValue = null;
    }

    /**
     * Look up {@code key} in {@code backing} for the given {@code reloadEpoch}.
     * Fast path avoids {@code HashMap.getNode} when the exact same map, epoch, and
     * key reference are queried consecutively (zero allocation).
     */
    public V get(Map<K, V> backing, long reloadEpoch, K key) {
        if (backing == null || key == null) {
            return null;
        }
        if (Thread.currentThread() != owner) {
            return backing.get(key);
        }
        if (valid && backing == lastMap && reloadEpoch == lastEpoch && key == lastKey) {
            identityHits++;
            return lastValue;
        }
        misses++;
        V value = backing.get(key);
        if (value == null) {
            // Never cache negative lookups: allow lazy registration or recovery.
            nullBypassed++;
            valid = false;
            lastMap = null;
            lastKey = null;
            lastValue = null;
            return null;
        }
        lastMap = backing;
        lastEpoch = reloadEpoch;
        lastKey = key;
        lastValue = value;
        valid = true;
        return value;
    }

    public long identityHits() {
        return identityHits;
    }

    public long misses() {
        return misses;
    }

    public long invalidations() {
        return invalidations;
    }

    public long nullBypassed() {
        return nullBypassed;
    }

    public void resetCounters() {
        identityHits = 0L;
        misses = 0L;
        invalidations = 0L;
        nullBypassed = 0L;
    }
}
