"""Read-only retrospective for one completed fresh travel diagnostic.

Run python3 -B tools/travel_attribution.py build/inworld-... . Outputs JSON
on stdout, never a passing benchmark receipt. The clock fit uses duration
fingerprints, so the comparisons are exploratory. Paths overlap. Read
sampled_frames and total frame counts before ranking leads. A missing path
has zero observed samples, which cannot prove zero activity. "Clean" excludes
recorded faults, pauses, safepoints and render waits. Scheduling is unknown.
Slow bins are (4.17, 8], (8, 16.667] and >16.667 ms runTicks. Smooth
controls require a <=1/240 s MangoHud frame and exclude uncertain edges.
"""
import argparse
from bisect import bisect_right
from collections import Counter, defaultdict
import csv
import json
import math
from pathlib import Path
import re
from statistics import median

from framepacing_window import pressure
from fresh_capture import frame_summary, slow_frames, window
from region_window import route

MS = 1_000_000
WINDOW = 25000*MS
HITCH = 16_667_000
SPIKE = re.compile(r'OPT (\d+) SPIKE ns=(\d+) ')
SAFEPOINT = re.compile(r'\[(\d+)ms\] Safepoint "[^"]+".*?Total: (\d+) ns')


def align(spikes, frames):
    """Fit on unique >25 ms signatures. Independently check the shorter hitches."""
    long = [(t,n) for t,n in frames if n > HITCH-MS]
    offsets = []
    for end, duration in spikes:
        if duration <= 25*MS:
            continue
        possible = [t-end for t,n in long if abs(n-duration) <= MS and 0 < t-end < frames[-1][0]-WINDOW]
        if len(possible) == 1:
            offsets.extend(possible)
    if len(offsets) < 4:
        raise ValueError('Ambiguous or insufficient long-frame anchors')
    offset = round(median(offsets))
    checks = []
    for end, duration in spikes:
        if duration > HITCH:
            matches = [abs(t-end-offset) for t,n in long
                       if abs(n-duration) <= MS and abs(t-end-offset) <= MS]
            if len(matches) != 1:
                raise ValueError('Hitch does not match exactly one MangoHud frame within 1 ms')
            if duration <= 25*MS:
                checks.append(matches[0])
    if len(checks) < 3:
        raise ValueError('Missing independent clock checks')
    return dict(offset_ns=offset, anchors=len(offsets), held_out=len(checks), max_held_out_ns=max(checks))


def pressure_spans(rows, start_ms):
    """Return fault *brackets*. No individual fault timestamp or thread is implied."""
    veto = None
    try:
        pressure(rows, start_ms/1000-20)
    except ValueError as exc:
        if str(exc) != 'Fault or swap veto':
            raise
        veto = str(exc)
    faults = []
    for left, right in zip(rows, rows[1:]):
        a,b = (round(x['at']*1e9)-start_ms*MS for x in (left,right))
        delta = right['majflt']-left['majflt']
        if delta and a < WINDOW and b > 0:
            faults.append((a,b,delta))
    return faults, veto


def classify(t, spikes, frames, offset):
    """Return a conservative class and frame index. All times are relative ns."""
    i = bisect_right(spikes, (t, math.inf))
    if i < len(spikes):
        end, duration = spikes[i]
        if end-duration+MS <= t < end:
            return 'slow', i
        if t >= end-duration:
            return 'uncertain', None
    if i and t < spikes[i-1][0]+MS:
        return 'uncertain', None
    j = bisect_right(frames, (t+offset, math.inf))
    if 0 < j < len(frames):
        end, duration = frames[j]
        # Require a sample in the same <= 1/240 s frame even at +/-1 ms alignment.
        if duration*240 <= 1_000_000_000 and frames[j-1][0]+MS <= t+offset < end-MS:
            return 'smooth', j
    return 'uncertain', None


# A stack may establish several caller relationships, once each. Separate the
# actual child from similar names in unrelated mods and from hot parents.
TILE = ('org.mtr.map.MapTileResource.generate > ', 'org.mtr.neoforge.ModEventBusClient.chunkLoad > ')
COLOR = ('org.mtr.map.MapTileResource.getBlockColor > ', *TILE)
PATHS = {
    'mtr.tile': TILE,
    'mtr.color': COLOR,
    'mtr.color.biome': ('BiomeManager.getBiome > ', *COLOR),
    'mtr.color.state': ('Level.getBlockState > ', *COLOR),
    'mtr.passenger': ('org.mtr.render.RenderVehicles.lambda$render$10 > ',),
    'mtr.station': ('org.mtr.MTRClient.findStation',),
    'mtr.platform': ('org.mtr.MTRClient.findClosePlatform',),
    'create.pick': ('BigOutlines.lambda$pick$',),
    'create.base': ('BigOutlines.lambda$pick$', 'SableRaycastHelper.lambda$rayCastUntilWithSublevels$0 > '),
    'sky': ('ClientLevel.getSkyColor',),
    'fog': ('FogRenderer.setupColor',),
    'sodium.culler': ('OcclusionCuller.processQueue',),
    'sodium.args': ('synthetic.args.Args$', 'OcclusionCuller.processQueue'),
    'sodium.visible': ('RenderSectionManager.tickVisibleRenders',),
    'curios.layer': ('curios.client.render.CuriosLayer.',),
    'curios.parachute': ('curios.Curios.itemCacheKey', 'ParachuteItem$Companion.isParachuteOpen'),
    'drone.entity': ('SbwEntityResolver.entityTypeMatches',),
    'drone.item': ('SbwItemResolver.stackMatches',),
    'sbw.prone': ('superbwarfare.event.ClientEventHandler.isProne',),
    'sbw.thermal': ('superbwarfare.event.ClientEventHandler.hasThermalImagingGoggles',),
    'iris.phase': ('IrisRenderingPipeline.setPhase',),
    'emi.search': ('EmiSearch.search',),
    'xaero': ('xaero.',),
}


def paths(stack):
    stack += ' > '  # Delimit synthetic method ordinals even on truncated stacks.
    for name, parts in PATHS.items():
        if all(part in stack for part in parts):
            yield name
    if 'dev.spiral.opt.QuartCache.' in stack:
        caller = next((name for pattern,name in [('MapTileResource.', 'mtr'), ('ClientLevel.doAnimateTick', 'animate'),
                                                 ('xaero.', 'xaero')] if pattern in stack), 'other')
        yield 'quart.'+caller
        # Only these helpers run exclusively on a miss. A distance sample alone
        # does not identify a hit, so this cannot estimate a cache hit rate.
        if 'dev.spiral.opt.QuartCache.next > ' in stack or 'dev.spiral.opt.QuartCache.fiddle > ' in stack:
            yield 'quart.recompute'


def summarize(events, start_ms, spikes, frames, offset, faults, safepoints):
    origin = start_ms*MS
    samples, pauses, waits = [], [], []
    allocations = defaultdict(Counter)
    for line in events:
        row = line.rstrip().split('\t')
        if row[0] not in ('stack', 'pause', 'renderAlloc'):
            continue
        t = int(row[1])-origin
        if row[0] == 'pause':
            pauses.append((t,int(row[2])-origin))
        elif row[0] == 'renderAlloc':
            if 0 <= t < WINDOW:
                for key in ['all', *paths(row[4])]:
                    allocations[key].update(samples=1, weight=int(row[2]))
        elif row[3] == 'client':
            if row[4] in ('ExecutionSample','NativeMethodSample'):
                if 0 <= t < WINDOW:
                    samples.append((t,row[6]))
            else:
                waits.append((t,int(row[2])-origin,row[4],row[6]))

    def exclusions(a,b):
        flags = []
        if a < 0 or b > WINDOW:
            flags.append('boundary')
        if any(x < b and a < y for x,y in pauses):
            flags.append('gc')
        if any(x < b and a < y for x,y in safepoints):
            flags.append('safepoint')
        if any(x < b and a < y for x,y,_ in faults):
            flags.append('fault')
        return flags + [name for x,y,name,_ in waits if x < b and a < y]

    hitches = {}
    clean = {}
    for i,(end,n) in enumerate(spikes):
        a,b = end-n,end+MS
        excluded = exclusions(a,b)
        if not excluded:
            clean[i] = ('clean_hitch' if n > HITCH else
                        'clean_8_to_16_667' if n > 8*MS else 'clean_4_17_to_8')
        if n <= HITCH:
            continue
        hitches[i] = dict(end_ms=end/MS, duration_ms=n/MS, excluded=excluded,
                          fault_bracket=sum(count for x,y,count in faults if x < b and a < y),
                          gc_overlap_ms=sum(max(0,min(end,y)-max(a,x)) for x,y in pauses)/MS,
                          waits=[dict(event=k, ms=(y-x)/MS, stack=s) for x,y,k,s in waits if x < b and a < y],
                          leaves=[], paths=Counter())

    totals = Counter(clean.values())
    totals.update(slow=len(spikes), hitch=len(hitches))
    groups = {k:[] for k in ('all','slow','hitch','clean_hitch','clean_8_to_16_667',
                             'clean_4_17_to_8','clean_smooth')}
    for t,stack in samples:
        label,i = classify(t, spikes, frames, offset)
        row = i,t,stack
        groups['all'].append((None,t,stack))
        if label == 'slow':
            groups['slow'].append(row)
            if i in clean:
                groups[clean[i]].append(row)
            if i in hitches:
                h = hitches[i]
                h['leaves'].append(stack.partition(' > ')[0])
                h['paths'].update(paths(stack))
                groups['hitch'].append(row)
        elif label == 'smooth' and not exclusions(frames[i-1][0]-offset-MS, frames[i][0]-offset+MS):
            groups['clean_smooth'].append(row)

    result = dict(allocations=allocations, hitches=list(hitches.values()))
    for group, rows in groups.items():
        counts = Counter()
        frame_ids = defaultdict(set)
        bins = defaultdict(set)
        for i,t,stack in rows:
            for name in paths(stack):
                counts[name] += 1
                frame_ids[name].add(i)
                bins[name].add(t//(5000*MS))
        summary = dict(samples=len(rows), paths=counts, distinct_5s_bins={k:len(v) for k,v in bins.items()},
                       samples_by_5s=[sum(t//(5000*MS)==i for _,t,_ in rows) for i in range(5)])
        if group != 'all':
            summary.update(sampled_frames=len({i for i,_,_ in rows}),
                           frames_by_path={k:len(v) for k,v in frame_ids.items()})
            if group != 'clean_smooth':
                summary['frames'] = totals[group]
        result[group] = summary
    return result


def read_capture(folder):
    if folder.is_symlink():
        raise ValueError('Linked capture directory')

    def file(name):
        path = folder/name
        if path.is_symlink() or not path.is_file():
            raise ValueError('Missing or linked '+str(name))
        return path

    log = file('game.out').read_text(errors='replace')
    start,end = window(log)
    readings = list(map(json.loads, file('pressure.jsonl').read_text().splitlines()))
    faults,veto = pressure_spans(readings, start)
    safepoints = [((int(t)-start)*MS-int(ns),(int(t)-start+1)*MS)
                  for t,ns in SAFEPOINT.findall(file('pauses.log').read_text())]
    if not any(x < WINDOW and y > 0 for x,y in safepoints):
        raise ValueError('No overlapping safepoint telemetry')
    spikes = [((int(t)-start)*MS,int(ns)) for t,ns in SPIKE.findall(log) if start <= int(t) < end]
    baseline = slow_frames(log,start,end,[])
    if len(spikes) != baseline['frames']:
        raise ValueError('Incomplete SPIKE record')
    if (folder/'frames').is_symlink():
        raise ValueError('Linked frames directory')
    frame_file, = [file(f.relative_to(folder)) for f in (folder/'frames').glob('*.csv') if 'summary' not in f.name]
    with frame_file.open() as stream:
        next(stream)
        next(stream)
        frames = [(int(r['elapsed']),round(float(r['frametime'])*MS)) for r in csv.DictReader(stream)]
    if not frames or any(abs(t-prev-n) > MS for (prev,_),(t,n) in zip(frames,frames[1:])):
        raise ValueError('Elapsed time disagrees with frame durations')
    clock = align(spikes, frames)
    offset = clock['offset_ns']
    metrics = frame_summary(frame_file, offset)
    with file('stacks.tsv').open() as events:
        result = summarize(events, start, spikes, frames, offset, faults, safepoints)
    if not min(result['all']['samples_by_5s']):
        raise ValueError('Incomplete JFR coverage')
    result.update(status='VETO - diagnosis only' if veto else 'diagnosis only',
                  pressure_veto=veto, major_faults=sum(n for _,_,n in faults),
                  max_jvm_swap_kib=max(int(dict(r['mem'])['VmSwap']) for r in readings),
                  max_scope_swap_bytes=max(int(r['cg']['memory.swap.current']) for r in readings),
                  window_ms=[start,end], segments=route(log,start-20000,True), clock=clock,
                  estimated_frames=metrics, spikes={k:baseline[k] for k in ('frames','total_ns','residual_ns')})
    return result


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('folder', type=Path)
    print(json.dumps(read_capture(parser.parse_args().folder), indent=2))
