package dev.spiral.opt;

import java.util.IdentityHashMap;

/** Reuse immutable type decisions only. No entity or level snapshots. */
public final class RenderPredicates {
    private RenderPredicates() {}

    /** Render-thread registry keys. A replacement key always misses. */
    public static final class Types<K> {
        private final IdentityHashMap<K,Boolean> results = new IdentityHashMap<>();
        public Boolean get(K key) { return results.get(key); }
        public void put(K key, boolean result) {
            if (results.size() >= 4096) clear();
            results.put(key, result);
        }
        public void clear() { results.clear(); }
    }
}
