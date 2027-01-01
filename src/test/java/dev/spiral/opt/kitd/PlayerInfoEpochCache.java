package dev.spiral.opt.kitd;

import java.util.Map;

/**
 * Opt-in, connection-identity- and packet-mutation-epoch-scoped cache for
 * {@code ClientPacketListener.getPlayerInfo} lookups.
 *
 * <p>Safety invariants:
 * <ul>
 *   <li>Strictly invalidated on {@code ClientboundPlayerInfoUpdatePacket},
 *       {@code ClientboundPlayerInfoRemovePacket}, and connection disconnect/change.</li>
 *   <li>Never caches negative ({@code null}) lookups so newly joined players appear immediately.</li>
 *   <li>Single-slot zero-allocation fast path checking exact {@code connection},
 *       {@code mutationEpoch}, and key reference identity.</li>
 * </ul>
 *
 * <p>Skeptical note: On single-player or low-player-count fixtures (e.g., seed-670202 travel),
 * {@code playerInfoMap} is tiny; this cache is unlikely to explain 38-84 ms tail spikes.
 */
public final class PlayerInfoEpochCache<K, V> {
    private final Thread owner;
    private Object lastConnection;
    private long lastEpoch;
    private K lastKey;
    private V lastValue;
    private boolean valid;

    private long hits;
    private long misses;
    private long invalidations;

    public PlayerInfoEpochCache() {
        this.owner = Thread.currentThread();
    }

    /** Call on disconnect, world change, or packet-driven player list mutation. */
    public void invalidate() {
        if (valid) {
            invalidations++;
        }
        valid = false;
        lastConnection = null;
        lastKey = null;
        lastValue = null;
    }

    public V get(Object connection, Map<K, V> playerInfoMap, long mutationEpoch, K key) {
        if (connection == null || playerInfoMap == null || key == null) {
            return null;
        }
        if (Thread.currentThread() != owner) {
            return playerInfoMap.get(key);
        }
        if (valid && connection == lastConnection && mutationEpoch == lastEpoch && key == lastKey) {
            hits++;
            return lastValue;
        }
        misses++;
        V value = playerInfoMap.get(key);
        if (value == null) {
            invalidate();
            return null;
        }
        lastConnection = connection;
        lastEpoch = mutationEpoch;
        lastKey = key;
        lastValue = value;
        valid = true;
        return value;
    }

    public long hits() {
        return hits;
    }

    public long misses() {
        return misses;
    }

    public long invalidations() {
        return invalidations;
    }
}
