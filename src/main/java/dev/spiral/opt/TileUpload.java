package dev.spiral.opt;

import java.util.LinkedHashSet;
import java.util.function.Supplier;

/** Client-thread dirty satellite coordinates. Owned by one MapTileProvider. */
public final class TileUpload {
    public interface Owner { void opt$dirty(int x, int z); }
    public static long deferred, consumed;
    static final int LIMIT=256;
    private final LinkedHashSet<Long> dirty=new LinkedHashSet<>();
    private static final ThreadLocal<Object> demand=new ThreadLocal<>();

    private static long key(int x,int z) {
        return ((long)Math.floorDiv(x,256)<<32) | (Math.floorDiv(z,256)&0xffffffffL);
    }

    public void mark(int x,int z) {
        dirty.addLast(key(x,z));
        if (dirty.size()>LIMIT) dirty.removeFirst();
        if (HotCaches.COUNT) deferred++;
    }

    // Scope only the requested tile. Nested clean reads restore native pacing.
    public <T> T read(Object provider,int x,int z,Supplier<T> original) {
        long k=key(x,z);
        boolean pending=dirty.remove(k);
        Object previous=demand.get();
        if (!pending && previous==null) return original.get();
        demand.set(pending ? provider : null);
        try {
            T result=original.get();
            if (pending && HotCaches.COUNT) consumed++;
            return result;
        } catch (RuntimeException | Error failure) {
            if (pending) mark(x,z);
            throw failure;
        } finally {
            if (previous==null) demand.remove();
            else demand.set(previous);
        }
    }

    public static long creation(Object provider,long deadline) {
        return demand.get()==provider ? 0 : deadline;
    }

    public static long generation(long deadline) {
        return demand.get()!=null ? 0 : deadline;
    }
}
