package dev.spiral.opt.kitd;

import java.util.Map;

/**
 * Opt-in, frozen-registry-only identity fast-path cache for
 * {@code MappedRegistry.containsKey(ResourceLocation)} hotspots.
 *
 * <p>Safety invariants:
 * <ul>
 *   <li>Active ONLY when {@code frozen == true} and on the owning client thread.</li>
 *   <li>Instance-scoped: never stores references in a global static map across reloads.</li>
 *   <li>Caches ONLY positive ({@code true}) membership proofs on exact key reference
 *       identity ({@code key == slotKey}), eliminating {@code String.hashCode()} /
 *       {@code HashMap.getNode} when callers pass reused {@code ResourceLocation} instances.</li>
 *   <li>Includes built-in C1 falsifier metric {@link #identityHitRate()}. If callers allocate
 *       fresh keys per call, hit rate approaches 0 and this optimization must be rejected.</li>
 * </ul>
 */
public final class RegistryContainsFast<K> {
    private static final int SLOTS = 8; // Small fixed power-of-2 ring for L1 locality.
    private static final int MASK = SLOTS - 1;

    private final Thread owner;
    @SuppressWarnings("unchecked")
    private final Object[] keys = new Object[SLOTS];
    private Map<K, ?> lastMap;
    private int writeCursor;

    private long identityHits;
    private long mapLookups;
    private long unfrozenBypasses;

    public RegistryContainsFast() {
        this.owner = Thread.currentThread();
    }

    public void clear() {
        for (int i = 0; i < SLOTS; i++) {
            keys[i] = null;
        }
        lastMap = null;
        writeCursor = 0;
    }

    public boolean containsKey(Map<K, ?> byLocation, boolean frozen, K key) {
        if (byLocation == null || key == null) {
            return false;
        }
        if (!frozen || Thread.currentThread() != owner) {
            unfrozenBypasses++;
            return byLocation.containsKey(key);
        }
        if (byLocation != lastMap) {
            clear();
            lastMap = byLocation;
        }
        for (int i = 0; i < SLOTS; i++) {
            if (keys[i] == key) {
                identityHits++;
                return true;
            }
        }
        mapLookups++;
        boolean present = byLocation.containsKey(key);
        if (present) {
            keys[writeCursor] = key;
            writeCursor = (writeCursor + 1) & MASK;
        }
        return present;
    }

    public long identityHits() {
        return identityHits;
    }

    public long mapLookups() {
        return mapLookups;
    }

    public long unfrozenBypasses() {
        return unfrozenBypasses;
    }

    /** Returns hit rate over frozen checks in [0.0, 1.0]. C1 falsifier: abort if < 0.50. */
    public double identityHitRate() {
        long total = identityHits + mapLookups;
        return total == 0L ? 0.0 : (double) identityHits / (double) total;
    }
}
