package dev.spiral.opt;

import java.nio.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class RetainedSceneTest {
    private static ByteBuffer quad() {
        var b=ByteBuffer.allocate(144).order(ByteOrder.nativeOrder());
        for(int i=0;i<4;i++) b.putFloat(i-2).putFloat(1).putFloat(-2).putInt(0x77ffaa88)
            .putFloat(i*.25f).putFloat(.5f).putInt(0x1234).putInt(0xf000f0).putInt(127);
        return b.flip();
    }
    @Test public void ownedOrderedBytesAndBounds() {
        var scene=new RetainedScene(2,288);
        var q=quad();
        int[] key=new int[32];
        assertEquals(0,scene.add(this,this,key,q));
        q.putInt(12,99);
        assertEquals(1,scene.add(this,q,key,q));
        assertEquals(4,scene.count(0));
        assertEquals(144,scene.start(1));
        assertEquals(quad(),scene.stream(0));
        assertEquals(q,scene.stream(1));
        assertTrue(scene.visible(1,0,(b,i)->b[i]==-2 && b[i+3]==1));
        assertFalse(scene.visible(1,1,(b,i)->false));
        assertEquals(-1,scene.add(q,q,key,q));
    }
    @Test public void poseLightSideIdentityAndReload() {
        var scene=new RetainedScene(2,144);
        int[] key=new int[32];
        scene.add(this,this,key,quad());
        for (int i:new int[]{0,16,25,26,27}) {
            key[i]=1;
            assertEquals(-1,scene.find(this,this,key));
            key[i]=0;
        }
        assertEquals(0,scene.find(this,this,key));
        assertEquals(-1,scene.find(this,key,key));
        assertEquals(-1,scene.add(this,key,key,quad()));
        int old=scene.generation();
        scene.reset();
        assertEquals(-1,scene.find(this,this,key));
        assertEquals(0,scene.add(this,this,key,quad()));
        assertFalse(scene.visible(old,0,null));
    }
    @Test public void rejectPartialAndNonFinite() {
        var scene=new RetainedScene(1,144);
        assertEquals(-1,scene.add(this,this,new int[32],quad().limit(143)));
        assertEquals(-1,scene.add(this,this,new int[32],quad().putFloat(0,Float.NaN)));
        assertEquals(0,scene.bytes());
    }
    @Test public void translatedBatchesRequireExactAttributesAndPositions() {
        var mesh=ByteBuffer.allocate(288).order(ByteOrder.nativeOrder());
        mesh.put(quad()).put(quad()).flip();
        for (int i=144;i<288;i+=36) mesh.putFloat(i,mesh.getFloat(i)+7);
        assertArrayEquals(new float[]{0,0,0,7,0,0},Translations.factor(mesh),0);
        assertNull(Translations.factor(mesh.limit(287)));
        mesh.limit(288);
        for (int i=144;i<288;i++) {
            byte b=mesh.get(i);
            mesh.put(i,(byte)(b^1));
            assertNull(Translations.factor(mesh));
            mesh.put(i,b);
        }
    }
    @Test public void admissionDoesNotAuthorizeReplay() {
        var scene=new RetainedScene(1,144);
        int[] key=new int[32];
        assertFalse(scene.recurring(this,this,key));
        assertTrue(scene.recurring(this,this,key));
        assertEquals(-1,scene.find(this,this,key));
        scene.reset();
        assertFalse(scene.recurring(this,this,key));
    }
    @Test public void fixedRotation() {
        assertTrue(RetainedScene.identity(0,0,0,1));
        assertFalse(RetainedScene.identity(0,.1f,0,1));
    }

    @Test public void rejectCollisionTailAndChangedIndex() {
        var a=quad();
        var b=quad().putInt(48,77);
        var i=ByteBuffer.allocate(12);
        assertEquals(StreamKey.sample(a,i),StreamKey.sample(b,i));
        assertFalse(StreamKey.same(a,i,b,i));
        assertFalse(StreamKey.same(a,i,quad().put(143,(byte)99),i));
        assertFalse(StreamKey.same(a,i,quad(),ByteBuffer.allocate(12).putShort(0,(short)2)));
        assertFalse(StreamKey.same(a,null,quad(),i));
        assertTrue(StreamKey.same(a,i,quad(),i));
    }
    @Test public void scalarTransformKeepsRoundingAndSignedZero() {
        assertFalse(Positions.sameDepth(0f,-0f));
        var random=new java.util.Random(9);
        for (int i=0;i<1000;i++) {
            float x=random.nextFloat(),y=random.nextFloat(),z=random.nextFloat();
            float expected=2.31f*x+(-4.5f*y+(.037f*z-1.03f));
            assertEquals(Float.floatToRawIntBits(expected),
                Float.floatToRawIntBits(Positions.finish(x,y,2.31f,-4.5f,.037f*z-1.03f)));
        }
    }
}
