"""Check archived fresh-travel Curios activity offline. No launch or performance verdict."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import re

from fresh_capture import verify, window
from fresh_travel import CURIO_PRODUCT as PRODUCT, OPT, properties

HELPER = 'dev.spiral.opt.CurioKey.assemble'
JOIN = ['java.util.StringJoiner.toString', HELPER, 'top.theillusivec4.curios.Curios.itemCacheKey']
CALLER = 'com.atsuishio.superbwarfare.item.curio.ParachuteItem$Companion.isParachuteOpen$lambda$3'


def check_inputs(manifest, arm):
    config = properties(arm)
    for name, digest in [('mods/'+OPT, PRODUCT),
                         ('config/iliekguns67-opt.properties', hashlib.sha256(config.encode()).hexdigest())]:
        matches = [line.partition('  ')[0] for line in manifest.splitlines() if line.partition('  ')[2] == name]
        if matches != [digest]:
            raise ValueError('Missing, duplicate or wrong input '+name)


def counter(log, start, end, arm):
    rows = []
    for line in log.splitlines():
        if 'OPT curioKey' in line:
            match = re.search(r'\bOPT curioKey (\d+) (\d+)\s*$', line)
            if not match or line.count('OPT curioKey') != 1:
                raise ValueError('Malformed or skipped Curios hook')
            rows.append(tuple(map(int, match.groups())))
    if arm == 'control':
        if rows:
            raise ValueError('Unexpected control counter')
        return None
    if any(n <= 0 for _, n in rows) or any(
            b-a < 500 or y < x for (a,x),(b,y) in zip(rows,rows[1:])):
        raise ValueError('Reset or invalid Curios reports')
    before = [r for r in rows if r[0] <= start]
    after = [r for r in rows if r[0] >= end]
    inside = [r for r in rows if start < r[0] < end]
    if not before or not after or len(inside) < 2:
        raise ValueError('Missing Curios brackets')
    span = [before[-1], *inside, after[0]]
    if any(b[0]-a[0] > 1500 for a,b in zip(span,span[1:])):
        raise ValueError('Discontinuous Curios reports')
    delta = inside[-1][1]-inside[0][1]
    if delta <= 0:
        raise ValueError('No interior Curios applications')
    return dict(report_ms=[inside[0][0], inside[-1][0]], reports=len(inside), jvm_delta=delta)


def inspect(folder, arm):
    if folder.is_symlink():
        raise ValueError('Linked capture directory')

    def file(name):
        path = folder/name
        if path.is_symlink() or not path.is_file():
            raise ValueError('Missing or linked '+name)
        return path

    check_inputs(file('inputs.sha256').read_text(), arm)
    receipt = json.loads(file('diagnostic.json').read_text())
    log = file('game.out').read_text(errors='replace')
    start, end = window(log)
    if log.index('PROBE sampleStartMs') > log.index('PROBE sampleEndMs'):
        raise ValueError('Reversed probe markers')
    readings = list(map(json.loads, file('pressure.jsonl').read_text().splitlines()))
    samples = Counter()

    def events(lines):
        for line in lines:
            row = line.rstrip().split('\t')
            if row[0] == 'renderAlloc':
                kind, stack = row[0], row[4]
            elif row[0] == 'stack':
                kind, stack = row[4], row[6]
            else:
                yield line
                continue
            if HELPER in stack and start*1_000_000 <= int(row[1]) < end*1_000_000:
                frames = stack.split(' > ')
                if arm == 'control' and HELPER in frames:
                    raise ValueError('Unexpected control helper')
                if kind == 'renderAlloc' or (row[3] == 'client' and kind in ('ExecutionSample', 'NativeMethodSample')):
                    # Even non-target lookups can reach assemble. Only count the
                    # terminal join under the exact archived caller, once per sample.
                    for idx, frame in enumerate(frames):
                        if frame == JOIN[0] and frames[idx:idx+3] == JOIN and CALLER in frames[idx+3:]:
                            samples[kind] += 1
                            break
            yield line

    with file('stacks.tsv').open() as stacks:
        checked = verify(log, readings, events(stacks))
    # Match the fields produced by verify, including tuples serialized as JSON lists.
    for key, value in json.loads(json.dumps(checked)).items():
        if receipt.get(key) != value:
            raise ValueError('Diagnostic receipt mismatch '+key)
    status = 'diagnosis only'
    if arm == 'treatment' and not samples:
        status = 'client path unconfirmed - diagnosis only'
    return dict(arm=arm, window_ms=[start,end], counter=counter(log,start,end,arm),
                client_join_samples=samples, client_join_seen=bool(samples), status=status)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('arm', choices=('control','treatment'))
    parser.add_argument('folder', type=Path)
    args = parser.parse_args()
    result = inspect(args.folder, args.arm)
    print(json.dumps(result, indent=2))
    if args.arm == 'treatment' and not result['client_join_seen']:
        raise SystemExit('No sampled client parachute join')
