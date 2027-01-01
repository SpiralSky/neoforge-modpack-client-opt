"""Reject missing, reset or idle treatment counters inside the timed window."""
import math
import re
from pathlib import Path

FBO = re.compile(r' writers=\{[^}\n]*\} fbo=(\d+),(\d+),(\d+)[ \r]*(?=\n|$)')
ROW = re.compile(r'OPT region (\d+) regionsSkipped=(\d+) regionsScanned=(\d+) regionsInvalidated=(\d+)')


def measured_window(log, origin):
    rows = [tuple(map(int, row)) for row in ROW.findall(log)]
    rows = [r for r in rows if 20000 <= r[0] - origin < 45000]
    if (len(rows) < 2 or rows[0][0] - origin > 21000 or rows[-1][0] - origin < 44000
            or any(not 0 < b[0]-a[0] <= 1500 or any(y < x for x, y in zip(a, b))
                   for a, b in zip(rows, rows[1:]))):
        raise ValueError('missing or discontinuous region samples')
    delta = tuple(b-a for a, b in zip(rows[0][1:], rows[-1][1:]))
    return rows[0][0]-origin, rows[-1][0]-origin, delta


def counters(log, origin):
    start, end, delta = measured_window(log, origin)
    if not delta[0]:
        raise ValueError('zero region skips')
    return start, end, delta


def route(log, origin, travel):
    if "PROBE route blocked" in log:
        raise ValueError("gameplay interrupted")
    samples = []
    for line in log.splitlines():
        if 'PROBE route ' in line:
            t, x, z = map(float, line.split('PROBE route ', 1)[1].split())
            if not all(map(math.isfinite, (t, x, z))):
                raise ValueError('nonfinite position')
            if 20000 <= t-origin < 45000:
                samples.append((t-origin, x, z))
    if (not samples or samples[0][0] > 21000 or samples[-1][0] < 44000 or
            any(not 0 < b[0]-a[0] <= 1500 for a, b in zip(samples, samples[1:]))):
        raise ValueError('missing route samples')
    distances = []
    for start in range(20000, 45000, 5000):
        points = [(x, z) for t, x, z in samples if start <= t < start+5000]
        distance = math.dist(points[0], points[-1])
        if travel and distance < 4:
            raise ValueError('stalled travel')
        distances.append(distance)
    if not travel and any(math.dist(samples[0][1:], p[1:]) > .05 for p in samples):
        raise ValueError('stationary drift')
    return distances


def fbo_counts(log, origin, *, window=counters):
    start, end, _ = window(log, origin)
    samples = []
    for row in ROW.finditer(log):
        if start <= int(row[1])-origin <= end:
            suffix = FBO.match(log, row.end())
            if not suffix:
                raise ValueError('missing FBO counters')
            sample = tuple(map(int, suffix.groups()))
            if samples and any(b < a for a, b in zip(samples[-1], sample)):
                raise ValueError('FBO counter reset')
            samples.append(sample)
    hits, misses, invalidations = (b-a for a, b in zip(samples[0], samples[-1]))
    if not hits + misses:
        raise ValueError('inactive FBO hook')
    return dict(hits=hits, misses=misses, invalidations=invalidations)


if __name__ == '__main__':
    import sys
    for path in map(Path, sys.argv[1:]):
        launch = next(line for line in (path/'scope').read_text().splitlines() if line.endswith(' F7'))
        print(path, counters((path/'minecraft/game.out').read_text(errors='replace'),
                             round(float(launch.split()[0])*1000)))
