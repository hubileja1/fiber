"""Headless server smoke test for Fiber.

Boots a vanilla Minecraft dedicated server through Fiber with real Fabric mods
from Modrinth, then checks the log to confirm that every mod loaded and the
server reached "Done".

Usage:
  python -I tests/server-smoke/smoke.py --mc 1.21.4 --java <path-to-java> \
      --mods fabric-api,lithium [--loader loader/build/libs/fiber-loader-*.jar]

Network access: Mojang (manifest, server jar), maven.fabricmc.net (loader
libraries, intermediary mappings for obfuscated versions), Modrinth (mods).
Everything is cached under tests/server-smoke/cache/.

Note: the test writes eula=true for its throw-away server directory, which
accepts the Minecraft EULA (https://aka.ms/MinecraftEULA) for that server.
"""
import argparse
import glob
import hashlib
import json
import os
import shutil
import subprocess
import sys
import threading
import time
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).resolve().parent
CACHE = HERE / "cache"
WORK = HERE / "work"
MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
FABRIC_MAVEN = "https://maven.fabricmc.net/"
USER_AGENT = "fiber-smoke-test/1.0"


def fetch(url: str) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=120) as resp:
        return resp.read()


def download(url: str, dest: Path, sha1: str | None = None) -> Path:
    if dest.exists() and (sha1 is None or hashlib.sha1(dest.read_bytes()).hexdigest() == sha1):
        return dest
    dest.parent.mkdir(parents=True, exist_ok=True)
    data = fetch(url)
    if sha1 and hashlib.sha1(data).hexdigest() != sha1:
        raise RuntimeError(f"SHA-1 mismatch for {url}")
    tmp = dest.with_suffix(dest.suffix + ".part")
    tmp.write_bytes(data)
    tmp.replace(dest)
    return dest


def maven_path(coord: str) -> str:
    group, artifact, version = coord.split(":")
    return f"{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}.jar"


def version_meta(mc: str) -> dict:
    manifest = json.loads(fetch(MANIFEST))
    for v in manifest["versions"]:
        if v["id"] == mc:
            return json.loads(fetch(v["url"]))
    raise SystemExit(f"Minecraft version {mc} not found in Mojang's manifest")


def loader_classpath(loader_jar: Path, meta: dict, mc: str) -> list[Path]:
    installer_json = json.loads((ROOT / "loader" / "src" / "main" / "resources" / "fabric-installer.json").read_text())
    libs = installer_json["libraries"]["common"] + installer_json["libraries"]["server"]
    cp = [loader_jar]
    for lib in libs:
        rel = maven_path(lib["name"])
        cp.append(download(lib["url"] + rel, CACHE / "libraries" / rel, lib.get("sha1")))
    # Obfuscated versions ship Mojang mappings; those need intermediary at runtime.
    # Unobfuscated versions (26.x) run directly on official names without mappings.
    if "server_mappings" in meta.get("downloads", {}):
        rel = maven_path(f"net.fabricmc:intermediary:{mc}")
        cp.append(download(FABRIC_MAVEN + rel, CACHE / "libraries" / rel))
    return cp


def modrinth_file(slug: str, mc: str) -> tuple[str, str, str]:
    q = urllib.parse.urlencode({"loaders": json.dumps(["fabric"]), "game_versions": json.dumps([mc])})
    versions = json.loads(fetch(f"https://api.modrinth.com/v2/project/{slug}/version?{q}"))
    if not versions:
        raise LookupError(f"Modrinth has no Fabric build of '{slug}' for {mc}")
    v = versions[0]
    f = next((f for f in v["files"] if f["primary"]), v["files"][0])
    return f["url"], f["filename"], f["hashes"]["sha1"]


def main() -> int:
    # Server logs contain non-ASCII text (e.g. "μs"); never let console encoding kill the reader.
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser()
    ap.add_argument("--mc", required=True)
    ap.add_argument("--java", required=True)
    ap.add_argument("--mods", default="fabric-api,lithium")
    ap.add_argument("--loader", default=None)
    ap.add_argument("--timeout", type=int, default=600)
    ap.add_argument("--quiet", action="store_true", help="do not echo the server log")
    ap.add_argument("--keep", action="store_true", help="reuse the game directory (second launch: loader caches in use)")
    ap.add_argument("--crash-test", action="store_true",
                    help="add a mod whose Mixin crashes the server; check Fiber's analysis names it in the crash report")
    args = ap.parse_args()

    loader_jar = Path(args.loader) if args.loader else Path(sorted(
        p for p in glob.glob(str(ROOT / "loader" / "build" / "libs" / "fiber-loader-*.jar"))
        if not p.endswith(("-fat.jar", "-sources.jar", "-javadoc.jar")))[-1])
    print(f"[smoke] Minecraft {args.mc}, loader {loader_jar.name}, java {args.java}")

    meta = version_meta(args.mc)
    server = meta["downloads"]["server"]
    server_jar = download(server["url"], CACHE / "servers" / f"{args.mc}.jar", server["sha1"])
    cp = loader_classpath(loader_jar, meta, args.mc)

    work = WORK / args.mc
    if not args.keep:
        shutil.rmtree(work, ignore_errors=True)
    (work / "mods").mkdir(parents=True, exist_ok=True)
    for old in (work / "crash-reports").glob("*.txt") if args.keep and (work / "crash-reports").is_dir() else []:
        old.unlink()
    expected = {"fiber", "fabricloader", "minecraft", "java"}
    for slug in filter(None, args.mods.split(",")):
        url, name, sha1 = modrinth_file(slug, args.mc)
        if not (work / "mods" / name).exists():
            shutil.copy(download(url, CACHE / "mods" / args.mc / name, sha1), work / "mods" / name)
        print(f"[smoke] mod {slug}: {name}")
    if args.crash_test:
        crashmod = load_crashmod()
        javac = Path(args.java).with_name("javac.exe" if args.java.lower().endswith(".exe") else "javac")
        mixin_jar = next(p for p in cp if "sponge-mixin" in p.name)
        if not (args.keep and (work / "mods" / "fibercrashtest.jar").exists()):  # a rebuilt jar would (rightly) reset loader caches
            crashmod.build(args.mc, javac, mixin_jar, work / "mods" / "fibercrashtest.jar")
        print("[smoke] added crash test mod")
    if "fabric-api" in args.mods:
        expected.add("fabric-api")
    if "lithium" in args.mods:
        expected.add("lithium")

    (work / "eula.txt").write_text("eula=true\n")
    (work / "server.properties").write_text("level-type=minecraft\\:flat\nserver-port=0\nonline-mode=false\nspawn-protection=0\n")

    cmd = [args.java, "-Xmx2G", f"-Dfabric.gameJarPath={server_jar}", "-cp", os.pathsep.join(map(str, cp)),
           "net.fabricmc.loader.impl.launch.knot.KnotServer", "nogui"]
    start = time.time()
    proc = subprocess.Popen(cmd, cwd=work, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, encoding="utf-8", errors="replace")
    lines: list[str] = []
    done = threading.Event()

    def pump() -> None:
        try:
            for line in proc.stdout:
                lines.append(line)
                if not args.quiet:
                    sys.stdout.write("  | " + line)
                    sys.stdout.flush()
                if "Done (" in line and "For help, type" in line:
                    done.set()
        finally:
            done.set()

    threading.Thread(target=pump, daemon=True).start()
    if args.crash_test:
        try:
            proc.wait(args.timeout)  # the server crashes and stops by itself
        except subprocess.TimeoutExpired:
            pass
    else:
        done.wait(args.timeout)
    boot_seconds = time.time() - start
    if proc.poll() is None:
        proc.stdin.write("stop\n")
        proc.stdin.flush()
    try:
        proc.wait(120)
    except subprocess.TimeoutExpired:
        proc.kill()

    log = "".join(lines)
    (work / "smoke.log").write_text(log, encoding="utf-8")
    if args.crash_test:
        return check_crash_report(work)
    failures = []
    if "with Fiber " not in log:
        failures.append("loader banner 'Loading Minecraft ... with Fiber' missing")
    if "Done (" not in log:
        failures.append("server never reached 'Done'")
    for mod_id in sorted(expected):
        if f"\t- {mod_id} " not in log and f"- {mod_id} " not in log:
            failures.append(f"mod '{mod_id}' not in the loaded mod list")
    for marker in ("Mixin apply failed", "Mixin transformation of", "Incompatible mods found", "Exception in server tick loop",
                   "Encountered an unexpected exception", "Could not execute entrypoint"):
        if marker in log:
            failures.append(f"log contains '{marker}'")
    if "Fiber startup profile:" not in log:
        failures.append("startup profile summary missing from the log")
    for mod_id in ("fabric-api", "lithium"):
        if mod_id in expected and not any(mod_id in l for l in log.split("Fiber startup profile:", 1)[-1].splitlines()[:80]):
            failures.append(f"startup profile does not list '{mod_id}'")
    if "FabricLoader/" in log:
        failures.append("log still uses the 'FabricLoader' logger name")

    print(f"[smoke] boot time {boot_seconds:.1f}s, exit code {proc.returncode}")
    if failures:
        print("[smoke] FAILED:\n  - " + "\n  - ".join(failures))
        return 1
    print(f"[smoke] PASSED: Minecraft {args.mc} with {', '.join(sorted(expected))}")
    return 0


def load_crashmod():
    # loaded by path: -I keeps this script's folder off sys.path
    import importlib.util
    spec = importlib.util.spec_from_file_location("crashmod", HERE / "crashmod.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def check_crash_report(work: Path) -> int:
    reports_dir = work / "crash-reports"
    reports = sorted(reports_dir.glob("*.txt")) if reports_dir.is_dir() else []
    if not reports:
        print("[smoke] FAILED: no crash report was written")
        return 1
    text = reports[-1].read_text(encoding="utf-8", errors="replace")
    head = "\n".join(text.splitlines()[:12])
    print(f"[smoke] top of {reports[-1].name}:")
    for line in head.splitlines():
        print("  | " + line)
    failures = []
    if not text.startswith("---- Minecraft Crash Report ----"):
        failures.append("report does not start with the Minecraft header")
    if "---- Fiber crash analysis ----" not in head:
        failures.append("Fiber's analysis is not at the top of the report")
    if "Likely cause: Fiber Crash Test (fibercrashtest) 1.0.0" not in head:
        failures.append("the analysis does not name fibercrashtest as the likely cause")
    if "intentional crash from a mixin" not in text:
        failures.append("the crash report is not about the test crash")
    if failures:
        print("[smoke] FAILED:\n  - " + "\n  - ".join(failures))
        return 1
    print("[smoke] PASSED: the crash report names fibercrashtest as the likely cause")
    return 0


if __name__ == "__main__":
    sys.exit(main())
