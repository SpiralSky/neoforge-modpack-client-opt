"""Synthetic receipts only. No launcher, staging, client or existing capture."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

import curio_key_window as curio
from fresh_travel import CONFIG, OPT, PRODUCT as OLD_PRODUCT

JOIN = ('java.lang.String.join > java.util.StringJoiner.toString > dev.spiral.opt.CurioKey.assemble > '
        'top.theillusivec4.curios.Curios.itemCacheKey > '
        'top.theillusivec4.curios.common.capability.CurioInventoryCapability.findFirstCurio > '
        'com.atsuishio.superbwarfare.item.curio.ParachuteItem$Companion.isParachuteOpen$lambda$3')


def manifest(enabled, product=curio.PRODUCT):
    config = CONFIG+('curioKey=true\n' if enabled else 'curioKey=false\n')
    digest = hashlib.sha256(config.encode()).hexdigest()
    return f'{product}  mods/{OPT}\n{digest}  config/iliekguns67-opt.properties\n'


def reports():
    return [f'[Render thread/INFO] OPT curioKey {100000+500*i} {100+2*i}' for i in range(51)]


def fixture(folder, enabled=True):
    log = ['PROBE sampleStartMs 100000', 'PROBE GL_RENDERER NVIDIA GeForce RTX 4060 Laptop GPU',
           'PROBE framebuffer 1920 1080', 'PROBE GL_ERROR 0', 'PROBE world false 260',
           'PROBE options 17 17 false 260', 'PROBE options 17 17 false 260',
           'OPT 100005 SPIKE ns=5000000 mapW=0 miniW=0 mapP=0 sodU=0 other=5000000']
    readings, events = [], []
    keys = reports()
    for i in range(51):
        t = 100000 + i*500
        log.extend([f'PROBE route {t} 0 {5*i}', f'OPT pacing {t} {i} 0 {i} {i}',
                    f'OPT region {t} regionsSkipped={i} regionsScanned=1 regionsInvalidated=1 writers={{}} fbo={i},1,1'])
        if enabled:
            log.append(keys[i])
        events.append(f'stack\t{t*1000000}\t0\tclient\tExecutionSample\trender\tleaf')
        readings.append(json.dumps(dict(at=t/1000, majflt=0, mem={'VmSwap':0}, cg={'memory.swap.current':0})))
    log.append('PROBE sampleEndMs 125001')
    (folder/'game.out').write_text('\n'.join(log))
    (folder/'stacks.tsv').write_text('\n'.join(events)+'\n')
    (folder/'pressure.jsonl').write_text('\n'.join(readings))
    (folder/'inputs.sha256').write_text(manifest(enabled))
    receipt = curio.verify('\n'.join(log), list(map(json.loads, readings)), events)
    (folder/'diagnostic.json').write_text(json.dumps(receipt))


class KeyWindow(unittest.TestCase):
    def test_cli_counts_only_interior_reports_and_separates_sample_kinds(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            fixture(folder)
            with (folder/'stacks.tsv').open('a') as out:
                out.write(f'renderAlloc\t102000000000\t9000\t[B\t{JOIN}\n')
                out.write(f'stack\t102000000000\t0\tserver\tExecutionSample\ttick\t{JOIN}\n')
                out.write(f'stack\t102000000000\t0\tclient\tThreadPark\trender\t{JOIN}\n')
                out.write(f'renderAlloc\t125000000000\t4000\t[B\t{JOIN}\n')
            path = folder/'stacks.tsv'
            path.write_text(path.read_text().replace('render\tleaf','render\t'+JOIN,1))
            result = json.loads(subprocess.check_output(
                [sys.executable,'-B',curio.__file__,'treatment',tmp], text=True))
            self.assertEqual(result['counter'], dict(report_ms=[100500,124500],reports=49,jvm_delta=96))
            self.assertEqual(result['client_join_samples'],dict(ExecutionSample=1, renderAlloc=1))
            self.assertTrue(result['client_join_seen'])
            self.assertEqual(result['status'],'diagnosis only')

    def test_reset_gap_duplicate_malformed_and_edge_only_growth(self):
        rows = reports()
        idle = ['OPT curioKey 100000 1']+[f'OPT curioKey {100000+500*i} 2' for i in range(1,50)]
        idle.append('OPT curioKey 125000 999')
        for bad in [[], rows[1:], rows[:-1], rows[:9]+rows[12:], rows[:4]+rows[3:],
                    rows[:4]+['OPT curioKey 102000 1']+rows[5:], idle,
                    rows+['OPT curioKey skipped changed Curios bytecode'], rows+['OPT curioKey not-a-count']]:
            with self.assertRaises(ValueError):
                curio.counter('\n'.join(bad),100000,125000,'treatment')

    def test_no_corroboration_from_fallback_wrong_caller_or_server(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            fixture(folder)
            with (folder/'stacks.tsv').open('a') as out:
                for stack in [JOIN.replace('StringJoiner.toString','Stream.reduce'), JOIN+'0',
                              JOIN.replace('Curios.itemCacheKey','Curios.other')]:
                    out.write(f'renderAlloc\t102000000000\t1\t[B\t{stack}\n')
                out.write(f'stack\t102000000000\t0\tserver\tExecutionSample\ttick\t{JOIN}\n')
            result = curio.inspect(folder,'treatment')
            self.assertFalse(result['client_join_seen'])
            self.assertIn('unconfirmed',result['status'])

    def test_control_requires_no_counter_and_no_helper(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            fixture(folder,False)
            self.assertIsNone(curio.inspect(folder,'control')['counter'])
            with self.assertRaisesRegex(ValueError,'control counter'):
                curio.counter(reports()[0],100000,125000,'control')
            path = folder/'stacks.tsv'
            original = path.read_text()
            for event in ('renderAlloc\t102000000000\t1\t[B', 'stack\t102000000000\t0\tclient\tThreadPark\trender'):
                path.write_text(original+event+'\t'+JOIN+'\n')
                with self.assertRaisesRegex(ValueError,'control helper'):
                    curio.inspect(folder,'control')

    def test_wrong_pin_config_receipt_pressure_or_link(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            fixture(folder)
            for text in [manifest(False),manifest(True,OLD_PRODUCT),manifest(True)*2]:
                with self.assertRaises(ValueError):
                    curio.check_inputs(text,'treatment')
            receipt = folder/'diagnostic.json'
            original = receipt.read_text()
            receipt.write_text(original.replace('125000','125001'))
            with self.assertRaisesRegex(ValueError,'mismatch'):
                curio.inspect(folder,'treatment')
            receipt.write_text(original)
            pressure = folder/'pressure.jsonl'
            pressure.write_text(pressure.read_text().replace('"VmSwap": 0','"VmSwap": 1'))
            with self.assertRaisesRegex(ValueError,'swap veto'):
                curio.inspect(folder,'treatment')
            receipt.unlink()
            receipt.symlink_to('game.out')
            with self.assertRaisesRegex(ValueError,'linked'):
                curio.inspect(folder,'treatment')
