package dev.spiral.opt;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.joml.Matrix4f;
import org.joml.FrustumIntersection;
import org.junit.Test;
import static org.junit.Assert.*;

public class StructuralTest {
    @Test public void tileGenerationAndSaturation() throws Exception {
        var work = new ArrayDeque<Runnable>();
        var q = new AsyncMapLight(1, work::add);
        byte[] tile = {-1,1,2,3,-1, 0,1,2,3,-3, 1,2,3,4,4};
        byte[] old = tile.clone();
        q.offerTile(tile);
        q.offerTile(old);
        tile[0] = 0;
        q.offerTile(tile);
        assertEquals(1, work.size());
        assertNull(q.tile(old));
        work.remove().run();
        assertNull(q.tile(tile));
        var draws = new ArrayList<String>();
        q.tile(old).draw((x,y,w,c)->draws.add(x+" "+y+" "+w+" "+c.getRGB()));
        assertEquals(List.of("0 0 256 -16711165","254 1 2 16909060","0 2 3 16909060"),draws);
        q.offerTile(tile);
        assertNull(q.tile(old));
        work.remove().run();
        assertNotNull(q.tile(tile));
        assertNull(q.tile(new byte[3]));
        assertNull(q.tile(new byte[327685]));
    }

    @Test public void collidingKeysAndSparseMasks() {
        var q = new AsyncMapLight(2,Runnable::run);
        byte[] a = {1,2,3,4,5}, b = a.clone();
        b[1]++;
        q.offerTile(a);
        assertNull(q.tile(b));
        var random = new Random(67);
        for (int t=0; t<1000; t++) {
            long present=random.nextLong(), empty=random.nextLong();
            q.offerLight(present,empty);
            var plan=q.light(present,empty);
            int index=0;
            for (int i=0; i<64; i++) {
                if (((present|empty)&(1L<<i))==0) continue;
                assertEquals(i,plan.section(index));
                assertEquals((present&(1L<<i))!=0,plan.present(index++));
            }
            assertEquals(index,plan.size());
        }
    }

    @Test public void translatedWorkerQueries() throws Exception {
        var m = new Matrix4f();
        var translated = FrameVisibility.translated(m);
        assertTrue(translated.testSphere(0,0,0,1));
        assertTrue(translated.testSphere(0,0,0,1));
        translated.set(m.translation(15,0,0));
        assertFalse(translated.testSphere(0,0,0,1));
        assertFalse(CompletableFuture.supplyAsync(()->translated.testSphere(0,0,0,1)).get());
        assertTrue(FrameVisibility.translated(new Matrix4f()).testSphere(0,0,0,1));
    }

    @Test public void heightsAndMasks() throws Exception {
        var q = new AsyncMapLight(4, Runnable::run);
        long[] values = {Long.MIN_VALUE,42,-1,0};
        q.offerHeights(values);
        var ref = new ByteArrayOutputStream();
        for (long v:values) new DataOutputStream(ref).writeLong(v);
        var out = new ByteArrayOutputStream();
        assertTrue(q.writeHeights(values,new DataOutputStream(out)));
        assertArrayEquals(ref.toByteArray(),out.toByteArray());
        values[3]++;
        assertFalse(q.writeHeights(values,new DataOutputStream(out)));
        q.offerLight(0b10101,0b10110);
        var plan = q.light(21,22);
        assertEquals(4,plan.size());
        assertEquals(0,plan.section(0));
        assertEquals(1,plan.section(1));
        assertFalse(plan.present(1));
        assertTrue(plan.present(2));
        assertEquals(4,plan.section(3));
        assertNull(q.light(21,23));
    }

    @Test public void rejectedWorkerLeavesStockPath() {
        var q = new AsyncMapLight(2, r->{throw new RejectedExecutionException();});
        q.offerLight(1,0);
        assertNull(q.light(1,0));
    }

    @Test public void exactFrustumAndThreadIsolation() throws Exception {
        var m = new Matrix4f();
        var planes = new FrustumIntersection(m);
        var q = FrameVisibility.prepare(planes,m,1,2,3);
        assertTrue(FrameVisibility.test(q,planes,1,0,0,2,1,1));
        assertTrue(FrameVisibility.sodium(FrameVisibility.current(),planes,1,0,0,2,1,1));
        var other = new FrustumIntersection(new Matrix4f().translation(10,0,0));
        assertFalse(FrameVisibility.test(q,other,1,0,0,2,1,1));
        assertTrue(CompletableFuture.supplyAsync(()->FrameVisibility.test(q,planes,1,0,0,2,1,1)).get());
        m.translation(10,0,0);
        planes.set(m);
        var next = FrameVisibility.prepare(planes,m,2,2,3);
        assertTrue(FrameVisibility.snapshot(q).visible(1,2,3,2,3,4));
        assertFalse(FrameVisibility.snapshot(next).visible(1,2,3,2,3,4));
        assertFalse(FrameVisibility.test(next,planes,1,0,0,2,1,1));
        for(float x:new float[]{Float.NaN,Float.NEGATIVE_INFINITY,-11,-10,-9,0,1,Float.POSITIVE_INFINITY})
            assertEquals(planes.testAab(x,0,0,x+1,1,1),FrameVisibility.test(next,planes,x,0,0,x+1,1,1));
    }
}
