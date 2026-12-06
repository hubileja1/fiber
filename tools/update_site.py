"""Keeps the version facts on the website (site/) up to date.

Reads Mojang's version manifest, the newest Fabric Loader, the newest Fiber release on
GitHub and the fiber-ui variants in game/settings.gradle, then rewrites:
  - the versions timeline and the text below it (site/index.html, between markers),
  - "1.21.4 - <newest>.x" in the hero, the number of checked Minecraft versions,
  - softwareVersion in the JSON-LD block, and <lastmod> in site/sitemap.xml.
Runs daily in .github/workflows/site-update.yml; prints what changed. Exit code 0 always
unless a source cannot be read (then nothing is written).

Usage: python -I tools/update_site.py [--dry-run]
"""
import datetime
import json
import os
import re
import sys
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
INDEX = ROOT / "site" / "index.html"
SITEMAP = ROOT / "site" / "sitemap.xml"
SETTINGS = ROOT / "game" / "settings.gradle"
FIRST = "1.21.4"
MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
FABRIC = "https://meta.fabricmc.net/v2/versions/loader"
RELEASES = "https://api.github.com/repos/hubileja1/fiber/releases/latest"


def get_json(url):
    headers = {"User-Agent": "fiber-site-update"}
    if "api.github.com" in url and os.environ.get("GITHUB_TOKEN"):
        headers["Authorization"] = "Bearer " + os.environ["GITHUB_TOKEN"]
    with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=30) as r:
        return json.load(r)


# ---- versions, ordered like Fabric Loader orders Minecraft versions (semver with normalised labels)
def normalise(mojang_id):
    """26.4-pre-2 -> 26.4-pre.2, 26.4-rc-1 -> 26.4-rc.1, 26.4-snapshot-10 -> 26.4-snapshot.10"""
    return re.sub(r"-(pre|rc|snapshot|alpha|beta)-(\d+)$", r"-\1.\2", mojang_id)


def key(version):
    base, _, label = normalise(version).partition("-")
    nums = tuple(int(p) for p in base.split(".") if p.isdigit())
    nums = nums + (0,) * (4 - len(nums))
    if not label:
        return nums, (1,)                       # a release sorts after all its pre-releases
    parts = tuple((0, int(p), "") if p.isdigit() else (1, 0, p) for p in label.split("."))
    return nums, (0,) + parts


def in_range(version, spec):
    """spec: one Fabric version predicate as in settings.gradle: "X" or ">=A <B"."""
    spec = spec.strip()
    if not spec.startswith((">", "<")):
        return key(version) == key(spec)
    ok = True
    for op, v in re.findall(r"(>=|<=|>|<)\s*([^\s]+)", spec):
        a, b = key(version), key(v)
        ok &= {">=": a >= b, "<=": a <= b, ">": a > b, "<": a < b}[op]
    return ok


def variants():
    """[(mc, checks, [range specs])] from game/settings.gradle"""
    text = SETTINGS.read_text(encoding="utf-8")
    out = []
    for m in re.finditer(r"\[name: '(\w+)',\s*mc: '([^']+)',\s*check: \[([^\]]*)\],\s*range: '([^']*)'", text):
        checks = re.findall(r"'([^']+)'", m.group(3))
        specs = re.findall(r'"([^"]+)"', m.group(4))
        out.append((m.group(2), checks, specs))
    if not out:
        raise SystemExit("no fiber-ui variants found in game/settings.gradle")
    return out


def screens(version, vs):
    """None (mods only), 'yes' or 'exp' (built against a pre-release)"""
    for mc, _, specs in vs:
        if any(in_range(version, s) for s in specs):
            return "exp" if re.search(r"-(pre|rc)", mc) else "yes"
    return None


def line(version):
    """The release line a version belongs to on the timeline: 1.21.x stays one line per release,
    26.3.1 belongs to 26.3, 26.4-pre-2 to 26.4."""
    base = version.split("-")[0]
    parts = base.split(".")
    return base if parts[0] == "1" else ".".join(parts[:2])


def ranges_text(names):
    """['1.21.4', ..., '1.21.11', '26.1', '26.2', '26.3'] (consecutive) -> '1.21.4 – 1.21.11 and 26.1 – 26.3'"""
    groups, cur = [], []
    for n in names:
        if cur and n.split(".")[0] != cur[-1].split(".")[0]:
            groups.append(cur)
            cur = []
        cur.append(n)
    if cur:
        groups.append(cur)
    parts = [g[0] if len(g) == 1 else f"{g[0]} – {g[-1]}" for g in groups]
    return " and ".join(parts) if len(parts) <= 2 else ", ".join(parts[:-1]) + " and " + parts[-1]


def build(manifest, fabric_latest, fiber_version, vs):
    versions = manifest["versions"]
    first_time = next(v["releaseTime"] for v in versions if v["id"] == FIRST)
    releases = [v["id"] for v in reversed(versions) if v["type"] == "release" and v["releaseTime"] >= first_time]
    newest = manifest["latest"]["snapshot"]
    newest_is_preview = newest not in releases and key(newest) > key(releases[-1])

    # timeline nodes: first and last 1.21 release, then every release line of the new scheme,
    # then the line of a newer pre-release / snapshot
    lines = []
    for r in releases:
        ln = line(r)
        if ln.startswith("1.") and ln not in (releases[0], [x for x in releases if x.startswith("1.")][-1]):
            continue
        if ln not in [l for l, _ in lines]:
            lines.append((ln, r))
    nodes = []
    for ln, rel in lines:
        state = screens(rel, vs)
        nodes.append((ln, "" if state == "yes" else "exp" if state == "exp" else "mods"))
    if newest_is_preview and line(newest) not in [l for l, _ in lines]:
        state = screens(newest, vs)
        nodes.append((line(newest), "exp" if state else "preview"))
    def node(n, c):
        classes = " ".join(x for x in (c, "" if n.startswith("1.") else "new") if x)
        return f'<span class="{classes}">{n}</span>' if classes else f"<span>{n}</span>"
    timeline = "".join(node(n, c) for n, c in nodes)

    # text below the timeline
    with_screens = [line(r) if not r.startswith("1.") else r for r in releases if screens(r, vs) == "yes"]
    with_screens = list(dict.fromkeys(with_screens))
    mods_only = list(dict.fromkeys(line(r) for r in releases if screens(r, vs) is None))
    previews = [v["id"] for v in reversed(versions) if key(v["id"]) > key(releases[-1])]
    exp_lines = list(dict.fromkeys(line(v) for v in releases + previews if screens(v, vs) == "exp"))
    text = f"Mods load on every version from {FIRST} on, including snapshots and pre-releases (newest release: {releases[-1]}"
    text += f", newest preview: {newest})." if newest_is_preview else ")."
    text += f" Fiber's own screens run on {ranges_text(with_screens)}"
    if exp_lines:
        text += f"; {', '.join(exp_lines)} {'is' if len(exp_lines) == 1 else 'are'} experimental"
    text += "."
    if mods_only:
        text += f" On {', '.join(mods_only)} Fiber loads mods without its own screens until an update adds them."
    text += f" Fiber {fiber_version} is built on Fabric Loader {fiber_version}"
    if key(fabric_latest) > key(fiber_version):
        text += f"; Fabric Loader {fabric_latest} is out and the Fiber update follows."
    else:
        text += ", the newest Fabric Loader."

    checked = len({mc for mc, checks, _ in vs} | {c for _, checks, _ in vs for c in checks})
    major = releases[-1].split(".")[0] if not releases[-1].startswith("1.") else releases[-1]
    return {"timeline": timeline, "text": text, "checked": checked,
            "range": f"Minecraft: Java Edition · {FIRST} – {major}.x", "version": fiber_version}


def replace(html, pattern, new, what):
    out, n = re.subn(pattern, new, html, count=1, flags=re.S)
    if n != 1:
        raise SystemExit(f"site/index.html: could not find the {what}")
    return out


def main():
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    dry = "--dry-run" in sys.argv
    manifest = get_json(MANIFEST)
    fabric_latest = next(v["version"] for v in get_json(FABRIC) if v.get("stable"))
    fiber_version = get_json(RELEASES)["tag_name"].lstrip("v")
    facts = build(manifest, fabric_latest, fiber_version, variants())

    html = old = INDEX.read_text(encoding="utf-8")
    html = replace(html, r"(<!-- versions:timeline -->).*?(<!-- /versions:timeline -->)",
                   lambda m: m.group(1) + facts["timeline"] + m.group(2), "timeline markers")
    html = replace(html, r'(<p class="lead" id="versions-text">).*?(</p>)',
                   lambda m: m.group(1) + facts["text"] + m.group(2), "versions text")
    html = replace(html, r'(<p class="eyebrow reveal" id="mc-range">).*?(</p>)',
                   lambda m: m.group(1) + facts["range"] + m.group(2), "hero version range")
    html = replace(html, r'(<b id="checked-versions" data-count=")\d+(")',
                   lambda m: m.group(1) + str(facts["checked"]) + m.group(2), "checked-versions counter")
    html = replace(html, r'("softwareVersion": ")[^"]*(")',
                   lambda m: m.group(1) + facts["version"] + m.group(2), "JSON-LD softwareVersion")

    if html == old:
        print("site is up to date")
        return 0
    print("site changes:\n  timeline: " + facts["timeline"] + "\n  text: " + facts["text"]
          + f"\n  range: {facts['range']}, checked versions: {facts['checked']}, version: {facts['version']}")
    if dry:
        return 0
    INDEX.write_text(html, encoding="utf-8", newline="\n")
    today = datetime.date.today().isoformat()
    sm = SITEMAP.read_text(encoding="utf-8")
    SITEMAP.write_text(re.sub(r"<lastmod>[^<]*</lastmod>", f"<lastmod>{today}</lastmod>", sm), encoding="utf-8", newline="\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
