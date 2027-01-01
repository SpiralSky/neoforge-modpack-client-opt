"""Check client-only packaging without loading the game. Python 3.11+."""
import json
from pathlib import Path
import tomllib
import zipfile

client_jar = Path('build/libs/iliekguns67-client-opt-2.0.1-poc.jar')

with zipfile.ZipFile(client_jar) as jar:
    metadata = tomllib.loads(jar.read('META-INF/neoforge.mods.toml').decode())
    config = json.loads(jar.read(metadata['mixins'][0]['config']))
    assert metadata['clientSideOnly'] and metadata['mods'][0]['displayTest'] == 'IGNORE_ALL_VERSION'
    assert config['client'] and not config.get('mixins') and not config.get('server')
    assert all(config['package'].replace('.','/')+'/'+name+'.class' in jar.namelist() for name in config['client'])
    assert all('dev/spiral/opt/'+name+'.class' in jar.namelist()
               for name in ('CurioKeyPatch','CurioKey','CurioKey$Parts','SpritePatch','SpriteWalk','TailPatch','kitd/TailPhaseProbe','SkyPatch','CubicSamplerFast','FogCubicSamplerPatch','SbwResolverNoToStringPatch','OcclusionArgsPatch','DroneHudPatch','XaeroHeightPatch','LazyXaeroHeights'))
    assert all(f.startswith('dev/spiral/opt/') for f in jar.namelist() if f.endswith('.class'))
    print('Client-only Mixin list:', ', '.join(config['client']))
    assert metadata['mods'][0]['version'] == '2.0.1-poc'
    assert 'assets/quark/models/tiny_potato.json' not in jar.namelist()
    assert not any(f.endswith(("/VeilShaderLookupCache.class", "/RegistryContainsFast.class", "/PlayerInfoEpochCache.class")) for f in jar.namelist())
    assert jar.testzip() is None
    for name in jar.namelist():
        if name.endswith('.class'):
            code=jar.read(name)
            assert b'ArmorStand' not in code and b'CustomHeadLayer' not in code, name
    assert all(b"com/google/gson/internal/" not in jar.read(f) for f in jar.namelist() if f.endswith(".class"))
with zipfile.ZipFile(Path('build/libs/worldprobe.jar')) as probe:
    assert json.loads(probe.read('assets/quark/models/tiny_potato.json')) == {'parent':'quark:block/tiny_potato'}
    assert b'.play-request' in probe.read('dev/spiral/probe/WorldProbe.class')
    assert 'dev/spiral/probe/PlayGate.class' in probe.namelist()
    assert b'ArmorStand' not in probe.read('dev/spiral/probe/WorldProbe.class')
    assert tomllib.loads(probe.read('META-INF/neoforge.mods.toml').decode())['clientSideOnly']


with zipfile.ZipFile(client_jar) as jar:
    assert {Path(n).stem for n in jar.namelist() if '/mixin/' in n and n.endswith('.class')} == {'BiomeCorners','SpriteLists','SkySampler','FogCubicSamplerHooks','SbwResolverHooks','OcclusionArgsHooks','MahouPasses','MapLayers','WaypointView','SectionExpiry',
        'MtrRuns','ScanRegion','ScanTile','ScanLeaf','RegionOwner','RegionHooks','MinimapFboHooks','XaeroHeights','XaeroHeightHooks','DroneHudHooks','LightSections','CameraVisibility','SodiumVisibility','FlywheelVisibility','Round3Hooks','TailHooks','SpikeFrames','CurioKeyHooks',
        'MtrClientLookupMixin','MtrRenderVehiclesMixin','CreateKineticRendererMixin','IrisPhaseOpt','IrisShadowOpt','CuriosRendererAccessor','CuriosLayerOpt','SbwClientOpt','EmiSearchOpt'}
