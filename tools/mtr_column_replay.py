"""Compile and run the headless tile replay. No game or mod jar on the classpath."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

TOOLS = Path(__file__).resolve().parent
PRISM = Path.home()/'.local/share/PrismLauncher'
BIN = PRISM/'java/java-runtime-delta/bin'
LIBS = PRISM/'libraries'
MTR = TOOLS.parent/'build/inworld-lzvazt2z/mods/MTR-neoforge-4.1.0-beta.2+1.21.1.jar'
CLIENT = LIBS/'net/minecraft/client/1.21.1-20240808.144430/client-1.21.1-20240808.144430-srg.jar'
NEO = LIBS/'net/neoforged/neoforge/21.1.269'
MIXIN = LIBS/'net/fabricmc/sponge-mixin/0.16.4+mixin.0.8.7/sponge-mixin-0.16.4+mixin.0.8.7.jar'
WRAPPER = LIBS/'net/minecraft/launchwrapper/1.12/launchwrapper-1.12.jar'


def providers(folder, jars):
    # Pin both inputs before the isolated bytecode loader sees any mod resources.
    mods = []
    for name, digest, config, hook in (
        ('sable-neoforge-1.21.1-2.0.7.jar', 'ab8727c58c190263d93c7b2b1f0e2fb0a541a1905ad3b3e999a5c254ee2b7716',
         'sable.mixins.json', 'plot.ClientChunkCacheMixin'),
        ('Steam_Rails-1.8.2-neoforge-mc1.21.1.jar', '35aa19305ded43a6bf1d7271f3a99670043fa7cba5d3d5c9e5b54a7c07c44906',
         'railways-common.mixins.json', 'conductor_possession.ClientChunkCacheMixin')):
        path = MTR.parent/name
        if path.is_symlink() or hashlib.sha256(path.read_bytes()).hexdigest() != digest:
            raise ValueError('Changed provider '+name)
        with zipfile.ZipFile(path) as jar:
            data = json.loads(jar.read(config))
        if hook not in data['client']:
            raise ValueError('Missing client hook '+hook)
        subset = {k:data[k] for k in ('package','minVersion','required','compatibilityLevel','injectors')}
        subset.update(client=[hook], target='@env(PREINIT)')
        (folder/('probe-'+config)).write_text(json.dumps(subset))
        mods.append(path)
    (folder/'log4j2.xml').write_text(
        '<Configuration><Appenders><Console name="err" target="SYSTEM_ERR"/></Appenders>'
        '<Loggers><Root level="warn"><AppenderRef ref="err"/></Root></Loggers></Configuration>')
    jars.extend([MIXIN, WRAPPER, LIBS/'net/sf/jopt-simple/jopt-simple/5.0.4/jopt-simple-5.0.4.jar'])
    jars.extend(LIBS/f'org/ow2/asm/{n}/9.7.1/{n}-9.7.1.jar' for n in ('asm-analysis','asm-util'))
    jars.extend(LIBS/f'org/apache/logging/log4j/{n}/2.24.1/{n}-2.24.1.jar' for n in ('log4j-api','log4j-core'))
    return [NEO/'neoforge-21.1.269-client.jar', *mods, NEO/'neoforge-21.1.269-universal.jar',
            LIBS/'org/slf4j/slf4j-api/2.0.16/slf4j-api-2.0.16.jar', MIXIN]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--providers', action='store_true', help='Apply isolated Sable and Rails cache mixins')
    args = parser.parse_args()
    jars = [LIBS/f'org/ow2/asm/{name}/9.7.1/{name}-9.7.1.jar'
            for name in ('asm', 'asm-tree', 'asm-commons')]
    jars.append(LIBS/'it/unimi/dsi/fastutil/8.5.12/fastutil-8.5.12.jar')
    with tempfile.TemporaryDirectory(prefix='mtr-column-') as tmp:
        extra = providers(Path(tmp), jars) if args.providers else []
        sources = [TOOLS/'MtrBytecode.java', TOOLS/'MtrColumnReplay.java']
        if args.providers:
            sources.append(TOOLS/'MtrProviders.java')
        for path in [MTR, CLIENT, *jars, *extra, BIN/'javac', BIN/'java']:
            if not path.is_file():
                raise FileNotFoundError(path)
        cp = os.pathsep.join(map(str, jars))
        subprocess.run([BIN/'javac', '-J-Xmx192m', '-J-XX:ActiveProcessorCount=1', '-proc:none',
                        '--release', '21', '-cp', cp, '-d', tmp, *sources], cwd=tmp, check=True)
        subprocess.run([BIN/'java', '-Djava.awt.headless=true', '-XX:ActiveProcessorCount=1',
                        '-Xmx128m', '-ea', '-cp', tmp+os.pathsep+cp,
                        'MtrProviders' if args.providers else 'MtrColumnReplay',
                        MTR, CLIENT, *extra], cwd=tmp, check=True)


if __name__ == '__main__':
    main()
