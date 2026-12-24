"""Prepare compile-only Minecraft inputs on a clean runner. No game instances or accounts are needed."""
import hashlib
import json
import os
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from subprocess import run
from time import sleep
from urllib.request import Request, urlopen
from zipfile import ZipFile

ROOT = Path.cwd() / "platforms"
TOOLS = Path.cwd() / "build/ci"
JAVA = Path(os.environ["JAVA_HOME"]) / "bin" / ("java.exe" if os.name == "nt" else "java")
NEO = "26.3.0.117"
FORGE = "1.20.1-47.4.1"
ENGINE = "1.6.0"
REPO = os.environ.get("GITHUB_REPOSITORY", "Neige7/NeigeMobs")


def download(url, dest, digest):
    algorithm = "sha256" if len(digest) == 64 else "sha1"
    if dest.is_file() and hashlib.new(algorithm, dest.read_bytes()).hexdigest() == digest:
        return dest
    dest.parent.mkdir(parents=True, exist_ok=True)
    request = Request(url, headers={"User-Agent": f"NeigeMobs-CI/1 (https://github.com/{REPO})"})
    for attempt in range(3):
        try:
            with urlopen(request, timeout=120) as response:
                data = response.read()
            if hashlib.new(algorithm, data).hexdigest() != digest:
                raise IOError(f"Checksum mismatch: {dest.name}")
            dest.write_bytes(data)
            return dest
        except OSError:
            if attempt == 2:
                raise
            sleep(2 ** attempt)


def paper_mc(name, sha256, dest):
    return download(f"https://fill-data.papermc.io/v1/objects/{sha256}/{name}", dest, sha256)


def engine(version, platform, directory, sha256):
    name = f"NeigeEngine-MC{version}-ServerPlugin-{platform}-v{ENGINE}.jar"
    download(f"https://github.com/Neige7/NeigeEngine/releases/download/{ENGINE}/{name}",
             ROOT / version / directory / "plugins/NeigeEngine.jar", sha256)


def paper(version, build, directory, sha256):
    # Paperclip's patch-only mode extracts the libraries and mapped server without starting it.
    name = f"paper-{version}-{build}.jar"
    clip = paper_mc(name, sha256, TOOLS / name)
    base = ROOT / version / directory
    with ZipFile(clip) as jar:
        digest, url, filename = jar.read("META-INF/download-context").decode().strip().split("\t")
    download(url, base / "cache" / filename, digest)
    run([JAVA, "-Dpaperclip.patchonly=true", "-jar", clip], cwd=base, check=True)
    if not (base / f"versions/{version}/paper-{version}.jar").is_file() or not (base / "libraries").is_dir():
        raise RuntimeError(f"Missing Paper {version} compile inputs")


def neoforge():
    libraries = ROOT / "26.3/client/.minecraft/libraries"
    metadata = download("https://piston-meta.mojang.com/v1/packages/8a56e718e635b6285e362744be29149f3402cc6c/26.3.json",
                        TOOLS / "26.3.json", "8a56e718e635b6285e362744be29149f3402cc6c")
    vanilla = json.loads(metadata.read_bytes())
    client = vanilla["downloads"]["client"]
    original = download(client["url"], TOOLS / "client.jar", client["sha1"])
    installer = download(f"https://maven.neoforged.net/releases/net/neoforged/neoforge/{NEO}/neoforge-{NEO}-installer.jar",
                         TOOLS / "neoforge-installer.jar", "f780a49f19cd7dfbf3b47d324bd23b1028c4337bb7938e0af7c6633cc11acce1")
    patches = TOOLS / "client.lzma"
    with ZipFile(installer) as jar:
        profile = json.loads(jar.read("install_profile.json"))
        loader = json.loads(jar.read("version.json"))
        patches.write_bytes(jar.read("data/client.lzma"))
    processor = next(p for p in profile["processors"] if "PROCESS_MINECRAFT_JAR" in p["args"])
    artifacts = {lib["name"]: lib["downloads"]["artifact"] for lib in profile["libraries"]}
    tool = artifacts[processor["jar"]]
    universal = artifacts[f"net.neoforged:neoforge:{NEO}:universal"]
    # The compiler needs class libraries, not launcher natives, game assets or player data.
    inputs = {lib["name"]: lib["downloads"]["artifact"] for lib in loader["libraries"] + vanilla["libraries"]
              if "rules" not in lib and ":natives-" not in lib["name"]}

    def fetch(artifact):
        download(artifact["url"], libraries / artifact["path"], artifact["sha1"])

    with ThreadPoolExecutor(max_workers=6) as pool:
        list(pool.map(fetch, [*inputs.values(), tool, universal]))
    patched = libraries / f"net/neoforged/minecraft-client-patched/{NEO}/minecraft-client-patched-{NEO}.jar"
    patched.parent.mkdir(parents=True, exist_ok=True)
    run([JAVA, "-jar", libraries / tool["path"], "--task", "PROCESS_MINECRAFT_JAR", "--no-mod-manifest",
         "--input", original, "--output", patched, "--extract-libraries-to", libraries, "--apply-patches", patches],
        cwd=TOOLS, check=True)


def forge():
    # Use the matching MDK wrapper (Gradle 8, Java 17), independently of the plugin's Java 25 build.
    maven = "https://maven.minecraftforge.net/net/minecraftforge"
    mdk = download(f"{maven}/forge/{FORGE}/forge-{FORGE}-mdk.zip", TOOLS / "mdk.zip",
                   "f7e093e5762aa88a00c05d85ceda2eb6d834efe258b53db506c681006a2145b2")
    project = TOOLS / "forge-mdk"
    with ZipFile(mdk) as jar:
        jar.extractall(project)
    script = project / "build.gradle"
    script.write_text(script.read_text(encoding="utf-8").replace("[6.0,6.2)", "6.0.42"), encoding="utf-8")
    init = Path(__file__).resolve().with_name("forge-libraries.gradle")
    wrapper = [project / "gradlew.bat"] if os.name == "nt" else ["bash", "gradlew"]
    run([*wrapper, "--no-daemon", "--max-workers=2", "-I", init, f"-PplatformDir={ROOT}", "exportLibraries"],
        cwd=project, env={**os.environ, "JAVA_HOME": os.environ["JAVA_HOME_17_X64"]}, check=True)
    mapped = ROOT / "1.20.1/compile"
    for name in ("forge-mapped.jar", "srg_to_official.tsrg"):
        if not (mapped / name).is_file():
            raise RuntimeError(f"ForgeGradle did not produce {name}")
    download(f"{maven}/ForgeAutoRenamingTool/1.0.6/ForgeAutoRenamingTool-1.0.6-all.jar",
             mapped / "renamer.jar", "2837f72a024dfe05895ebcac6de1ab98328846b19237e579f5bd51fbc44efc7b")


if __name__ == "__main__":
    paper("26.3", 277, "paper-resource-server", "7b1ede07ecd07adea3b6fa1f6438a4e05c9ad7884306f9f91529e702be66c425")
    paper("1.20.1", 117, "paper", "2a17a7c414e23a34ef8dba514bc2f2d0321afa28b44821bbbcc4ec68f6027606")
    engine("26.3", "Paper-Folia", "paper-resource-server", "72cb3c1d9ee06e92d432262c13dc072a6b870fecfeddf18e7b0b8ae036ac9fd6")
    engine("1.20.1", "Paper", "paper", "22b3c67ef4b02e50ea3ce8f89d9d48f7b089f66584d7e5dbca729d61933139b4")
    paper_mc("velocity-4.2.1-SNAPSHOT-43.jar", "9255dba0acede009dcba713abd84da0310446d5da970ad5060851e1f8a309ac0",
             ROOT / "26.3/velocity-proxy/velocity.jar")
    neoforge()
    forge()
