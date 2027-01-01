package dev.spiral.opt;

import java.awt.Color;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;

/** Content-addressed preparation. No worker ever owns a live client object. */
public final class AsyncMapLight {
    private static final int LIMIT = 16;
    private static final class Holder {
        static final AsyncMapLight INSTANCE = new AsyncMapLight(LIMIT,
            new ThreadPoolExecutor(0,1,10,TimeUnit.SECONDS,new ArrayBlockingQueue<>(LIMIT),
                Thread.ofPlatform().daemon().inheritInheritableThreadLocals(false)
                    .name("iliek-map-light").factory()));
    }
    public static AsyncMapLight shared() { return Holder.INSTANCE; }

    private final int limit;
    private final Executor worker;
    private final LinkedHashMap<Input,Slot> entries = new LinkedHashMap<>(16,.75f,true);
    private static final class Slot { volatile Object result; }

    AsyncMapLight(int limit, Executor worker) {
        this.limit = limit;
        this.worker = worker;
    }

    // Lookups may borrow live arrays. Only private copies become keys or tasks.
    private sealed interface Input {
        Input freeze();
        Object prepare();
    }
    private record Height(long[] words) implements Input {
        public Height freeze() { return new Height(words.clone()); }
        public int hashCode() { return Arrays.hashCode(words); }
        public boolean equals(Object o) { return o instanceof Height h && Arrays.equals(words,h.words); }
        public byte[] prepare() {
            var buffer = ByteBuffer.allocate(words.length*8);
            buffer.asLongBuffer().put(words);
            return buffer.array();
        }
    }
    private record Tile(byte[] data) implements Input {
        public Tile freeze() { return new Tile(data.clone()); }
        public int hashCode() { // Short hash only selects a bucket. Equality still compares every byte.
            int n=data.length;
            return n==0 ? 0 : ((n*31+data[0])*31+data[n/2])*31+data[n-2]; }
        public boolean equals(Object o) { return o instanceof Tile t && Arrays.equals(data,t.data); }
        public Runs prepare() { return new Runs(data); }
    }
    private record Masks(long present,long empty) implements Input {
        public Masks freeze() { return this; }
        public Light prepare() { return new Light(present,empty); }
    }

    private synchronized Object ready(Input key) {
        Slot slot = entries.get(key);
        return slot == null ? null : slot.result;
    }

    private synchronized void offer(Input input) {
        if (entries.get(input) != null) return;
        if (entries.size() == limit) {
            // Never evict unfinished work and then enqueue it again.
            var it = entries.values().iterator();
            while (it.hasNext()) {
                if (it.next().result != null) { it.remove(); break; }
            }
            if (entries.size() == limit) return;
        }
        Input snapshot = input.freeze();
        Slot slot = new Slot();
        entries.put(snapshot,slot);
        try {
            worker.execute(() -> {
                try { slot.result = snapshot.prepare(); }
                finally {
                    if (slot.result == null) synchronized (this) { entries.remove(snapshot,slot); }
                }
            });
        } catch (RejectedExecutionException unavailable) {
            entries.remove(snapshot,slot);
        }
    }

    public void offerHeights(long[] data) {
        if (data != null && data.length <= 4096) offer(new Height(data));
    }
    public boolean writeHeights(long[] data, DataOutputStream stream) throws IOException {
        if (data == null || data.length > 4096) return false;
        byte[] bytes = (byte[]) ready(new Height(data));
        if (bytes == null) return false;
        stream.write(bytes,0,bytes.length);
        if (HotCaches.COUNT) HotCaches.Structural.hit(1);
        return true;
    }

    public void offerLight(long present,long empty) { offer(new Masks(present,empty)); }
    public Light light(long present,long empty) { return (Light)ready(new Masks(present,empty)); }
    public static final class Light {
        private final byte[] sections;
        private final long present;
        private Light(long present,long empty) {
            this.present = present;
            long bits = present | empty;
            sections = new byte[Long.bitCount(bits)];
            for (int i=0; bits!=0; bits &= bits-1)
                sections[i++] = (byte)Long.numberOfTrailingZeros(bits);
        }
        public int size() { return sections.length; }
        public int section(int i) { return sections[i]; }
        public boolean present(int i) { return (present & (1L << sections[i])) != 0; }
    }

    private static boolean supported(byte[] data) {
        return data != null && data.length <= 65536*5 && data.length%5 == 0;
    }
    public void offerTile(byte[] data) { if (supported(data)) offer(new Tile(data)); }
    public Runs tile(byte[] data) { return supported(data) ? (Runs)ready(new Tile(data)) : null; }

    @FunctionalInterface public interface Draw { void run(int x,int y,int width,Color color); }
    public static final class Runs {
        // One run spans at most two rows. Split before publication, never during draw.
        private final int[] spans;
        private final Color[] colors;
        private final int size;
        private Runs(byte[] data) {
            int capacity = data.length/5*2;
            spans = new int[capacity];
            colors = new Color[capacity];
            int pos=0, n=0;
            for (int p=0; p<data.length; p+=5) {
                int argb = data[p]<<24 | (data[p+1]&255)<<16 | (data[p+2]&255)<<8 | data[p+3]&255;
                int end = pos+(data[p+4]&255)+1;
                if (argb>>>24 != 0) {
                    Color color = new Color(argb,true);
                    while (pos<end) {
                        int width = Math.min(256-(pos&255),end-pos);
                        spans[n] = pos<<8 | (width-1);
                        colors[n++] = color;
                        pos += width;
                    }
                }
                pos=end;
            }
            size=n;
        }
        public void draw(Draw draw) {
            for (int i=0; i<size; i++) {
                int span=spans[i];
                draw.run((span>>>8)&255,span>>>16,(span&255)+1,colors[i]);
            }
        }
    }
}
