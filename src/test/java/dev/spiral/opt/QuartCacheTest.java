package dev.spiral.opt;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class QuartCacheTest {
    @Test public void vanillaBitsAcrossHitsCollisionsReloadAndSeedChanges() throws Throwable {
        var cache = new QuartCache();
        var fast = new QuartCache(true);
        var random = new Random(17);
        for (long seed : new long[]{0,-1,Long.MAX_VALUE,Long.MIN_VALUE,0}) {
            for (int n=0; n<1000; n++) {
                int x=random.nextInt(), y=random.nextInt(), z=random.nextInt();
                for (int i=0; i<8; i++) {
                    if (i==6) QuartCache.reload();
                    int a = i==4 ? x+512 : x;
                    double dx=i*0.25-1, dy=random.nextDouble()-0.5, dz=-dx;
                    double expected=(double) FlightMicro.REFERENCE.invokeExact(seed,a,y,z,dx,dy,dz);
                    assertEquals(Double.doubleToRawLongBits(expected),
                        Double.doubleToRawLongBits(cache.distanceFromOwner(seed,a,y,z,dx,dy,dz)));
                    assertEquals(Double.doubleToRawLongBits(expected),
                        Double.doubleToRawLongBits(fast.distanceFromOwner(seed,a,y,z,dx,dy,dz)));
                }
            }
        }
    }

    @Test public void epochWrapClearsPreviousEntries() throws Exception {
        var cache = new QuartCache(true);
        cache.distanceFromOwner(0, 0, 0, 0, 0, 0, 0);
        cache.distanceFromOwner(0, 1, 0, 0, 0, 0, 0);
        var epoch = QuartCache.class.getDeclaredField("epoch");
        epoch.setAccessible(true);
        epoch.setInt(cache, Integer.MAX_VALUE);
        var slots = QuartCache.class.getDeclaredField("slotEpoch");
        slots.setAccessible(true);
        double wrapped = cache.distanceFromOwner(17, 0, 0, 0, 0, 0, 0);
        assertEquals(1, epoch.getInt(cache));
        assertEquals(0, ((int[]) slots.get(cache))[1]);
        assertEquals(Double.doubleToRawLongBits(new QuartCache().distance(17, 0, 0, 0, 0, 0, 0)),
                Double.doubleToRawLongBits(wrapped));
    }

    @Test public void workerDoesNotOwnCache() throws Exception {
        var cache = new QuartCache();
        var fast = new QuartCache(true);
        var other = new java.util.concurrent.FutureTask<>(() -> {
            assertThrows(AssertionError.class, () -> fast.distance(0, 0, 0, 0, 0, 0, 0));
            return cache.owned() || fast.owned();
        });
        new Thread(other).start();
        assertFalse(other.get());
        assertTrue(cache.owned());
    }

    @Test public void listenerRescansAndRecognizesSubclasses() {
        class Derived extends stepsword.mahoutsukai.entity.Marker {}
        var entities = new ArrayList<>(List.of(new Object()));
        assertTrue(Presence.noMahou(entities));
        entities.set(0,new Derived());
        assertFalse(Presence.noMahou(entities));
        entities.set(0,null);
        assertFalse(Presence.noMahou(entities));
        entities.clear();
        assertTrue(Presence.noMahou(entities));
    }
}
