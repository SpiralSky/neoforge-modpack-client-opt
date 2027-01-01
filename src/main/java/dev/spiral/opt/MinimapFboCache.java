package dev.spiral.opt;

import java.util.Objects;

/**
 * Pure-Java state machine retaining Xaero Minimap's integer-block-aligned
 * {@code scalingFramebuffer} (512x512) across frames when neither the block
 * coordinates, config, nor any visible {@code MapTileChunk} texture/region
 * version has changed.
 *
 * <p>Camera yaw, sub-block translation ({@code fracX/fracZ}), opacity, and
 * anti-aliasing are applied strictly in the subsequent {@code rotationFramebuffer}
 * composite pass (bytecode offset 1426+) and therefore do NOT invalidate this cache.
 */
public final class MinimapFboCache {
    /** Re-run full stock pass at least this often if any region nears staleness. */
    public static final long MAX_VISIT_AGE_MS = 500L;

    public static long fboHits;
    public static long fboMisses;
    public static long fboInvalidations;

    static final java.util.Map<String, Long> vetoes = new java.util.LinkedHashMap<>();
    static boolean miss(String reason) {
        fboMisses++;
        if (HotCaches.COUNT) vetoes.merge(reason, 1L, Long::sum);
        return false;
    }

    /** Immutable snapshot of a single visible chunk slot. */
    public record SlotSnapshot(
            Object regionRef,
            Object textureRef,
            int glColorTextureId,
            long memoStamp,
            boolean hasActiveWriter,
            long timeSinceVisitMs,
            boolean foreignClass, int version, boolean light) {
        SlotSnapshot(Object region, Object texture, int id, long stamp, boolean writing, long age, boolean foreign) {
            this(region, texture, id, stamp, writing, age, foreign, 0, false);
        }
        public boolean isUsableForCache() {
            return !foreignClass
                    && regionRef != null
                    && textureRef != null
                    && glColorTextureId > 0
                    && timeSinceVisitMs >= 0
                    && (int)memoStamp == 0
                    && !hasActiveWriter
                    && timeSinceVisitMs < MAX_VISIT_AGE_MS;
        }
    }

    /** Full key for {@code scalingFramebuffer} contents (excludes yaw, fracX/Z, opacity, AA). */
    public record Key(
            String worldId,
            String dimId,
            int caveLayer,
            int floorX,
            int floorZ,
            int minChunkX,
            int maxChunkX,
            int minChunkZ,
            int maxChunkZ,
            int mapSize,
            long zoomBits,
            boolean worldMapChunks,
            boolean slimeChunks,
            long slimeSeed,
            boolean caveModeAllowed,
            boolean inCaveMode,
            int brightnessBits,
            int undiscoveredOpacity,
            int chunkGrid,
            int chunkGridLineWidth) {

        public static Key of(
                String worldId, String dimId, int caveLayer,
                int floorX, int floorZ,
                int minChunkX, int maxChunkX, int minChunkZ, int maxChunkZ,
                int mapSize, double zoom,
                boolean worldMapChunks, boolean slimeChunks, long slimeSeed,
                boolean caveModeAllowed, boolean inCaveMode,
                float brightness, int undiscoveredOpacity,
                int chunkGrid, int chunkGridLineWidth) {
            return new Key(
                    worldId, dimId, caveLayer,
                    floorX, floorZ,
                    minChunkX, maxChunkX, minChunkZ, maxChunkZ,
                    mapSize, Double.doubleToRawLongBits(zoom),
                    worldMapChunks, slimeChunks, slimeSeed,
                    caveModeAllowed, inCaveMode,
                    Float.floatToRawIntBits(brightness), undiscoveredOpacity,
                    chunkGrid, chunkGridLineWidth);
        }
    }

    private Key savedKey;
    private SlotSnapshot[] saved;
    private boolean valid;

    /** Invalidate on framebuffer destroy/recreate, world unload, or config reset. */
    public void invalidate() {
        if (valid) {
            fboInvalidations++;
        }
        valid = false;
        savedKey = null;
        saved = null;
    }

    public boolean isValid() {
        return valid;
    }

    /**
     * Returns {@code true} iff {@code scalingFramebuffer} already contains the
     * bit-for-bit identical integer-block-aligned terrain/grid/slime render for
     * {@code currentKey} and {@code currentSlots}.
     */
    public boolean canReuse(Key currentKey, SlotSnapshot[] currentSlots, boolean renderingPaused) {
        if (!valid || renderingPaused || currentKey == null || currentSlots == null) {
            return miss("unpublished");
        }
        if (!currentKey.worldMapChunks()
                || currentKey.worldId() == null
                || currentKey.dimId() == null) {
            return miss("worldKey");
        }
        if (!Objects.equals(savedKey, currentKey)) {
            invalidate();
            return miss("keyChanged");
        }
        int n = currentSlots.length;
        if (n != saved.length) {
            invalidate();
            return miss("slotCount");
        }
        for (int i = 0; i < n; i++) {
            SlotSnapshot s = currentSlots[i];
            if (s == null || !s.isUsableForCache()) {
                invalidate();
                return miss("unusable");
            }
            SlotSnapshot old = saved[i];
            if (s.regionRef() != old.regionRef() || s.textureRef() != old.textureRef()
                    || s.glColorTextureId() != old.glColorTextureId() || s.memoStamp() != old.memoStamp()
                    || s.version() != old.version() || s.light() != old.light()) {
                invalidate();
                return miss("slotChanged");
            }
        }
        fboHits++;
        return true;
    }

    /**
     * Publishes a completed stock {@code scalingFramebuffer} render. If any slot
     * is missing, foreign, unloaded, or mid-write, the cache stays invalid so the
     * next frame runs the full stock pass (preserving region load/refresh triggers).
     */
    public void remember(Key key, SlotSnapshot[] slots) {
        if (key == null || !key.worldMapChunks() || key.worldId() == null || key.dimId() == null
                || slots == null || slots.length == 0) {
            invalidate();
            return;
        }
        for (var slot : slots) {
            if (slot == null || !slot.isUsableForCache()) {
                invalidate();
                return;
            }
        }
        saved = slots.clone();
        savedKey = key;
        valid = true;
    }
}
