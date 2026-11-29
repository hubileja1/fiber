"""Build the offline intermediary bundle embedded in the Fiber installer.

Obfuscated Minecraft versions (1.21.4 .. 1.21.11, including their snapshots,
pre-releases and release candidates) need intermediary mappings at runtime.
Unobfuscated versions (26.x) do not. To let the installer work offline, all
intermediary mappings for obfuscated versions in Fiber's range are packed into
one solid .tar.xz (they are text and nearly identical between versions, so
this is ~10x smaller than the original jars).

Usage: python -I tools/build_intermediary.py
Output:
  installer/src/main/resources/fiber/intermediary.tar.xz
  installer/src/main/resources/fiber/intermediary.json  (version -> sha1 of mappings.tiny)

The set of obfuscated versions is closed (Mojang stopped obfuscating with 26.1),
so this only needs re-running if the range or format changes.
"""
import hashlib
import io
import json
import lzma
import tarfile
import time
import urllib.request
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CACHE = ROOT / ".tools" / "intermediary-cache"
OUT = ROOT / "installer" / "src" / "main" / "resources" / "fiber"
MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
MAVEN = "https://maven.fabricmc.net/net/fabricmc/intermediary/{0}/intermediary-{0}.jar"
FIRST_VERSION = "1.21.4"
UA = {"User-Agent": "fiber-build/1.0"}


def get(url: str) -> bytes:
    for attempt in range(5):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=120) as r:
                return r.read()
        except Exception:
            if attempt == 4:
                raise
            time.sleep(2 * (attempt + 1))
    raise AssertionError


def obfuscated_versions() -> list[dict]:
    versions = json.loads(get(MANIFEST))["versions"]
    start = next(v for v in versions if v["id"] == FIRST_VERSION)["releaseTime"]
    in_range = [v for v in versions if v["releaseTime"] >= start]

    def check(v):
        return v, "client_mappings" in json.loads(get(v["url"]))["downloads"]

    with ThreadPoolExecutor(8) as ex:
        result = [v for v, obf in ex.map(check, in_range) if obf]
    return sorted(result, key=lambda v: v["releaseTime"])


def tiny(version_id: str) -> bytes:
    cached = CACHE / f"{version_id}.tiny"
    if cached.exists():
        return cached.read_bytes()
    data = zipfile.ZipFile(io.BytesIO(get(MAVEN.format(version_id)))).read("mappings/mappings.tiny")
    CACHE.mkdir(parents=True, exist_ok=True)
    cached.write_bytes(data)
    return data


def main() -> None:
    versions = obfuscated_versions()
    with ThreadPoolExecutor(4) as ex:
        data = list(ex.map(lambda v: (v["id"], tiny(v["id"])), versions))

    buf = io.BytesIO()
    with tarfile.open(fileobj=buf, mode="w", format=tarfile.USTAR_FORMAT) as tar:
        for vid, content in data:
            info = tarfile.TarInfo(f"{vid}.tiny")
            info.size = len(content)
            info.mtime = 0
            tar.addfile(info, io.BytesIO(content))

    # XZ with LZMA2 only and a dictionary that spans several versions; readable by org.tukaani:xz.
    xz = lzma.compress(buf.getvalue(), format=lzma.FORMAT_XZ, check=lzma.CHECK_CRC64,
                       filters=[{"id": lzma.FILTER_LZMA2, "preset": 9 | lzma.PRESET_EXTREME, "dict_size": 32 << 20}])
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "intermediary.tar.xz").write_bytes(xz)
    index = {vid: hashlib.sha1(content).hexdigest() for vid, content in data}
    (OUT / "intermediary.json").write_text(json.dumps(index, indent=1) + "\n")
    raw = sum(len(c) for _, c in data)
    print(f"{len(data)} versions, {raw / 1e6:.1f} MB of mappings -> {len(xz) / 1e6:.2f} MB xz")


if __name__ == "__main__":
    main()
