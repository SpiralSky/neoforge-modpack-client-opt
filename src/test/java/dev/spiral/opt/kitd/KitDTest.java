package dev.spiral.opt.kitd;

import java.util.HashMap;
import java.util.Map;

/**
 * Standalone verification suite for Kit D drop-in classes (no external dependencies).
 * Tests both positive invariants and concrete violating counterexamples.
 */
public final class KitDTest {
    private static int passed;

    private static void check(boolean cond, String name) {
        if (!cond) {
            throw new AssertionError("FAIL: " + name);
        }
        passed++;
        System.out.println("PASS: " + name);
    }

    private static void testTailPhaseProbe() {
        TailPhaseProbe probe = new TailPhaseProbe(4_170_000L, 4);

        // 1. Normal nested exclusive timing + tick-catchup count
        probe.beginFrame(0L);
        int t1 = probe.enter(TailPhaseProbe.SITE_MC_TICK, 1_000_000L);
        probe.exitTo(t1, 6_000_000L); // 5 ms
        int t2 = probe.enter(TailPhaseProbe.SITE_MC_TICK, 6_500_000L);
        probe.exitTo(t2, 11_500_000L); // 5 ms (2nd catch-up tick)
        int r = probe.enter(TailPhaseProbe.SITE_GAME_RENDER, 12_000_000L);
        int s = probe.enter(TailPhaseProbe.SITE_VEIL_GET_SHADER, 14_000_000L);
        probe.exitTo(s, 16_000_000L); // 2 ms exclusive
        probe.exitTo(r, 20_000_000L); // 6 ms exclusive (8 ms inclusive - 2 ms child)
        boolean rec = probe.endFrame(25_000_000L);

        check(rec, "TailPhaseProbe records slow frame > 4.17ms");
        TailPhaseProbe.Sample[] samples = probe.drain();
        check(samples.length == 1, "TailPhaseProbe drained 1 sample");
        check(samples[0].totalNs == 25_000_000L, "TailPhaseProbe totalNs == 25ms");
        check(samples[0].tickCount == 2, "TailPhaseProbe counts 2 catch-up ticks");
        check(samples[0].siteNs[TailPhaseProbe.SITE_MC_TICK] == 10_000_000L, "MC_TICK exclusive == 10ms");
        check(samples[0].siteNs[TailPhaseProbe.SITE_VEIL_GET_SHADER] == 2_000_000L, "VEIL_GET_SHADER exclusive == 2ms");
        check(samples[0].siteNs[TailPhaseProbe.SITE_GAME_RENDER] == 6_000_000L, "GAME_RENDER exclusive == 6ms");
        check(samples[0].residualNs() == 7_000_000L, "residualNs == 7ms");

        // 2. ATHROW-safe unwinding counterexample: exception skips inner exitTo
        probe.beginFrame(0L);
        int outer = probe.enter(TailPhaseProbe.SITE_GAME_RENDER, 0L);
        int inner = probe.enter(TailPhaseProbe.SITE_LEVEL_RENDER, 1_000_000L);
        // Simulate inner throwing ATHROW before exitTo(inner), caught by outer finally calling exitTo(outer)
        check(inner == 1, "inner saved depth is 1");
        probe.exitTo(outer, 5_000_000L);
        boolean recThrow = probe.endFrame(10_000_000L);
        check(recThrow, "TailPhaseProbe ATHROW-safe exitTo preserves slow frame recording");
        TailPhaseProbe.Sample[] afterThrow = probe.drain();
        check(afterThrow.length == 1 && afterThrow[0].siteNs[TailPhaseProbe.SITE_LEVEL_RENDER] == 4_000_000L,
            "ATHROW unwind charges inner span up to finally");

        // 3. Fast frame <= threshold is ignored
        probe.beginFrame(0L);
        check(!probe.endFrame(2_000_000L), "Fast frame <= 4.17ms ignored");

        // 4. Ring buffer wraps cleanly without throwing
        for (int i = 0; i < 6; i++) {
            probe.beginFrame(i * 10_000_000L);
            probe.endFrame(i * 10_000_000L + 5_000_000L);
        }
        check(probe.bufferedCount() == 4, "Ring buffer bounded at capacity 4");
        check(probe.droppedFrames() == 2L, "Ring buffer tracks 2 overwritten frames");
        TailPhaseProbe.Sample[] wrapped = probe.drain();
        check(wrapped[0].startNs == 20_000_000L && wrapped[3].startNs == 50_000_000L,
            "Ring buffer drains in chronological order");
    }

    private static void testVeilShaderLookupCache() {
        VeilShaderLookupCache<String, Integer> cache = new VeilShaderLookupCache<>();
        Map<String, Integer> mapA = new HashMap<>();
        String k1 = new String("veil:terrain");
        mapA.put(k1, 101);

        check(Integer.valueOf(101).equals(cache.get(mapA, 1L, k1)), "Veil initial miss returns 101");
        check(Integer.valueOf(101).equals(cache.get(mapA, 1L, k1)), "Veil repeat same-epoch returns 101");
        check(cache.identityHits() == 1L && cache.misses() == 1L, "Veil counted 1 identity hit and 1 miss");

        // Counterexample 1: reload bumps epoch -> must NOT return stale shader handle 101
        mapA.put(k1, 202);
        check(Integer.valueOf(202).equals(cache.get(mapA, 2L, k1)), "Veil reload epoch invalidates stale handle");

        // Counterexample 2: map instance swap with same epoch -> must NOT return stale handle
        Map<String, Integer> mapB = new HashMap<>();
        mapB.put(k1, 303);
        check(Integer.valueOf(303).equals(cache.get(mapB, 2L, k1)), "Veil map identity change invalidates cache");

        // Counterexample 3: negative lookup (null) before lazy registration -> must NOT be cached
        String kLazy = new String("veil:lazy");
        check(cache.get(mapB, 2L, kLazy) == null, "Veil missing key returns null");
        mapB.put(kLazy, 404);
        check(Integer.valueOf(404).equals(cache.get(mapB, 2L, kLazy)), "Veil null lookup was not cached; lazy key resolves");
        check(cache.nullBypassed() == 1L, "Veil recorded nullBypassed == 1");

        // Explicit invalidation
        cache.invalidate();
        mapB.put(kLazy, 505);
        check(Integer.valueOf(505).equals(cache.get(mapB, 2L, kLazy)), "Veil explicit invalidate clears cache");
    }

    private static void testRegistryContainsFast() {
        RegistryContainsFast<String> fast = new RegistryContainsFast<>();
        Map<String, Object> reg = new HashMap<>();
        String k1 = new String("minecraft:stone");
        reg.put(k1, new Object());

        // Counterexample 1: unfrozen registry bypasses cache completely
        String kNew = new String("mod:late_block");
        check(!fast.containsKey(reg, false, kNew), "Registry unfrozen miss returns false");
        reg.put(kNew, new Object());
        check(fast.containsKey(reg, false, kNew), "Registry unfrozen newly registered key returns true");
        check(fast.unfrozenBypasses() == 2L, "Registry unfrozen calls bypassed cache");

        // Frozen positive identity hits
        check(fast.containsKey(reg, true, k1), "Registry frozen initial lookup returns true");
        check(fast.containsKey(reg, true, k1), "Registry frozen repeat identity lookup hits");
        check(fast.identityHits() == 1L, "Registry recorded 1 identity hit");

        // C1 falsifier: fresh equal String instances yield 0% identity hits
        RegistryContainsFast<String> freshTest = new RegistryContainsFast<>();
        for (int i = 0; i < 10; i++) {
            String fresh = new String("minecraft:stone");
            check(freshTest.containsKey(reg, true, fresh), "Registry fresh equal key still returns true");
        }
        check(freshTest.identityHitRate() == 0.0, "Registry C1 falsifier detects 0.0 identity hit rate on fresh keys");

        // Counterexample 2: switching registry instance clears cached keys
        Map<String, Object> reg2 = new HashMap<>();
        check(!fast.containsKey(reg2, true, k1), "Registry instance switch invalidates cached positive");
    }

    private static void testPlayerInfoEpochCache() {
        PlayerInfoEpochCache<String, String> cache = new PlayerInfoEpochCache<>();
        Object connA = new Object();
        Object connB = new Object();
        Map<String, String> mapA = new HashMap<>();
        String p1 = new String("uuid-1");
        mapA.put(p1, "Alice");

        check("Alice".equals(cache.get(connA, mapA, 1L, p1)), "PlayerInfo initial miss returns Alice");
        check("Alice".equals(cache.get(connA, mapA, 1L, p1)), "PlayerInfo same epoch returns cached Alice");
        check(cache.hits() == 1L, "PlayerInfo recorded 1 hit");

        // Counterexample 1: ClientboundPlayerInfoRemovePacket bumps epoch -> must return null
        mapA.remove(p1);
        check(cache.get(connA, mapA, 2L, p1) == null, "PlayerInfo epoch bump after remove returns null");

        // Counterexample 2: newly joined player after negative lookup must appear immediately
        mapA.put(p1, "AliceRejoined");
        check("AliceRejoined".equals(cache.get(connA, mapA, 2L, p1)), "PlayerInfo negative lookup not cached");

        // Counterexample 3: connection switch (server reconnect) invalidates old entry
        Map<String, String> mapB = new HashMap<>();
        mapB.put(p1, "Bob");
        check("Bob".equals(cache.get(connB, mapB, 2L, p1)), "PlayerInfo connection switch invalidates cache");
    }

    @org.junit.Test public void suppliedCases() { main(new String[0]); org.junit.Assert.assertEquals(48, passed); }

    public static void main(String[] args) {
        passed = 0;
        testTailPhaseProbe();
        testVeilShaderLookupCache();
        testRegistryContainsFast();
        testPlayerInfoEpochCache();
        System.out.println("ALL " + passed + " KIT D TESTS PASSED");
    }
}
