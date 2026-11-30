"""Update Fiber to the newest Fabric Loader release.

Fiber is versioned like the Fabric Loader it is built from (Fiber 0.20.1 = Fabric
Loader 0.20.1), so following upstream is what keeps mods that require a newer
'fabricloader' working.

Usage:
  python -I tools/sync_upstream.py --check        # only report whether an update exists
  python -I tools/sync_upstream.py                # update, build and test on a new branch
  python -I tools/sync_upstream.py --to 0.21.0    # update to a specific release
Options:
  --no-branch     work on the current branch instead of sync/fabric-loader-<version>
  --skip-smoke    skip the headless server tests (they download Minecraft and mods)

Steps: git subtree pull of loader/ from FabricMC/fabric-loader at the release tag,
upstream tests dropped, NOTICE update, loader and installer builds, server smoke tests
(when the local tests/ folder exists). Stops at the first failure and leaves the working tree for inspection.
Exit codes: 0 updated (or nothing to do), 1 failure, 2 merge conflicts, 3 update available (--check).
"""
import argparse
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
UPSTREAM = "https://github.com/FabricMC/fabric-loader.git"
VERSION_FILE = ROOT / "loader" / "src" / "main" / "java" / "net" / "fabricmc" / "loader" / "impl" / "FabricLoaderImpl.java"
STABLE_TAG = re.compile(r"refs/tags/(\d+)\.(\d+)\.(\d+)$")


DROPPED = ["loader/src/test", "loader/minecraft/src/test", "loader/minecraft/minecraft-test", "loader/.github"]

def run(cmd: list[str], cwd: Path = ROOT, check: bool = True, capture: bool = False) -> subprocess.CompletedProcess:
    print("$ " + " ".join(cmd), flush=True)
    return subprocess.run(cmd, cwd=cwd, check=check, text=True, capture_output=capture)


def current_version() -> str:
    m = re.search(r'\sVERSION\s*=\s*"([^"]+)";', VERSION_FILE.read_text(encoding="utf-8"))
    if not m:
        raise SystemExit(f"Cannot read the upstream version from {VERSION_FILE}")
    return m.group(1)


def parse(version: str) -> tuple[int, ...]:
    return tuple(int(p) for p in version.split("."))


def upstream_releases() -> dict[str, str]:
    """Stable release tags (x.y.z) -> commit."""
    out = run(["git", "ls-remote", "--tags", UPSTREAM], capture=True).stdout
    tags = {}
    for line in out.splitlines():
        sha, ref = line.split("\t")
        m = STABLE_TAG.match(ref)
        if m:
            tags[".".join(m.groups())] = sha
    return tags


def gradle(project: str, *tasks: str) -> None:
    wrapper = "gradlew.bat" if os.name == "nt" else "./gradlew"
    run([str(ROOT / project / wrapper) if os.name == "nt" else wrapper, *tasks, "--console=plain"], cwd=ROOT / project)


def update_notice(version: str, sha: str) -> None:
    notice = ROOT / "NOTICE"
    text = notice.read_text(encoding="utf-8")
    text = re.sub(r"Fabric Loader \d+\.\d+\.\d+ \(", f"Fabric Loader {version} (", text)
    text = re.sub(r"Imported into loader/ at upstream tag [^\n]+",
                  f"Imported into loader/ at upstream tag {version} (commit {sha[:7]}).", text)
    notice.write_text(text, encoding="utf-8", newline="\n")


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--check", action="store_true")
    ap.add_argument("--to", help="release to update to (default: newest)")
    ap.add_argument("--no-branch", action="store_true")
    ap.add_argument("--skip-smoke", action="store_true")
    args = ap.parse_args()

    current = current_version()
    releases = upstream_releases()
    target = args.to or max(releases, key=parse)

    if target not in releases:
        raise SystemExit(f"Fabric Loader {target} is not a released version")

    print(f"Fiber is on Fabric Loader {current}; newest release is {max(releases, key=parse)}.")

    if parse(target) <= parse(current):
        print("Nothing to do.")
        return 0

    if args.check:
        print(f"Update available: {current} -> {target}")
        return 3

    if run(["git", "status", "--porcelain"], capture=True).stdout.strip():
        raise SystemExit("The working tree has uncommitted changes. Commit or stash them first.")

    if not args.no_branch:
        run(["git", "switch", "-c", f"sync/fabric-loader-{target}"])

    merge = run(["git", "subtree", "pull", "--prefix=loader", UPSTREAM, target, "--squash",
                 "-m", f"Update Fabric Loader to {target}"], check=False)

    # Upstream's tests and CI files are not part of Fiber: drop them again (this also settles
    # modify/delete conflicts on them).
    merging = run(["git", "rev-parse", "-q", "--verify", "MERGE_HEAD"], check=False, capture=True).returncode == 0
    if merge.returncode != 0 and not merging:
        print("git subtree pull failed.")
        return 1
    run(["git", "rm", "-r", "-q", "--ignore-unmatch", "--", *DROPPED])
    if merging:
        conflicts = run(["git", "diff", "--name-only", "--diff-filter=U"], capture=True).stdout.split()
        if conflicts:
            print("\nMerge conflicts (Fiber changes are marked with '// Fiber:'):")
            for f in conflicts:
                print("  " + f)
            print("\nResolve them, commit, then re-run with --no-branch to build and test.")
            return 2
        run(["git", "commit", "-q", "--no-edit"])
    elif run(["git", "diff", "--cached", "--quiet"], check=False).returncode != 0:
        run(["git", "commit", "-q", "-m", "Drop upstream tests"])

    if current_version() != target:
        print(f"Unexpected: loader reports {current_version()} after merging {target}.")
        return 1

    update_notice(target, releases[target])
    run(["git", "commit", "-am", f"NOTICE: Fabric Loader {target}"])

    try:
        gradle("game", "collectVariants")   # fiber-ui is versioned with the loader and nested into it
        run([sys.executable, "-I", str(ROOT / "tools" / "check_mixins.py")])
        gradle("loader", "build")
        gradle("installer", "build")
        smoke = ROOT / "tests" / "server-smoke" / "run_all.py"   # local only, not published
        if not args.skip_smoke and smoke.exists():
            run([sys.executable, "-I", str(smoke)])
    except subprocess.CalledProcessError as e:
        print(f"\nBuild or tests failed ({e.cmd[0]}). The merge is committed on this branch; fix and re-run with --no-branch.")
        return 1

    print(f"\nFiber updated to {target}: builds and all tests pass.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
