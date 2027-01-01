package dev.spiral.opt;

import xaero.map.misc.ConsistentBitArray;

/** Only the two fixed-size height arrays created by RegionTexture use this storage. */
public final class LazyXaeroHeights extends ConsistentBitArray {
    private static final long[] EMPTY = new long[1024];

    public LazyXaeroHeights() {
        super(13, 4096, EMPTY);
    }

    @Override public long[] getData() {
        long[] data = super.getData();
        return data == EMPTY ? allocate() : data;
    }

    @Override public void set(int index, int value) {
        getData();
        super.set(index, value);
    }

    @Override public synchronized void setData(long[] data) {
        super.setData(data);
    }

    private synchronized long[] allocate() {
        long[] data = super.getData();
        if (data == EMPTY) {
            data = new long[EMPTY.length];
            super.setData(data);
        }
        return data;
    }
}
