package dev.spiral.opt;

import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.phys.Vec3;

/** Only for the verified RGB24 sky fetcher. Never retain a manager or reuse a sample. */
public final class CubicSamplerFast {
    private static final double[] GAUSSIAN_SAMPLE_KERNEL = {0,1,4,6,4,1,0};
    private static final ThreadLocal<double[]> OUTPUT = ThreadLocal.withInitial(() -> new double[3]);
    private static final Rgb24Fetcher<BiomeManager> SKY =
        (manager,x,y,z) -> manager.getNoiseBiomeAtQuart(x,y,z).value().getSkyColor();

    @FunctionalInterface
    public interface Rgb24Fetcher<T> {
        int fetchRgb24(T source, int x, int y, int z);
    }

    // The patched caller consumes all three channels immediately. Even nested
    // fetches finish before the outer invocation writes its three accumulators.
    public static double[] sky(Vec3 point, BiomeManager manager) {
        if (HotCaches.COUNT) HotCaches.skySamples++;
        return sampleRgb24ExactDiv(point.x(), point.y(), point.z(), manager, SKY, OUTPUT.get());
    }

    public static <T> double[] sampleRgb24ExactDiv(double px, double py, double pz, T source, Rgb24Fetcher<T> fetcher, double[] out) {
        int baseX = floorInt(px);
        int baseY = floorInt(py);
        int baseZ = floorInt(pz);
        double fx = px - (double) baseX;
        double fy = py - (double) baseY;
        double fz = pz - (double) baseZ;

        double accX = 0.0;
        double accY = 0.0;
        double accZ = 0.0;
        double weightSum = 0.0;

        for (int i = 0; i < 6; ++i) {
            double wx = lerp(fx, GAUSSIAN_SAMPLE_KERNEL[i + 1], GAUSSIAN_SAMPLE_KERNEL[i]);
            int sx = baseX - 2 + i;
            for (int j = 0; j < 6; ++j) {
                double wy = lerp(fy, GAUSSIAN_SAMPLE_KERNEL[j + 1], GAUSSIAN_SAMPLE_KERNEL[j]);
                int sy = baseY - 2 + j;
                for (int k = 0; k < 6; ++k) {
                    double wz = lerp(fz, GAUSSIAN_SAMPLE_KERNEL[k + 1], GAUSSIAN_SAMPLE_KERNEL[k]);
                    int sz = baseZ - 2 + k;
                    double w = wx * wy * wz;
                    weightSum += w;

                    int rgb = fetcher.fetchRgb24(source, sx, sy, sz);
                    double r = (double) (rgb >> 16 & 255) / 255.0;
                    double g = (double) (rgb >> 8 & 255) / 255.0;
                    double b = (double) (rgb & 255) / 255.0;

                    accX += r * w;
                    accY += g * w;
                    accZ += b * w;
                }
            }
        }

        double invWeight = 1.0 / weightSum;
        out[0] = accX * invWeight;
        out[1] = accY * invWeight;
        out[2] = accZ * invWeight;
        return out;
    }

    private static double lerp(double delta, double start, double end) {
        return start + delta * (end - start);
    }

    private static int floorInt(double value) {
        int i = (int) value;
        return value < (double) i ? i - 1 : i;
    }
}
