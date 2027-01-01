package dev.spiral.opt;

/** One per BiomeManager. Only the creating thread can touch the arrays.
 * Cache the pure random displacement, never the biome, winning corner or world.
 * Resource reloads with unchanged seed cannot affect these constants. */
public final class QuartCache {
    private static final int SIZE = 512;
    private final Thread owner = Thread.currentThread();
    private final int[] xs = new int[SIZE], ys = new int[SIZE], zs = new int[SIZE];
    private final double[] offsets = new double[SIZE * 3];
    private final boolean[] valid;
    private final int[] slotEpoch;
    private int epoch = 1;

    public QuartCache() { this(false); }

    QuartCache(boolean fast) {
        valid = fast ? null : new boolean[SIZE];
        slotEpoch = fast ? new int[SIZE] : null;
    }

    public static QuartCache configured() {
        return new QuartCache(Adapters.flag("quartCacheFastPath"));
    }

    private long seed;
    // Reload apply and lookups both run on the render thread.
    private static long generation;
    private long seen;
    public static void reload() { generation++; }

    private static long next(long state, long salt) {
        return state * (state * 6364136223846793005L + 1442695040888963407L) + salt;
    }

    private static double fiddle(long state) {
        return (((state >> 24) & 1023) / 1024.0 - 0.5) * 0.9;
    }

    public boolean owned() { return Thread.currentThread() == owner; }

    public double distance(long worldSeed, int x, int y, int z, double dx, double dy, double dz) {
        assert owned();
        return computeDistance(worldSeed, x, y, z, dx, dy, dz);
    }

    /** Caller must first establish ownership and use vanilla on other threads. */
    public double distanceFromOwner(long worldSeed, int x, int y, int z, double dx, double dy, double dz) {
        if (slotEpoch == null) return distance(worldSeed, x, y, z, dx, dy, dz);
        if (HotCaches.COUNT) HotCaches.quartFastLookups++;
        return computeDistance(worldSeed, x, y, z, dx, dy, dz);
    }

    private double computeDistance(long worldSeed, int x, int y, int z, double dx, double dy, double dz) {
        if (seed != worldSeed || seen != generation) {
            seen = generation;
            if (slotEpoch == null) java.util.Arrays.fill(valid, false);
            else if (epoch == Integer.MAX_VALUE) {
                java.util.Arrays.fill(slotEpoch, 0);
                epoch = 1;
            } else epoch++;
            seed = worldSeed;
        }
        int i = (x & 7) | ((y & 7) << 3) | ((z & 7) << 6);
        int p = i*3;
        boolean present = slotEpoch == null ? valid[i] : slotEpoch[i] == epoch;
        if (!present || xs[i] != x || ys[i] != y || zs[i] != z) {
            long a = next(next(next(seed, x), y), z);
            long b = next(next(next(a, x), y), z);
            long c = next(b, seed);
            offsets[p] = fiddle(b);
            offsets[p+1] = fiddle(c);
            offsets[p+2] = fiddle(next(c, seed));
            xs[i] = x;
            ys[i] = y;
            zs[i] = z;
            if (slotEpoch == null) valid[i] = true;
            else slotEpoch[i] = epoch;
        }
        else if (HotCaches.COUNT) HotCaches.cornerHits++;
        dx += offsets[p];
        dy += offsets[p+1];
        dz += offsets[p+2];
        return dz*dz + dy*dy + dx*dx;
    }
}
