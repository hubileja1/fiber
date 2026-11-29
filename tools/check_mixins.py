"""Checks that every Mixin target of fiber-ui exists in every Minecraft version it claims.

Mixin targets are strings, so the compiler cannot check them; a wrong name only fails when
the game starts. For each variant in game/settings.gradle and each of its versions (the
build version and the 'check' versions), this reads the Mixin sources of the variant's
layers and verifies with javap, against Loom's Mojang-named jar of that version, that:
  * the @Mixin target class exists,
  * every method named in @Inject/@Redirect/@ModifyVariable/@ModifyArg exists,
  * every @Accessor/@Invoker target exists,
  * every Minecraft method named in an @At(value = "INVOKE", target = ...) exists.

Usage: python -I tools/check_mixins.py      (after building game/, which sets up the jars)
Exit code 1 if any target is missing.
"""
import glob
import importlib.util
import os
import re
import subprocess
import sys
from functools import lru_cache
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GAME = ROOT / "game"

spec = importlib.util.spec_from_file_location("api_probe", ROOT / "tools" / "api_probe.py")
probe = importlib.util.module_from_spec(spec)
spec.loader.exec_module(probe)
_local = glob.glob(str(ROOT / ".tools" / "jdk-25*" / "bin" / "javap*"))
# .tools/jdk-25 locally; JAVA_HOME (JDK 25, needed to read 26.x classes) in CI
JAVAP = _local[0] if _local else str(Path(os.environ["JAVA_HOME"]) / "bin" / ("javap.exe" if os.name == "nt" else "javap"))


def variants() -> list[dict]:
    text = (GAME / "settings.gradle").read_text(encoding="utf-8")
    out = []
    for m in re.finditer(r"\[name: '(\w+)',\s*mc: '([^']+)',\s*check: \[([^\]]*)\].*?layers: \[([^\]]*)\]", text, re.S):
        out.append({
            "name": m.group(1),
            "versions": [m.group(2)] + re.findall(r"'([^']+)'", m.group(3)),
            "layers": ["base"] + re.findall(r"'([^']+)'", m.group(4)),
        })
    return out


@lru_cache(maxsize=None)
def members(version: str, cls: str) -> set[str] | None:
    cp = os.pathsep.join(probe.jars(version))
    out = subprocess.run([JAVAP, "-p", "-cp", cp, cls], capture_output=True, text=True)
    if out.returncode != 0:
        return None
    names = set()
    for line in out.stdout.splitlines():
        line = line.strip()
        m = re.search(r"([\w$<>]+)\(", line)
        if m:
            names.add(m.group(1))
        else:
            m = re.search(r"([\w$]+);$", line)
            if m:
                names.add(m.group(1))
    return names


def targets(source: Path) -> list[tuple[str, str, str]]:
    """(kind, class, member) to verify. kind: class / method / field / invoke."""
    text = source.read_text(encoding="utf-8")
    imports = {m.group(1).split(".")[-1]: m.group(1) for m in re.finditer(r"^import ([\w.]+);", text, re.M)}
    mixin = re.search(r"@Mixin\((?:value = )?(\w+)\.class\)", text)
    if mixin:
        target = imports.get(mixin.group(1), mixin.group(1))
    else:
        named = re.search(r'@Mixin\(targets = "([\w.$]+)"', text)
        if not named:
            return []
        target = named.group(1)
    result = [("class", target, "")]
    for m in re.finditer(r'@(?:Inject|Redirect|ModifyVariable|ModifyArg|ModifyArgs|ModifyConstant)\(method = "([\w$<>]+)', text):
        result.append(("method", target, m.group(1)))
    for m in re.finditer(r'@Accessor\("(\w+)"\)', text):
        result.append(("field", target, m.group(1)))
    for m in re.finditer(r'@Invoker\("(\w+)"\)', text):
        result.append(("method", target, m.group(1)))
    for m in re.finditer(r'target = "L([\w/$]+);([\w$<>]+)\(', text):
        owner = m.group(1).replace("/", ".")
        if not owner.startswith("java."):
            result.append(("invoke", owner, m.group(2)))
    return result


def main() -> int:
    failures = 0
    checked = 0
    for v in variants():
        sources = [p for layer in v["layers"] for p in (GAME / "mc" / layer / "java").rglob("*.java") if "/mixin/" in p.as_posix()]
        for version in v["versions"]:
            if not probe.jars(version):
                print(f"!! {v['name']}: no mapped jar for {version} (build game/ first)")
                failures += 1
                continue
            for src in sources:
                for kind, cls, member in targets(src):
                    checked += 1
                    found = members(version, cls)
                    ok = found is not None and (kind == "class" or member in found)
                    if not ok:
                        failures += 1
                        what = cls if kind == "class" else f"{cls}.{member}"
                        print(f"MISSING {v['name']} @ {version}: {kind} {what}  ({src.name})")
    print(f"{checked} Mixin targets checked, {failures} missing")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
