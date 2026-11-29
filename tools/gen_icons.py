"""Generate Fiber icon assets from branding/fiber-logo.png.

Usage: python -I tools/gen_icons.py

Outputs (committed, regenerate after changing the logo):
  branding/generated/icon-<size>.png  rounded app tile (identity sheet "app icon")
  branding/generated/fiber.ico        multi-size Windows icon (16..256)
  loader/src/main/resources/...       loader UI and mod metadata icons
"""
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
LOGO = ROOT / "branding" / "fiber-logo.png"
OUT = ROOT / "branding" / "generated"

TILE_BG = (17, 17, 27, 255)       # slightly lifted from #07070C so the tile reads on dark launchers
TILE_BORDER = (42, 42, 62, 255)


def app_icon(size: int) -> Image.Image:
    scale = 4  # supersample for smooth rounded corners
    s = size * scale
    tile = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    draw = ImageDraw.Draw(tile)
    radius = int(s * 0.22)
    border = max(scale, int(s * 0.012))
    draw.rounded_rectangle((0, 0, s - 1, s - 1), radius=radius, fill=TILE_BORDER)
    draw.rounded_rectangle((border, border, s - 1 - border, s - 1 - border), radius=radius - border, fill=TILE_BG)

    logo = Image.open(LOGO).convert("RGBA")
    glyph = int(s * 0.86)
    logo = logo.resize((glyph, glyph), Image.LANCZOS)
    off = (s - glyph) // 2
    tile.alpha_composite(logo, (off, off))
    return tile.resize((size, size), Image.LANCZOS)


def glyph_only(size: int) -> Image.Image:
    return Image.open(LOGO).convert("RGBA").resize((size, size), Image.LANCZOS)


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    sizes = [16, 24, 32, 48, 64, 128, 256, 512]
    icons = {size: app_icon(size) for size in sizes}
    for size, img in icons.items():
        img.save(OUT / f"icon-{size}.png", optimize=True)
    icons[256].save(OUT / "fiber.ico", sizes=[(n, n) for n in (16, 24, 32, 48, 64, 128, 256)])

    res = ROOT / "loader" / "src" / "main" / "resources"
    (res / "assets" / "fiber").mkdir(parents=True, exist_ok=True)
    icons[128].save(res / "assets" / "fiber" / "icon.png", optimize=True)
    icons[128].save(res / "assets" / "fabricloader" / "icon.png", optimize=True)
    # The loader's error window looks these up by their upstream file names.
    icons[128].save(res / "ui" / "icon" / "fabric_x128.png", optimize=True)
    icons[16].save(res / "ui" / "icon" / "fabric_x16.png", optimize=True)
    glyph_only(8).save(res / "ui" / "icon" / "decoration" / "fabric_x8.png", optimize=True)
    print("Icons written to", OUT)


if __name__ == "__main__":
    main()
