package dev.spiral.opt;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ReferenceLinkedOpenHashMap;
import java.util.*;
import java.util.function.Predicate;
import org.joml.Matrix4f;
import org.junit.Test;
import static org.junit.Assert.*;

public class RenderWorkTest {
    @Test public void layerOrderAndReplacement() {
        var layers = new Int2ObjectOpenHashMap<String>();
        for (int key : new int[]{Integer.MAX_VALUE, Integer.MAX_VALUE, 0, -4, Integer.MIN_VALUE}) {
            check(layers);
            layers.put(key, "layer" + layers.size());
        }
        check(layers);
        layers.clear();
        layers.put(-4, "cave");
        check(layers);
        layers.clear();
        assertThrows(NullPointerException.class, () -> RenderWork.layers(layers, null));
    }

    private void check(Int2ObjectOpenHashMap<String> layers) {
        List<String> expected = new ArrayList<>(), actual = new ArrayList<>();
        layers.forEach((k,v) -> expected.add(k + v));
        RenderWork.layers(layers, (k,v) -> {
            assertTrue(Thread.holdsLock(layers));
            actual.add(k + v);
        });
        assertEquals(expected, actual);
    }

    @Test public void viewPropertiesAndBits() {
        var expected = new Matrix4f();
        var actual = new Matrix4f();
        for (var source : List.of(new Matrix4f().rotateXYZ(.1f, .2f, .3f),
                new Matrix4f().perspective(1, 1, .1f, 100), new Matrix4f(),
                new Matrix4f().translation(-0f, Float.intBitsToFloat(0x7fc00123), 7))) {
            expected.identity().mul(source);
            RenderWork.view(actual, source);
            assertEquals(expected.properties(), actual.properties());
            float[] a = expected.get(new float[16]), b = actual.get(new float[16]);
            for (int i=0; i<16; i++)
                assertEquals(Float.floatToRawIntBits(a[i]), Float.floatToRawIntBits(b[i]));
        }
        RenderWork.view(actual, actual);
        assertEquals(new Matrix4f(), actual);
    }

    @Test public void expiryWithPromotionsAndInvalidations() {
        var entries = new Long2ReferenceLinkedOpenHashMap<Long>();
        var ref = new LinkedHashMap<Long, Long>(512, .75f, true);
        var random = new Random(18);
        for (long tick=0; tick<3000; tick++) {
            long key = random.nextInt(64);
            if (tick%5 == 0) {
                entries.remove(key);
                ref.remove(key);
            } else {
                if (entries.getAndMoveToLast(key) != null) ref.get(key);
                entries.putAndMoveToLast(key, Long.valueOf(tick));
                ref.put(key, tick);
            }
            long now = tick == 2999 ? 5000 : tick;
            Predicate<Long> expired = stamp -> now > stamp + 20;
            assertEquals(ref.values().removeIf(expired), RenderWork.expire(entries.values(), expired));
            assertEquals(new ArrayList<>(ref.keySet()), new ArrayList<>(entries.keySet()));
            assertEquals(new ArrayList<>(ref.values()), new ArrayList<>(entries.values()));
        }
        assertTrue(entries.isEmpty());
    }
}
