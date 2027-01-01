package dev.spiral.opt;

/**
 * Pure-Java parity and invalidation test suite for {@link MinimapFboCache}.
 */
public final class MinimapFboCacheTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    static MinimapFboCache.Key baseKey() {
        return MinimapFboCache.Key.of(
                "world_0", "overworld", Integer.MAX_VALUE,
                -27, 24,
                -3, 1, -2, 2,
                128, 2.0,
                true, false, 0L,
                false, false,
                1.0f, 100,
                -1, 1);
    }

    private static MinimapFboCache.SlotSnapshot[] slots(Object r, Object t, int texId, long stamp, long ageMs) {
        MinimapFboCache.SlotSnapshot[] arr = new MinimapFboCache.SlotSnapshot[4];
        for (int i = 0; i < arr.length; i++) {
            arr[i] = new MinimapFboCache.SlotSnapshot(r, t, texId + i, stamp, false, ageMs, false);
        }
        return arr;
    }

    @org.junit.Test public void reuseAndInvalidation() {
        MinimapFboCache cache = new MinimapFboCache();
        Object region = new Object();
        Object tex = new Object();
        MinimapFboCache.Key key = baseKey();
        MinimapFboCache.SlotSnapshot[] s = slots(region, tex, 100, 1L << 32, 10L);

        // 1. Cold miss before remember
        check(!cache.canReuse(key, s, false), "Cold cache must miss");

        // 2. Hit when unchanged (note: camera yaw, fracX/Z, opacity, AA are outside Key!)
        cache.remember(key, s);
        check(cache.canReuse(key, s, false), "Identical integer-block state must hit");

        // 3. Rendering paused forces miss without breaking invariants
        check(!cache.canReuse(key, s, true), "Paused rendering must miss");

        // 4. Crossing integer block boundary forces miss & invalidates
        MinimapFboCache.Key movedBlock = MinimapFboCache.Key.of(
                "world_0", "overworld", Integer.MAX_VALUE,
                -26, 24,
                -3, 1, -2, 2,
                128, 2.0, true, false, 0L, false, false, 1.0f, 100, -1, 1);
        check(!cache.canReuse(movedBlock, s, false), "Integer block change must miss");
        check(!cache.isValid(), "Mismatch must invalidate cache");

        // 5. Texture ID replacement forces miss
        cache.remember(key, s);
        MinimapFboCache.SlotSnapshot[] changedTex = slots(region, tex, 200, 1L << 32, 10L);
        check(!cache.canReuse(key, changedTex, false), "GL texture ID change must miss");

        // 6. RegionMemo write stamp bump forces miss
        cache.remember(key, s);
        MinimapFboCache.SlotSnapshot[] bumpedStamp = slots(region, tex, 100, 2L << 32, 10L);
        check(!cache.canReuse(key, bumpedStamp, false), "RegionMemo stamp bump must miss");

        // 7. Concurrent active writer forces miss
        cache.remember(key, s);
        MinimapFboCache.SlotSnapshot[] writing = slots(region, tex, 100, 1L << 32, 10L);
        writing[2] = new MinimapFboCache.SlotSnapshot(region, tex, 102, 1L << 32, true, 10L, false);
        check(!cache.canReuse(key, writing, false), "Active writer must miss");

        // 8. Visit age >= MAX_VISIT_AGE_MS forces miss so region refresh triggers stay live
        cache.remember(key, s);
        MinimapFboCache.SlotSnapshot[] staleVisit = slots(region, tex, 100, 1L << 32, 500L);
        check(!cache.canReuse(key, staleVisit, false), "Stale visit must miss");

        // 9. Missing / unloaded texture (-1) refuses remember
        MinimapFboCache.SlotSnapshot[] unloaded = slots(region, tex, 100, 1L << 32, 10L);
        unloaded[0] = new MinimapFboCache.SlotSnapshot(region, tex, -1, 1L << 32, false, 10L, false);
        cache.remember(key, unloaded);
        check(!cache.isValid(), "Unloaded texture must not be cached");

        for (var bad : new MinimapFboCache.SlotSnapshot[]{null, staleVisit[0], writing[2],
                new MinimapFboCache.SlotSnapshot(region, tex, 1, 0, false, 0, true),
                new MinimapFboCache.SlotSnapshot(region, tex, 0, 0, false, 0, false),
                new MinimapFboCache.SlotSnapshot(region, tex, 1, 0, false, -1, false)}) {
            cache.remember(key, new MinimapFboCache.SlotSnapshot[]{bad});
            check(!cache.isValid(), "unsafe publication");
        }
        cache.remember(key, s);
        check(!cache.canReuse(key, slots(new Object(), tex, 100, 1L << 32, 10), false), "region swap");
        cache.remember(key, s);
        check(!cache.canReuse(key, slots(region, new Object(), 100, 1L << 32, 10), false), "leaf swap");
    }

    @org.junit.Test public void publicationFences() {
        var bridge = new MinimapFboBridge();
        var memo = new RegionMemo(false);
        RegionMemo.Owner region = () -> memo;
        var key = baseKey();
        var target = new Object();
        var context = new MinimapFboBridge.Context(this, this, target, "world", 10, 64, 1, 2);
        var visible = slots(region, target, 11, memo.sample(), 10);
        check(!bridge.stage(context, key, visible), "cold");
        memo.begin("write");
        memo.end();
        bridge.remember();
        check(!bridge.stage(context, key, visible), "cannot publish raced frame");
        visible = slots(region, target, 11, memo.sample(), 10);
        check(!bridge.stage(context, key, visible), "new generation");
        bridge.remember();
        check(bridge.stage(context, key, visible), "clean frame");
        bridge.invalidate();
        check(!bridge.stage(context, key, visible), "recreated framebuffer");
        bridge.remember();
        var replacement = new MinimapFboBridge.Context(this, this, new Object(), "world", 10, 64, 1, 2);
        check(!bridge.stage(replacement, key, visible), "target identity");
        bridge.remember();
        memo.begin("active");
        check(!bridge.stage(replacement, key, visible), "active writer");
        memo.end();
        memo.reject();
        check(!bridge.stage(replacement, key, slots(region, target, 11, memo.sample(), 1)), "foreign memo");
    }

    @org.junit.Test public void configurationAndTextureChanges() throws Exception {
        var key = baseKey();
        var fields = key.getClass().getRecordComponents();
        var args = new Object[fields.length];
        var types = new Class<?>[fields.length];
        for (int i=0; i<fields.length; i++) {
            args[i] = fields[i].getAccessor().invoke(key);
            types[i] = fields[i].getType();
        }
        var cache = new MinimapFboCache();
        var visible = slots(this, this, 10, 0, 2);
        for (int i=0; i<fields.length; i++) {
            Object old = args[i];
            if (old instanceof Boolean b) args[i] = !b;
            else if (old instanceof Long l) args[i] = l+1;
            else if (old instanceof Integer n) args[i] = n+1;
            else args[i] = "different";
            cache.remember(key, visible);
            var changed = key.getClass().getDeclaredConstructor(types).newInstance(args);
            check(!cache.canReuse(changed, visible, false), fields[i].getName());
            args[i] = old;
        }
        for (boolean light : new boolean[]{false, true}) {
            cache.remember(key, visible);
            var changed = visible.clone();
            changed[0] = new MinimapFboCache.SlotSnapshot(this, this, 10, 0, false, 2, false,
                    light ? 0 : 1, light);
            check(!cache.canReuse(key, changed, false), "texture version or light changed");
        }
    }
}
