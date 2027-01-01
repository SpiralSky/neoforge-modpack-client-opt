package dev.spiral.opt;

import java.awt.Color;
import java.util.*;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;

/** A call is one 256x256 tile or one box query. Include producer and first-use costs. */
public final class StructuralMicro {
    private static final byte[][] tiles = new byte[8][4096*5];
    private static final AsyncMapLight queue = AsyncMapLight.shared();
    private static final Matrix4f view = new Matrix4f().perspective(1.2f,1.7f,.1f,512);
    private static final float[] bounds = new float[512];
    private static volatile long sink;
    private static long checksum;
    private static int hits;
    private static final AsyncMapLight.Draw emit = (x,y,w,c)->
        checksum = 31*checksum + (x+256*y ^ w ^ c.getRGB());

    // MTR 4.1.0-beta.2 lambda$dataUpdated$0 through the draw boundary.
    static void stock(byte[] data, AsyncMapLight.Draw draw) {
        int x=0,y=0;
        for (int p=0; p<data.length; p+=5) {
            Color c = new Color(data[p+1]&255,data[p+2]&255,data[p+3]&255,data[p]&255);
            int left = (data[p+4]&255)+1;
            while (left>0) {
                int width = Math.min(256-x,left);
                if (c.getAlpha()>0) draw.run(x,y,width,c);
                left -= width;
                x += width;
                if (x==256) { x=0; y++; }
            }
        }
    }

    private static double map(boolean fast) {
        checksum=0;
        int applied=0;
        long start = System.nanoTime();
        for (int batch=0; batch<16; batch++) {
            if (fast) for (byte[] tile:tiles) queue.offerTile(tile);
            for (byte[] tile:tiles) {
                var runs = fast ? queue.tile(tile) : null;
                if (runs == null) stock(tile,emit);
                else { runs.draw(emit); applied++; }
            }
        }
        sink=checksum;
        double ns=(System.nanoTime()-start)/128.;
        hits=applied;
        return ns;
    }

    private static double visibility(boolean fast) {
        int visible=0;
        long start=System.nanoTime();
        for (int frame=0; frame<64; frame++) {
            var planes = new FrustumIntersection(view);
            var q = fast ? FrameVisibility.prepare(planes,view,frame,0,0) : null;
            for (int i=0; i<2048; i++) {
                float x = bounds[(i/4+frame)&511];
                if (fast ? FrameVisibility.test(q,planes,x,-1,-50,x+2,1,-48)
                         : planes.testAab(x,-1,-50,x+2,1,-48)) visible++;
            }
        }
        sink=visible;
        return (System.nanoTime()-start)/131072.;
    }

    private static void run(boolean map) {
        long expected=0;
        double[][] arms=new double[4][51];
        for (int i=-16; i<51; i++) {
            for (int j=0; j<4; j++) {
                boolean fast=j==1 || j==2;
                double ns=map ? map(fast) : visibility(fast);
                if (j==0) expected=sink;
                if (sink!=expected || (map && fast && i>=0 && hits!=128))
                    throw new AssertionError("parity or inactive worker");
                if (i>=0) arms[j][i]=ns;
            }
        }
        for (var arm:arms) Arrays.sort(arm);
        double a=arms[0][25],b=arms[1][25],c=arms[2][25],d=arms[3][25];
        double drift=Math.abs(d/a-1);
        System.out.printf(Locale.ROOT,"%s %.6f %.6f %.6f %.6f drift %.4f%% speed %.4fx saved %.6f ms/window%n",
            map?"tile":"visibility",a,b,c,d,100*drift,(a+d)/(b+c),((a+d)-(b+c))*.5*(map?128:131072)/1e6);
        if (drift>=.02) throw new AssertionError("unstable control");
    }

    public static void main(String[] args) {
        Random random = new Random(19);
        for (byte[] tile:tiles) {
            random.nextBytes(tile);
            for (int i=4;i<tile.length;i+=5) tile[i]=15;
        }
        for (int i=0;i<bounds.length;i++) bounds[i]=random.nextFloat()*128-64;
        map(false);
        long expected=sink;
        double cold=map(true);
        if (sink!=expected) throw new AssertionError("first use");
        System.out.printf(Locale.ROOT,"cold %.6f ns/tile, %d/128 async, %d fallback%n",cold,hits,128-hits);
        run(true);
        run(false);
    }
}
