package dev.spiral.opt;

/** Experimental work budgets. Reduced slices can delay map and chunk updates. */
public final class FramePacing {
    // Default caps tuned for a 240 FPS (4.167 ms) target frame budget.
    public static final int DEFAULT_MAP_WRITER_CAP_NS = 450_000;      // 0.45 ms (vs stock 4.35 ms burst)
    public static final int DEFAULT_MINIMAP_WRITER_CAP_NS = 450_000;  // 0.45 ms (vs stock 4.35 ms burst)
    public static final long DEFAULT_MAP_BASE_FLOOR_NS = 1_000_000L;  // 1.00 ms (vs stock 3.00 ms floor)
    public static final long DEFAULT_MAP_UPLOAD_FLOOR_NS = 350_000L;  // 0.35 ms (vs stock 1.00 ms floor)
    public static final long DEFAULT_SODIUM_UPLOAD_FLOOR_NS = 500_000L; // 0.50 ms (vs stock 2.00 ms floor)

    private static volatile boolean xaeroEnabled;
    private static volatile boolean sodiumEnabled;
    private static volatile int mapWriterCapNs = DEFAULT_MAP_WRITER_CAP_NS;
    private static volatile int minimapWriterCapNs = DEFAULT_MINIMAP_WRITER_CAP_NS;
    private static volatile long mapBaseFloorNs = DEFAULT_MAP_BASE_FLOOR_NS;
    private static volatile long mapUploadFloorNs = DEFAULT_MAP_UPLOAD_FLOOR_NS;
    private static volatile long sodiumUploadFloorNs = DEFAULT_SODIUM_UPLOAD_FLOOR_NS;

    // Optional lightweight counters (no allocations, only incremented on actual clamping).
    private static long clampedMapWriter;
    private static long clampedMinimapWriter;
    private static long clampedMapUpload;
    private static long clampedSodiumFloor;

    private FramePacing() {}

    public static void configure(boolean xaero, boolean sodium) {
        xaeroEnabled = xaero;
        sodiumEnabled = sodium;
    }

    public static void configureCaps(int mapWriterNs, int minimapWriterNs,
                                     long mapBaseNs, long mapUploadNs, long sodiumFloorNs) {
        if (mapWriterNs <= 0 || minimapWriterNs <= 0 || mapBaseNs <= 0 || mapUploadNs <= 0 || sodiumFloorNs <= 0) {
            throw new IllegalArgumentException("All frame pacing budgets must be > 0");
        }
        mapWriterCapNs = mapWriterNs;
        minimapWriterCapNs = minimapWriterNs;
        mapBaseFloorNs = mapBaseNs;
        mapUploadFloorNs = mapUploadNs;
        sodiumUploadFloorNs = sodiumFloorNs;
    }

    /**
     * Caps {@code xaero.map.MapWriter.onRender} per-frame time budget (offset 663, local 30).
     * Never returns <= 0 when {@code rawBudgetNs > 0}, guaranteeing forward progress every dirty frame.
     * Uncapped when {@code guiMapOpen} is true so opening the full-screen map stays fast.
     */
    public static int capMapWriterBudgetNs(int rawBudgetNs, boolean guiMapOpen) {
        if (!xaeroEnabled || guiMapOpen) return rawBudgetNs;
        int cap = mapWriterCapNs;
        if (rawBudgetNs > cap) {
            clampedMapWriter++;
            return cap;
        }
        return rawBudgetNs;
    }

    /**
     * Caps {@code xaero.common.minimap.write.MinimapWriter.onRender} per-frame time budget (offset 769, local 33).
     * Never returns <= 0 when {@code rawBudgetNs > 0}, guaranteeing forward progress every dirty frame.
     */
    public static int capMinimapWriterBudgetNs(int rawBudgetNs) {
        if (!xaeroEnabled) return rawBudgetNs;
        int cap = minimapWriterCapNs;
        if (rawBudgetNs > cap) {
            clampedMinimapWriter++;
            return cap;
        }
        return rawBudgetNs;
    }

    /**
     * Replaces {@code MapProcessor.onRenderProcess} base budget floor (offset 272: {@code ldc2_w 3000000L}).
     */
    public static long mapBaseFloorNs(long stockFloorNs, boolean guiMapOpen) {
        if (!xaeroEnabled || guiMapOpen) return stockFloorNs;
        long floor = mapBaseFloorNs;
        return Math.min(stockFloorNs, floor);
    }

    /**
     * Replaces {@code MapProcessor.onRenderProcess} texture upload floor (offset 296: {@code ldc2_w 1000000L}).
     */
    public static long mapUploadFloorNs(long stockFloorNs, boolean guiMapOpen) {
        if (!xaeroEnabled || guiMapOpen) return stockFloorNs;
        long floor = mapUploadFloorNs;
        if (floor < stockFloorNs) {
            clampedMapUpload++;
            return floor;
        }
        return stockFloorNs;
    }

    /**
     * Replaces {@code RenderSectionManager.updateChunks} upload budget floor (offset 110: {@code ldc2_w 2000000L}).
     * Preserves {@code averageFrameDuration * 0.1f} whenever FPS <= 50.
     */
    public static long sodiumUploadFloorNs(long stockFloorNs) {
        if (!sodiumEnabled) return stockFloorNs;
        long floor = sodiumUploadFloorNs;
        if (floor < stockFloorNs) {
            clampedSodiumFloor++;
            return floor;
        }
        return stockFloorNs;
    }

    public static long clampedMapWriterCount() { return clampedMapWriter; }
    public static long clampedMinimapWriterCount() { return clampedMinimapWriter; }
    public static long clampedMapUploadCount() { return clampedMapUpload; }
    public static long clampedSodiumFloorCount() { return clampedSodiumFloor; }

    public static void resetCounters() {
        clampedMapWriter = 0L;
        clampedMinimapWriter = 0L;
        clampedMapUpload = 0L;
        clampedSodiumFloor = 0L;
    }
}
