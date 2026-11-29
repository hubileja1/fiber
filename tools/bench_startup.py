"""Startup benchmark: runs a headless server through Fiber several times and reports medians.

Usage:
  python -I tools/bench_startup.py --mc 1.21.4 --java <java> [--runs 5] [--label baseline]
                                   [--jvm-arg -Dfiber.classCache=false] [--mods ...]

Every configuration uses the same game directory (tests/bench/<mc>) and world, so runs are
comparable: one warm-up run creates the world and the loader's caches, then --runs measured
runs follow. Reported per run, from the log and Fiber's startup profile:
  total      wall time from JVM start to the server's "Done" line
  discovery  "Mod discovery and resolution" (loader)
  mixinSetup "Mixin setup" (loader)
  transform  "Class transformation": producing game classes (read + transformers + Mixin + write)
  mixins     sum of time spent applying Mixins (all mods)
  entry      sum of time spent in mod entrypoints
Results are appended as JSON lines to tests/bench/results.jsonl.
"""
import argparse
import importlib.util
import json
import os
import re
import shutil
import statistics
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BENCH = ROOT / "tests" / "bench"
spec = importlib.util.spec_from_file_location("smoke", ROOT / "tests" / "server-smoke" / "smoke.py")
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)

DEFAULT_MODS = "fabric-api,lithium,ferrite-core,krypton,c2me-fabric,chunky,spark,servux"


def run_once(cmd: list[str], work: Path, timeout: int) -> tuple[float, str]:
    start = time.perf_counter()
    proc = subprocess.Popen(cmd, cwd=work, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, encoding="utf-8", errors="replace")
    lines = []
    done_at = None
    deadline = start + timeout
    for line in proc.stdout:
        lines.append(line)
        if done_at is None and "Done (" in line and "For help, type" in line:
            done_at = time.perf_counter()
            proc.stdin.write("stop\n")
            proc.stdin.flush()
        if time.perf_counter() > deadline:
            proc.kill()
            break
    proc.wait(120)
    if done_at is None:
        (work / "bench.log").write_text("".join(lines), encoding="utf-8")
        raise RuntimeError("server did not start; see " + str(work / "bench.log"))
    return done_at - start, "".join(lines)


def parse_profile(log: str) -> dict:
    out = {"discovery": 0.0, "mixinSetup": 0.0, "transform": 0.0, "mixins": 0.0, "entry": 0.0, "mods": 0}
    m = re.search(r"Fiber startup profile: (\d+) mod", log)
    if m:
        out["mods"] = int(m.group(1))
    for name, key in (("Mod discovery and resolution", "discovery"), ("Mixin setup", "mixinSetup"), ("Class transformation", "transform")):
        m = re.search(re.escape(name) + r"\s+([\d.]+) ms", log)
        if m:
            out[key] = float(m.group(1))
    section = log.split("Fiber startup profile:", 1)[-1]
    for detail in re.findall(r"\(([^()]*ms[^()]*)\)\s*$", section, re.M):
        for stage, ms in re.findall(r"(\w+) ([\d.]+) ms", detail):
            out["mixins" if stage == "mixins" else "entry"] += float(ms)
    return out


def main() -> int:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser()
    ap.add_argument("--mc", required=True)
    ap.add_argument("--java", required=True)
    ap.add_argument("--runs", type=int, default=5)
    ap.add_argument("--label", default="run")
    ap.add_argument("--mods", default=DEFAULT_MODS)
    ap.add_argument("--jvm-arg", action="append", default=[])
    ap.add_argument("--fresh", action="store_true", help="delete the game directory first (new world, empty caches)")
    ap.add_argument("--timeout", type=int, default=600)
    ap.add_argument("--compare", metavar="JVM_ARG",
                    help="interleave runs without and with this JVM argument (A/B/A/B...), "
                         "so both see the same world and system state")
    args = ap.parse_args()

    loader_jar = Path(sorted(p for p in (ROOT / "loader" / "build" / "libs").glob("fiber-loader-*.jar")
                             if not p.name.endswith(("-fat.jar", "-sources.jar", "-javadoc.jar")))[-1])
    meta = smoke.version_meta(args.mc)
    server = meta["downloads"]["server"]
    server_jar = smoke.download(server["url"], smoke.CACHE / "servers" / f"{args.mc}.jar", server["sha1"])
    cp = smoke.loader_classpath(loader_jar, meta, args.mc)

    work = BENCH / args.mc
    if args.fresh:
        shutil.rmtree(work, ignore_errors=True)
    (work / "mods").mkdir(parents=True, exist_ok=True)
    installed = []
    for slug in filter(None, args.mods.split(",")):
        try:
            url, name, sha1 = smoke.modrinth_file(slug, args.mc)
        except LookupError:
            continue
        target = work / "mods" / name
        if not target.exists():
            shutil.copy(smoke.download(url, smoke.CACHE / "mods" / args.mc / name, sha1), target)
        installed.append(slug)
    (work / "eula.txt").write_text("eula=true\n")
    (work / "server.properties").write_text("level-type=minecraft\\:flat\nserver-port=0\nonline-mode=false\nspawn-protection=0\n")

    cmd = [args.java, "-Xmx3G", *args.jvm_arg, f"-Dfabric.gameJarPath={server_jar}", "-cp", os.pathsep.join(map(str, cp)),
           "net.fabricmc.loader.impl.launch.knot.KnotServer", "nogui"]
    if args.compare:
        return compare(args, cmd, work, installed)

    print(f"[bench] {args.label}: Minecraft {args.mc}, mods: {', '.join(installed)}; {args.runs} runs after 1 warm-up")

    samples = []
    for i in range(args.runs + 1):
        seconds, log = run_once(cmd, work, args.timeout)
        (work / "bench.log").write_text(log, encoding="utf-8")
        prof = parse_profile(log)
        prof["total"] = round(seconds * 1000, 1)
        tag = "warm-up" if i == 0 else f"run {i}"
        print(f"[bench]   {tag:8} total {prof['total']:8.1f} ms | discovery {prof['discovery']:6.1f} | mixin setup "
              f"{prof['mixinSetup']:6.1f} | transform {prof['transform']:7.1f} | mixins {prof['mixins']:7.1f} | entrypoints {prof['entry']:6.1f} | {prof['mods']} mods")
        if i > 0:
            samples.append(prof)

    median = {k: round(statistics.median(s[k] for s in samples), 1) for k in ("total", "discovery", "mixinSetup", "transform", "mixins", "entry")}
    print(f"[bench] {args.label} median: " + ", ".join(f"{k} {v} ms" for k, v in median.items()))
    BENCH.mkdir(parents=True, exist_ok=True)
    with open(BENCH / "results.jsonl", "a", encoding="utf-8") as f:
        f.write(json.dumps({"label": args.label, "mc": args.mc, "mods": installed, "runs": args.runs,
                            "jvmArgs": args.jvm_arg, "median": median, "samples": samples}) + "\n")
    return 0


def compare(args, cmd: list[str], work: Path, installed: list[str]) -> int:
    """A/B benchmark: 'A' is the command as given, 'B' adds args.compare. Two warm-ups each."""
    jar_index = cmd.index("-cp")
    variants = {"A": cmd, "B": cmd[:jar_index] + [args.compare] + cmd[jar_index:]}
    print(f"[bench] {args.label}: A = default, B = {args.compare}; mods: {', '.join(installed)}; {args.runs} runs each, interleaved")
    samples = {"A": [], "B": []}
    for i in range(args.runs + 2):
        for key in ("A", "B"):
            seconds, log = run_once(variants[key], work, args.timeout)
            prof = parse_profile(log)
            prof["total"] = round(seconds * 1000, 1)
            if i >= 2:
                samples[key].append(prof)
            print(f"[bench]   {('warm-up' if i < 2 else 'run ' + str(i - 1)):8} {key}: total {prof['total']:8.1f} | transform "
                  f"{prof['transform']:7.1f} | mixins {prof['mixins']:6.1f} | entrypoints {prof['entry']:6.1f}")
    result = {}
    for key in ("A", "B"):
        result[key] = {k: round(statistics.median(s[k] for s in samples[key]), 1)
                       for k in ("total", "discovery", "mixinSetup", "transform", "mixins", "entry")}
        print(f"[bench] {key} median: " + ", ".join(f"{k} {v} ms" for k, v in result[key].items()))
    delta = result["B"]["total"] - result["A"]["total"]
    print(f"[bench] B vs A: {delta:+.1f} ms total ({delta / result['A']['total'] * 100:+.1f} %)")
    with open(BENCH / "results.jsonl", "a", encoding="utf-8") as f:
        f.write(json.dumps({"label": args.label, "mc": args.mc, "mods": installed, "runs": args.runs,
                            "A": "default", "B": args.compare, "median": result, "samples": samples}) + chr(10))
    return 0


if __name__ == "__main__":
    sys.exit(main())
