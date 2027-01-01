package dev.spiral.opt;

import xaero.map.region.*;
import xaero.map.region.texture.LeafRegionTexture;

/** Linked only from the enabled, transformed Xaero classes. */
public final class RegionLoop {
    private static long next;
    public static void report() {
        if (!HotCaches.COUNT) return;
        long now = System.currentTimeMillis();
        if (now < next) return;
        next = now + 500;
        System.out.println("OPT pacing " + now + " " + FramePacing.clampedMapWriterCount() + " "
                + FramePacing.clampedMinimapWriterCount() + " " + FramePacing.clampedMapUploadCount()
                + " " + FramePacing.clampedSodiumFloorCount());
        System.out.println("OPT veto " + now + " " + MinimapFboCache.vetoes);
        System.out.println("OPT region " + now + " regionsSkipped=" + RegionMemo.regionsSkipped
                + " regionsScanned=" + RegionMemo.regionsScanned
                + " regionsInvalidated=" + RegionMemo.regionsInvalidated
                + " writers=" + RegionMemo.invalidators
                + " fbo=" + MinimapFboCache.fboHits + "," + MinimapFboCache.fboMisses
                + "," + MinimapFboCache.fboInvalidations);
    }

    private static RegionMemo memo(Object region) {
        return region instanceof RegionMemo.Owner owner ? owner.opt$memo() : null;
    }
    public static void begin(Object region, String site) {
        RegionMemo m = memo(region);
        if (m != null) m.begin(site);
    }
    public static void end(Object region) {
        RegionMemo m = memo(region);
        if (m != null) m.end();
    }

    public static void store(MapTileChunk[] row, int index, MapTileChunk tile, MapRegion region, String site) {
        RegionMemo m = memo(region);
        if (m == null) {
            row[index] = tile;
            return;
        }
        m.begin(site);
        try {
            if (tile != null && (tile.getClass() != MapTileChunk.class || tile.getInRegion() != region
                    || tile.getLeafTexture() == null || tile.getLeafTexture().getClass() != LeafRegionTexture.class))
                m.reject();
            row[index] = tile;
        } finally {
            m.end();
        }
    }

    public static int lookup(Object region, boolean blocked) {
        if (region.getClass() != MapRegion.class) return -1;
        MapRegion r = (MapRegion) region;
        RegionMemo m = memo(r);
        if (m == null) return -1;
        long stamp = m.sample();
        // The write flag controls cleanup and upload completion, not leaf contents.
        return m.lookup(stamp, !blocked && r.getLoadState() >= 2 &&
                (r.getLoadState() == 3 || r.getLastVisited() == 0 || r.getTimeSinceVisit() >= 1000));
    }

    public static void remember(Object region, int source, int cache, int uploaded, int loaded) {
        if (region.getClass() == MapRegion.class && memo(region) != null)
            memo(region).remember(source | cache << 1 | uploaded << 2 | loaded << 3);
    }
}
