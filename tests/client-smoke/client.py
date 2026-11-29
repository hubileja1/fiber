"""Client smoke test: starts the real Minecraft client through Fiber and takes screenshots.

Usage:
  python -I tests/client-smoke/client.py --mc 1.21.4 --java <java> [--seconds 60] [--mods fabric-api]

What it does:
  * downloads the client jar, libraries (with Windows natives) and assets from Mojang
    (sounds and music are skipped to keep the download small; the game runs without them),
  * starts Minecraft through Fiber's KnotClient in offline mode with fiber-ui nested in
    the loader jar, in a throw-away game directory,
  * captures only the game window's own content every second (Win32 PrintWindow, so other
    windows on the desktop are never captured) to tests/client-smoke/work/<mc>/shots/,
  * checks the log: Fiber banner, fiber-ui loaded, no Mixin errors, title screen reached.

With -Dfiber.uiTest=1 the game opens Fiber's mod list once the title screen is shown and
quits a few seconds later (see dev.fiber.client.ui.UiTest), so the run ends by itself.
Windows only (screenshots); the game window appears on the desktop while the test runs.
"""
import argparse
import importlib.util
import json
import os
import platform
import shutil
import subprocess
import sys
import threading
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
CACHE = ROOT / "tests" / "server-smoke" / "cache"   # shared with the server test
WORK = HERE / "work"
RESOURCES = "https://resources.download.minecraft.net/"

spec = importlib.util.spec_from_file_location("smoke", ROOT / "tests" / "server-smoke" / "smoke.py")
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)


def rule_allows(rules: list | None) -> bool:
    if not rules:
        return True
    allowed = False
    for r in rules:
        os_ok = "os" not in r or (r["os"].get("name") in (None, "windows") and r["os"].get("arch") in (None, "x86_64", "x64"))
        if os_ok:
            allowed = r["action"] == "allow"
    return allowed


def game_libraries(meta: dict, skip: set[str]) -> list[Path]:
    """Vanilla libraries; like the launcher, a library also provided by the loader profile
    (same group:artifact, e.g. ASM) is taken from the loader only."""
    out = []
    for lib in meta["libraries"]:
        if not rule_allows(lib.get("rules")):
            continue
        name = lib["name"]
        if ":".join(name.split(":")[:2]) in skip:
            continue
        if "natives-" in name and not name.endswith(("natives-windows", "natives-windows-x86_64")):
            continue
        art = lib.get("downloads", {}).get("artifact")
        if art:
            out.append(smoke.download(art["url"], CACHE / "libraries" / art["path"], art["sha1"]))
    return out


def assets(meta: dict) -> str:
    index = meta["assetIndex"]
    idx_path = smoke.download(index["url"], CACHE / "assets" / "indexes" / f"{index['id']}.json", index["sha1"])
    objects = json.loads(idx_path.read_text())["objects"]
    wanted = {k: v for k, v in objects.items() if not k.startswith(("minecraft/sounds/", "minecraft/music"))}
    from concurrent.futures import ThreadPoolExecutor

    def get(item):
        h = item["hash"]
        smoke.download(RESOURCES + f"{h[:2]}/{h}", CACHE / "assets" / "objects" / h[:2] / h, h)

    with ThreadPoolExecutor(8) as ex:
        list(ex.map(get, wanted.values()))
    print(f"[client] assets: {len(wanted)} of {len(objects)} objects (sounds skipped)")
    return index["id"]


CAPTURE_PS = r"""
Add-Type -AssemblyName System.Drawing
Add-Type @'
using System; using System.Runtime.InteropServices;
public class Cap {
  [StructLayout(LayoutKind.Sequential)] public struct R { public int L, T, Rt, B; }
  [DllImport("user32.dll")] public static extern bool GetClientRect(IntPtr h, out R r);
  [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h, IntPtr dc, uint flags);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
}
'@
[Cap]::SetProcessDPIAware() | Out-Null
$h = [IntPtr]::new([long]$args[0]); $out = $args[1]
$r = New-Object Cap+R; [Cap]::GetClientRect($h, [ref]$r) | Out-Null
$w = $r.Rt - $r.L; $ht = $r.B - $r.T
if ($w -le 0 -or $ht -le 0) { exit 1 }
$bmp = New-Object System.Drawing.Bitmap $w, $ht
$g = [System.Drawing.Graphics]::FromImage($bmp); $dc = $g.GetHdc()
[Cap]::PrintWindow($h, $dc, 3) | Out-Null   # PW_CLIENTONLY | PW_RENDERFULLCONTENT
$g.ReleaseHdc($dc); $bmp.Save($out)
"""


def window_handle(pid: int) -> int:
    ps = f"(Get-Process -Id {pid} -ErrorAction SilentlyContinue).MainWindowHandle"
    out = subprocess.run(["powershell", "-NoProfile", "-Command", ps], capture_output=True, text=True).stdout.strip()
    try:
        return int(out)
    except ValueError:
        return 0


def capture_loop(proc: subprocess.Popen, shots: Path, stop: threading.Event) -> None:
    script = shots / "capture.ps1"
    script.write_text(CAPTURE_PS, encoding="utf-8")
    n = 0
    while not stop.is_set() and proc.poll() is None:
        h = window_handle(proc.pid)
        if h:
            subprocess.run(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(script), str(h),
                            str(shots / f"shot-{n:03d}.png")], capture_output=True)
            n += 1
        stop.wait(1.0)


def main() -> int:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser()
    ap.add_argument("--mc", required=True)
    ap.add_argument("--java", required=True)
    ap.add_argument("--mods", default="")
    ap.add_argument("--seconds", type=int, default=150, help="hard time limit")
    ap.add_argument("--jvm-arg", action="append", default=[], help="extra JVM argument (repeatable)")
    ap.add_argument("--game-arg", action="append", default=[], help="extra game argument (repeatable)")
    ap.add_argument("--world", help="copy this world folder into saves/ and start in it (quick play)")
    ap.add_argument("--keep", action="store_true", help="reuse the game directory (second launch: loader caches in use)")
    args = ap.parse_args()
    if platform.system() != "Windows":
        raise SystemExit("client test: Windows only")

    meta = smoke.version_meta(args.mc)
    client = meta["downloads"]["client"]
    client_jar = smoke.download(client["url"], CACHE / "clients" / f"{args.mc}.jar", client["sha1"])
    loader_jar = Path(sorted(p for p in (ROOT / "loader" / "build" / "libs").glob("fiber-loader-*.jar")
                             if not p.name.endswith(("-fat.jar", "-sources.jar", "-javadoc.jar")))[-1])
    loader_cp = smoke.loader_classpath(loader_jar, meta, args.mc)
    installer_json = json.loads((ROOT / "loader" / "src" / "main" / "resources" / "fabric-installer.json").read_text())
    provided = {":".join(l["name"].split(":")[:2]) for l in installer_json["libraries"]["common"] + installer_json["libraries"]["client"]}
    cp = loader_cp + game_libraries(meta, provided) + [client_jar]
    asset_index = assets(meta)

    work = WORK / args.mc
    for _ in range(0 if args.keep else 10):  # files can stay locked for a moment after the previous run
        shutil.rmtree(work, ignore_errors=True)
        if not work.exists():
            break
        time.sleep(1)
    (work / "mods").mkdir(parents=True, exist_ok=True)
    (work / "shots").mkdir(exist_ok=True)
    for old in (work / "shots").glob("*.png"):
        old.unlink()
    (work / "options.txt").write_text("onboardAccessibility:false\nnarrator:0\nsoundCategory_master:0\ntutorialStep:none\n"
                                      "joinedFirstServer:true\nskipMultiplayerWarning:true\n")
    if args.world:
        shutil.copytree(args.world, work / "saves" / "fibertest", dirs_exist_ok=True,
                        ignore=shutil.ignore_patterns("session.lock"))
        args.game_arg += ["--quickPlaySingleplayer", "fibertest"]
    for slug in filter(None, args.mods.split(",")):
        try:
            url, name, sha1 = smoke.modrinth_file(slug, args.mc)
        except LookupError as e:
            print(f"[client] skipping {slug}: {e}")
            continue
        if not (work / "mods" / name).exists():
            shutil.copy(smoke.download(url, CACHE / "mods" / args.mc / name, sha1), work / "mods" / name)
        print(f"[client] mod {slug}: {name}")

    cmd = [args.java, "-Xmx2G", "-Dfiber.uiTest=1", *args.jvm_arg, "-Dfabric.gameJarPath=" + str(client_jar),
           "-cp", os.pathsep.join(map(str, cp)), "net.fabricmc.loader.impl.launch.knot.KnotClient",
           "--username", "FiberTest", "--version", args.mc, "--gameDir", str(work),
           "--assetsDir", str(CACHE / "assets"), "--assetIndex", asset_index,
           "--uuid", "00000000000000000000000000000001", "--accessToken", "0", "--userType", "legacy",
           "--width", "1280", "--height", "720", *args.game_arg]
    print(f"[client] starting Minecraft {args.mc} with {loader_jar.name}")
    proc = subprocess.Popen(cmd, cwd=work, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace")
    lines: list[str] = []
    started = time.perf_counter()
    title_at = []

    def pump():
        for line in proc.stdout:
            lines.append(line)
            if not title_at and "[Fiber UI test] title screen" in line:
                title_at.append(time.perf_counter() - started)

    threading.Thread(target=pump, daemon=True).start()
    stop = threading.Event()
    cap = threading.Thread(target=capture_loop, args=(proc, work / "shots", stop), daemon=True)
    cap.start()
    try:
        proc.wait(args.seconds)
    except subprocess.TimeoutExpired:
        proc.kill()
    stop.set()
    cap.join(10)

    log = "".join(lines)
    (work / "client.log").write_text(log, encoding="utf-8")
    failures = []
    if "with Fiber " not in log:
        failures.append("Fiber banner missing")
    if "- fiber-ui " not in log:
        failures.append("fiber-ui was not loaded")
    for marker in ("Mixin apply failed", "Mixin transformation of", "Incompatible mods found", "Could not execute entrypoint",
                   "InvalidInjectionException", "NoSuchMethodError", "NoClassDefFoundError", "---- Minecraft Crash Report ----"):
        if marker in log:
            failures.append(f"log contains '{marker}'")
    if "[Fiber UI test] title screen" not in log:
        failures.append("the title screen was never reached")
    if title_at:
        print(f"[client] time to title screen: {title_at[0] * 1000:.0f} ms")
    shots = sorted((work / "shots").glob("shot-*.png"))
    print(f"[client] {len(shots)} screenshots in {work / 'shots'}")
    if failures:
        print("[client] FAILED:\n  - " + "\n  - ".join(failures))
        return 1
    print(f"[client] PASSED: Minecraft {args.mc} client")
    return 0


if __name__ == "__main__":
    sys.exit(main())
