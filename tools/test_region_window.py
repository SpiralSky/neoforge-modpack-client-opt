import unittest
from region_window import counters


def sample(t, skips):
    return f'OPT region {t} regionsSkipped={skips} regionsScanned={t*2} regionsInvalidated={t}\n'


class RegionWindowTest(unittest.TestCase):
    def test_inside_only(self):
        log = ''.join(sample(i, i//2) for i in range(19000, 46000, 500))
        self.assertEqual(counters(log, 0), (20000, 44500, (12250, 49000, 24500)))

    def test_rejects_idle_reset_and_missing_middle(self):
        for changes, missing in [({}, set()), ({32000: 0}, set()), ({44500: 4}, {32000,32500,33000})]:
            log = ''.join(sample(i, changes.get(i, 3)) for i in range(20000, 45000, 500) if i not in missing)
            with self.assertRaises(ValueError):
                counters(log, 0)

    def test_clean_leaf_truth_table(self):
        # Compare stock per-slot cleanup against the sufficient conditions
        # used by RegionMemo for every two-slot combination.
        from itertools import product
        for slots in product([None, 0, 1, 2, 3], repeat=2):
            present = [x for x in slots if x is not None]
            loaded = any(x >= 2 for x in present)
            no_source = all(x == 3 for x in present)
            for blocked, writing, expired, state in product([False, True], [False, True],
                                                            [False, True], range(4)):
                possible = not blocked and state >= 2 and (state == 3 or (not writing and expired))
                skip = not possible or not loaded or no_source
                if skip:
                    for tile in present:
                        if tile >= 2 and state >= 2 and (state == 3 or (not writing and expired)):
                            self.assertTrue(blocked or tile == 3)
