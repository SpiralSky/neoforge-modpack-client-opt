package dev.spiral.opt.kitd;

import java.util.Arrays;

/**
 * Opt-in, zero-allocation, ATHROW-safe exclusive phase timer and tick-catchup probe
 * for isolating the uninstrumented 94.87% residual observed in R5DTC1 and the
 * Minecraft.tick / GameRenderer.render tail stacks observed in D346.
 *
 * <p>Fixes two defects in legacy {@code SpikeBudgetProbe}:
 * <ol>
 *   <li>Records a saved stack depth on {@link #enter(int, long)} so {@link #exitTo(int, long)} restores
 *       nesting even when an instrumented method exits via {@code ATHROW}.</li>
 *   <li>Buffers slow-frame records in a pre-allocated primitive ring buffer instead of calling
 *       {@code System.out.println} synchronously on the render thread inside {@code runTick}.</li>
 * </ol>
 *
 * <p>Default off; render-thread only. No gameplay or rendering side effects.
 */
public final class TailPhaseProbe {
    public static final int MAX_SITES = 26;
    public static final int MAX_DEPTH = 32;
    public static final long DEFAULT_THRESHOLD_NS = 4_170_000L;

    public static final int SITE_MAP_WRITER = 0;
    public static final int SITE_MINIMAP_WRITER = 1;
    public static final int SITE_MAP_PROCESSOR = 2;
    public static final int SITE_SODIUM_UPDATE = 3;
    public static final int SITE_MC_TICK = 4;
    public static final int SITE_GAME_RENDER = 5;
    public static final int SITE_LEVEL_RENDER = 6;
    public static final int SITE_SODIUM_DRAW_LAYER = 7;
    public static final int SITE_VEIL_STAGE_END = 8;
    public static final int SITE_VEIL_GET_SHADER = 9;
    public static final int SITE_PLAYER_INFO = 10;
    public static final int SITE_REGISTRY_CONTAINS = 11;
    public static final int SITE_SWAP_BUFFERS = 12;
    public static final int SITE_TICK_VISIBLE = 13;

    private final int[] stack = new int[MAX_DEPTH];
    private final long[] elapsed = new long[MAX_SITES];
    private final long thresholdNs;
    private final int ringMask;

    // Pre-allocated ring buffer of slow frames (zero steady-state allocation).
    private final long[] ringStartNs;
    private final long[] ringTotalNs;
    private final int[] ringTickCount;
    private final long[][] ringSiteNs;
    private int ringHead;
    private int ringCount;
    private long droppedFrames;
    private long overflowDepthCount;
    private long mismatchExitCount;

    private Thread renderThread;
    private int depth;
    private boolean frameCorrupted;
    private long frameStartNs;
    private long lastNs;
    private int ticksThisFrame;

    public TailPhaseProbe(long thresholdNs, int ringCapacityPowerOfTwo) {
        if (thresholdNs < 0) {
            throw new IllegalArgumentException("thresholdNs must be >= 0");
        }
        if (ringCapacityPowerOfTwo <= 0 || (ringCapacityPowerOfTwo & (ringCapacityPowerOfTwo - 1)) != 0) {
            throw new IllegalArgumentException("ringCapacityPowerOfTwo must be a positive power of 2");
        }
        this.thresholdNs = thresholdNs;
        this.ringMask = ringCapacityPowerOfTwo - 1;
        this.ringStartNs = new long[ringCapacityPowerOfTwo];
        this.ringTotalNs = new long[ringCapacityPowerOfTwo];
        this.ringTickCount = new int[ringCapacityPowerOfTwo];
        this.ringSiteNs = new long[ringCapacityPowerOfTwo][MAX_SITES];
    }

    public TailPhaseProbe() {
        this(DEFAULT_THRESHOLD_NS, 256);
    }

    /** Begin timing a top-level {@code runTick(Z)V} frame on the current thread. */
    public void beginFrame(long nowNs) {
        renderThread = Thread.currentThread();
        frameStartNs = nowNs;
        lastNs = nowNs;
        depth = 0;
        frameCorrupted = false;
        ticksThisFrame = 0;
        Arrays.fill(elapsed, 0L);
    }

    private void charge(long nowNs) {
        if (depth > 0 && nowNs > lastNs) {
            int active = stack[depth - 1];
            elapsed[active] += (nowNs - lastNs);
        }
        lastNs = nowNs;
    }

    /**
     * Push an instrumented site onto the exclusive timer stack.
     *
     * @return the saved depth token to pass to {@link #exitTo(int, long)} (including from {@code finally}/{@code ATHROW});
     *         returns {@code -1} if ignored (off-thread, invalid site, or stack overflow).
     */
    public int enter(int site, long nowNs) {
        if (Thread.currentThread() != renderThread || frameCorrupted || site < 0 || site >= MAX_SITES) {
            return -1;
        }
        // Shared methods (especially shouldRender) also run outside world drawing.
        if (site > SITE_TICK_VISIBLE) {
            int i = depth - 1;
            while (i >= 0 && stack[i] != SITE_GAME_RENDER && stack[i] != SITE_LEVEL_RENDER) i--;
            if (i < 0) return -1;
        }
        if (depth >= MAX_DEPTH) {
            frameCorrupted = true;
            overflowDepthCount++;
            return -1;
        }
        charge(nowNs);
        int savedDepth = depth;
        stack[depth++] = site;
        if (site == SITE_MC_TICK) {
            ticksThisFrame++;
        }
        return savedDepth;
    }

    /**
     * ATHROW-safe exit: unwinds back to {@code savedDepth} so an uncaught exception
     * inside a callee cannot permanently corrupt nesting for the remainder of the frame.
     */
    public void exitTo(int savedDepth, long nowNs) {
        if (Thread.currentThread() != renderThread || savedDepth < 0 || frameCorrupted) {
            return;
        }
        if (savedDepth >= depth) {
            mismatchExitCount++;
            return;
        }
        charge(nowNs);
        depth = savedDepth;
    }

    /**
     * Finish the frame. Returns {@code true} if the frame exceeded {@code thresholdNs}
     * and was recorded cleanly in the ring buffer (never writes to stdout).
     */
    public boolean endFrame(long nowNs) {
        if (Thread.currentThread() != renderThread) {
            return false;
        }
        boolean ok = !frameCorrupted && depth == 0;
        if (!ok) {
            renderThread = null;
            return false;
        }
        charge(nowNs);
        renderThread = null;
        long total = nowNs - frameStartNs;
        if (total <= thresholdNs) {
            return false;
        }
        int slot = ringHead;
        ringHead = (ringHead + 1) & ringMask;
        if (ringCount < ringStartNs.length) {
            ringCount++;
        } else {
            droppedFrames++;
        }
        ringStartNs[slot] = frameStartNs;
        ringTotalNs[slot] = total;
        ringTickCount[slot] = ticksThisFrame;
        System.arraycopy(elapsed, 0, ringSiteNs[slot], 0, MAX_SITES);
        return true;
    }

    public int bufferedCount() {
        return ringCount;
    }

    public long droppedFrames() {
        return droppedFrames;
    }

    public long overflowDepthCount() {
        return overflowDepthCount;
    }

    public long mismatchExitCount() {
        return mismatchExitCount;
    }

    /** Immutable snapshot record drained outside the hot render loop. */
    public static final class Sample {
        public final long startNs;
        public final long totalNs;
        public final int tickCount;
        public final long[] siteNs;

        Sample(long startNs, long totalNs, int tickCount, long[] siteNs) {
            this.startNs = startNs;
            this.totalNs = totalNs;
            this.tickCount = tickCount;
            this.siteNs = siteNs;
        }

        public long residualNs() {
            long sum = 0L;
            for (long v : siteNs) {
                sum += v;
            }
            return totalNs - sum;
        }
    }

    /** Drain buffered slow frames in chronological order (call only on shutdown or off-frame snapshot). */
    public Sample[] drain() {
        int n = ringCount;
        Sample[] out = new Sample[n];
        int cap = ringStartNs.length;
        int oldest = (ringHead - n + cap) & ringMask;
        for (int i = 0; i < n; i++) {
            int idx = (oldest + i) & ringMask;
            out[i] = new Sample(
                ringStartNs[idx],
                ringTotalNs[idx],
                ringTickCount[idx],
                ringSiteNs[idx].clone()
            );
        }
        ringCount = 0;
        ringHead = 0;
        return out;
    }
}
