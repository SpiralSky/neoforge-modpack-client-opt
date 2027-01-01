"""Read matching saved logs, Mesa samples and process telemetry."""
import datetime as dt
import pathlib
import re
import statistics
import sys
from collections import Counter

for tag in sys.argv[1:]:
    def read(ext):
        return pathlib.Path(tag + '.' + ext).read_text(errors='replace')
    log = read('log')
    times = []
    for marker in ['ModLauncher running:', "Launching target 'forgeclient'", 'NeoForge mod loading,',
                   'Reloading ResourceManager:', 'minecraft:textures/atlas/blocks.png-atlas', 'Game took ']:
        line = next(line for line in log.splitlines() if marker in line)
        times.append(dt.datetime.strptime(line[1:23], '%d%b%Y %H:%M:%S.%f'))
    seconds = float(re.search(r'Game took ([\d.]+) seconds', log)[1])
    fps = list(map(float,read('hud/fps').split()))[-10:]
    assert len(fps) == 10 and min(fps) > 0
    proc = next(line.split() for line in read('scope').splitlines() if line.startswith(tag + ' '))
    assert proc[1] != 'None' and proc[3] == '143'
    counts = Counter(re.findall(r'^\[.*?\] \[[^\]]+/(WARN|ERROR|FATAL)\]', log, re.M))
    print(tag, seconds, 's', proc[2], 'KiB', statistics.mean(fps), 'FPS', counts)
    print('  intervals ms', round(seconds*1000 - (times[-1]-times[0]).total_seconds()*1000),
          *[round((b-a).total_seconds()*1000) for a,b in zip(times,times[1:])])

if len(sys.argv) == 5:
    import json
    def roster(name):
        block = pathlib.Path(name+'.log').read_text().split('Mod List:')[1].split('\n[')[0]
        return {line.strip() for line in block.splitlines()[3:] if line.strip()}
    base, repeat, cold, warm = sys.argv[1:]
    reference = roster(base)
    expected = reference | {'iliekguns67 Client Optimizations 0.1.0 (iliekguns67_opt)'}
    assert reference and reference == roster(repeat)
    assert expected == roster(cold) == roster(warm)
    print('NeoForge list entries', len(reference), '->', len(expected))
    def profile(name):
        return json.loads(pathlib.Path(name+'.json').read_text())['spans']
    misses = profile(cold)['objMiss']['count']
    hits = profile(warm)['objHit']['count']
    assert hits == misses and hits > 0
    print('cold misses', misses, 'warm hits', hits)
    for tag in sys.argv[1:]:
        log = pathlib.Path(tag+'.log').read_text()
        def stamp(marker):
            text = next(line for line in log.splitlines() if marker in line)
            return dt.datetime.strptime(text[1:23], '%d%b%Y %H:%M:%S.%f')
        scan = stamp('possible gunpack(s)') - stamp('Start scanning for gun packs')
        scenes = re.search(r'Registering Ponder Scenes took (.*)',log)
        print(tag, 'TACZ scan ms',round(1000*scan.total_seconds()),'Ponder scenes',
              scenes[1] if scenes else 'unreported', 'MTR 423 vehicles', 'Loaded 423 vehicles' in log)
