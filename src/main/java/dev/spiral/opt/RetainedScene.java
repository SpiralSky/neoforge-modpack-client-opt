package dev.spiral.opt;

import java.nio.*;
import java.util.Arrays;

/** A bounded append-only page of final, interleaved quad streams. Each slot
 * belongs to one generation. Selection never changes submission order. */
final class RetainedScene {
    static final int STRIDE = 36, WORDS = 32;
    static boolean identity(float x,float y,float z,float w) { return x==0 && y==0 && z==0 && w==1; }
    interface Visibility { boolean accepts(float[] bounds, int offset); }
    private final Object[] assets, materials;
    private final int[] keys, starts, counts;
    private final float[] bounds;
    private final ByteBuffer[] streams;
    private final int limit;
    private final int[] buckets, next;
    private int bucket(Object asset,Object material,int[] key) {
        int h=System.identityHashCode(asset)*31+System.identityHashCode(material);
        for (int i=0;i<WORDS;i++) h=h*31+key[i];
        return (h^(h>>>16)) & (buckets.length-1);
    }
    // A fingerprint only permits capture. A collision can never authorize replay.
    private final int[] recent=new int[65536];
    boolean recurring(Object asset,Object material,int[] key) {
        int hash=System.identityHashCode(asset)*31+System.identityHashCode(material);
        hash=31*hash+Arrays.hashCode(key);
        int i=(hash^(hash>>>16))&65535;
        int previous=recent[i];
        recent[i]=hash;
        return previous==hash;
    }
    private int slots, used, generation = 1;

    RetainedScene(int capacity, int bytes) {
        assets = new Object[capacity];
        materials = new Object[capacity];
        keys = new int[capacity*WORDS];
        starts = new int[capacity];
        counts = new int[capacity];
        bounds = new float[capacity*6];
        limit=bytes;
        streams=new ByteBuffer[capacity];
        buckets=new int[Integer.highestOneBit(capacity)*2];
        next=new int[capacity];
    }

    int find(Object asset,Object material,int[] key) {
        for (int i=buckets[bucket(asset,material,key)]-1;i>=0;i=next[i]-1)
            if (assets[i]==asset && materials[i]==material &&
                Arrays.equals(keys,i*WORDS,(i+1)*WORDS,key,0,WORDS)) return i;
        return -1;
    }

    int add(Object asset,Object material,int[] key,ByteBuffer vertices) {
        int n = vertices.remaining();
        if (slots==assets.length || n==0 || n%(4*STRIDE)!=0 || n>limit-used) return -1;
        int base = slots*6;
        for (int i=0;i<n;i+=STRIDE) for (int j=0;j<3;j++) {
            float f = vertices.getFloat(vertices.position()+i+4*j);
            if (!Float.isFinite(f)) return -1;
            bounds[base+j] = i==0 ? f : Math.min(bounds[base+j],f);
            bounds[base+3+j] = i==0 ? f : Math.max(bounds[base+3+j],f);
        }
        streams[slots]=ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())
            .put(0,vertices,vertices.position(),n);
        int bucket=bucket(asset,material,key);
        next[slots]=buckets[bucket];
        buckets[bucket]=slots+1;
        starts[slots]=used;
        counts[slots]=n/STRIDE;
        used+=n;
        assets[slots]=asset;
        materials[slots]=material;
        System.arraycopy(key,0,keys,slots*WORDS,WORDS);
        return slots++;
    }

    static boolean unchanged(ByteBuffer source,ByteBuffer destination) {
        return source.mismatch(destination)==-1;
    }

    // Captured positions already include the producer pose. Check the most
    // positive corner for each normalized plane. Keep uncertain ranges.
    static boolean intersects(float[] b,int i,float[] planes) {
        for (int j=i;j<i+3;j++)
            if (!(b[j]>=-512 && b[j+3]<=512 && b[j]<=b[j+3] && b[j+3]-b[j]<=8)) return true;
        for (int p=0;p<planes.length;p+=4) {
            float x=planes[p],y=planes[p+1],z=planes[p+2];
            double distance=(double)x*b[i+(x<0?0:3)]+(double)y*b[i+(y<0?1:4)]
                +(double)z*b[i+(z<0?2:5)]+planes[p+3];
            if (Double.isFinite(distance) && distance<-.05) return false;
        }
        return true;
    }
    boolean intersects(int slot,float[] planes) { return intersects(bounds,slot*6,planes); }

    boolean visible(int epoch,int slot,Visibility filter) {
        return epoch==generation && slot>=0 && slot<slots &&
            (filter==null || filter.accepts(bounds,slot*6));
    }
    ByteBuffer stream(int slot) { return streams[slot]; }

    int generation() { return generation; }
    int start(int slot) { return starts[slot]; }
    int count(int slot) { return counts[slot]; }
    int bytes() { return used; }
    void reset() {
        Arrays.fill(assets,null);
        Arrays.fill(materials,null);
        Arrays.fill(streams,null);
        Arrays.fill(buckets,0);
        Arrays.fill(recent,0);
        slots=used=0;
        generation++;
    }
}
