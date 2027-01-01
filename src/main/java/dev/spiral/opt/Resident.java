package dev.spiral.opt;

import com.mojang.blaze3d.vertex.*;
import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL;

/** One original upload is one cut. No pending Iris tokens. Bind through
 * VertexBuffer so the immediate uploader invalidates its VAO cache. */
final class Resident {
    private final int limit;
    private final Entry[] entries;
    Resident(int capacity,int limit) {
        entries=new Entry[capacity];
        this.limit=limit;
    }
    private int size, bytes;
    private final Entry[] buckets=new Entry[1024];
    private final int[] recent=new int[8192];
    long lookups, probes, compared, copied, lookupNs, fallbackLookups, matched;
    int bytes() { return bytes; }
    private Object context;
    long hits, uploads, misses, nanos;
    private static final class Entry {
        final MeshData.DrawState state;
        final ByteBuffer vertices, indices;
        VertexBuffer buffer;
        Entry next;
        int fingerprint;
        final InstancePages.Saved saved=new InstancePages.Saved();
        Entry(MeshData.DrawState state,ByteBuffer v,ByteBuffer i) {
            this.state=state;
            vertices=ByteBuffer.allocate(v.remaining()).put(0,v,v.position(),v.remaining());
            indices=i==null ? null : ByteBuffer.allocate(i.remaining()).put(0,i,i.position(),i.remaining());
        }
        boolean same(MeshData.DrawState s,ByteBuffer v,ByteBuffer i) {
            return state.equals(s) && StreamKey.same(vertices,indices,v,i);
        }
    }

    VertexBuffer submit(MeshData mesh) {
        var state=mesh.drawState();
        if ((state.format()!=DefaultVertexFormat.NEW_ENTITY && state.format()!=DefaultVertexFormat.BLOCK)
                || state.mode()!=VertexFormat.Mode.QUADS
                || state.vertexCount()<128 || state.vertexCount()%4!=0) return null;
        long start=System.nanoTime();
        try {
            fallbackLookups++;
            Entry e=lookup(mesh);
            if (e==null) return null;
            if (e.buffer==null) {
                // Publish only on the second identical stream. upload consumes mesh.
                var gpu=new VertexBuffer(VertexBuffer.Usage.STATIC);
                gpu.bind();
                gpu.upload(mesh);
                e.buffer=gpu;
                uploads++;
            } else {
                if (e.buffer.isInvalid()) return null;
                e.buffer.bind();
                mesh.close();
                hits++;
            }
            return e.buffer;
        } finally { nanos+=System.nanoTime()-start; }
    }

    InstancePages.Saved cached(MeshData mesh) {
        Entry e=lookup(mesh);
        return e==null ? null : e.saved;
    }

    private Entry lookup(MeshData mesh) {
        long start=System.nanoTime();
        lookups++;
        try { return search(mesh); }
        finally { lookupNs+=System.nanoTime()-start; }
    }

    private Entry search(MeshData mesh) {
        Object current=GL.getCapabilities();
        if (current!=context) {
            clear();
            context=current;
        }
        var state=mesh.drawState();
        var v=mesh.vertexBuffer();
        var i=mesh.indexBuffer();
        int n=v.remaining()+(i==null ? 0 : i.remaining());
        int hash=StreamKey.sample(v,i),bucket=hash&1023;
        for (Entry e=buckets[bucket];e!=null;e=e.next) {
            probes++;
            if (e.fingerprint!=hash) continue;
            if (e.same(state,v,i)) { compared+=n; matched++; return e; }
        }
        // Don't let single-use animated streams fill the cache during world entry.
        int slot=hash&(recent.length-1);
        boolean repeated=recent[slot]==hash;
        recent[slot]=hash;
        if (repeated && size<entries.length && n<=limit-bytes) {
            Entry entry=new Entry(state,v,i);
            copied+=n;
            entry.fingerprint=hash;
            entry.next=buckets[bucket];
            buckets[bucket]=entries[size++]=entry;
            bytes+=n;
        }
        misses++;
        return null;
    }

    int gpuBytes() {
        int n=0;
        for (int i=0;i<size;i++) {
            Entry e=entries[i];
            if (e.buffer!=null) n+=e.vertices.capacity()+(e.indices==null ? 0 : e.indices.capacity());
        }
        return n;
    }

    void clear() {
        for (int i=0;i<size;i++) {
            VertexBuffer gpu=entries[i].buffer;
            if (gpu!=null && context==GL.getCapabilities()) gpu.close();
            entries[i]=null;
        }
        InstancePages.clear();
        java.util.Arrays.fill(buckets,null);
        java.util.Arrays.fill(recent,0);
        size=bytes=0;
    }
}
