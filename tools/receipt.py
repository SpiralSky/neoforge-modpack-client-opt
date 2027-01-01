"""Offline correlation. Run with JDK 21 on PATH, no client launches."""
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import statistics
import subprocess
import sys
import zipfile

from bench_inworld import summary

SCRATCH = Path('build/scratch').resolve()


def events(folder, tag, begin, end):
    result = subprocess.check_output(['java','-Xmx256m','-XX:-UsePerfData',f'-Djava.io.tmpdir={SCRATCH}',
        '-cp',SCRATCH,'FrameEvents',folder/f'{tag}.jfr',str(begin),str(end)],text=True)
    pauses, heap, stacks, alloc = [], [], [], {}
    settings = {}
    settle = dict(render_samples=0,model_samples=0,gc_ms=0,max_gc_ms=0)
    for line in result.splitlines():
        kind, x, y, *rest = line.split('\t')
        if kind == 'setting':
            settings[x] = y
        elif kind == 'settleSample':
            settle['render_samples']+=1
            settle['model_samples']+=int(y=='true')
        elif kind == 'settleGC':
            ms=overlap(begin-30_000_000_000,begin,int(x),int(y))/1e6
            settle['gc_ms']+=ms
            settle['max_gc_ms']=max(settle['max_gc_ms'],ms)
        elif kind == 'pause':
            pauses.append((int(x),int(y)))
        elif kind == 'heap':
            heap.append((int(x),int(y),int(rest[0])))
        elif kind == 'stack':
            # Drop unstable hidden-class suffixes from JIT lambda names.
            stack = re.sub(r'[+]0x[0-9a-fA-F]+[.]\d+', '', ' '.join(rest))
            stacks.append((int(x),int(y),stack))
        elif kind == 'allocation':
            alloc[x] = int(y)
    if not settle['render_samples']:
        raise ValueError('Missing settling client samples')
    if not stacks or not alloc:
        raise ValueError('Missing sampled stacks or allocation events')
    return pauses,sorted(heap),stacks,alloc,settings,settle


def overlap(a,b,x,y):
    return max(0,min(b,y)-max(a,x))


def pressure_delta(samples, start, end):
    left = max((p for p in samples if p['ms']*10**6 <= start),key=lambda p:p['ms'],default=None)
    right = min((p for p in samples if p['ms']*10**6 >= end),key=lambda p:p['ms'],default=None)
    if left is None or right is None:
        return None
    return {k:right[k]-left[k] for k in left}


def phases(log):
    events=[dict(name=name,start_ns=int(a),end_ns=int(b),thread=int(t))
            for name,a,b,t in re.findall(r'OPT phase (\w+) (\d+) (\d+) (\d+)',log)]
    marks={name:int(t) for name,t in re.findall(r'OPT mark (\w+) (\d+)',log)}
    if (not {'resourceReload','atlasStitch','bakeModels'} <= {e['name'] for e in events}
            or any(e['start_ns']>=e['end_ns'] or e['name']=='failedReload' for e in events)
            or not 0 < marks.get('constructor',0) < marks.get('resourcesReady',0)):
        raise ValueError('Invalid startup clocks or missing hook activity')
    return dict(constructor_ns=marks['constructor'],ready_ns=marks['resourcesReady'],events=events)


def analyze(folder,tag):
    data = summary(folder,tag)
    log = (folder/f'{tag}.out').read_text(errors='replace')
    frames = json.loads(re.search(r'PROBE end \d+ (\[[\d, ]+\])',log)[1])
    end = int(re.search(r'PROBE sampleEndMs (\d+)',log)[1])*10**6
    begin = end-sum(frames)
    marker = int(re.search(r'PROBE sampleStartMs (\d+)',log)[1])*10**6
    samples_path = folder/f'{tag}.pressure.json'
    samples = json.loads(samples_path.read_text()) if samples_path.exists() else []
    inside = [p for p in samples if begin <= p['ms']*10**6 <= end]
    if inside:
        data['interior_pressure'] = {k:inside[-1][k]-inside[0][k] for k in inside[0]}
        settled=[p for p in inside if p['ms']*10**6 >= end-10_000_000_000]
        data['settled_kib']=statistics.median(p['rss_kib'] for p in settled)
        data['settled_total_kib']=statistics.median(p['rss_kib']+p['swap_kib'] for p in settled)
        data['settled_swap_kib'] = statistics.median(p['swap_kib'] for p in inside
                                                   if p['ms']*10**6 >= end-10_000_000_000)
        data['max_poll_gap_ms'] = max(b['ms']-a['ms'] for a,b in zip(inside,inside[1:]))
    final = folder/f'{tag}.last.json'
    if final.exists():
        samples.append(json.loads(final.read_text()))
    pauses,heap,stacks,alloc,settings,data["settling_30s"] = events(folder,tag,begin,end)
    data['runtime_settings'] = settings
    data['gl_renderer']=re.search(r'OpenGL Renderer: ([^\n]+)',log)[1].strip()
    sampled=Counter(s.split()[2] for x,y,s in stacks if begin<=x<end and
                    s.startswith(('client ExecutionSample ','client NativeMethodSample ')))
    data['client_stage_samples']=dict(sampled)
    data['worker_execution_samples']=dict(Counter(s.split()[0] for x,y,s in stacks
        if begin<=x<end and s.startswith('quad-pack-') and 'ExecutionSample' in s))
    data['attach_timeouts_ms']=[int(x) for x in re.findall(r"target process \d+ doesn't respond within (\d+)ms",log)]
    data['s1mtr_attach_failures']=log.count('S1MTR global core agent installation failed')
    loading,_,world = log.partition('PROBE world ')
    data['gl_invalid_operation'] = dict(loading=loading.count('GL_INVALID_OPERATION'),
                                        in_world=world.count('GL_INVALID_OPERATION'))
    data['gl_errors']={k:len(re.findall(r'OpenGL debug message: [^\n]*type=ERROR',part))
                       for k,part in [('loading',loading),('in_world',world)]}
    atlas=loading.find('minecraft:textures/atlas/blocks.png-atlas')
    data['gl_before_block_atlas']=loading[:atlas].count('GL_INVALID_OPERATION') if atlas>=0 else None
    data['phantom_caller_traces']=loading.count('PhantomSpriteManager.renderTick(')
    data['repaired']=log.count('OPT repaired dynamic texture storage')
    stats=re.findall(r'OPT retained ([^\n]+)',log)
    data['retained']=[{k:int(v) for k,v in re.findall(r'(\w+)=(\d+)',line)} for line in stats]
    data['potato']=re.findall(r'PROBE potato (.+)',log)
    data['quark_warning_lines']=sum('WARN]' in line and 'quark' in line.lower() for line in log.splitlines())
    data['quark_category_warnings']=sum('WARN]' in line and 'Detected quark:' in line and
                                        'mob category' in line for line in log.splitlines())
    data['startup_phases']=phases(loading)
    data['missing_bake_models']=re.findall(r'Model (\S+) is missing, but was requested in model bake event',log)
    data['storage_bytes']=[{k:int(v) for k,v in re.findall(r'(\w+)=(\d+)',line)}
                           for line in re.findall(r'OPT storage ([^\n]+)',world)]
    if len(data['storage_bytes'])!=2:
        raise ValueError('Missing storage counters')
    data['window']=window(log)
    data['instance_ms_per_frame']={key:data['window'][key]/len(frames)/1e6 for key in
                                   ('workerNs','callerNs','joinNs','prepWallNs','glSubmitNs','sortNs','replayNs','lookupNs')}
    data['snapshots']=snapshots(log)
    timer=re.search(r'PROBE GPU (\d+) (\d+)',log)
    if not timer or not int(timer[1]):
        raise ValueError('GPU timing unavailable')
    data['gpu_samples']=int(timer[1])
    data['gpu_mean_ms']=int(timer[2])/int(timer[1])/1e6
    data['capture_sha256'] = digest(folder/f'{tag}.png')
    data['linked'] = re.findall(r'PROBE linked ([\w.]+)',log)
    if len(set(data['linked'])) != 3:
        raise ValueError('Missing dormant target linkage')
    spikes = []
    worst = max(frames)
    tail = Counter()
    ordinary = Counter()
    client_samples = Counter()
    worst_frame = None
    a = begin
    for i,ns in enumerate(frames):
        b = a+ns
        bucket = tail if ns > 16_600_000 else ordinary
        gc = sum(overlap(a,b,x,y) for x,y in pauses)/1e6
        pressure = pressure_delta(samples,a,b)
        bucket['gc_overlap'] += int(gc > 0)
        if pressure:
            bucket['bracketed'] += 1
            bucket['majflt'] += int(pressure['majflt'] > 0)
            bucket['pgscan'] += int(pressure['pgscan'] > 0)
            bucket['swap_growth'] += int(pressure['swap_kib'] > 0)
            bucket['fault_without_gc'] += int(pressure['majflt'] > 0 and gc == 0)
        if bucket is tail:
            stages = set()
            for x,y,s in stacks:
                if a <= x < b and s.startswith(('client ExecutionSample ','client NativeMethodSample ')):
                    stage = s.split()[2]
                    client_samples[stage] += 1
                    stages.add(stage)
            for stage in stages:
                bucket[stage+'_sampled'] += 1
            if pressure and not gc and not pressure['majflt'] and not pressure['pgscan']:
                bucket['no_gc_fault_scan'] += 1
                if 'render' in stages:
                    bucket['render_without_gc_fault_scan'] += 1
        if ns > 50_000_000 or ns == worst:
            evidence = Counter(s for x,y,s in stacks if x < b and y >= a)
            detail = dict(frame=i,offset_ms=(a-begin)/1e6,duration_ms=ns/1e6,
                gc_ms=sum(overlap(a,b,x,y) for x,y in pauses)/1e6,
                pressure=pressure_delta(samples,a,b),stacks=dict(evidence.most_common()),
                client_intervals=[dict(stack=s,duration_ms=(y-x)/1e6,overlap_ms=overlap(a,b,x,y)/1e6)
                                  for x,y,s in stacks if y>x and x<b and y>a and s.startswith('client ')])
            if ns > 50_000_000:
                spikes.append(detail)
            if ns == worst:
                worst_frame = detail
        a = b
    data.update(hitch_correlates=dict(tail),ordinary_correlates=dict(ordinary),
                hitch_client_samples=dict(client_samples),worst_frame=worst_frame,clock_residual_ms=(begin-marker)/1e6,spikes=spikes,
        gc_ms=sum(overlap(begin,end,x,y) for x,y in pauses)/1e6,
        after_gc_bytes=[n for _,n,_ in heap],committed_bytes=[c for _,_,c in heap],pressure=pressure_delta(samples,begin,end),
        allocation_bytes_per_frame={k:v/len(frames) for k,v in alloc.items()},
        quarter_fps=[len(part)*1e9/sum(part) for part in
                      (frames[i*len(frames)//4:(i+1)*len(frames)//4] for i in range(4))])
    return data


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream,'sha256').hexdigest()


def crops(control,treatment,tag,candidate_tag=None):
    from PIL import Image, ImageChops, ImageStat
    # Fixed from the control screenshot before examining the candidate.
    # Terminal, machine face and upper part of a table between cows.
    regions = [(265,182,20,17),(348,181,22,17),(494,150,26,24)]
    with Image.open(control/f'{tag}.png') as a, Image.open(treatment/f'{candidate_tag or tag}.png') as b:
        if a.size!=(854,480) or b.size!=a.size:
            raise ValueError('Unexpected capture size')
        diff=ImageChops.difference(a.convert('RGB'),b.convert('RGB'))
        return [dict(x=x,y=y,w=w,h=h,mean_absolute_rgb=statistics.mean(
            ImageStat.Stat(diff.crop((x,y,x+w,y+h))).mean)) for x,y,w,h in regions]


def snapshots(log):
    return [{k:int(v) for k,v in re.findall(r'(\w+)=(\d+)',line)}
          for line in re.findall(r'OPT window ([^\n]+)',log)]


def window(log):
    rows=snapshots(log)
    if len(rows)!=2 or not rows[0] or rows[0].keys()!=rows[1].keys():
        raise ValueError('Missing window counters')
    delta={k:rows[1][k]-v for k,v in rows[0].items()}
    if min(delta.values())<0:
        raise ValueError('Counter reset during sample')
    return delta


def replay_gaps(counters):
    gaps=[k for k in ('berHits','entityHits','gpuHits','instancedDraws') if not counters.get(k)]
    if sum(counters.get(k,0) for k in ('partHits','cubeHits','modelHits','bakedHits'))!=counters.get('replayed'):
        gaps.append('unbalanced replays')
    return gaps


def complete(scene):
    # Railways locometal boiler is ordinary chunk geometry.
    return scene == (str([128]*12)+' '+str([128]*8+[0]+[128]*3)+
                     ' cables=128 terminals=128 tables=128 cows=384 drops=384')


def verify_live(data):
    if min(data['window'][k] for k in ('instancedDraws','instances','glSubmitNs','prepWallNs'))<=0:
        raise ValueError('Inactive hardware instancing in measured window')
    if any(data['gl_errors'].values()) or any(data['gl_invalid_operation'].values()):
        raise ValueError('GL error in measured launch')


def expected_runtime(control):
    flags={'-Xms1G':'true','-Dopt.resident=true':'true','-Dopt.diagnostics=true':'true',
           'MALLOC_ARENA_MAX':'4','MALLOC_TRIM_THRESHOLD_':'131072'}
    profile=('-Xmx4096M','-XX:ActiveProcessorCount=12','-XX:+UseG1GC','-Dsun.tools.attach.attachTimeout=500')
    return flags | dict.fromkeys(profile,'true')


def pair(control, treatment):
    result = {}
    reference = None
    scene = None
    opt_hash = None
    for name,folder in [('control',control),('v1.1',treatment)]:
        manifest = json.loads((folder/'results.json').read_text())
        mods = {j.name:digest(j) for j in sorted((folder/'mods').glob('*.jar'))}
        if (not manifest['options']['heavy'] or not manifest['options']['disk'] or not manifest['options']['without_fcp']
                or manifest['options']['control'] != (name == 'control')
                or set(manifest['mods']) != set(mods)):
            raise ValueError('JAR manifest mismatch')
        opt = mods.pop('iliekguns67-client-opt-1.1.0.jar',None)
        if not opt or (opt_hash and opt_hash != opt) or len(mods) != 153 or (reference and mods != reference):
            raise ValueError('Mismatched pair')
        opt_hash = opt
        reference = mods
        if (folder/'retained').read_text()!=('false' if name=='control' else 'true'):
            raise ValueError('Wrong staged switch')
        if 'enableShaders=false' not in (folder/'config/iris.properties').read_text().splitlines():
            raise ValueError('Unexpected shader configuration')
        config=(folder/'config/iliekguns67-opt.properties').read_text().splitlines()
        if 'enabled=true' not in config or 'compiledDraws=true' not in config:
            raise ValueError('Compiled pipeline disabled')
        for flag in ('deferCosmetics','adaptiveVisibility','particleBudget','lightBudget','cullDistantDrops'):
            if flag+'=false' not in config:
                raise ValueError('Quality controls differ')
        arm = dict(path=str(folder.resolve().relative_to(Path.cwd())),options=manifest['options'],opt_sha256=opt)
        resume=folder/'resume-source'
        if resume.is_file():
            source=resume.read_text()
            if not re.fullmatch('inworld-[a-z0-9_]+',source):
                raise ValueError('Invalid resume path')
            old=folder.parent/source
            interrupted=(old/'warm.out').read_text(errors='replace')
            if ('PROBE sampleStartMs' in interrupted or (old/'warm.metrics').exists()
                    or (old/'warm.jfr').stat().st_size):
                raise ValueError('Unexpected prior window')
            for suffix in ('jfr','metrics','out','pressure.json','png'):
                if digest(folder/('cold.'+suffix))!=digest(old/('cold.'+suffix)):
                    raise ValueError('Changed completed window')
            arm['original_cold_path']=str(old.resolve().relative_to(Path.cwd()))
            arm['interrupted_before_sampling']=dict(loading_gl=interrupted.count('GL_INVALID_OPERATION'),
                reached_world='PROBE world' in interrupted,sample_started=False)
        for tag in ('cold','warm'):
            data = analyze(folder,tag)
            if any(data['gl_errors'].values()) or any(data['gl_invalid_operation'].values()):
                raise ValueError('GL error in '+name+' '+tag)
            if name=='control' and any(data['window'][key] for key in ('replayed','gpuHits','instancedDraws')):
                raise ValueError('Unexpected control reuse')
            if name!='control':
                verify_live(data)
                if min(data['window'][k] for k in ('depthHits','replayNs','lookupNs','matchedBytes','prepared','sortNs'))<=0:
                    raise ValueError('Missing v1.1 activity')
                data['replay_gaps']=replay_gaps(data['window'])
                data['inactive_producers']=[key for key in ('modelHits','bakedHits','partHits','cubeHits')
                                            if not data['window'][key]]
            flags=data['runtime_settings'].copy()
            active='false' if name=='control' else 'true'
            if flags.pop('-Dopt.retained='+active,None)!='true' or flags.get('-Dopt.resident=true')!='true':
                raise ValueError('Wrong renderer arm')
            if flags!=expected_runtime(name=='control'):
                raise ValueError('Unexpected runtime settings '+str(flags))
            if data['hitch_correlates'].get('bracketed',0) != data['hitches'][0]:
                raise ValueError('Incomplete hitch brackets')
            debug = (folder/f'{tag}.logs/debug.log').read_text(errors='replace')
            data['entityculling_hooks']=sorted(set(re.findall(
                r'Mixing (\w+) from entityculling.mixins.json into net.minecraft.client.renderer[.]',debug)))
            data['dynamic_resources']='Applying mixin perf.dynamic_resources.ModelBakeryMixin' in debug
            if not data['dynamic_resources']:
                raise ValueError('Wrong effective ModernFix arm')
            data['mixins'] = sorted(set(re.findall(r'Mixing (\w+) from iliekguns67[.]mixins[.]json into ',debug)))
            if bool(data['mixins']) != bool(opt):
                raise ValueError('Unexpected Mixin activation')
            if opt:
                with zipfile.ZipFile(folder/'mods/iliekguns67-client-opt-1.1.0.jar') as jar:
                    configured = json.loads(jar.read('iliekguns67.mixins.json'))['client']
                data['unobserved_mixins'] = sorted(set(configured)-set(data['mixins']))
            expected=data['scene'][0]
            data['fixture_complete']=complete(expected)
            if (not data['fixture_complete'] or data['scene'] != [expected,expected] or not data['camera'] or not data['pressure']
                    or abs(data['clock_residual_ms']) > 5
                    or any(s['pressure'] is None for s in data['spikes'])):
                raise ValueError('Unverified scene or pressure window')
            fixture = data['camera'],data['scene'][0],data['gl_renderer']
            if scene and scene != fixture:
                raise ValueError('Camera or fixture changed')
            scene = fixture
            arm[tag] = data
        result[name] = arm
    deltas={}
    for tag in ('cold','warm'):
        a,b=(result[name][tag] for name in ('control','v1.1'))
        deltas[tag]={key:(b[key]/a[key]-1)*100 for key in
                     ('fps','p50_ms','trimmed_ms','p95_ms','p99_ms','max_ms','settled_kib','startup_s','world_s','peak_kib','settled_total_kib','peak_total_kib')}
        b['settled_total_delta_kib']=b['settled_total_kib']-a['settled_total_kib']
        b['settled_delta_kib']=b['settled_kib']-a['settled_kib']
    return dict(scene_columns=['create:creative_motor','create:mechanical_press','mekanism:basic_energy_cube',
                'mekanism:basic_universal_cable','mekanism:enrichment_chamber','ae2:drive','ae2:cable_bus',
                'mtr:train_sensor','railways:locometal_boiler','tacz:gun_smith_table','create:depot',
                'mekanism:basic_energy_cube'],delta_percent=deltas, common_jars_sha256=hashlib.sha256(json.dumps(reference,sort_keys=True).encode()).hexdigest(),
                foreground={tag:crops(control,treatment,tag) for tag in ('cold','warm')},
                probe_sha256=reference['worldprobe.jar'],reference_count=152,arms=result)


if __name__ == '__main__':
    SCRATCH.mkdir(exist_ok=True,parents=True)
    subprocess.run(['javac','-J-XX:-UsePerfData',f'-J-Djava.io.tmpdir={SCRATCH}','-d',SCRATCH,'tools/FrameEvents.java'],check=True)
    print(json.dumps(pair(*map(Path,sys.argv[1:])),indent=2))
