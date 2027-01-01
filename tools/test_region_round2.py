import unittest
from region_window import measured_window
from region_round2 import controller, route, throughput, writers, treatment, fbo_counts, veto_counts


class RoundTwo(unittest.TestCase):
    def test_both_pairs_and_drift(self):
        def passes(a1, c1, c2, a2):
            return throughput(dict(A1=a1, C1=c1, C2=c2, A2=a2))['throughput_only']
        self.assertTrue(passes(100, 110, 110, 100))
        self.assertFalse(passes(9109, 11731, 9751, 8902))
        self.assertFalse(passes(100, 140, 140, 111))
        self.assertFalse(passes(100, 110, 121, 110))

    def test_modes_are_explicit(self):
        source = 'cmd.insert(1,"-Dopt.diagnostics=true")'
        for travel in (False, True):
            script = controller(source, travel)
            self.assertIn('-Dprobe.forward=' + str(travel).lower(), script)
            with self.assertRaises(ValueError):
                controller(script, travel)

    def test_observed_motion(self):
        def path(position):
            return ''.join(f'PROBE route {t+300} {position(t)} 42\n'
                           for t in range(19500, 46000, 500))
        moving = path(lambda t: t/250)
        still = path(lambda t: 1)
        self.assertEqual(route(moving, 300, True), [18]*5)
        self.assertEqual(route(still, 300, False), [0]*5)
        for log, travel in [(moving, False), (still, True), (moving+'PROBE route blocked', True),
                            (path(lambda t: min(t, 31000)/250), True),
                            (moving.replace('PROBE route 3', 'missing 3'), True)]:
            with self.assertRaises(ValueError):
                route(log, 300, travel)

    def test_timed_attribution(self):
        log = ''.join(f'OPT region {i*500} regionsSkipped={2*i} regionsScanned={i+5} '
                      f'regionsInvalidated={i} writers={{MapRegion.setChunk.chunks={i-1}, concurrent=1}}\n'
                      for i in range(38, 93))
        self.assertEqual(writers(log, 0), dict(skipped=98, scanned=49, invalidated=49,
                                              writers={'MapRegion.setChunk.chunks': 49}))
        for bad in [log.replace('concurrent=1', 'concurrent=2'),
                    log.replace('writers=', 'missing='),
                    log.replace('chunks=59, concurrent=1', 'chunks=57, concurrent=3')]:
            with self.assertRaises(ValueError):
                writers(bad, 0)

    def test_stack_is_opt_in_and_scoped_by_arm(self):
        for candidate in (False, True):
            flag = str(candidate).lower()
            base = f'enabled=true\nxaeroScan=false\nxaeroRegionSkip={flag}\n'
            self.assertEqual(treatment(base, candidate, False), base)
            stacked = treatment(base, candidate, True)
            self.assertEqual(stacked, base + f'xaeroFboCache={flag}\n')
            for wrong in (stacked, base.replace('enabled=true', 'enabled=false'),
                          base.replace('xaeroScan=false', 'xaeroScan=true')):
                with self.assertRaises(ValueError):
                    treatment(wrong, candidate, True)

    def test_fbo_window(self):
        log = ''.join(f'OPT region {i*500} regionsSkipped={i} regionsScanned=0 '
                      f'regionsInvalidated=0 writers={{}} fbo={i*3},{i},0\n' for i in range(38,93))
        self.assertEqual(fbo_counts(log, 0), dict(hits=147, misses=49, invalidations=0))
        for bad in (log.replace(' fbo=', ' absent='), log.replace('180,60,0', '0,60,0')):
            with self.assertRaises(ValueError):
                fbo_counts(bad, 0)

    def test_veto_timestamps_and_totals(self):
        log = ''.join(f'OPT veto {i*500} {{beingWritten={i}, stale=3}}\n'
                      f'OPT region {i*500} regionsSkipped={i} regionsScanned=0 '
                      f'regionsInvalidated=0 writers={{}} fbo=0,{i+3},0\n' for i in range(38,93))
        self.assertEqual(veto_counts(log, 0), {'beingWritten': 49})
        for bad in (log.replace('veto 21000', 'veto 21001'), log.replace('stale=3', 'stale=2'),
                    log.replace('beingWritten=42, stale=3', 'beingWritten=40, stale=5')):
            with self.assertRaises(ValueError):
                veto_counts(bad, 0)

    def test_zero_skips_preserves_diagnostics_only(self):
        log = ''.join(f'OPT region {i*500} regionsSkipped=0 regionsScanned={i} '
                      f'regionsInvalidated=0 writers={{}} fbo=0,{i},0\n' for i in range(38,93))
        for reader in (writers, fbo_counts):
            with self.assertRaisesRegex(ValueError, 'zero region skips'):
                reader(log, 0)
        self.assertEqual(writers(log, 0, window=measured_window)['writers'], {})
        self.assertEqual(fbo_counts(log, 0, window=measured_window)['misses'], 49)
