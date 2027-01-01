package dev.spiral.opt;

import dev.spiral.opt.kitd.TailPhaseProbe;
import java.util.Arrays;

/** Called directly by transformed code. Only close() formats or prints samples. */
public final class TailRuntime {
    static final TailPhaseProbe PROBE = new TailPhaseProbe();

    public static void begin() { PROBE.beginFrame(System.nanoTime()); }
    public static void end() { PROBE.endFrame(System.nanoTime()); }
    public static int enter(int site) { return PROBE.enter(site, System.nanoTime()); }
    public static void exitTo(int saved) { PROBE.exitTo(saved, System.nanoTime()); }

    public static void swap(long window) {
        int saved = enter(TailPhaseProbe.SITE_SWAP_BUFFERS);
        try {
            org.lwjgl.glfw.GLFW.glfwSwapBuffers(window);
        } finally {
            exitTo(saved);
        }
    }

    public static void close() {
        for (var sample : PROBE.drain())
            System.out.println("OPT TAIL startNs=" + sample.startNs + " totalNs=" + sample.totalNs
                    + " ticksThisFrame=" + sample.tickCount + " residualNs=" + sample.residualNs()
                    + " siteNs=" + Arrays.toString(sample.siteNs));
        System.out.println("OPT TAIL dropped=" + PROBE.droppedFrames() + " overflow="
                + PROBE.overflowDepthCount() + " mismatch=" + PROBE.mismatchExitCount());
    }
}
