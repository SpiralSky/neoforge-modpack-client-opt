"""Generate the client Mixin list, optional version gates and shared pass bindings."""
import argparse
import io
import os
import json
from pathlib import Path
import re
import subprocess
import tomllib
import zipfile

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT/'src/main/java/dev/spiral/opt'
SBW = 'nl.smartstreamlabs.sbwdroneconfig.'
# Reviewed semantics, never inferred from a method name alone.
RENDERERS = {
    'create': ('6.0.10','com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer','renderSafe'),
    'mtr': ('4.1.0-beta.2','org.mtr.render.BlockEntityRendererExtension','render'),
    'tacz': ('1.2.0-hotfix2','com.tacz.guns.client.renderer.block.GunSmithTableRenderer','render'),
    'mekanism': ('10.7.20','mekanism.client.render.tileentity.RenderEnergyCube','render'),
    'ae2': ('19.2.20','appeng.client.render.tesr.DriveLedBlockEntityRenderer','render'),
}
SCANS = {
    'VehicleAntiDroneNetClient': ('onRenderLevelStage','VEHICLE'),
    'DroneAudioManager': ('ensureNearbyOriginalSbwDroneSounds','VEHICLE'),
    'DroneEngineSoundClient': ('ensureNearbyAudibleDroneSounds','VEHICLE'),
    'LucasDroneSoundManager': ('onClientTick','LUCAS'),
    'LucasFlightDebugClient': ('onRenderGuiOverlay','LUCAS'),
}
FIXED = {
    'MinimapFboHooks': ('xaerominimap','26.6.0','xaero.common.minimap.render.MinimapFBORenderer','renderChunksToFBO deleteFramebuffers loadFrameBuffer'),
    'ScanRegion': ('xaeroworldmap','1.47.0','xaero.map.region.MapRegion','getTexture'),
    'ScanTile': ('xaeroworldmap','1.47.0','xaero.map.region.MapTileChunk','getToUpdateBuffers setToUpdateBuffers updateBuffers clean'),
    'ScanLeaf': ('xaeroworldmap','1.47.0','xaero.map.region.texture.LeafRegionTexture','preUpload'),
    'MtrRuns': ('mtr','4.1.0-beta.2','org.mtr.map.MapTileResource','generate lambda$dataUpdated$0'),
    'XaeroHeights': ('xaeroworldmap','1.47.0','xaero.map.region.texture.RegionTexture','writeCacheMapData'),
    'PhantomUpload': ('railways','1.8.2+neoforge-mc1.21.1','com.railwayteam.railways.content.custom_tracks.phantom.PhantomSpriteManager','renderTick'),
    'PlacedTable': ('tacz','1.2.0-hotfix2',RENDERERS['tacz'][1],'lambda$render$0'),
    'TableScope': ('tacz','1.2.0-hotfix2','com.tacz.guns.client.renderer.item.GunSmithTableItemRenderer','lambda$renderByItem$0'),
    'TableDraw': ('tacz','1.2.0-hotfix2','com.tacz.guns.client.model.bedrock.BedrockModel','render'),
    'CubeDraw': ('mekanism','10.7.20','mekanism.client.render.item.block.RenderEnergyCubeItem','renderByItem'),
    'DroneTypes': ('sbwdroneconfig','1.0.6',SBW+'SbwCompat','isSupportedDrone'),
    'MapLayers': ('xaeroworldmap','1.47.0','xaero.map.region.LayeredRegionManager','applyToEachLoadedLayer'),
    'WaypointView': ('xaerominimap','26.6.0','xaero.common.core.XaeroMinimapCore','onWorldModelViewMatrix'),
    'MahouPasses': ('mahoutsukai','1.21.1-v1.36.32','stepsword.mahoutsukai.render.RenderUtils','faeRenders entityRenders'),
    'MtsObj': ('mts','25.0.0','minecrafttransportsimulator.rendering.ModelParserOBJ','parseModelInternal'),
    'TrailLights': ('tacz_x_guns_lights_addon','2.8.2','starlight_lnk.tacz_x_guns_lights_addon.integration.tacz.BulletTrailEmitter','spawnSparksAlong'),
}


POSE='Lcom/mojang/blaze3d/vertex/PoseStack;'
CTX='Lnet/minecraft/world/item/ItemDisplayContext;'
SRC='Lnet/minecraft/client/renderer/MultiBufferSource;'
STACK='Lnet/minecraft/world/item/ItemStack;'
FULL='render('+POSE+CTX+'Lnet/minecraft/client/renderer/RenderType;IIFFFF'+SRC+')V'
CALLS={
    'PLACED': 'Lcom/tacz/guns/client/model/bedrock/BedrockModel;render('+POSE+CTX+'Lnet/minecraft/client/renderer/RenderType;II)V',
    'TABLE': 'Lcom/tacz/guns/client/model/bedrock/BedrockModel;render('+POSE+CTX+'Lnet/minecraft/client/renderer/RenderType;II'+SRC+')V',
    'PART': 'Lcom/tacz/guns/client/model/bedrock/BedrockPart;render('+POSE+CTX+'Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF'+SRC+')V',
    'CUBE': 'Lmekanism/client/render/item/block/RenderEnergyCubeItem;renderBlockItem('+STACK+CTX+POSE+SRC+'IILnet/neoforged/neoforge/client/model/data/ModelData;)V',
}


def verify_call(code, name):
    owner, method = CALLS[name][1:].split(';',1)
    call = ('' if name=='CUBE' else owner+'.')+method.replace('(',':(',1)
    if code.count('Method '+call)!=1:
        raise ValueError('Changed retained invocation '+name)


def validate(folder, targets):
    metadata = tomllib.loads((ROOT/'src/main/resources/META-INF/neoforge.mods.toml').read_text())
    version = re.search(r"^version\s*=\s*'([^']+)'\s*$", (ROOT/'build.gradle').read_text(), re.MULTILINE)
    if version is None or metadata['mods'][0]['version'] != version[1]:
        raise ValueError('Gradle and NeoForge metadata version mismatch')
    names = [n for n in json.loads((folder/'results.json').read_text())['mods']
             if n!='iliekguns67-client-opt-1.0.0.jar']
    if len(set(names)-{'worldprobe.jar'}) != 152:
        raise ValueError('Expected reduced control manifest')
    jars = {}
    for name in sorted(names):
        if Path(name).name != name:
            raise ValueError(name)
        path = folder/'mods'/name
        with zipfile.ZipFile(path) as jar:
            for mod, version, cls, _ in targets.values():
                if cls.replace('.','/')+'.class' not in jar.NameToInfo:
                    continue
                meta = tomllib.loads(jar.read('META-INF/neoforge.mods.toml').decode())
                actual = next(m['version'] for m in meta['mods'] if m['modId'] == mod)
                if actual == '${file.jarVersion}':
                    actual = re.search(r'Implementation-Version: (\S+)',jar.read('META-INF/MANIFEST.MF').decode())[1]
                if actual != version or (cls in jars and jars[cls]!=path):
                    raise ValueError(f'Unexpected or duplicate {cls} in {name}')
                jars[cls] = path
    for _, _, cls, methods in targets.values():
        if cls not in jars:
            raise ValueError('Missing '+cls)
        code = subprocess.check_output(['javap','-p','-c','-s','-classpath',jars[cls],cls],text=True)
        for method in methods.split():
            bodies = [b for b in code.split('\n\n') if re.search(r'\b'+re.escape(method)+r'\(',b.split('\n')[0])]
            if cls == FIXED['ScanTile'][2]:
                op = 'getfield' if method=='getToUpdateBuffers' else 'putfield'
                if len(bodies)!=1 or len(re.findall(op+r' .*Field toUpdateBuffers:Z', bodies[0]))!=1:
                    raise ValueError('Changed Xaero dirty storage')
            if cls == FIXED['ScanRegion'][2]:
                lookups = [body for body in bodies if 'LeafRegionTexture getTexture(int, int)' in body.splitlines()[0]]
                if len(lookups)!=1 or lookups[0].count('Method xaero/map/region/MapTileChunk.getLeafTexture:')!=1:
                    raise ValueError('Missing leaf lookup')
            if cls == FIXED['ScanLeaf'][2] and (len(bodies)!=1 or bodies[0].count('getToUpdateBuffers:()Z')!=1):
                raise ValueError('Changed preUpload')
            if cls == FIXED['XaeroHeights'][2] and (len(bodies)!=1 or
                    bodies[0].count('ConsistentBitArray.getData:()[J')!=2 or
                    bodies[0].count('DataOutputStream.writeLong:(J)V')!=2):
                raise ValueError('Changed Xaero height encoding')
            if cls == FIXED['PhantomUpload'][2]:
                if (len(bodies)!=1 or 'static void renderTick();' not in bodies[0].splitlines()[0]
                        or not re.search(r'getstatic .*Field hasChanged:Z.*putstatic .*Field hasChanged:Z',
                                         bodies[0],re.S)):
                    raise ValueError('Changed Railways pending upload')
            if cls == FIXED['TrailLights'][2]:
                validate_trail(code)
            for hook, call in [('PlacedTable','PLACED'),('TableScope','TABLE'),('TableDraw','PART'),('CubeDraw','CUBE')]:
                if cls == FIXED[hook][2] and method == FIXED[hook][3]:
                    if call=='PART':
                        bodies=[b for b in bodies if 'descriptor: '+FULL[6:] in b]
                        if len(bodies)!=1:
                            raise ValueError('Changed enclosing table overload')
                    verify_call('\n'.join(bodies),call)
            if not bodies:
                raise ValueError(f'Missing {cls}.{method}')
            if cls.removeprefix(SBW) in SCANS and (len(bodies) != 1 or
                    bodies[0].count('ClientLevel.entitiesForRendering:()Ljava/lang/Iterable;') != 1):
                raise ValueError('Changed scan '+cls)


def validate_trail(code):
    ticks = [b for b in code.split('\n\n') if re.search(r'\bboolean tick\(\);',b.split('\n')[0])]
    endpoint = 'Method spawnSparksAlong:(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V'
    if len(ticks) != 1 or ticks[0].count(endpoint) != 1:
        raise ValueError('Changed trail submission')


def draw_bindings():
    # Keep the two native signatures separate at the boundary only.
    for name, renderer, args, submit in [
        ('ItemDraw','ItemRenderer',
         'PoseStack stack, VertexConsumer out, List<BakedQuad> list, ItemStack item, int light, int overlay',
         'stack.last(),out,list,itemColors,item,1,1,1'),
        ('BlockDraw','ModelBlockRenderer',
         'PoseStack.Pose pose, VertexConsumer out, float r, float g, float b, List<BakedQuad> list, int light, int overlay',
         'pose,out,list,null,null,r,g,b'),
    ]:
        field = '@Shadow @Final private ItemColors itemColors;' if name == 'ItemDraw' else ''
        modifier = '' if field else 'static '
        yield f'''@Mixin({renderer}.class)
abstract class {name} {{
    {field}
    @Inject(method="renderQuadList", at=@At("HEAD"), cancellable=true, require=0)
    private {modifier}void opt$draw({args}, CallbackInfo ci) {{
        if (Pipeline.submit({submit},light,overlay)) ci.cancel();
    }}
}}
'''.replace('    \n','')
    cls = FIXED['TrailLights'][2]
    yield f'''@Pseudo @Mixin(targets="{cls}", remap=false)
abstract class TrailLights {{
    @WrapWithCondition(method="tick", at=@At(value="INVOKE",
        target="L{cls.replace('.','/')};spawnSparksAlong(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V"))
    private boolean opt$trail(@Coerce Object emitter, Vec3 start, Vec3 end) {{
        return Pipeline.trail(start,end);
    }}
}}
'''


def validate_visibility(mods):
    with zipfile.ZipFile(mods/'create-1.21.1-6.0.10.jar') as outer:
        flywheel = outer.read('META-INF/jarjar/flywheel-neoforge-1.21.1-1.0.6.jar')
    with zipfile.ZipFile(io.BytesIO(flywheel)) as jar:
        meta = tomllib.loads(jar.read('META-INF/neoforge.mods.toml').decode())
        code = jar.read('dev/engine_room/flywheel/impl/visualization/VisualizationManagerImpl$LateInit.class')
        if (not any(m['modId']=='flywheel' and m['version']=='1.0.6' for m in meta['mods'])
                or b'createVisualFrameContext' not in code or b'(Lorg/joml/Matrix4fc;)V' not in code):
            raise ValueError('Changed Flywheel visual context')


def validate_backends(folder):
    mods=folder/'mods'
    validate_visibility(mods)
    for filename,mod,version,entry in [
            ('iris-neoforge-1.8.14-beta.1+mc1.21.1.jar','iris','1.8.14-beta.1+mc1.21.1',
             'net/irisshaders/batchedentityrendering/impl/FullyBufferedMultiBufferSource.class'),
            ('taczaccel-omni-1.3.6.jar','taczaccelerated','1.3.6',
             'org/admany/taczt/platform/v21/mixin/client/FixedModelCullingMixin.class'),
            ('sodium-neoforge-0.8.15-mc1.21.1.jar','sodium','0.8.15+mc1.21.1',
             'net/caffeinemc/mods/sodium/api/vertex/buffer/VertexBufferWriter.class')]:
        target=mods/filename
        if mod=='sodium':
            with zipfile.ZipFile(target) as outer:
                target=io.BytesIO(outer.read('META-INF/jarjar/net.caffeinemc.sodium-neoforge-'+version+'-mod.jar'))
        if mod == 'sodium':
            with zipfile.ZipFile(target) as nested:
                frustum = nested.read('net/caffeinemc/mods/sodium/client/render/viewport/frustum/SimpleFrustum.class')
                if not all(s in frustum for s in (b'testAab',b'(FFFFFF)Z',b'(Lorg/joml/FrustumIntersection;)V')):
                    raise ValueError('Changed Sodium frustum')
                code = nested.read('net/caffeinemc/mods/sodium/client/world/cloned/ClonedChunkSectionCache.class')
                for symbol in (b'getAndMoveToLast', b'putAndMoveToLast', b'setLastUsedTimestamp', b'removeIf'):
                    if symbol not in code:
                        raise ValueError('Changed section cache')
            target.seek(0)
        with zipfile.ZipFile(target) as jar:
            meta=tomllib.loads(jar.read('META-INF/neoforge.mods.toml').decode())
            if entry not in jar.NameToInfo or not any(m['modId']==mod and m['version']==version for m in meta['mods']):
                raise ValueError('Unverified backend '+mod)


def client_config():
    config = ROOT/'src/main/resources/iliekguns67.mixins.json'
    data = json.loads(config.read_text())
    data['client'] = [
            'BiomeCorners', 'SkySampler', 'FogCubicSamplerHooks', 'SbwResolverHooks', 'OcclusionArgsHooks', 'SpriteLists',
            'MahouPasses', 'MapLayers', 'WaypointView',
            'SectionExpiry', 'MtrRuns', 'ScanRegion', 'ScanTile', 'ScanLeaf', 'RegionOwner', 'RegionHooks',
            'MinimapFboHooks', 'XaeroHeights', 'XaeroHeightHooks', 'DroneHudHooks', 'LightSections',
            'CameraVisibility', 'SodiumVisibility',
            'FlywheelVisibility', 'Round3Hooks', 'TailHooks', 'SpikeFrames', 'CurioKeyHooks',
            'MtrClientLookupMixin', 'MtrRenderVehiclesMixin', 'CreateKineticRendererMixin', 'IrisPhaseOpt',
            'IrisShadowOpt', 'CuriosRendererAccessor', 'CuriosLayerOpt', 'SbwClientOpt', 'EmiSearchOpt']
    return config, data


def generate(folder, check):
    validate_backends(folder)
    targets = dict(FIXED)
    bindings = ['''// Generated by tools/generate_rewires.py
package dev.spiral.opt.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.spiral.opt.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.color.item.ItemColors;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.client.renderer.*;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.neoforge.client.model.data.ModelData;
import com.tacz.guns.client.model.bedrock.*;
''']
    for mod, (version, cls, method) in RENDERERS.items():
        name = 'Bind'+mod.capitalize()
        targets[name] = mod, version, cls, method
        bindings.append(f'''@Pseudo @Mixin(targets="{cls}", remap=false)
abstract class {name} implements Pipeline.Renderer {{}}
''')
    for cls, (method, kind) in SCANS.items():
        name = 'Scan'+cls
        targets[name] = *FIXED['DroneTypes'][:2], SBW+cls, method
        bindings.append(f'''@Pseudo @Mixin(targets="{SBW+cls}", remap=false)
abstract class {name} {{
    @ModifyExpressionValue(method="{method}", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/multiplayer/ClientLevel;entitiesForRendering()Ljava/lang/Iterable;"))
    private static Iterable<Entity> opt$scan(Iterable<Entity> all, @Local ClientLevel level) {{
        return Pipeline.empty(level,all,Presence.{kind},"sbwdroneconfig") ? java.util.List.of() : all;
    }}
}}
''')
    bindings.extend(draw_bindings())
    validate(folder, targets)
    template=(ROOT/'tools/retained.java.in').read_text().replace('@FULL@',FULL)
    for key,value in CALLS.items():
        template=template.replace('@'+key+'@',value)
    bindings.append(template)
    gates = ',\n'.join(f'        Map.entry("{name}", new Adapter("{mod}", "{ver}"))'
                      for name,(mod,ver,*_) in targets.items())
    gates += ',\n        Map.entry("SectionExpiry", new Adapter("sodium", "0.8.15+mc1.21.1"))'
    gates += ',\n        Map.entry("FlywheelVisibility", new Adapter("flywheel", "1.0.6"))'
    registry = '''// Generated by tools/generate_rewires.py
package dev.spiral.opt;

import java.util.*;

final class Rewires {
    record Adapter(String id, String version) {}
    static final Set<String> MODS = Set.of('''+', '.join(map(json.dumps,RENDERERS))+''');
    static final Map<String, Adapter> OPTIONAL = Map.ofEntries(
'''+gates+''');
}
'''
    config, data = client_config()
    for path, content in [(JAVA/'Rewires.java',registry),(JAVA/'mixin/Bindings.java','\n'.join(bindings)),
                          (config,json.dumps(data,indent=2)+'\n')]:
        if check:
            if path.read_text() != content:
                raise ValueError('Stale '+str(path))
        else:
            path.write_text(content)
    print(f'{len(targets)} validated optional bindings, {len(data["client"])} client mixins')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--fixture',type=Path,default=ROOT/'build/inworld-lzvazt2z')
    parser.add_argument('--check',action='store_true')
    args = parser.parse_args()
    generate(args.fixture,args.check)
