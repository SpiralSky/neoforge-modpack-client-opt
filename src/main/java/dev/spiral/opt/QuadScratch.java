package dev.spiral.opt;

import java.util.Arrays;

/** Only borrowed on the render thread by the synchronous BufferBuilder path. */
final class QuadScratch {
    final float[] brightness = new float[4];
    final int[] lights = new int[4];
    private boolean borrowed;

    boolean acquire(int light) {
        if (borrowed) return false;
        borrowed = true;
        Arrays.fill(brightness,1f);
        Arrays.fill(lights,light);
        return true;
    }
    void release() { borrowed = false; }
}
