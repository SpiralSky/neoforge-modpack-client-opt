import unittest

from xaero_quiet import check


class QuietTest(unittest.TestCase):
    def setUp(self):
        self.rows = [dict(at=i*2, cpu_package_c=81 if i < 8 else 77,
                          gpu='time,50,210,405,0,38,2', avail=13*1024**2,
                          th=100+i, thms=1000) for i in range(16)]

        for r in (self.rows[0], self.rows[-1]):
            r['apps'] = 'KWin /usr/bin/kwin_wayland 9MiB'

    def test_missing_application_list(self):
        del self.rows[-1]['apps']
        with self.assertRaises(ValueError):
            check(self.rows)

    def test_background_and_boundary(self):
        for ms in (0, 47, 500):
            self.rows[-1]['thms'] = 1000+ms
            check(self.rows)

    def test_independent_vetoes(self):
        for change in (dict(thms=1501), dict(thms=999), dict(at=29.9),
                       dict(avail=12*1024**2), dict(gpu='time,50,210,405,10,38,2'),
                       dict(apps=' 1123 Sober 120MiB')):
            with self.subTest(change=change), self.assertRaises(ValueError):
                check(self.rows[:-1]+[dict(self.rows[-1], **change)])
        with self.assertRaises(ValueError):
            check([dict(r, cpu_package_c=76) if i >= 8 else r
                   for i, r in enumerate(self.rows)])
