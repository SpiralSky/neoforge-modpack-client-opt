"""Rebuild the small A1 sample index from archived logs and JFRs (offline only)."""
from bisect import bisect_right
from collections import Counter
from hashlib import sha256
from itertools import accumulate
import json
from pathlib import Path
import re
import subprocess
import tempfile

INDEX = Path(__file__).with_name('flight_samples.json')
ROOT = INDEX.parents[1]


# Nested evidence for interpreting the costs. Never add these to the ledger.
DETAILS = {
    'animate': ('BiomeManager.',),
    'create': ('WaitGroup.await',),
    'curios': ('com.atsuishio.superbwarfare.',),
    'display': ('GLFW.glfwSwapBuffers', 'GLFW.glfwPollEvents'),
    'xaero': ('MapProcessor.onRenderProcess',),
}


def subsystem(stack):
    # Specific hooks take precedence over their callers.
    if 'org.mtr.map.MapTileResource' in stack:
        return 'mtr'
    if ('FogRenderer.' in stack or 'sodiumextra.' in stack or
            ('synthetic.args.Args$' in stack and 'OcclusionCuller.processQueue' in stack)):
        return 'fog'
    if 'xaero.map.MapProcessor' in stack:
        return 'xaero'
    if 'flywheel.' in stack or 'com.simibubi.create.' in stack or 'SableRaycastHelper.' in stack:
        return 'create'
    if re.search(r'sodium\.client\.(render\.(chunk|SodiumWorldRenderer)|world\.cloned)', stack):
        return 'sodium'
    if re.search(r'EntityRenderDispatcher|BlockEntityRenderDispatcher|LevelRenderer\.renderEntity', stack):
        return 'entities'
    if 'ClientLevel.animateTick' in stack:
        return 'animate'
    if re.search(r'pollLightUpdates|LightEngine|handleLevelChunkWithLight|handleForgetLevelChunk|LightTexture.updateLightTexture', stack):
        return 'lighting'
    if re.search(r'hudBatching|client\.gui\.Gui\.render', stack):
        return 'hud'
    if 'top.theillusivec4.curios.' in stack:
        return 'curios'
    if re.search(r'ClientHooks.fire|ClientHooks.dispatchRenderStage|EventBus.post', stack):
        return 'events'
    if 'Minecraft.tick' in stack:
        return 'tick'
    if re.search(r'LevelRenderer.render(Sky|Clouds)', stack):
        return 'sky'
    if re.search(r'GameRenderer.pick|ProjectileUtil.getEntityHitResult|Camera.setup|onCameraSetup', stack):
        return 'camera'
    if re.search(r'Window.updateDisplay|RenderTarget.bindWrite|RenderSystem.clear|org.lwjgl.opengl.', stack):
        return 'display'
    if re.search(r'LevelRenderer.renderSectionLayer|sable\$preRenderBEs|sable\$renderLevel', stack):
        return 'layers'
    return 'other'


def launch_breakdown(folder, a, lines):
    debug = (folder/'logs/debug.log').read_bytes()
    if sha256(debug).hexdigest() != '48a25eed51e7aab06fc9449b4d73a0f4920d324488a8929a8f89a63d24d02ca6':
        raise ValueError('Changed v15 debug log')
    # All log markers are on the same day. Anchor local time to the probe epoch.
    entries = [(int(h)*3600000 + int(m)*60000 + int(s)*1000 + int(ms), msg)
               for h, m, s, ms, msg in re.findall(
                   r'^\[31Dec2026 (\d\d):(\d\d):(\d\d)\.(\d{3})\] (.*)$',
                   debug.decode(errors='replace'), re.M)]

    def marker(text, index=0):
        return [t for t, msg in entries if text in msg][index]

    def observations(key):
        return [int(line.split('\t')[1]) for line in lines if line.startswith(key+'\t')]

    flight = marker(f"PROBE sampleStartMs {a['start_ms']}")
    offset = a['start_ms'] - flight
    title = marker('PROBE screen net.minecraft.client.gui.screens.TitleScreen')
    reload_start = marker('Reloading ResourceManager:')
    stages = [
        ('JVM to ModLauncher', marker('ModLauncher running:')),
        ('Launcher to FML scan', marker('Scanning for mods and other resources')),
        ('FML scan to last discovery', marker('ModDiscoverer/SCAN]: Found', -1)),
        ('Discovery to resource reload', reload_start),
        ('Reload start to first atlas', marker('TextureAtlas/]: Created:')),
        ('First to last atlas creation log', marker('TextureAtlas/]: Created:', -1)),
        ('Last atlas to title', title),
        ('Title to integrated server', marker('Starting integrated minecraft server')),
        ('Server to ModernFix ready', marker('Game took ')),
        ('Ready to join', marker('Bench joined the game')),
        ('Join to world probe', marker('PROBE world false 260')),
        ('World probe to EMI finish', marker('Reloaded EMI in ')),
        ('EMI finish to flight', flight),
    ]
    previous, = set(observations('jvmMs'))
    previous -= offset
    timeline = []
    for label, stamp in stages:
        if stamp < previous:
            raise ValueError(f'Out of order: {label}')
        timeline.append([label, stamp-previous])
        previous = stamp
    spans = {}
    for key in ('bakeModels', 'stitch'):
        times = [t-offset for t in observations(key) if reload_start <= t-offset < title]
        spans[key] = [len(times), max(times)-min(times)]
    load_ns, = observations('loadNs')
    def duration(pattern):
        value, = [int(match[1]) for t, msg in entries if t < flight and (match := re.search(pattern, msg))]
        return value
    return dict(timeline_ms=timeline, sampled_spans_ms=spans, server_load_ns=load_ns,
                emi_ms=duration(r'Reloaded EMI in (\d+)ms'),
                lag_ms=duration(r'Running (\d+)ms or \d+ ticks behind'))


def audit_methods(stacks):
    """One innermost non-library frame per CPU sample. Preserve trace order for ties."""
    libraries = ('java.', 'javax.', 'jdk.', 'sun.', 'it.unimi.', 'org.lwjgl.',
                 'net.neoforged.bus.EventListenerFactory$', 'com.google.common.')
    for key in ('events', 'animate', 'xaero', 'create', 'sodium'):
        rows = stacks[key]
        methods = Counter(next((m for m in row if not m.startswith(libraries) and
                                '$$Lambda' not in m), '<library only>') for row in rows)
        print(key, len(rows))
        for name, count in methods.most_common(10):
            print(f'{count:3} {name}')
    # v19 can predecode runs but still issues all draw and engine calls.
    decode = 'org.mtr.map.MapTileResource.lambda$dataUpdated$0'
    leaves = [row for row in stacks['mtr'] if row[0] == decode]
    if len(leaves) != 1 or any('BiomeManager.getFiddledDistance' in m for m in leaves[0]):
        raise ValueError('Changed MTR decode coverage')
    for rows in stacks.values():
        for row in rows:
            if any(m.endswith(('FrustumIntersection.testAab','FrustumIntersection.testSphere',
                               'Frustum.cubeInFrustum','RegionTexture.writeCacheMapData',
                               'ClientPacketListener.readSectionList')) for m in row[:1]):
                raise ValueError('Reprice structural leaf coverage')
    print('v19 MTR decode leaf 1/36, no sampled visibility, height or mask leaf')
    # The wave projection adds disjoint shares within the same bucket.
    for key, method, expected in (
            ('xaero', 'xaero.map.region.LayeredRegionManager.applyToEachLoadedLayer', 3),
            ('events', 'xaero.common.core.XaeroMinimapCore.onWorldModelViewMatrix', 2),
            ('sodium', 'net.caffeinemc.mods.sodium.client.world.cloned.ClonedChunkSectionCache.cleanup', 6)):
        hits = [row for row in stacks[key] if method in row]
        if len(hits) != expected or any(
                'net.minecraft.world.level.biome.BiomeManager.getFiddledDistance' in row or
                'stepsword.mahoutsukai.proxy.ClientProxy.getAllEntities' in row for row in hits):
            raise ValueError('Changed or overlapping v18 samples: '+method)
        print(key, method, len(hits), '/', len(stacks[key]))
    for key, rows in stacks.items():
        for method in ('net.minecraft.world.level.biome.BiomeManager.getFiddledDistance',
                       'stepsword.mahoutsukai.proxy.ClientProxy.getAllEntities',
                       'dev.engine_room.flywheel.impl.task.WaitGroup.await'):
            count = sum(method in row for row in rows)
            if count:
                print(key, method, count, '/', len(rows))


def extract(folder, a, classes, launch=False, audit=False):
    for name, key in [('A.out', 'log_sha256'), ('A.jfr', 'trace_sha256')]:
        if sha256((folder/name).read_bytes()).hexdigest() != a[key]:
            raise ValueError(f'Changed {folder/name}')
    log = (folder/'A.out').read_text(errors='replace')
    frames = json.loads(re.search(r'PROBE end \d+ (\[[\d, ]+\])', log)[1])
    if (len(frames), sum(frames)) != (a['frames'], a['elapsed_ns']):
        raise ValueError('Pre window mismatch')
    end = a['end_ms'] * 10**6
    ends = list(accumulate(frames, initial=end-sum(frames)))
    lines = subprocess.check_output([
        'java', '-XX:ActiveProcessorCount=1', '-Xmx256m', '-cp', classes, 'FrameEvents',
        folder/'A.jfr', str(a['start_ms']*10**6), str(end), 'ledger' if launch else 'full'], text=True).splitlines()
    counts = Counter()
    hitches = {i: Counter() for i, ns in enumerate(frames) if ns > 33_000_000}
    kinds = Counter()
    details = Counter()
    stacks = {}
    for line in lines:
        row = line.split('\t')
        if (row[0] != 'stack' or row[3] != 'client' or
                row[4] not in ('ExecutionSample', 'NativeMethodSample')):
            continue
        kinds[row[4]] += 1
        key = subsystem(row[6])
        counts[key] += 1
        if audit:
            stacks.setdefault(key, []).append(row[6].split(" > "))
        for method in DETAILS.get(key, ()):
            if method in row[6]:
                details[key + '/' + method] += 1
        i = bisect_right(ends, int(row[1])) - 1
        if i in hitches:
            hitches[i][key] += 1
    j = a['jfr']
    for key, value in [('samples', counts.total()), ('hitches33', len(hitches)),
                       ('map33', sum(c['mtr'] for c in hitches.values())),
                       ('hitch_samples', sum(c.total() for c in hitches.values()))]:
        if j.get(key, value) != value:
            raise ValueError(f'JFR mismatch: {key}')
    if audit:
        audit_methods(stacks)
    # Round non-hitches up to 0.1 ms for conservative overhead crossings.
    bins = Counter((ns+99_999)//100_000 for ns in frames if ns <= 33_000_000)
    extra = {'launch': launch_breakdown(folder, a, lines)} if launch else {}
    return dict(**extra, kinds=kinds, details=details, a1_sha256=sha256(json.dumps(a, sort_keys=True).encode()).hexdigest(),
                nonhitch_bins=dict(bins), counts=counts, hitches=[[frames[i], c] for i, c in hitches.items()])


def rebuild(audit=False):
    result = {}
    with tempfile.TemporaryDirectory() as classes:
        subprocess.run(['javac', '-proc:none', '-d', classes, ROOT/'tools/FrameEvents.java'], check=True)
        for version in ((15,) if audit else (14, 15, 16)):
            path = ROOT/f'inworld-v{version}-flight-2026-12-31.json'
            a = json.loads(path.read_text())['arms']['A1']
            folder = next(p.parent for p in (ROOT/'build').glob(f'inworld-v{version}-*/A.out')
                          if sha256(p.read_bytes()).hexdigest() == a['log_sha256'])
            result[a['trace_sha256']] = extract(folder, a, classes, launch=version == 15, audit=audit)
    if audit:
        index = json.loads(INDEX.read_text())
        if json.loads(json.dumps(result[a["trace_sha256"]])) != index[a["trace_sha256"]]:
            raise ValueError("Ledger mismatch")
        return
    INDEX.write_text(json.dumps(result, indent=2, sort_keys=True)+'\n')


if __name__ == '__main__':
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--audit-v15', action='store_true')
    rebuild(parser.parse_args().audit_v15)
