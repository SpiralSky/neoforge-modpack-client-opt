package dev.spiral.opt;

import dev.spiral.opt.MinimapFboCache.Key;
import dev.spiral.opt.MinimapFboCache.SlotSnapshot;
import xaero.common.HudMod;
import xaero.common.graphics.ImprovedFramebuffer;
import xaero.common.minimap.render.MinimapFBORenderer;
import xaero.common.minimap.waypoints.WaypointsManager;
import xaero.common.mods.SupportXaeroWorldmap;
import xaero.hud.minimap.module.MinimapSession;
import xaero.hud.minimap.config.util.MinimapConfigClientUtils;
import static xaero.hud.minimap.common.config.option.MinimapProfiledConfigOptions.*;
import xaero.map.MapProcessor;
import xaero.map.WorldMapSession;
import xaero.map.region.MapRegion;
import xaero.map.region.MapTileChunk;
import xaero.map.region.texture.LeafRegionTexture;

/** Owned by one renderer, accessed only on its render thread. Never issues GL calls. */
public final class MinimapFboBridge {
    private final MinimapFboCache cache = new MinimapFboCache();
    record Context(Object session, Object processor, Object target, String multiworld,
                           int color, long span, int version, int reload) {}
    private Context context;
    private Key pending;
    private SlotSnapshot[] slots;
    private long published;

    public void invalidate() {
        cache.invalidate();
        context = null;
        pending = null;
        slots = null;
    }

    // BuiltInHudModules still constructs this deprecated concrete session in 26.6.0.
    @SuppressWarnings("deprecation")
    public boolean tryReuse(MinimapFBORenderer renderer, HudMod hud, ImprovedFramebuffer target,
                            MinimapSession session, int size, boolean worldMap, boolean cave,
                            double span, int x, int z) {
        pending = null;
        slots = null;
        try {
            if (!worldMap) return veto("worldMapDisabled");
            if (renderer.getClass() != MinimapFBORenderer.class) return veto("rendererClass");
            if (session.getClass() != WaypointsManager.class) return veto("sessionClass");
            if (target.getClass() != ImprovedFramebuffer.class) return veto("targetClass");
            if (target.viewWidth != 512 || target.viewHeight != 512) return veto("targetSize");
            if (target.getColorTextureId() <= 0) return veto("targetTexture");
            if (!(span > 0 && span <= 1024)) return veto("span");
            var world = WorldMapSession.getCurrentSession();
            if (world == null || world.getClass() != WorldMapSession.class) return veto("worldSession");
            var p = world.getMapProcessor();
            var support = hud.getSupportMods().worldmapSupport;
            if (p.getClass() != MapProcessor.class) return veto("processorClass");
            if (support.getClass() != SupportXaeroWorldmap.class) return veto("supportClass");
            synchronized (p.renderThreadPauseSync) {
                return prepare(p, support, hud, renderer, session, target, size, cave, span, x, z);
            }
        } catch (RuntimeException | LinkageError unavailable) {
            return veto(unavailable.getClass().getName());
        }
    }

    private boolean veto(String reason) {
        invalidate();
        return MinimapFboCache.miss(reason);
    }

    private boolean prepare(MapProcessor p, SupportXaeroWorldmap support, HudMod hud,
                            MinimapFBORenderer renderer, MinimapSession session, ImprovedFramebuffer target,
                            int size, boolean cave, double span, int x, int z) {
        if (!p.isMapWorldUsable() || p.isRenderingPaused() || p.isUploadingPaused() || p.getCurrentWorldId() == null ||
                p.getCurrentDimId() == null || p.getCurrentMWId() == null) return veto("processorState");
        boolean allowed = MinimapConfigClientUtils.getEffectiveCaveModeAllowed();
        if (cave && !allowed) return veto("cave");
        boolean slime = MinimapConfigClientUtils.getEffectiveSlimeChunks(session);
        long seed = 0;
        if (slime) {
            var auto = session.getWorldManager().getAutoWorld();
            if (auto == null) return veto("autoWorld");
            Long value = MinimapConfigClientUtils.getEffectiveSlimeChunksSeed(auto);
            if (value == null) return veto("seed");
            seed = value;
        }
        var config = hud.getHudConfigs().getClientConfigManager();
        // getCurrentDimension() returns the literal "placeholder" in World Map 1.47.0.
        int layer = p.getCurrentCaveLayer();
        int x0 = min(x, span), x1 = max(x, span), z0 = min(z, span), z1 = max(z, span);
        Key key = Key.of(p.getCurrentWorldId(), p.getCurrentDimId(), layer, x, z,
                x0, x1, z0, z1, size, renderer.getZoom(), true, slime, seed, allowed, cave,
                support.getMinimapBrightness(), config.getEffective(UNDISCOVERED_OPACITY),
                config.getEffective(CHUNK_GRID), config.getEffective(CHUNK_GRID_LINE_WIDTH));
        var next = new Context(session, p, target, p.getCurrentMWId(), target.getColorTextureId(),
                Double.doubleToRawLongBits(span), p.getGlobalVersion(), p.getReloadViewedVersionConfig());
        var visible = new SlotSnapshot[(x1-x0+1)*(z1-z0+1)];
        int i = 0;
        for (int cx = x0; cx <= x1; cx++) {
            for (int cz = z0; cz <= z1; cz++) {
                // Same layer and offsets as drawMinimap, without creating missing regions.
                var r = p.getLeafMapRegion(layer, cx >> 3, cz >> 3, false);
                if (r == null || r.getClass() != MapRegion.class || !(r instanceof RegionMemo.Owner owner))
                    return veto("region");
                var memo = owner.opt$memo();
                long stamp = memo.sample();
                if (!memo.stable(stamp)) return veto("unstable");
                if (!r.isLoaded()) return veto("unloaded");
                if (r.getLastVisited() == 0)
                    return veto("unvisited");
                var tile = r.getChunk(cx & 7, cz & 7);
                if (tile == null) return veto("missingTile");
                if (tile.getClass() != MapTileChunk.class || tile.getInRegion() != r ||
                        tile.getX() != cx || tile.getZ() != cz || tile.getLoadState() < 2) return veto("tileState");
                var leaf = tile.getLeafTexture();
                if (leaf == null || leaf.getClass() != LeafRegionTexture.class) return veto("leaf");
                if (!leaf.isUploaded()) return veto("notUploaded");
                var slot = new SlotSnapshot(r, leaf, leaf.getGlColorTexture(), stamp, false,
                        r.getTimeSinceVisit(), false, leaf.getTextureVersion(), leaf.getTextureHasLight());
                if (slot.timeSinceVisitMs() >= MinimapFboCache.MAX_VISIT_AGE_MS) return veto("stale");
                if (!slot.isUsableForCache()) return veto("slot");
                visible[i++] = slot;
            }
        }
        return stage(next, key, visible);
    }

    boolean stage(Context next, Key key, SlotSnapshot[] visible) {
        if (!stable(visible)) {
            return veto("changedBeforeDraw");
        }
        // Bound skipped listener/prefetch work even if another viewer renews visits.
        long age = System.currentTimeMillis() - published;
        if (!next.equals(context) || age < 0 || age >= MinimapFboCache.MAX_VISIT_AGE_MS) cache.invalidate();
        if (cache.canReuse(key, visible, false)) return true;
        cache.invalidate();
        context = next;
        pending = key;
        slots = visible;
        return false;
    }

    // Renderer offsets 390–468, including the extra block on the upper edge.
    static int min(int block, double span) { return (block >> 6) + (int)Math.floor(((block & 63)-span)/64); }
    static int max(int block, double span) { return (block >> 6) + (int)Math.floor(((block & 63)+1+span)/64); }

    private static boolean stable(SlotSnapshot[] visible) {
        for (var slot : visible)
            if (!((RegionMemo.Owner)slot.regionRef()).opt$memo().stable(slot.memoStamp())) return false;
        return true;
    }

    public void remember() {
        if (pending == null) return;
        // Publish the pre-draw generation only. A write during drawing forces another full pass.
        if (!stable(slots)) {
            invalidate();
            return;
        }
        cache.remember(pending, slots);
        published = System.currentTimeMillis();
        pending = null;
        slots = null;
    }
}
