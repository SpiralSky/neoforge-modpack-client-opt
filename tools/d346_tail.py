"""Read D346 evidence only. Run from the repository root with Java 21 on PATH."""
import csv
import json
import math
import re
import subprocess
from pathlib import Path


def report(arm):
    folder = Path(Path('build/d346', arm).read_text().strip())
    origin = int((folder / 'origin').read_text())
    log = (folder / 'game.out').read_text(errors='replace')
    path, = [p for p in (folder / 'frames').glob('*.csv') if 'summary' not in p.name]
    with path.open() as stream:
        next(stream)
        next(stream)
        frames = [(float(r['frametime']), (origin + int(r['elapsed'])) / 1e6)
                  for r in csv.DictReader(stream)]
    rows = list(map(json.loads, (folder / 'pressure.jsonl').read_text().splitlines()))
    faults = [(a['at'] * 1000, b['at'] * 1000) for a, b in zip(rows, rows[1:])
              if b['majflt'] > a['majflt']]
    safepoints = [(int(t) - int(ns) / 1e6, int(t)) for t, ns in re.findall(
        r'\[(\d+)ms\] Safepoint .*?Total: (\d+) ns', (folder / 'pauses.log').read_text())]
    windows = [int(re.search('PROBE ' + mode + r'StartMs (\d+)', log)[1])
               for mode in ('still', 'sample')]
    events = subprocess.check_output([
        'java', '-XX:ActiveProcessorCount=2', '-Xmx384m', 'tools/FrameEvents.java',
        folder / 'travel.jfr', str(origin), str((windows[-1] + 25100) * 1000000), 'fresh'
    ], text=True)
    gc, samples, waits = [], [], []
    for line in events.splitlines():
        r = line.split('\t')
        if r[0] == 'pause':
            gc.append((int(r[1]) / 1e6, int(r[2]) / 1e6))
        if r[0] == 'stack' and r[3] == 'client':
            if r[4].endswith('Sample'):
                samples.append((int(r[1]) / 1e6, r[6]))
            else:
                waits.append((int(r[1]) / 1e6, int(r[2]) / 1e6))
    assert safepoints and gc and samples
    for mode, start in zip(('still', 'sample'), windows):
        window = sorted(((ms, end) for ms, end in frames if start <= end < start + 25000),
                        reverse=True)
        tail = window[:math.ceil(len(window) / 100)]
        stacks = [(t, s) for t, s in samples if start <= t < start + 25000]
        slow = [s for t, s in stacks if any(end-ms <= t < end for ms, end in tail)]

        def overlaps(events, offset=0):
            return sum(max(0, min(end+offset, b) - max(end+offset-ms, a))
                       for ms, end in tail for a, b in events)

        def fault_frames(offset):
            return sum(any(end+offset-ms < b and end+offset > a for a, b in faults)
                       for ms, end in tail)

        def visible(stack):
            return 'RenderSectionManager.tickVisibleRenders' in stack

        print(arm, mode, len(tail), round(sum(ms for ms, _ in tail)),
              round(overlaps(gc)), round(overlaps(safepoints)), round(overlaps(waits)),
              [fault_frames(i) for i in (0, 25, 50, 100)],
              [round(overlaps(gc, i)) for i in (0, 25, 50, 100)],
              sum(visible(s) for _, s in stacks), len(stacks),
              sum(map(visible, slow)), len(slow),
              sum('Minecraft.tick >' in s for s in slow),
              sum('GameRenderer.render' in s for s in slow))


if __name__ == '__main__':
    print('arm mode n tail_ms gc_ms sp_ms wait_ms faults[0,25,50,100] gc_ms[0,25,50,100]'
          ' visible samples slow_visible slow_samples slow_tick slow_render')
    for name in ('A1', 'C1', 'C2', 'A2'):
        report(name)
