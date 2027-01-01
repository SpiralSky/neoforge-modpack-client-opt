package dev.spiral.opt;

import java.util.*;
import java.util.function.*;

/** Identity-keyed commands retain the original packed vertex buffers, never frame-local state. */
public final class DrawRegistry<Q> {
    public record Batch<Q>(Q[] geometry, int[] tints) {}
    private static final Set<String> MODS = Rewires.MODS;
    private final IdentityHashMap<List<Q>,Batch<Q>> cache = new IdentityHashMap<>();
    private final Set<String> failed = new HashSet<>();
    private final Function<Q,String> namespace;
    private final ToIntFunction<Q> tint;
    private final IntFunction<Q[]> array;
    private int commands;

    public DrawRegistry(Function<Q,String> namespace, ToIntFunction<Q> tint, IntFunction<Q[]> array) {
        this.namespace = namespace;
        this.tint = tint;
        this.array = array;
    }

    public static boolean supports(String id) {
        return MODS.contains(id) && !Settings.INSTANCE.excluded().contains(id);
    }

    public Batch<Q> compile(List<Q> list) {
        if (list.isEmpty() || list.size() > 1024) return null;
        var hit = cache.get(list);
        if (hit != null) return hit;
        // Saturation passes through until reload. Never flush a hot cache for transient models.
        if (commands + list.size() > 8192 || cache.size() >= 1024) return null;
        String type = list.getClass().getName();
        if (!type.startsWith("java.util.ImmutableCollections$List") &&
            !type.equals("com.google.common.collect.RegularImmutableList") &&
            !type.equals("com.google.common.collect.SingletonImmutableList")) return null;
        String id = null;
        try {
            id = namespace.apply(list.getFirst());
            if (id == null || failed.contains(id) || !supports(id)) return null;
            for (int i=1; i<list.size(); i++)
                if (!id.equals(namespace.apply(list.get(i)))) return null;
            Q[] quads = list.toArray(array);
            int[] tints = new int[quads.length];
            for (int i=0; i<quads.length; i++) {
                tints[i] = tint.applyAsInt(quads[i]);
            }
            var batch = new Batch<>(quads,tints);
            cache.put(list,batch);
            commands += quads.length;
            return batch;
        } catch (RuntimeException | LinkageError unsupported) {
            if (id != null) failed.add(id);
            return null;
        }
    }

    private void clearBuffers() { cache.clear(); commands = 0; }
    public void clear() { clearBuffers(); failed.clear(); }
}
