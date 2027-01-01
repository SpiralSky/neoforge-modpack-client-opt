import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import generate_rewires as gen


class Registry(unittest.TestCase):
    def test_changed_method_and_version_are_rejected(self):
        # Exercise the full manifest count with only one target class.
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            mods = root/'mods'
            mods.mkdir()
            names = [f'{i}.jar' for i in range(152)]
            (root/'results.json').write_text(json.dumps({'mods':names}))
            target = gen.SBW+'DroneAudioManager'
            for i,name in enumerate(names):
                with zipfile.ZipFile(mods/name,'w') as jar:
                    if i == 0:
                        jar.writestr(target.replace('.','/')+'.class',b'fixture')
                        jar.writestr('META-INF/neoforge.mods.toml','[[mods]]\nmodId="mod"\nversion="1"')
            with self.assertRaisesRegex(ValueError,'Unexpected'):
                gen.validate(root,{'Test':('mod','2',target,'scan')})
            endpoint = 'ClientLevel.entitiesForRendering:()Ljava/lang/Iterable;'
            bindings = {'Test':('mod','1',target,'scan')}
            with patch('subprocess.check_output',return_value='void scan();\n'+endpoint):
                gen.validate(root,bindings)
            for code in ['void other();','void scan();\n'+endpoint*2,'void scan();\nwrong descriptor']:
                with patch('subprocess.check_output',return_value=code), self.assertRaises(ValueError):
                    gen.validate(root,bindings)

    def test_registry_excludes_each_reviewed_renderer_and_scan(self):
        data = json.loads((gen.ROOT/'src/main/resources/iliekguns67.mixins.json').read_text())
        self.assertEqual(data,gen.client_config()[1])
        expected = {'Bind'+mod.capitalize() for mod in gen.RENDERERS} | {'Scan'+cls for cls in gen.SCANS}
        self.assertTrue(expected.isdisjoint(data['client']))
        self.assertEqual(len(data['client']),len(set(data['client'])))

    def test_trail_requires_single_call_inside_tick(self):
        call = 'Method spawnSparksAlong:(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V'
        tick = '  public boolean tick();\n    Code:\n'
        gen.validate_trail(tick+call)
        for code in [tick, tick+call*2, tick+'\n  public void other();\n'+call, tick+call.replace('Vec3','Vec2')]:
            with self.assertRaisesRegex(ValueError,'Changed trail'):
                gen.validate_trail(code)

    def test_generated_draws_share_pipeline(self):
        item,block,trail = gen.draw_bindings()
        self.assertIn('Pipeline.submit(stack.last(),out,list,itemColors,item',item)
        self.assertIn('Pipeline.submit(pose,out,list,null,null,r,g,b',block)
        self.assertIn('Pipeline.trail(start,end)',trail)
        self.assertIn('method="tick"',trail)

    def test_retained_descriptors_and_duplicates(self):
        for name,descriptor in gen.CALLS.items():
            owner,method=descriptor[1:].split(';',1)
            good='Method '+('' if name=='CUBE' else owner+'.')+method.replace('(',':(',1)
            gen.verify_call(good,name)
            for bad in ['',good*2,good.replace(')V',')Z')]:
                with self.assertRaises(ValueError):
                    gen.verify_call(bad,name)

    def test_exact_table_overload_and_real_replays(self):
        from receipt import replay_gaps
        bindings=(gen.JAVA/'mixin/Bindings.java').read_text()
        self.assertIn('method="'+gen.FULL+'",at=@At(value="INVOKE",target="'+gen.CALLS['PART']+'"',bindings)
        measured=dict(berHits=1,entityHits=0,modelHits=0,partHits=1,gpuHits=1,replayed=1,instancedDraws=1)
        self.assertEqual(replay_gaps(measured),['entityHits'])
        self.assertTrue(replay_gaps({}))
        self.assertFalse(replay_gaps(dict(measured,entityHits=1,modelHits=1,replayed=2)))

    def test_no_equipment_gate(self):
        files=list(gen.JAVA.rglob("*.java"))+[gen.ROOT/"tools/retained.java.in",gen.ROOT/"src/bench/java/WorldProbe.java"]
        for file in files:
            self.assertNotRegex(file.read_text(),r'ArmorStand|CustomHeadLayer|ItemDisplayContext\s*\.\s*HEAD',str(file))
