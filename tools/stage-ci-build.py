"""Stage the public, pinned Java build inputs in a disposable checkout."""
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
from pathlib import Path
import subprocess
from urllib.request import Request, urlopen
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]
BUILD = ROOT / "build"
GAME = BUILD / "ci-minecraft"
ROSTER = BUILD / "ci-roster"
MC = "1.21.1"
NEOFORGE = "21.1.269"
INSTALLER = f"neoforge-{NEOFORGE}-installer.jar"
VERSION_MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
# Match the test-only files used by the offline Gradle build.
ASM_TEST = {
    "asm": "f0ed132a49244b042cd0e15702ab9f2ce3cc8436",
    "asm-analysis": "f97a3b319f0ed6a8cd944dc79060d3912a28985f",
    "asm-commons": "406c6a2225cfe1819f102a161e54cc16a5c24f75",
    "asm-tree": "3a53139787663b139de76b627fca0084ab60d32c",
    "asm-util": "9e23359b598ec6b74b23e53110dd5c577adf2243",
}


def read_url(url):
    request = Request(url, headers={"User-Agent": "iliekguns67-client-opt CI"})
    with urlopen(request, timeout=60) as response:
        return response.read()


def fetch(path, url, digest, algorithm="sha1"):
    if path.is_file():
        with path.open("rb") as source:
            if hashlib.file_digest(source, algorithm).hexdigest() == digest:
                return
    try:
        data = read_url(url)
        if hashlib.new(algorithm, data).hexdigest() != digest:
            raise ValueError(f"{algorithm} mismatch")
    except (OSError, ValueError) as error:
        raise RuntimeError(f"Cannot stage {path.name} from {url}: {error}") from error
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix(path.suffix + ".part")
    temporary.write_bytes(data)
    temporary.replace(path)


def artifact(path, entry):
    return (path, entry["url"], entry["sha1"])


def main():
    installer = GAME / INSTALLER
    fetch(installer, f"https://maven.neoforged.net/releases/net/neoforged/neoforge/{NEOFORGE}/{INSTALLER}",
          "055acc0e97ab089923f47359a3d1395e11a5e571fe152ace0af1f27745d3696c", "sha256")
    with ZipFile(installer) as archive:
        profile = json.loads(archive.read("install_profile.json"))
        neo = json.loads(archive.read("version.json"))

    versions = json.loads(read_url(VERSION_MANIFEST))["versions"]
    vanilla = next(entry for entry in versions if entry["id"] == MC)
    version_dir = GAME / "versions" / MC
    version_json = version_dir / f"{MC}.json"
    fetch(*artifact(version_json, vanilla))
    minecraft = json.loads(version_json.read_text())
    libraries = GAME / "libraries"
    # The Java compiler and fixture tests only need the platform-independent artifacts.
    downloads = {}
    for entry in profile["libraries"] + neo["libraries"] + minecraft["libraries"]:
        if len(entry["name"].split(":")) == 4 and entry["name"].split(":")[-1].startswith("natives-"):
            continue
        library = entry["downloads"].get("artifact")
        if library:
            path = libraries / library["path"]
            downloads[path] = artifact(path, library)
    downloads[version_dir / f"{MC}.jar"] = artifact(version_dir / f"{MC}.jar", minecraft["downloads"]["client"])
    mcp = profile["data"]["MCP_VERSION"]["client"].strip("'")
    mappings = libraries / f"net/minecraft/client/{mcp}/client-{mcp}-mappings.txt"
    downloads[mappings] = artifact(mappings, minecraft["downloads"]["client_mappings"])
    for module, digest in ASM_TEST.items():
        coordinate = f"org/ow2/asm/{module}/9.7.1/{module}-9.7.1.jar"
        path = libraries / coordinate
        downloads[path] = (path, f"https://repo.maven.apache.org/maven2/{coordinate}", digest)
    mods = json.loads((ROOT / "tools/ci-mods.json").read_text())
    with ThreadPoolExecutor(max_workers=6) as workers:
        tasks = [workers.submit(fetch, *args) for args in downloads.values()]
        tasks += [workers.submit(fetch, ROSTER / "mods" / name, mod["url"], mod["sha256"], "sha256")
                  for name, mod in mods.items()]
        for task in tasks:
            task.result()

    # Installation only writes to GAME. The placeholder contains no launcher account.
    (GAME / "launcher_profiles.json").write_text('{"profiles":{}}\n')
    subprocess.run(["java", "-Djava.awt.headless=true", "-jar", INSTALLER,
                    "--install-client", ".", "--offline"],
                   cwd=GAME, check=True)
    # The installer may return success even when a processor failed.
    for generated in (f"net/neoforged/neoforge/{NEOFORGE}/neoforge-{NEOFORGE}-client.jar",
                      f"net/minecraft/client/{mcp}/client-{mcp}-srg.jar"):
        with ZipFile(libraries / generated):
            pass

    # Gradle's existing local Prism layout consumes the same Maven coordinates.
    for component, source in ((f"net.neoforged/{NEOFORGE}", neo), (f"net.minecraft/{MC}", minecraft),
                              ("org.lwjgl3/3.3.3", {"libraries": []})):
        path = GAME / "meta" / f"{component}.json"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(source))

    # Mirror the nested signature fixtures consumed by the offline verifier.
    nested_jars = {
        "xaerominimap-neoforge-1.21.1-26.6.0.jar": ("xaerolib-neoforge-1.21.1-1.7.3.jar",),
        "create-1.21.1-6.0.10.jar": (
            "flywheel-neoforge-1.21.1-1.0.6.jar",
            "ponder-neoforge-1.0.82+mc1.21.1.jar",
            "Registrate-MC1.21-1.3.0+67.jar",
        ),
        "kotlinforforge-5.14.0-all.jar": ("kotlin-stdlib-2.5.0.jar",),
    }
    for parent, jars in nested_jars.items():
        target = ROSTER / ".cache/jij" / Path(parent).stem
        target.mkdir(parents=True, exist_ok=True)
        with ZipFile(ROSTER / "mods" / parent) as archive:
            for jar in jars:
                (target / jar).write_bytes(archive.read(f"META-INF/jarjar/{jar}"))


if __name__ == "__main__":
    main()
