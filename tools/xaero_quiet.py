"""Validate one 30-second Xaero preflight from the archived sensors format."""
import json
import sys
from statistics import median


def check(rows):
    if len(rows) != 16 or not 30 <= rows[-1]['at'] - rows[0]['at'] < 32:
        raise ValueError('Expected 16 samples covering 30 seconds')
    if not all(r.get('apps', '').strip() for r in (rows[0], rows[-1])):
        raise ValueError('Missing GPU process list')
    for a, b in zip(rows, rows[1:]):
        if not 1 <= b['at'] - a['at'] <= 3 or b['thms'] < a['thms']:
            raise ValueError('Sampling gap or throttle time reset')
    delta = rows[-1]['thms'] - rows[0]['thms']
    if not 0 <= delta <= 500:
        raise ValueError('Package throttle surge')
    cpu = [r['cpu_package_c'] for r in rows]
    halves = median(cpu[:8]), median(cpu[8:])
    if not abs(halves[0] - halves[1]) <= 4:
        raise ValueError('CPU temperature drift')
    for r in rows:
        if not 0 <= float(r['gpu'].split(',')[4]) < 10 or not r['avail'] > 12*1024**2:
            raise ValueError('GPU busy or insufficient memory')
        for line in r.get('apps', '').splitlines():
            if 'MiB' in line and 'kwin_wayland' not in line:
                raise ValueError('Competing GPU application')
    return halves, delta


if __name__ == '__main__':
    with open(sys.argv[1]) as stream:
        print(check(list(map(json.loads, stream))))
