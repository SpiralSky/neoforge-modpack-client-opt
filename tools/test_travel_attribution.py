"""Offline only. Synthetic clocks, samples and pressure. Never import a live runner."""
import json
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

from travel_attribution import MS, align, classify, paths, pressure_spans, summarize, read_capture


class Attribution(unittest.TestCase):
    def test_clock_independent_shorter_hitches_and_wrong_clock(self):
        spikes = [(i*500*MS, (30+3*i)*MS) for i in range(1, 9)]
        spikes += [(i*500*MS, 20*MS) for i in range(9, 13)]
        frames = [(t+2_000*MS, n) for t,n in spikes] + [(30_000*MS, 3*MS)]
        self.assertEqual(align(spikes, frames)['offset_ns'], 2_000*MS)
        for bad in (frames[:8]+frames[-1:],
                    [(t+(3*MS if n==20*MS else 0), n) for t,n in frames],
                    sorted(frames+[(t+200*MS, n) for t,n in frames[:-1]])):
            with self.assertRaises(ValueError):
                align(spikes, bad)

    def test_pressure_brackets_reject_resets_and_keep_veto(self):
        rows = [dict(at=i, majflt=0 if i < 2 else 24, mem=dict(VmSwap=0),
                     cg={'memory.swap.current':0}) for i in range(27)]
        faults, veto = pressure_spans(rows, 500)
        self.assertEqual(faults, [(500*MS, 1500*MS, 24)])
        self.assertTrue(veto)
        for row in rows[2:]:
            row['majflt'] = 10
        self.assertFalse(pressure_spans(rows, 500)[1])
        rows[23]['mem']['VmSwap'] = 1
        self.assertTrue(pressure_spans(rows, 500)[1])
        for broken in (rows[1:], rows[:-1], rows[:4]+rows[6:], rows[:8]+[dict(rows[8],majflt=1)]+rows[9:]):
            with self.assertRaises(ValueError):
                pressure_spans(broken, 500)

    def test_join_keeps_uncertain_samples_out_of_controls(self):
        # Only [81,100) ms is inside the spike for all possible rounding.
        spikes = [(100*MS, 20*MS)]
        frames = [(80*MS, 4*MS), (100*MS, 20*MS), (104*MS, 4*MS), (109*MS, 5*MS)]
        def group(t):
            return classify(t, spikes, frames, 0)[0]
        self.assertEqual(group(80*MS), 'uncertain')
        self.assertEqual(group(81*MS), 'slow')
        self.assertEqual(group(100*MS-1), 'slow')
        self.assertEqual(group(100*MS), 'uncertain')
        self.assertEqual(group(102*MS), 'smooth')
        self.assertEqual(group(103*MS-1), 'smooth')
        self.assertEqual(group(103*MS), 'uncertain')
        self.assertEqual(group(104*MS), 'uncertain')
        self.assertEqual(group(107*MS), 'uncertain')

    def test_nested_callers_do_not_inflate_frame_counts(self):
        tile = ('dev.spiral.opt.QuartCache.distance > org.mtr.map.MapTileResource.getBlockColor > '
                'org.mtr.map.MapTileResource.generate > org.mtr.map.MapTileResource.generate > '
                'org.mtr.neoforge.ModEventBusClient.chunkLoad')
        tick = 'dev.spiral.opt.QuartCache.next > net.minecraft.client.multiplayer.ClientLevel.doAnimateTick'
        events = [f'stack\t{t*MS}\t{t*MS}\tclient\tExecutionSample\trender\t{s}'
                  for t,s in [(81,tile),(92,tile),(102,tick),(103,tick),(181,tile),(281,tile),(381,tile)]]
        events += [f'stack\t{85*MS}\t0\tserver\tExecutionSample\ttick\t{tile}',
                   f'renderAlloc\t{85*MS}\t150\t[B\t{tile}',
                   f'pause\t{179*MS}\t{182*MS}',
                   f'stack\t{382*MS}\t{387*MS}\tclient\tFileRead\tother\tFile.read']
        spikes = [(i*100*MS,20*MS) for i in range(1, 5)]
        frames = [(100*MS,20*MS),(104*MS,4*MS)]
        got = summarize(events, 0, spikes, frames, 0, [(290*MS,310*MS,2)], [])
        self.assertEqual(got['hitch']['samples'], 5)
        self.assertEqual(got['clean_hitch']['samples'], 2)
        self.assertEqual(got['hitch']['frames'], 4)
        self.assertEqual(got['clean_hitch']['frames'], 1)
        self.assertEqual(got['clean_hitch']['sampled_frames'], 1)
        self.assertEqual(got['clean_hitch']['paths']['mtr.tile'], 2)
        self.assertEqual(got['clean_hitch']['paths']['quart.mtr'], 2)
        self.assertEqual(got['clean_smooth']['paths']['quart.animate'], 1)
        self.assertEqual(got['allocations']['mtr.tile'], dict(samples=1, weight=150))
        self.assertEqual([x['excluded'] for x in got['hitches']], [[], ['gc'], ['fault'], ['FileRead']])
        blocked = summarize(events, 0, spikes, frames, 0, [(290*MS,310*MS,2)], [(90*MS,91*MS)])
        self.assertIn('safepoint', blocked['hitches'][0]['excluded'])
        self.assertNotIn('mtr.tile', blocked['clean_hitch']['paths'])
        self.assertEqual(blocked['hitches'][1:], got['hitches'][1:])

    def test_split_over_budget_frames_and_quart_recomputes(self):
        spikes = [(100*MS,8*MS),(200*MS,9*MS),(300*MS,12*MS),(400*MS,16_667_000)]
        tick = 'dev.spiral.opt.QuartCache.distance > net.minecraft.client.multiplayer.ClientLevel.doAnimateTick'
        events = [f'stack\t{t*MS}\t{t*MS}\tclient\tExecutionSample\trender\t{s}'
                  for t,s in [(97,tick),(195,'dev.spiral.opt.QuartCache.next > '+tick),(298,tick)]]
        got = summarize(events, 0, spikes, [], 0, [(294*MS,301*MS,1)], [])
        self.assertEqual(got['clean_4_17_to_8']['paths'], {'quart.animate':1})
        self.assertEqual(got['clean_8_to_16_667']['frames'], 2)
        self.assertEqual(got['clean_8_to_16_667']['sampled_frames'], 1)
        self.assertEqual(got['clean_8_to_16_667']['paths'], {'quart.animate':1,'quart.recompute':1})
        self.assertEqual(got['hitch']['frames'], 0)

    def test_distinguish_nearby_calls_and_overlapping_labels(self):
        self.assertNotIn('mtr.tile', set(paths('org.mtr.map.MapTileResource.generate')))
        self.assertNotIn('mtr.tile', set(paths('org.mtr.map.MapTileResource.generateOther > '
                                              'org.mtr.neoforge.ModEventBusClient.chunkLoad')))
        self.assertNotIn('mtr.passenger', set(paths('org.mtr.render.RenderVehicles.lambda$render$100')))
        self.assertNotIn('curios.layer', set(paths('top.theillusivec4.curios.Curios.itemCacheKey')))
        self.assertNotIn('create.base', set(paths('BigOutlines.lambda$pick$0 > '
                                                'SableRaycastHelper.lambda$rayCastUntilWithSublevels$1')))
        self.assertIn('create.base', set(paths('BigOutlines.lambda$pick$0 > '
                                              'SableRaycastHelper.lambda$rayCastUntilWithSublevels$0')))
        self.assertEqual(list(paths('dev.spiral.opt.QuartCache.next > dev.spiral.opt.QuartCache.distance > '
                                    'net.minecraft.client.multiplayer.ClientLevel.doAnimateTick')),
                         ['quart.animate', 'quart.recompute'])

    def test_read_vetoed_capture_and_reject_missing_jfr_segment(self):
        with TemporaryDirectory() as temp:
            folder = Path(temp)
            (folder/'frames').mkdir()
            csv = ['os,cpu','Linux,cpu','elapsed,frametime']
            log = ['PROBE sampleStartMs 100000','PROBE sampleEndMs 125001']
            events = []
            for second in range(27):
                dur = {1:30, 2:35, 3:40, 4:45, 5:20, 6:20, 7:20}.get(second,5)
                t = 100000+second*1000
                log.append(f'PROBE route {t} 0 {second*10}')
                if dur > 5:
                    log.append(f'OPT {t} SPIKE ns={dur*MS} mapW=0 miniW=0 mapP=0 sodU=0 other={dur*MS}')
                end = (second+1)*1000
                csv.extend(f'{i*MS},5' for i in range(end-995, end-dur+1, 5))
                csv.append(f'{end*MS},{dur}')
                events.append(f'stack\t{(t-10)*MS}\t0\tclient\tExecutionSample\trender\tleaf')
            (folder/'frames/test.csv').write_text('\n'.join(csv))
            (folder/'game.out').write_text('\n'.join(log))
            (folder/'pauses.log').write_text('[102005ms] Safepoint "test" Total: 1000 ns')
            (folder/'pressure.jsonl').write_text('\n'.join(
                json.dumps(dict(at=i, majflt=24 if i>=119 else 0, mem=dict(VmSwap=0),
                                cg={'memory.swap.current':0})) for i in range(100,126)))
            (folder/'stacks.tsv').write_text('\n'.join(events))
            got = read_capture(folder)
            self.assertIn('VETO', got['status'])
            self.assertEqual(got['major_faults'], 24)
            self.assertEqual(got['clock']['offset_ns'], 1000*MS)
            self.assertEqual(got['hitch']['sampled_frames'], 7)
            (folder/'stacks.tsv').write_text('\n'.join(events[:20]))
            with self.assertRaisesRegex(ValueError, 'Incomplete JFR coverage'):
                read_capture(folder)

    def test_refuse_linked_logs(self):
        with TemporaryDirectory() as temp:
            folder = Path(temp)
            (folder/'game.out').symlink_to('missing')
            with self.assertRaises(ValueError):
                read_capture(folder)
