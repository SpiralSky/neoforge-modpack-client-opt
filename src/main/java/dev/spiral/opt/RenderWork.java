package dev.spiral.opt;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import java.util.Objects;
import java.util.function.*;
import org.joml.Matrix4f;

public final class RenderWork {
    private RenderWork() {}

    public static <T> void layers(Int2ObjectMap<T> layers, BiConsumer<Integer,T> action) {
        synchronized (layers) {
            Objects.requireNonNull(action);
            if (layers.isEmpty()) return;
            if (layers.size() == 1) {
                T surface = layers.get(Integer.MAX_VALUE);
                if (surface != null) {
                    if (HotCaches.COUNT) HotCaches.singleLayers++;
                    action.accept(Integer.MAX_VALUE, surface);
                    return;
                }
            }
            layers.forEach(action);
        }
    }

    public static void view(Matrix4f dest, Matrix4f source) {
        // JOML's identity multiplication delegates to set. Preserve aliasing,
        // null failure state and virtual dispatch for nonstandard matrices.
        if (dest == source || source == null || dest.getClass() != Matrix4f.class
                || source.getClass() != Matrix4f.class) {
            dest.identity().mul(source);
        } else {
            if (HotCaches.COUNT) HotCaches.waypointCopies++;
            dest.set(source);
        }
    }

    // Sodium 0.8.15 promotes every acquired section to the tail and stamps
    // it with the latest monotonic cleanup time. Invalidation only deletes.
    public static <T> boolean expire(Iterable<T> ordered, Predicate<? super T> expired) {
        var it = ordered.iterator();
        boolean removed = false;
        while (it.hasNext()) {
            if (!expired.test(it.next())) {
                if (HotCaches.COUNT) HotCaches.expiryStops++;
                break;
            }
            it.remove();
            removed = true;
        }
        return removed;
    }
}
