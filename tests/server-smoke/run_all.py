"""Run the server smoke-test matrix.

Usage: python -I tests/server-smoke/run_all.py [--java21 <java>] [--java25 <java>]

Defaults: Java 21+ from JAVA_HOME / PATH for 1.21.x, the JDK in .tools/jdk-25*
for 26.x. Mods are skipped for versions Modrinth has no builds for yet.
"""
import argparse
import glob
import shutil
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]

MATRIX = [
    # (Minecraft version, mods, needs Java 25, extra smoke.py arguments)
    ("1.21.4", "fabric-api,lithium", False, []),
    ("26.3", "fabric-api,lithium", True, []),
    ("26.4-pre-2", "", True, []),  # newest pre-release: no mod builds published yet
    # crash analysis end to end: a Mixin crashes the server, the report must name its mod
    ("1.21.4", "", False, ["--crash-test"]),
    ("26.3", "", True, ["--crash-test"]),
]


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--java21", default=shutil.which("java"))
    jdk25 = [p for p in sorted(glob.glob(str(ROOT / ".tools" / "jdk-25*" / "bin" / "*")))
             if Path(p).name in ("java", "java.exe")]
    ap.add_argument("--java25", default=jdk25[0] if jdk25 else None)
    args = ap.parse_args()

    results = []
    for mc, mods, j25, extra in MATRIX:
        label = mc + (" crash" if extra else "")
        java = args.java25 if j25 else args.java21
        if not java:
            results.append((label, "SKIPPED (no suitable Java)"))
            continue
        code = subprocess.call([sys.executable, "-I", str(HERE / "smoke.py"), "--mc", mc, "--java", str(Path(java).resolve()),
                                "--mods", mods, "--quiet", "--timeout", "300", *extra])
        results.append((label, "PASSED" if code == 0 else "FAILED"))

    print("\n[smoke] Summary")
    for mc, status in results:
        print(f"  {mc:<18} {status}")
    return 0 if all(s == "PASSED" for _, s in results) else 1


if __name__ == "__main__":
    sys.exit(main())
