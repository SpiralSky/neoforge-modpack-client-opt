package dev.spiral.opt;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ReferenceLinkedOpenHashMap;
import java.util.*;
import java.util.function.*;
import org.joml.Matrix4f;

/** Fixed fixtures, A1/C1/C2/A2. Consume each callback and every matrix store. */
public final class WaveMicro {
    private static final Int2ObjectOpenHashMap<String> layers = new Int2ObjectOpenHashMap<>();
    private static final Long2ReferenceLinkedOpenHashMap<Stamp> sections = new Long2ReferenceLinkedOpenHashMap<>();
    private record Stamp(long time) {}
    private static final Matrix4f[] inputs = new Matrix4f[256], outputs = new Matrix4f[256];
    private static int total;
    private static volatile int sink;
    private static final BiConsumer<Integer,String> visit = (k,v) -> total += k ^ v.length();
    private static long now;
    private static final Predicate<Stamp> expired = s -> now > s.time + 5_000_000_000L;

    static double measure(int task, boolean fast) {
        int n = switch (task) { case 0 -> 65536; case 1 -> 262144; default -> 1024; };
        long start = System.nanoTime();
        switch (task) {
            case 0 -> {
                for (int i=0; i<n; i++) {
                    if (fast) RenderWork.layers(layers, visit);
                    else synchronized (layers) { layers.forEach(visit::accept); }
                }
                sink = total;
            }
            case 1 -> {
                for (int i=0; i<n; i++) {
                    Matrix4f source = inputs[(i + (i >> 8)) & 255], dest = outputs[i & 255];
                    if (fast) RenderWork.view(dest, source);
                    else dest.identity().mul(source);
                }
                sink = outputs[0].hashCode();
            }
            case 2 -> {
                for (int i=0; i<n; i++) {
                    now++;
                    if (fast) RenderWork.expire(sections.values(), expired);
                    else sections.values().removeIf(expired);
                }
                sink = sections.size();
            }
        }
        return (System.nanoTime()-start)/(double)n;
    }

    public static void main(String[] args) {
        layers.put(Integer.MAX_VALUE, "surface");
        for (int i=0; i<256; i++) {
            inputs[i] = new Matrix4f().rotationY(i*.01f).translate(i,64,-i);
            outputs[i] = new Matrix4f();
        }
        for (int i=0; i<512; i++) sections.putAndMoveToLast(i, new Stamp(i));
        String[] names = {"layers","view","expiry"};
        boolean valid = true;
        for (int task=0; task<3; task++) {
            for (int i=0; i<32; i++) measure(task, i%2==1);
            double[][] times = new double[4][51];
            for (int i=0; i<51; i++)
                for (int j=0; j<4; j++) times[j][i] = measure(task, j==1 || j==2);
            for (var arm : times) Arrays.sort(arm);
            double a=times[0][25], b=times[1][25], c=times[2][25], d=times[3][25];
            double drift = Math.abs(d/a-1);
            System.out.printf(Locale.ROOT,"%s %.6f %.6f %.6f %.6f drift %.4f%%%n",
                    names[task], a,b,c,d,100*drift);
            valid &= drift < .02 && b<a && c<d;
        }
        if (!valid) throw new AssertionError("Unstable control or no paired gain");
    }
}
