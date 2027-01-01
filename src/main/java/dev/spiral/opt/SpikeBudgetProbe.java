package dev.spiral.opt;

/** Diagnostic only. Charge nested calls exclusively, in FramePacingPatch.Target order. */
public final class SpikeBudgetProbe {
    public static final long DEFAULT_THRESHOLD_NS = 4_170_000L;
    private static final int[] stack = new int[16];
    private static final long[] elapsed = new long[4];
    private static Thread renderThread;
    private static int depth;
    private static long start, last;

    public static void beginFrame(long now) {
        renderThread = Thread.currentThread();
        start = last = now;
        depth = 0;
        java.util.Arrays.fill(elapsed,0);
    }

    private static void charge(long now) {
        if (depth>0) elapsed[stack[depth-1]] += now-last;
        last = now;
    }

    public static int enter(int site) {
        if (Thread.currentThread()!=renderThread || depth<0) return -1;
        if (depth==stack.length) { depth=-1; return -1; }
        charge(System.nanoTime());
        stack[depth++] = site;
        return depth-1;
    }

    public static void exitTo(int saved) {
        if (Thread.currentThread()!=renderThread || saved<0 || saved>=depth) return;
        charge(System.nanoTime());
        depth=saved;
    }

    public static String endFrame(long now) {
        if (Thread.currentThread()!=renderThread) return null;
        renderThread = null;
        long frame = now-start;
        if (depth!=0 || frame<=DEFAULT_THRESHOLD_NS) return null;
        long other = frame;
        for (long ns : elapsed) other -= ns;
        return "SPIKE ns=" + frame + " mapW=" + elapsed[0] + " miniW=" + elapsed[1]
                + " mapP=" + elapsed[2] + " sodU=" + elapsed[3] + " other=" + other;
    }
}
