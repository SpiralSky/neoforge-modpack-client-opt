import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

from frame_gate import start_recording

HEADER = 'os,cpu\nLinux,cpu\nfps,frametime,elapsed\n'
ROW = '200,5,5000000\n'


class FrameGateTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.frames = self.root/'frames'
        self.frames.mkdir()
        self.csv = self.frames/'java.csv'
        self.proc = Mock()
        self.proc.poll.return_value = None
        self.start = Mock()

    def run_gate(self, append=''):
        def write(_):
            if (self.root/'.play-request').exists():
                (self.root/'.play-ok').touch()
                return
            with self.csv.open('a') as f:
                f.write(append)
        with patch('frame_gate.time.sleep', side_effect=write), \
             patch('frame_gate.time.monotonic',side_effect=[0,1,2,3,4,5]):
            start_recording(self.frames, self.proc, self.start, timeout=3)

    def test_missing_stalled_partial_invalid_or_repeated(self):
        for data, extra in [('', ''), (HEADER, ROW), (HEADER+ROW, ''),
                            (HEADER+ROW, '200,5,10000000'), (HEADER+ROW, ROW),
                            (HEADER+ROW, '200,nan,10000000\n')]:
            if data:
                self.csv.write_text(data)
            with self.assertRaises(TimeoutError):
                self.run_gate(extra)
            self.start.assert_not_called()

    def test_advancing_complete_frame_starts_once(self):
        self.csv.write_text(HEADER+ROW)
        self.run_gate('250,4,9000000\n')
        self.start.assert_called_once_with()

    def test_exited_or_ambiguous(self):
        self.proc.poll.return_value = 0
        with self.assertRaises(RuntimeError):
            self.run_gate()
        self.proc.poll.return_value = None
        self.csv.write_text(HEADER+ROW)
        (self.frames/'other.csv').touch()
        with self.assertRaises(RuntimeError):
            self.run_gate()
        self.start.assert_not_called()

    def test_rejected_stale_and_missing_world_never_record(self):
        from frame_gate import playable
        request = self.root/'.play-request'
        blocked = self.root/'.play-blocked'
        with patch('frame_gate.time.sleep',side_effect=lambda _:blocked.touch()):
            with self.assertRaisesRegex(RuntimeError,'rejected'):
                playable(self.root,self.proc,self.start)
        self.assertTrue(request.exists())
        with self.assertRaisesRegex(RuntimeError,'Stale'):
            playable(self.root,self.proc,self.start)
        request.unlink()
        blocked.unlink()
        with patch('frame_gate.time.monotonic',side_effect=[0,4]):
            with self.assertRaises(TimeoutError):
                playable(self.root,self.proc,self.start)
        self.start.assert_not_called()

    def test_stationary_host_passes_only_existing_identity(self):
        from stationary_host import client_environment
        self.assertEqual(client_environment({'SECRET':'hidden'}),{})
        for key in ('HOSTNAME','COMPUTERNAME'):
            self.assertEqual(client_environment({key:'host','SECRET':'hidden'}),{key:'host'})

    def test_controllers_compile_and_use_gate(self):
        for name in ('stationary.py', 'launch.py'):
            source = Path(__file__).with_name(name).read_text()
            compile(source, name, 'exec')
            self.assertIn('start_recording(', source)
            self.assertEqual(1,source.count("'JFR.start'"))
