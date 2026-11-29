"""Compares the Minecraft client API Fiber's game module uses, across versions.

Reads Loom's Mojang-named jars from ~/.gradle/caches/fabric-loom/minecraftMaven
(set up by game/ builds), runs javap on the classes listed below and prints the
public/protected members that differ between consecutive versions.

Usage: python -I tools/api_probe.py [class ...]
"""
import glob
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MAVEN = Path.home() / ".gradle" / "caches" / "fabric-loom" / "minecraftMaven" / "net" / "minecraft"
VERSIONS = ["1.21.4", "1.21.5", "1.21.6", "1.21.8", "1.21.9", "1.21.11", "26.1", "26.3", "26.4-pre-2"]
CLASSES = [
    "net.minecraft.client.gui.screens.Screen",
    "net.minecraft.client.gui.GuiGraphics",
    "net.minecraft.client.gui.components.Button",
    "net.minecraft.client.gui.components.Button$Builder",
    "net.minecraft.client.gui.screens.LoadingOverlay",
    "net.minecraft.client.gui.screens.TitleScreen",
    "net.minecraft.client.gui.screens.PauseScreen",
    "net.minecraft.client.Minecraft",
    "net.minecraft.client.gui.Font",
    "net.minecraft.client.renderer.texture.DynamicTexture",
    "com.mojang.blaze3d.platform.NativeImage",
    "net.minecraft.client.renderer.texture.TextureManager",
    "net.minecraft.resources.ResourceLocation",
    "net.minecraft.resources.Identifier",
    "net.minecraft.client.renderer.RenderPipelines",
    "net.minecraft.client.input.MouseButtonEvent",
    "net.minecraft.client.input.KeyEvent",
    "net.minecraft.client.input.CharacterEvent",
    "net.minecraft.util.Util",
    "net.minecraft.util.Util$OS",
]


def jars(version: str) -> list[str]:
    if version.startswith("1."):
        # Mojang-named jars Loom made for officialMojangMappings(): the "merged" layout (what game/
        # produces); the split client/common layout comes from projects with split source sets.
        tag = f"{version}-loom.mappings.{version.replace('.', '_')}.layered*"
        merged = sorted(glob.glob(str(MAVEN / "minecraft-merged" / tag / "*.jar")))
        merged = [j for j in merged if not j.endswith("-sources.jar")]
        found = merged[-1:] if merged else (glob.glob(str(MAVEN / "minecraft-clientonly" / tag / "*.jar"))
                                            + glob.glob(str(MAVEN / "minecraft-common" / tag / "*.jar")))
    else:
        found = glob.glob(str(MAVEN / "minecraft-merged-deobf" / version / "*.jar"))
        if not found:
            found = glob.glob(str(MAVEN / "minecraft-clientonly-deobf" / version / "*.jar")) + glob.glob(str(MAVEN / "minecraft-common-deobf" / version / "*.jar"))
    return [j for j in found if not j.endswith("-sources.jar")]


def members(javap: str, version: str, cls: str) -> set[str]:
    cp = os.pathsep.join(jars(version))
    out = subprocess.run([javap, "-protected", "-cp", cp, cls], capture_output=True, text=True)
    if out.returncode != 0:
        return {"<class missing>"}
    ret = set()
    for line in out.stdout.splitlines():
        line = line.strip().rstrip(";")
        if not line or line.startswith(("Compiled from", "}")) or line.endswith("{"):
            continue
        ret.add(re.sub(r"\s+", " ", line))
    return ret


def main() -> None:
    local = glob.glob(str(ROOT / ".tools" / "jdk-25*" / "bin" / "javap*"))
    javap = local[0] if local else str(Path(os.environ["JAVA_HOME"]) / "bin" / "javap")
    classes = sys.argv[1:] or CLASSES
    for v in VERSIONS:
        if not jars(v):
            print(f"!! no jars for {v}")
    for cls in classes:
        print(f"\n===== {cls}")
        prev, prev_v = None, None
        for v in VERSIONS:
            cur = members(javap, v, cls)
            if prev is None:
                print(f"  [{v}] {len(cur)} members" if "<class missing>" not in cur else f"  [{v}] missing")
            else:
                removed, added = sorted(prev - cur), sorted(cur - prev)
                if removed or added:
                    print(f"  [{prev_v} -> {v}]")
                    for m in removed:
                        print(f"    - {m}")
                    for m in added:
                        print(f"    + {m}")
            prev, prev_v = cur, v


if __name__ == "__main__":
    main()
