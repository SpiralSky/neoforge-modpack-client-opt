"""Attach the functional draw proof without changing any paired measurements."""
import json
from pathlib import Path
import re
import sys

from receipt import complete, crops, digest, window


def require_draws(counts,counters,log):
    if min(counts.values())<0 or sum(counts.values())!=counters['instancedDraws']:
        raise ValueError('Unbalanced dispatch attribution')
    if not all(counts[k] for k in ('block_entity','other_entity','drop')):
        raise ValueError('Missing live producer')
    if not all(counters[k] for k in ('workerNs','prepWallNs','glSubmitNs','instances')):
        raise ValueError('Missing worker or submit activity')
    if 'GL_INVALID_OPERATION' in log or re.search('OpenGL debug message: [^\n]*type=ERROR',log):
        raise ValueError('OpenGL error')


def functional(folder, reference):
    log = (folder/'smoke.out').read_text(errors='replace')
    loading, marker, world = log.partition('PROBE world ')
    scenes = re.findall(r'PROBE scene (.+)',world)
    if (not marker or 'PROBE smoke complete' not in world or 'PROBE sampleStartMs' in log
            or (folder/'smoke.jfr').exists() or len(scenes)!=2 or not all(map(complete,scenes))
            or json.loads((folder/'smoke.metrics').read_text())['exit']!=0):
        raise ValueError('Incomplete functional capture')
    origins = [json.loads(row) for row in re.findall(r'OPT origins unknown/BER/entity/drop (\[[^\n]+\])',world)]
    if len(origins)!=2 or any(len(row)!=4 for row in origins):
        raise ValueError('Missing dispatch attribution')
    counts = {key:b-a for key,a,b in zip(('unknown','block_entity','other_entity','drop'),*origins)}
    counters = window(world)
    require_draws(counts,counters,log)
    return dict(path=str(folder.resolve().relative_to(Path.cwd())),profiled=False,frames=120,
                opt_sha256=digest(folder/'mods/iliekguns67-client-opt-1.1.0.jar'),
                probe_sha256=digest(folder/'mods/worldprobe.jar'),
                capture_sha256=digest(folder/'smoke.png'),scene=scenes,
                renderer=re.search(r'OpenGL Renderer: ([^\n]+)',log)[1].strip(),
                gl_errors={k:len(re.findall('OpenGL debug message: [^\n]*type=ERROR',v))
                           for k,v in [('loading',loading),('in_world',world)]},
                gl_invalid_operation=log.count('GL_INVALID_OPERATION'),window=counters,
                first_allocation_origins=counts,
                foreground_vs_cold_control=crops(reference,folder,'cold','smoke'))


def check_poses(poses):
    if [row.split()[0] for row in poses]!=['0','30','60','90','120']:
        raise ValueError('Missing camera poses')
    trajectory=[row.split(' ',1)[1] for row in poses]
    if trajectory!=trajectory[::-1] or len(set(trajectory))!=3:
        raise ValueError('Missing return path')
    start,mid=[trajectory[i].split(')') for i in (0,2)]
    if start[0]==mid[0] or start[1]==mid[1]:
        raise ValueError('Missing camera rotation or translation')


def motion(control,candidate,jar_name='iliekguns67-client-opt-1.1.0.jar'):
    from PIL import Image, ImageChops, ImageStat
    import statistics
    cameras=[]
    for folder,switch in [(control,'false'),(candidate,'true')]:
        log=(folder/'smoke.out').read_text(errors='replace')
        poses=re.findall(r'PROBE motion (.+)',log)
        scenes=re.findall(r'PROBE scene (.+)',log)
        if ((folder/'retained').read_text()!=switch or 'PROBE smoke complete' not in log
                or 'PROBE invalidated' not in log or len(scenes)!=2 or not all(map(complete,scenes))
                or (folder/'smoke.jfr').exists() or json.loads((folder/'smoke.metrics').read_text())['exit']
                or 'GL_INVALID_' in log or re.search(r'OpenGL debug message: [^\n]*type=ERROR',log)
                or not re.search(r'PROBE motion 60 .*?PROBE invalidated.*?PROBE motion 90 ',log,re.S)):
            raise ValueError('Incomplete camera smoke')
        check_poses(poses)
        cameras.append(poses)
    if cameras[0]!=cameras[1]:
        raise ValueError('Unmatched or static camera')
    for jar in ('worldprobe.jar',jar_name):
        if digest(control/'mods'/jar)!=digest(candidate/'mods'/jar):
            raise ValueError('Smoke binaries differ')
    log=(candidate/'smoke.out').read_text(errors='replace')
    during=log.split('PROBE motion 60 ',1)[1].split('PROBE invalidated',1)[0]
    after=log.split('PROBE motion 120 ',1)[1]
    rebuilt={}
    for key in ['compiled','replayed']:
        values=[int(re.search(r'OPT retained [^\n]*? '+key+r'=(\d+)',part)[1]) for part in (during,after)]
        rebuilt[key]=values[1]-values[0]
    if min(rebuilt.values())<=0:
        raise ValueError('No retained rebuild after invalidation')
    views=[]
    starts=None
    for pose,tag in zip(cameras[0],['view0','view30','view60','view90','smoke']):
        paths=[folder/(tag+'.png') for folder in (control,candidate)]
        a,b=[Image.open(path).convert('RGB') for path in paths]
        if a.size!=(854,480) or b.size!=a.size or min(max(ImageStat.Stat(im).stddev) for im in (a,b))<10:
            raise ValueError('Invalid frame')
        delta=statistics.mean(ImageStat.Stat(ImageChops.difference(a,b)).mean)
        if starts is None:
            starts=(a,b)
        movement=[statistics.mean(ImageStat.Stat(ImageChops.difference(ref,img)).mean)
                  for ref,img in zip(starts,(a,b))]
        if tag in ('view30','view60','view90') and delta>=min(movement):
            raise ValueError('Moved frames do not match the corresponding control view')
        views.append(dict(camera=pose,mean_change_from_start=movement,control_sha256=digest(paths[0]),candidate_sha256=digest(paths[1]),
                          mean_absolute_rgb=delta))
    return dict(control=str(control.resolve().relative_to(Path.cwd())),views=views,after_clear=rebuilt,invalidated_after=60,control_gl_errors=0)


if __name__ == '__main__':
    pair=json.loads(Path(sys.argv[1]).read_text())
    smoke=functional(Path(sys.argv[3]),Path(pair['arms']['control']['path']))
    if smoke['opt_sha256']!=pair['arms']['v1.1']['opt_sha256'] or smoke['probe_sha256']!=pair['probe_sha256']:
        raise ValueError('Smoke and timed binaries differ')
    smoke['motion']=motion(Path(sys.argv[2]),Path(sys.argv[3]))
    pair['functional']=smoke
    print(json.dumps(pair,indent=2))
