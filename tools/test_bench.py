import json
from pathlib import Path
import tempfile
import unittest
from bench_inworld import check_inputs, summary


class Fixture(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        (self.root/'cold.metrics').write_text(json.dumps(dict(exit=0,world_s=90,peak_kib=512,settled_kib=400)))
        self.log = self.root/'cold.out'
        self.text = ('Game took 60.5 seconds to start\nPROBE world false 260\nPROBE end 4096 ' +
                     json.dumps([10_000_000]*1900+[20_000_000]*80+[30_000_000]*20))
        self.log.write_text(self.text)

    def test_runtime_is_matched(self):
        from receipt import expected_runtime
        a,b=expected_runtime(True),expected_runtime(False)
        self.assertEqual(a,b)
        self.assertTrue({'-Xmx4096M','-XX:ActiveProcessorCount=12','-XX:+UseG1GC',
                         '-Dsun.tools.attach.attachTimeout=500'} <= a.keys())
        self.assertEqual(a['MALLOC_ARENA_MAX'],b['MALLOC_ARENA_MAX'])

    def test_live_submit_gate(self):
        from smoke_receipt import require_draws
        origins=dict(unknown=0,block_entity=1,other_entity=1,drop=1)
        window=dict(instancedDraws=3,workerNs=1,prepWallNs=2,glSubmitNs=1,instances=6)
        require_draws(origins,window,'')
        for counts,counters,log in [(dict(origins,drop=0,unknown=1),window,''),
                                    (origins,dict(window,instancedDraws=0),''),
                                    (origins,dict(window,workerNs=0),''),
                                    (origins,window,'OpenGL debug message: source=API type=ERROR')]:
            with self.assertRaises(ValueError):
                require_draws(counts,counters,log)

    def test_startup_requires_activity(self):
        from receipt import phases
        rows=['OPT mark constructor 1','OPT phase atlasStitch 3 4 12',
              'OPT phase bakeModels 5 6 13','OPT phase resourceReload 2 7 1',
              'OPT mark resourcesReady 8']
        self.assertEqual(phases('\n'.join(rows))['ready_ns'],8)
        for i in range(len(rows)):
            with self.assertRaises(ValueError):
                phases('\n'.join(rows[:i]+rows[i+1:]))
        with self.assertRaises(ValueError):
            phases('\n'.join(rows).replace('3 4','4 3'))

    def test_tails(self):
        data = summary(self.root,'cold')
        self.assertEqual((data['p95_ms'],data['p99_ms']),(10,20))
        self.assertAlmostEqual(data['fps'],2000/21.2)

    def test_strict_hitches(self):
        self.log.write_text(self.text.split('4096 ')[0]+'4096 '+
                            json.dumps([10_000_000]*2000+[16_600_000,33_300_000,100_000_000,100_000_001]))
        data = summary(self.root,'cold')
        self.assertEqual(data['hitches'],[3,2,1])
        self.assertEqual((data['p50_ms'],data['trimmed_ms'],data['max_ms']),(10,10,100.000001))

    def test_spike_brackets(self):
        from receipt import pressure_delta, overlap
        samples = [dict(ms=10,majflt=1),dict(ms=40,majflt=2)]
        self.assertIsNone(pressure_delta(samples,11_000_000,50_000_000))
        samples.append(dict(ms=51,majflt=4))
        self.assertEqual(pressure_delta(samples,11_000_000,50_000_000),dict(ms=41,majflt=3))
        self.assertEqual(overlap(10,20,8,15),5)
        self.assertEqual(overlap(10,20,20,22),0)

    def test_vsync(self):
        self.log.write_text(self.text.replace('false','true'))
        with self.assertRaises(ValueError):
            summary(self.root,'cold')

    def test_menu(self):
        self.log.write_text('Game took 65 seconds to start')
        with self.assertRaises(ValueError):
            summary(self.root,'cold')

    def test_link(self):
        (self.root/'mods').symlink_to(self.root)
        with self.assertRaises(ValueError):
            check_inputs(self.root)

    def test_stage_only_new_world(self):
        import argparse
        from unittest.mock import patch
        import bench_inworld as bench
        seed = self.root
        for name in ('config','defaultconfigs','resourcepacks','tacz'):
            (seed/name).mkdir()
        (seed/'options.txt').write_text('enableVsync:true\nmaxFps:60\nother:1\n')
        (self.root/'saves').mkdir()
        original = self.root/'saves/existing'
        original.write_text('untouched')
        folder = self.root/'new'
        folder.mkdir()
        # Staging tests use local stand-ins even before the distribution is built.
        libs = seed/'libs'
        libs.mkdir()
        for name in ('worldprobe.jar',bench.OPT):
            (libs/name).write_bytes(name.encode())
        with patch.object(bench,'ROOT',self.root), patch.object(bench,'LIBS',libs):
            bench.prepare(folder,[],argparse.Namespace(control=False,without_fcp=False))
            control=self.root/'control'
            control.mkdir()
            bench.prepare(control,[],argparse.Namespace(control=True,without_fcp=True))
        config='config/modernfix-mixins.properties'
        self.assertEqual((control/config).read_bytes(),(folder/config).read_bytes())
        self.assertFalse((self.root/config).exists())
        self.assertIn('mixin.perf.dynamic_resources=true',(folder/config).read_text().splitlines())
        self.assertEqual((control/'retained').read_text(),'false')
        self.assertEqual((folder/'retained').read_text(),'true')
        for name in ['mods/'+bench.OPT,'mods/worldprobe.jar','config/iliekguns67-opt.properties','options.txt']:
            self.assertEqual((control/name).read_bytes(),(folder/name).read_bytes())
        for key in ['deferCosmetics','adaptiveVisibility','particleBudget','lightBudget']:
            self.assertIn(key+'=false',(folder/'config/iliekguns67-opt.properties').read_text().splitlines())
        options = (folder/'options.txt').read_text().splitlines()
        self.assertEqual(options,['other:1','enableVsync:false','maxFps:260','pauseOnLostFocus:false'])
        self.assertEqual(list((folder/'saves').iterdir()),[])
        self.assertEqual(original.read_text(),'untouched')
        self.assertEqual(sorted(p.name for p in (folder/'mods').iterdir()),[bench.OPT,'worldprobe.jar'])

    def test_profile_delta(self):
        from bench_inworld import profile_delta
        def snapshot(stamp, frames, render, ticks):
            spans = dict(frameIncludingWait=dict(count=frames,totalNs=frames*5000000),
                         gameRender=dict(count=frames,totalNs=render),
                         clientTick=dict(count=ticks,totalNs=ticks*1000000))
            (self.root/f'cold.{stamp}.profile.json').write_text(json.dumps(dict(spans=spans)))
        snapshot(10, 10, 100000000, 8)
        self.assertIsNone(profile_delta(self.root, 'cold'))
        snapshot(100, 30, 160000000, 12)
        snapshot(20, 15, 125000000, 9)
        self.assertEqual(profile_delta(self.root, 'cold'), dict(frames=20, frame_ms=5,
                         render_ms=3, tick_ms=0.2))

    def test_census_and_window(self):
        from receipt import complete, window
        full=str([128]*12)+' '+str([128]*8+[0]+[128]*3)+' cables=128 terminals=128 tables=128 cows=384 drops=384'
        self.assertTrue(complete(full))
        self.assertFalse(complete(full.replace('terminals=128','terminals=0')))
        self.assertEqual(window('OPT window hits=10\nOPT window hits=13'),dict(hits=3))
        with self.assertRaises(ValueError):
            window('OPT window hits=10\nOPT window hits=1')

    def test_measured_draw_gate(self):
        from receipt import verify_live
        counters=dict(instancedDraws=1,instances=4,glSubmitNs=10,prepWallNs=30)
        data=dict(window=counters,gl_errors=dict(in_world=0),gl_invalid_operation=dict(loading=0))
        verify_live(data)
        for key in counters:
            with self.assertRaises(ValueError):
                verify_live(dict(data,window=dict(counters,**{key:0})))
        with self.assertRaises(ValueError):
            verify_live(dict(data,gl_errors=dict(loading=1)))

    def test_motion_requires_both_axes_and_return(self):
        from smoke_receipt import check_poses
        poses=['0 (0,0,0) 0 0','30 (1,0,0) 4 0','60 (2,0,0) 8 0',
               '90 (1,0,0) 4 0','120 (0,0,0) 0 0']
        check_poses(poses)
        for bad in ('60 (0,0,0) 8 0','60 (2,0,0) 0 0'):
            with self.assertRaises(ValueError):
                check_poses(poses[:2]+[bad]+poses[3:])
        with self.assertRaises(ValueError):
            check_poses(poses[:-1])
