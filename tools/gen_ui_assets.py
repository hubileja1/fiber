"""Generate the in-game UI assets used by the loading screen.

Usage: python -I tools/gen_ui_assets.py

Minecraft's own fonts are not loaded yet while the first loading screen is shown,
so Fiber draws its text from bitmap atlases rendered here from Space Grotesk 700
(branding/fonts, SIL OFL 1.1). Atlases and the logo are produced at several pixel
sizes; the game picks the size closest to the screen's scale and draws it 1:1, which
keeps everything sharp without per-version texture filtering code.

Output: game/common/src/main/resources/assets/fiber/ui/
  font-<px>.png / font-<px>.txt   glyph atlas + metrics ("code x y w h xoff yoff advance")
  logo-<px>.png                    the Fiber glyph with its glow
  transparent.png                  1x1 transparent image
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "game" / "common" / "src" / "main" / "resources" / "assets" / "fiber" / "ui"
FONT = ROOT / "branding" / "fonts" / "SpaceGrotesk-Variable.ttf"
LOGO = ROOT / "branding" / "fiber-logo.png"

TEXT_COLOR = (0xF5, 0xF5, 0xFA, 255)
FONT_SIZES = [10, 13, 16, 20, 24, 30, 36]   # em size in pixels
LOGO_SIZES = [48, 64, 96, 128, 160, 192, 256]
CHARS = [chr(c) for c in range(32, 127)]


def font_atlas(size: int) -> None:
    font = ImageFont.truetype(str(FONT), size)
    font.set_variation_by_axes([700])
    ascent, descent = font.getmetrics()
    cell_h = ascent + descent + 2
    pad = 2
    glyphs = []
    for ch in CHARS:
        left, top, right, bottom = font.getbbox(ch, anchor="ls")
        advance = font.getlength(ch)
        glyphs.append((ch, left, top, right, bottom, advance))

    width = 512
    x = y = pad
    placed = []
    for ch, left, top, right, bottom, advance in glyphs:
        w, h = max(1, right - left), max(1, bottom - top)
        if x + w + pad > width:
            x, y = pad, y + cell_h + pad
        placed.append((ch, x, y, w, h, left, top, advance))
        x += w + pad
    height = 1
    while height < y + cell_h + pad:
        height *= 2

    img = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    lines = [f"# Space Grotesk 700, {size}px. ascent {ascent} descent {descent}",
             f"meta {size} {ascent} {descent}"]
    for ch, px, py, w, h, left, top, advance in placed:
        if ch != " ":
            draw.text((px - left, py - top), ch, font=font, fill=TEXT_COLOR, anchor="ls")
        # xoff/yoff: offset of the glyph box from the pen position on the baseline
        lines.append(f"{ord(ch)} {px} {py} {w} {h} {left} {top} {advance:.2f}")
    img.save(OUT / f"font-{size}.png", optimize=True)
    (OUT / f"font-{size}.txt").write_text("\n".join(lines) + "\n", encoding="ascii")


def logos() -> None:
    src = Image.open(LOGO).convert("RGBA")
    for size in LOGO_SIZES:
        src.resize((size, size), Image.LANCZOS).save(OUT / f"logo-{size}.png", optimize=True)


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    for size in FONT_SIZES:
        font_atlas(size)
    logos()
    # replaces the vanilla Mojang Studios logo texture (see UiAssets.hideVanillaLogo)
    Image.new("RGBA", (1, 1), (0, 0, 0, 0)).save(OUT / "transparent.png")
    print("UI assets written to", OUT)


if __name__ == "__main__":
    main()
