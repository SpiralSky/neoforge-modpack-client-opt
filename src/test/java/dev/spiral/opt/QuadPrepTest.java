package dev.spiral.opt;

import java.nio.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class QuadPrepTest {
    private static ByteBuffer bytes(int n) {
        return ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder());
    }
    @Test public void boundsKeepEdgesAndUncertainInputs() {
        float[] box={-2,0,0,-1,1,1};
        float[] planes={1,0,0,0};
        assertFalse(RetainedScene.intersects(box,0,planes));
        planes[3]=1;
        assertTrue(RetainedScene.intersects(box,0,planes));
        planes[3]=0;
        box[0]=-100;
        assertTrue(RetainedScene.intersects(box,0,planes));
        box[0]=Float.NaN;
        assertTrue(RetainedScene.intersects(box,0,planes));
    }
    @Test public void reuseRequiresEveryByte() {
        var source=bytes(144);
        var target=bytes(144);
        assertTrue(RetainedScene.unchanged(source,target));
        for (int i:new int[]{0,77,143}) {
            target.put(i,(byte)1);
            assertFalse(RetainedScene.unchanged(source,target));
            target.put(i,(byte)0);
        }
        assertFalse(RetainedScene.unchanged(source,target.limit(143)));
    }
    @Test public void orderedRangesAndBaseInstance() {
        var v=bytes(288);
        for (int i=0;i<288;i++) v.put(i,(byte)i);
        for (int width:new int[]{2,4}) {
            var indices=bytes(12*width);
            for (int i:new int[]{4,5,6,6,7,4,0,1,2,2,3,0})
                if (width==2) indices.putShort((short)i); else indices.putInt(i);
            indices.flip();
            var out=bytes(472);
            assertEquals(2,QuadPrep.prepare(v,indices,width,out,1,432).visible());
            assertEquals(v.slice(144,144),out.slice(144,144));
            assertEquals(v.slice(0,144),out.slice(288,144));
            assertEquals(0,out.getLong(0));
            assertEquals(1,out.getInt(448));
            assertEquals(2,out.getInt(468));
            assertEquals(0,indices.position());
            assertEquals(0,v.position());
            indices.put(6*width,(byte)128);
            assertNull(QuadPrep.prepare(v,indices,width,out,1,432));
        }
    }
    @Test public void distantAndIntersectingQuadsStayInOwnLanes() {
        var v=bytes(432);
        for (int i=0;i<432;i+=36) v.putFloat(i+8,10);
        v.putFloat(152,1).putFloat(296,Float.NaN);
        var out=bytes(472);
        assertEquals(3,QuadPrep.prepare(v,null,0,out,0,432).visible());
        assertEquals(1,out.getInt(436));
        assertEquals(2,out.getInt(456));
        assertEquals(v,out.slice(0,432));
        assertNull(QuadPrep.prepare(v.limit(431),null,0,out,0,432));
    }
    @Test public void splitOnlyCoarseBatches() {
        for (int n:new int[]{2047,2048}) {
            var v=bytes(n*144);
            v.putInt(0,123).putInt(n*144-4,456);
            var out=bytes(n*144+40);
            var r=QuadPrep.prepare(v,null,0,out,0,n*144);
            assertEquals(n,r.visible());
            assertEquals(n>=2048,r.workerNs()>0);
            assertEquals(v,out.slice(0,n*144));
        }
    }
    @Test public void rankMatchesStableReferenceAndClears() {
        var cache=new SortCache();
        assertArrayEquals(new int[]{1,0,2},cache.order(new int[]{4,2,4}));
        assertArrayEquals(new int[]{1,0,2},cache.order(new int[]{5,2,6}));
        assertEquals(1,cache.reused);
        cache.clear();
        assertArrayEquals(new int[]{1,0,2},cache.order(new int[]{4,2,4}));
        assertEquals(1,cache.reused);
        assertNull(cache.order(new int[]{Integer.MIN_VALUE,Integer.MAX_VALUE}));
        assertNull(cache.order(new int[]{1<<30,0}));
        var random=new java.util.Random(7);
        for (int n:new int[]{32,80,81,257,2048,24576}) {
            for (int bits:new int[]{0,1,10,11,20,21,30}) {
                int[] keys=random.ints(n,0,1<<bits).map(x->x-1000000000).toArray();
                int[] expected=java.util.stream.IntStream.range(0,n).boxed()
                    .sorted(java.util.Comparator.comparingInt(x->keys[x])).mapToInt(Integer::intValue).toArray();
                assertArrayEquals(expected,cache.order(keys));
            }
        }
    }
}
