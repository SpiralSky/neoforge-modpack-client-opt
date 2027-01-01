import unittest
from framepacing_window import pacing, pressure


class FramePacingWindowTest(unittest.TestCase):
    def test_no_credit_for_warmup_resets_or_missing_reports(self):
        rows = [f'OPT pacing {i} {i} 0 {i} {i}\n' for i in range(19000, 46000, 500)]
        self.assertEqual(pacing(''.join(rows), 0), (24500, 0, 24500, 24500))
        for broken in [rows[:10]+rows[15:], rows[:10]+[rows[8]]+rows[11:],
                       [r.rsplit(' ', 1)[0]+' 1\n' for r in rows]]:
            with self.assertRaises(ValueError):
                pacing(''.join(broken), 0)

    def test_faults_before_first_inside_sample_and_swap(self):
        rows = [dict(at=i+.2, majflt=0 if i<20 else 11, mem=[['VmSwap','0']],
                     cg={'memory.swap.current':'0'}) for i in range(19,46)]
        with self.assertRaises(ValueError):
            pressure(rows, 0)
        rows[0]['majflt'] = 1
        self.assertEqual(pressure(rows, 0), 10)
        with self.assertRaises(ValueError):
            pressure(rows[1:], 0)
        rows[10]['mem'][0][1] = '4'
        with self.assertRaises(ValueError):
            pressure(rows, 0)
